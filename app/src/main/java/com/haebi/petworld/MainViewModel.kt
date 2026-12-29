package com.haebi.petworld

import android.content.Context
import android.net.Uri
import android.util.Log
import com.haebi.petworld.data.backup.BackupPreview
import com.haebi.petworld.data.backup.PetWorldBackupRestorer
import com.haebi.petworld.data.backup.PetWorldRecoveryJournal
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.haebi.petworld.data.HealthChange
import com.haebi.petworld.data.HealthRepository
import com.haebi.petworld.data.HealthState
import com.haebi.petworld.data.RoutineChange
import com.haebi.petworld.data.RoutineRepository
import com.haebi.petworld.data.RoutineState
import com.haebi.petworld.reminders.CareReminders
import com.haebi.petworld.data.AdoptionChecklist
import com.haebi.petworld.data.CareDraft
import com.haebi.petworld.data.CareHistoryPage
import com.haebi.petworld.data.CareHistoryRequest
import com.haebi.petworld.data.CareRepository
import com.haebi.petworld.data.PetDraft
import com.haebi.petworld.data.PetLoadStatus
import com.haebi.petworld.data.PetPhotoStore
import com.haebi.petworld.data.PetProfile
import com.haebi.petworld.data.PetRepository
import com.haebi.petworld.data.ThemePreferences
import com.haebi.petworld.data.chooseActivePet
import com.haebi.petworld.data.room.CareEntity
import com.haebi.petworld.data.room.PetWorldDatabase
import com.haebi.petworld.ui.screens.PetBackupUiState
import com.haebi.petworld.ui.theme.ThemeMode
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PetUiState(
    val loadStatus: PetLoadStatus = PetLoadStatus.Loading,
    val profiles: List<PetProfile> = emptyList(),
    val activePet: PetProfile? = null,
) {
    val activeProfiles: List<PetProfile> get() = profiles.filterNot { it.isArchived }
}

sealed interface CareReadScope {
    data object All : CareReadScope
    data class Timeline(val detailId: String?) : CareReadScope
}

sealed interface CareFeedState {
    data object Loading : CareFeedState
    data class Ready(
        val entries: List<CareEntity>,
        val petId: String?,
        val recordCounts: Map<String, Int>,
        val scope: CareReadScope = CareReadScope.All,
    ) : CareFeedState
    data class Failed(val message: String) : CareFeedState
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal fun <T> observeRetryableCare(
    reload: Flow<T>,
    observe: (T) -> Flow<CareFeedState.Ready>,
): Flow<CareFeedState> = reload.flatMapLatest { request ->
    flow<CareFeedState> { emitAll(observe(request)) }
        .onStart { emit(CareFeedState.Loading) }
        .catch { error ->
            if (error is CancellationException) throw error
            emit(CareFeedState.Failed(error.message ?: "기록을 불러오지 못했습니다."))
        }
}

internal inline fun <T> resultUnlessCancelled(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

class MainViewModel(
    private val appContext: Context,
    private val preferences: ThemePreferences,
    private val pets: PetRepository,
    private val care: CareRepository,
) : ViewModel() {
    private val database = PetWorldDatabase.get(appContext)
    private val health = HealthRepository(database, pets.photoStore)
    internal val healthCounts: Flow<Map<String, Int>?> = database.healthDao().watchCounts()
        .map<List<com.haebi.petworld.data.room.CarePetCount>, Map<String, Int>?> { rows ->
            rows.associate { it.petId to it.recordCount }
        }.catch { emit(null) }

    internal fun observeHealth(petId: String): Flow<HealthState> =
        database.healthDao().watch(petId).map { HealthState(petId, it, ready = true) }
            .catch { error ->
                if (error is CancellationException) throw error
                emit(HealthState(petId, failed = true))
            }

    internal suspend fun saveHealth(change: HealthChange): Result<Unit> = resultUnlessCancelled {
        check(!restoring.value && !recoveryBlocked.value)
        health.save(change)
        if (change.legacyDate != null) pets.refresh()
        CareReminders.reconcile(appContext)
    }

    private val routines = RoutineRepository(database)
    private val routineRetry = MutableStateFlow(0)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    internal val routineState = routineRetry.flatMapLatest {
        routines.state.catch { emit(RoutineState(failed = true)) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), RoutineState())

    internal fun retryRoutines() { routineRetry.value++ }
    internal val recent = database.routineDao().watchRecent()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    internal suspend fun changeRoutine(change: RoutineChange): Result<Unit> = resultUnlessCancelled {
        check(!restoring.value && !recoveryBlocked.value)
        routines.apply(change)
        CareReminders.reconcile(appContext)
    }

    val photoStore: PetPhotoStore = pets.photoStore
    private val reloadCare = MutableStateFlow(0L)
    private val readScope = MutableStateFlow<CareReadScope>(CareReadScope.All)
    private val sessionSelection = MutableStateFlow<String?>(null)
    val backupUi = PetBackupUiState(
        appContext,
        viewModelScope,
        previewRestore = { uri, password ->
            resultUnlessCancelled { PetWorldBackupRestorer(appContext).previewFromUri(uri, password) }
        },
        restore = ::restoreBackup,
    )

    fun setCareReadScope(scope: CareReadScope) { readScope.value = scope }

    fun observeCareHistory(request: CareHistoryRequest): Flow<CareHistoryPage> =
        care.observeHistory(request)
    val restoring = MutableStateFlow(false)
    val recoveryBlocked = MutableStateFlow(false)

    fun retryCare() { reloadCare.value += 1L }

    private suspend fun restoreBackup(source: Uri, password: CharArray, preview: BackupPreview): Result<Unit> {
        if (!restoring.compareAndSet(expect = false, update = true)) {
            return Result.failure(IllegalStateException("복원 작업이 이미 진행 중입니다."))
        }
        return try {
            PetWorldBackupRestorer(appContext).restoreFromUri(source, password, preview)
            sessionSelection.value = null
            pets.refresh()
            retryRoutines()
            CareReminders.reconcile(appContext)
            retryCare()
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            recoveryBlocked.value = PetWorldRecoveryJournal(appContext).hasPending()
            if (!recoveryBlocked.value) {
                pets.refresh()
                retryCare()
            }
            Result.failure(error)
        } finally {
            restoring.value = false
        }
    }

    override fun onCleared() {
        backupUi.clear()
        super.onCleared()
    }

    suspend fun saveCare(draft: CareDraft): Result<CareEntity> = resultUnlessCancelled {
        care.save(draft)
    }

    suspend fun deleteCare(id: String, petId: String): Result<Unit> = resultUnlessCancelled {
        care.delete(id, petId)
    }

    val themeMode = preferences.themeMode.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000),
        initialValue = ThemeMode.SYSTEM,
    )

