package com.haebi.petworld.data

import androidx.room.withTransaction
import com.haebi.petworld.data.backup.PetWorldMutationGate
import com.haebi.petworld.data.room.*
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.time.LocalDate

internal data class HealthChange(
    val row: HealthEntryEntity,
    val original: HealthEntryEntity? = null,
    val imageUri: String? = null,
    val notify: Boolean = false,
    val next: HealthEntryEntity? = null,
    val legacyDate: String? = null,
    val correctionReason: String? = null,
    val linkFrom: HealthEntryEntity? = null,
    val reminderEdited: Boolean = false,
)

internal data class HealthState(
    val petId: String,
    val entries: List<HealthEntryEntity> = emptyList(),
    val failed: Boolean = false,
    val ready: Boolean = false,
) {
    val growth get() = entries.firstOrNull { it.kind == "GROWTH" }
}

internal fun validateHealthData(pets: List<PetEntity>, rows: List<HealthEntryEntity>) {
    val owners = pets.mapTo(hashSetOf()) { it.id }
    val ids = hashSetOf<String>()
    for (row in rows) {
        require(ids.add(row.id) && row.id.isNotBlank() && row.id.length <= 160 && row.petId in owners)
        require(row.title.isNotBlank() && row.title.length <= 80 && row.detail.length <= 32_768)
        require(LocalDate.parse(row.date).year in 1900..9999)
        require(row.photoFile == null || Regex("pet_[a-z0-9-]+[.]jpg").matches(row.photoFile))
        when (row.kind) {
            "GROWTH" -> validateGrowth(row)
            PREVENTION -> row.prevention()
            MEDICINE -> {
                require(row.photoFile == null)
                row.prescription()
            }
            DOSE -> {
                require(row.photoFile == null)
                row.dose()
            }
            SYMPTOM -> row.symptom()
            VISIT -> row.visit()
            else -> error("지원하지 않는 건강 기록입니다.")
        }
    }
}

