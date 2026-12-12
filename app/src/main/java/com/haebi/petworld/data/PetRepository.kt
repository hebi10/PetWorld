package com.haebi.petworld.data

import android.content.Context
import com.haebi.petworld.data.account.LocalAccountScope
import com.haebi.petworld.data.sync.LocalPhotoJournal
import com.haebi.petworld.data.sync.LocalSyncOutbox
import androidx.room.withTransaction
import com.haebi.petworld.data.backup.PetWorldMutationGate
import com.haebi.petworld.data.room.PetWorldDatabase
import com.haebi.petworld.data.room.toDomain
import com.haebi.petworld.data.room.toEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import java.util.UUID

sealed interface PetLoadStatus {
    data object Loading : PetLoadStatus
    data object Ready : PetLoadStatus
    data class Failed(val message: String) : PetLoadStatus
}

/**
 * Uses the original petworld_profiles.db (legacy v1) through non-destructive Room migrations.
 * UUIDs and pet photos remain unchanged. Never use destructive migration.
 */
class PetRepository(
    context: Context,
    private val database: PetWorldDatabase = PetWorldDatabase.get(context),
    private val scope: LocalAccountScope = LocalAccountScope.Guest,
) {
    private val dao = database.petDao()
    private val photos = PetPhotoStore(context.applicationContext, scope)
    val photoStore: PetPhotoStore get() = photos
    private val mutex = PetWorldMutationGate.mutex
    private val outbox = LocalSyncOutbox(database, scope)
    private val photoJournal = LocalPhotoJournal(database, scope, photos)

    private val _profiles = MutableStateFlow<List<PetProfile>>(emptyList())
    val profiles = _profiles.asStateFlow()
    private val _loadStatus = MutableStateFlow<PetLoadStatus>(PetLoadStatus.Loading)
    val loadStatus = _loadStatus.asStateFlow()

    // A verified remote Room commit must update the same UI state as a local edit.
    internal suspend fun observeAccountProfileChanges() {
        try {
            database.invalidationTracker.createFlow("pets").collect { refresh() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            _loadStatus.value = PetLoadStatus.Failed("프로필 변경 내용을 확인하지 못했습니다.")
        }
    }

    suspend fun refresh() = mutex.withLock {
        try {
            _profiles.value = dao.list().map { it.toDomain() }
            _loadStatus.value = PetLoadStatus.Ready
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            _loadStatus.value = PetLoadStatus.Failed(
                error.message ?: "프로필을 불러오지 못했습니다."
            )
        }
    }

    suspend fun save(draft: PetDraft): PetProfile = mutex.withLock {
        currentCoroutineContext().ensureActive()
        withContext(NonCancellable) {
            PetValidation.error(draft)?.let { throw IllegalArgumentException(it) }
            val previous = draft.id?.let { dao.find(it)?.toDomain() }
            require(draft.id == null || previous != null) { "수정할 프로필을 찾을 수 없습니다." }

            val freshPhoto = draft.newPhotoUri?.let { photos.importPhoto(it) }
            val photo = freshPhoto ?: if (draft.removePhoto) null else previous?.photoFile
            val now = System.currentTimeMillis()
            val value = PetProfile(
                id = previous?.id ?: UUID.randomUUID().toString(),
                name = draft.name.trim(),
                species = draft.species,
                breed = draft.breed.trim(),
                birthday = draft.birthday.takeIf { draft.birthMode == BirthMode.EXACT },
                estimatedAgeYears = if (draft.birthMode == BirthMode.ESTIMATED) {
                    draft.estimatedAgeYears.toInt()
                } else null,
                sex = draft.sex,
                neuterStatus = draft.neuterStatus,
                notes = draft.notes.trim(),
                photoFile = photo,
                isArchived = previous?.isArchived ?: false,
                createdAt = previous?.createdAt ?: now,
                updatedAt = now,
                adoptionChecklist = previous?.adoptionChecklist ?: AdoptionChecklist(),
            )
            val snapshot = try {
                database.withTransaction {
                    val next = value.toEntity()
                    val before = previous?.toEntity()
                    if (before == null) dao.insert(next)
                    else check(dao.update(next) == 1) { "수정할 프로필을 찾을 수 없습니다." }
                    photoJournal.changed(next.id, before?.photoFile, next.photoFile)
                    outbox.petChanged(before, next)
                    dao.list().map { it.toDomain() }
                }
            } catch (error: Exception) {
                if (freshPhoto != null) photos.delete(freshPhoto)
                throw error
            }
            _profiles.value = snapshot
            _loadStatus.value = PetLoadStatus.Ready
            if (previous?.photoFile != photo && scope == LocalAccountScope.Guest) photos.delete(previous?.photoFile)
            value
        }
    }

    suspend fun saveAdoptionChecklist(id: String, checklist: AdoptionChecklist) = mutex.withLock {
        currentCoroutineContext().ensureActive()
        withContext(NonCancellable) {
            checklist.validationError()?.let { throw IllegalArgumentException(it) }
            val snapshot = database.withTransaction {
                val pet = dao.find(id)?.takeUnless { it.isArchived }
                    ?: error("반려동물 프로필을 찾을 수 없습니다.")
                val next = pet.copy(
                    vaccinationHistoryChecked = checklist.vaccinationHistoryChecked,
                    nextVaccinationDate = checklist.nextVaccinationDate?.toString(),
                    firstCheckupBooked = checklist.firstCheckupBooked,
                    clinicName = checklist.clinicName.trim(),
                    clinicPhone = checklist.clinicPhone.trim(),
                    updatedAt = System.currentTimeMillis(),
                )
                check(dao.update(next) == 1)
                outbox.petChanged(pet, next)
                dao.list().map { it.toDomain() }
            }
            _profiles.value = snapshot
        }
    }

    suspend fun setArchived(id: String, archived: Boolean) = mutex.withLock {
        currentCoroutineContext().ensureActive()
        withContext(NonCancellable) {
            val snapshot = database.withTransaction {
                val previous = dao.find(id) ?: error("프로필을 찾을 수 없습니다.")
                val next = previous.copy(
                    isArchived = archived,
                    updatedAt = System.currentTimeMillis(),
                )
                check(dao.update(next) == 1)
                outbox.petChanged(previous, next)
                dao.list().map { it.toDomain() }
            }
            _profiles.value = snapshot
        }
    }

    /** Care entries are deleted only through the user's two-stage delete confirmation. */
    suspend fun deleteForever(id: String) = mutex.withLock {
        currentCoroutineContext().ensureActive()
        withContext(NonCancellable) {
            val target = dao.find(id) ?: error("프로필을 찾을 수 없습니다.")
            val (snapshot, attachments) = database.withTransaction {
                val originalPet = dao.find(id) ?: error("프로필을 찾을 수 없습니다.")
                val originalRecords = database.careDao().listForPet(id)
                originalRecords.forEach {
                    photoJournal.changed(id, it.photoFile, null)
                    outbox.recordChanged(it, null)
                }
                photoJournal.changed(id, originalPet.photoFile, null)
                outbox.petChanged(originalPet, null)
                check(dao.delete(id) == 1)
                dao.list().map { it.toDomain() } to originalRecords.mapNotNull { it.photoFile }
            }
            _profiles.value = snapshot
            if (scope == LocalAccountScope.Guest) {
                photos.delete(target.photoFile)
                attachments.forEach { photos.delete(it) }
            }
        }
    }
}