    private val selectedPet = preferences.selectedPetId.catch { error ->
        if (error is IOException) emit(null) else throw error
    }

    val petUiState = combine(
        pets.profiles, pets.loadStatus, selectedPet, sessionSelection,
    ) { profiles, status, selected, session ->
        PetUiState(status, profiles, chooseActivePet(profiles, session ?: selected))
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000),
        initialValue = PetUiState(),
    )

    private val activePetId = petUiState.map { it.activePet?.id }.distinctUntilChanged()
    val careFeed = observeRetryableCare(
        combine(reloadCare, activePetId, readScope) { generation, petId, scope ->
            Triple(generation, petId, scope)
        },
    ) { (_, petId, scope) ->
        val entries = when {
            petId == null -> flowOf(emptyList<CareEntity>())
            scope is CareReadScope.Timeline -> scope.detailId?.let { id ->
                care.observeRecord(petId, id).map { listOfNotNull(it) }
            } ?: flowOf(emptyList<CareEntity>())
            else -> care.observePet(petId)
        }
        combine(entries, care.observeRecordCounts()) { records, counts ->
            CareFeedState.Ready(records, petId, counts, scope)
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000),
        initialValue = CareFeedState.Loading,
    )

    init {
        refreshPets()
    }

    fun refreshPets() {
        viewModelScope.launch { pets.refresh() }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferences.setThemeMode(mode) }
    }

    fun selectPet(id: String) {
        if (petUiState.value.activeProfiles.none { it.id == id }) return
        viewModelScope.launch { rememberSelection(id) }
    }

    suspend fun savePet(draft: PetDraft): Result<PetProfile> = resultUnlessCancelled {
        val saved = pets.save(draft)
        CareReminders.reconcile(appContext)
        if (!saved.isArchived) rememberSelection(saved.id)
        saved
    }

    suspend fun saveAdoptionChecklist(id: String, checklist: AdoptionChecklist): Result<Unit> =
        resultUnlessCancelled {
            pets.saveAdoptionChecklist(id, checklist)
            CareReminders.reconcile(appContext)
        }

    suspend fun setArchived(id: String, archived: Boolean): Result<Unit> = resultUnlessCancelled {
        val selectedBefore = sessionSelection.value ?: selectedPet.first()
        pets.setArchived(id, archived)
        CareReminders.reconcile(appContext)
        if (archived && selectedBefore == id) {
            rememberSelection(pets.profiles.value.firstOrNull { !it.isArchived }?.id)
        }
        if (!archived) rememberSelection(id)
    }

    suspend fun deletePet(id: String): Result<Unit> = resultUnlessCancelled {
        val selectedBefore = sessionSelection.value ?: selectedPet.first()
        pets.deleteForever(id)
        CareReminders.reconcile(appContext)
        if (selectedBefore == id) {
            rememberSelection(pets.profiles.value.firstOrNull { !it.isArchived }?.id)
        }
    }

    private suspend fun rememberSelection(id: String?) {
        sessionSelection.value = id
        try {
            preferences.selectPet(id)
        } catch (_: IOException) {
            // A preference write may fail after Room has committed the profile change.
            Log.w("PetWorld", "Could not save the last selected pet")
        }
    }

    companion object {
        fun factory(context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(MainViewModel::class.java))
                    @Suppress("UNCHECKED_CAST")
                    val app = context.applicationContext
                    val db = PetWorldDatabase.get(app)
                    return MainViewModel(
                        app,
                        ThemePreferences(app),
                        PetRepository(app, db),
                        CareRepository(app, db),
                    ) as T
                }
            }
    }
}