internal class HealthRepository(
    private val db: PetWorldDatabase,
    private val photos: PetPhotoStore? = null,
) {
    suspend fun save(change: HealthChange) = PetWorldMutationGate.mutex.withLock {
        withContext(NonCancellable) {
            val fresh = change.imageUri?.let { requireNotNull(photos).importPhoto(it) }
            try {
                db.withTransaction { write(change, fresh) }
            } catch (error: Throwable) {
                if (fresh != null) photos?.delete(fresh)
                throw error
            }
            if (fresh != null) photos?.deleteUnused(db, listOf(change.original?.photoFile))
            Unit
        }
    }

    private suspend fun write(change: HealthChange, fresh: String?) {
        val row = change.row
        val pet = db.petDao().find(row.petId)?.takeUnless { it.isArchived }
            ?: error("활성 프로필을 확인해 주세요.")
        val dao = db.healthDao()
        val original = dao.find(row.id)
        check(original == change.original && row.photoFile == original?.photoFile &&
            (original == null || row.petId == original.petId && row.kind == original.kind)) {
            "이미 변경된 기록입니다. 다시 열어 주세요."
        }
        val value = if (row.kind == DOSE && original != null) {
            require(fresh == null)
            row.correcting(original, requireNotNull(change.correctionReason))
        } else {
            require(change.correctionReason == null)
            if (row.kind == DOSE) require(row.corrections().isEmpty())
            row.copy(photoFile = fresh ?: row.photoFile)
        }
        change.linkFrom?.let { parent ->
            check(dao.find(parent.id) == parent && change.next == null && fresh == null)
            if (original == null) {
                require(row.kind == PREVENTION && row.petId == parent.petId && row.prevention().run {
                    status == "예정" && previousId == parent.id && category == parent.prevention().category
                })
            } else require(row == original.linkAfter(parent))
        }
        val writes = listOfNotNull(value, change.next)
        change.next?.let {
            require(it.kind == PREVENTION && it.prevention().status == "예정" &&
                it.photoFile == null && dao.find(it.id) == null)
        }
        validateHealthData(listOf(pet), writes)
        if (row.kind == PREVENTION) {
            checkPreventionLinks(dao.forPet(pet.id).filterNot { it.id == row.id } + writes)
        }
        if (row.kind == SYMPTOM || row.kind == VISIT) {
            val existing = dao.forPet(pet.id).filterNot { it.id == row.id }
            validateClinicalLinks(existing + writes, db.careDao().listForPet(pet.id))
            if (row.kind == VISIT) {
                val retained = original?.visit()?.careIds.orEmpty()
                for (id in row.visit().careIds) {
                    val record = db.careDao().find(id)
                    require(if (record == null) id in retained else record.petId == row.petId)
                }
            }
        }
        if (row.kind == MEDICINE || row.kind == DOSE || row.kind == VISIT) {
            val existing = dao.forPet(pet.id).filterNot { it.id == row.id }
            validateDoses(existing + writes)
            if (row.kind == MEDICINE && original != null) {
                val before = original.prescription()
                val after = row.prescription()
                require(original.title == row.title && original.date == row.date)
                require(before.copy(stopped = after.stopped) == after && before.stopped.isEmpty())
            }
            if (row.kind == DOSE) {
                val dose = value.dose()
                val plan = requireNotNull(dao.find(dose.planId))
                val now = java.time.LocalDateTime.now()
                require(java.time.LocalDateTime.parse(dose.slot) <= now)
                require(dose.actual.isEmpty() || java.time.LocalDateTime.parse(dose.actual) <= now)
                val routineId = plan.alarmPrefix() + dose.slot.takeLast(5)
                val routine = db.routineDao()
                require(routine.routines().any { it.petId == row.petId && it.id == routineId && it.isHealthAlarm() })
                routine.putOccurrence(OccurrenceEntity(row.petId, routineId, dose.slot,
                    if (dose.status == "실시") "DONE" else "SKIPPED", plan.title))
            }
        }
        change.legacyDate?.let { date ->
            // Only an explicit transfer may retire the old date. Completed care stays untouched.
            require(row.kind == PREVENTION && pet.nextVaccinationDate == date)
            check(db.petDao().update(pet.copy(nextVaccinationDate = null)) == 1)
            db.routineDao().routines().firstOrNull { it.id == vaccineId(pet.id) }?.let {
                db.routineDao().putRoutine(it.copy(paused = true, notify = false, confirmed = false))
            }
        }
        for (entry in writes) {
            dao.put(entry)
            // Linking an existing booking changes only its parent, including after a restore.
            val linkedExisting = change.linkFrom != null && original != null
            if (!linkedExisting && entry.kind in setOf(PREVENTION, VISIT, MEDICINE)) {
                updateAlarms(entry, change.notify, change.reminderEdited || entry.kind == MEDICINE)
            }
        }
    }

    private suspend fun updateAlarms(entry: HealthEntryEntity, notify: Boolean, reminderEdited: Boolean) {
        val routine = db.routineDao()
        val schedules = healthSchedules(entry, notify)
        val old = routine.routines().filter { it.id.startsWith(entry.alarmPrefix()) }
        for (row in old) {
            require(row.petId == entry.petId && row.isHealthAlarm())
            if (schedules.none { it.id == row.id }) {
                routine.putRoutine(row.copy(paused = true, notify = false, confirmed = false))
            }
        }
        for (row in schedules) {
            val previous = old.find { it.id == row.id }
            if (previous?.startDate != row.startDate || previous.time != row.time) {
                val key = row.startDate + "T" + row.time
                routine.occurrences().firstOrNull {
                    it.routineId == row.id && it.petId == row.petId && it.scheduledAt == key && it.status == "PENDING"
                }?.let { routine.putOccurrence(it.copy(notifiedAt = null, snoozeUntil = null)) }
            }
            routine.putRoutine(row.keepPendingConsent(previous, reminderEdited))
        }
    }
}
