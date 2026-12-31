package com.haebi.petworld.ui

import com.haebi.petworld.ui.screens.FirstHealthSteps
import com.haebi.petworld.ui.screens.SymptomHistory
import com.haebi.petworld.ui.screens.ReminderReview
import androidx.compose.ui.semantics.heading
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.haebi.petworld.ui.screens.withRecentFood
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.catch
import com.haebi.petworld.ui.components.PetSegmentedOptions
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.haebi.petworld.ui.theme.PetCorners
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import com.haebi.petworld.update.PlayUpdateDialog
import com.haebi.petworld.ui.screens.BackupStage

import android.net.Uri
import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateMapOf
import com.haebi.petworld.ui.screens.LocalCareInputs
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.haebi.petworld.PetUiState
import com.haebi.petworld.CareFeedState
import com.haebi.petworld.CareReadScope
import com.haebi.petworld.R
import com.haebi.petworld.data.AdoptionChecklist
import com.haebi.petworld.data.HealthChange
import com.haebi.petworld.data.HealthState
import com.haebi.petworld.data.isHealthAlarm
import com.haebi.petworld.data.prevention
import com.haebi.petworld.data.PREVENTION
import com.haebi.petworld.data.MEDICINE
import com.haebi.petworld.ui.screens.VisitSummarySection
import com.haebi.petworld.ui.screens.MedicationSection
import com.haebi.petworld.data.VISIT
import com.haebi.petworld.data.alarmPrefix
import com.haebi.petworld.ui.screens.ClinicalSection
import com.haebi.petworld.ui.components.PetFormOptions
import com.haebi.petworld.ui.screens.HealthTopic
import com.haebi.petworld.ui.screens.PreventionSection
import com.haebi.petworld.ui.screens.GrowthSection
import com.haebi.petworld.data.RoutineState
import com.haebi.petworld.data.upcomingCare
import com.haebi.petworld.data.schedulesFor
import com.haebi.petworld.data.identity
import com.haebi.petworld.reminders.ReminderTarget
import com.haebi.petworld.ui.screens.ChangeRoutine
import com.haebi.petworld.ui.screens.CompletionHistory
import com.haebi.petworld.ui.screens.RoutinePage
import com.haebi.petworld.ui.screens.RoutineScreen
import com.haebi.petworld.ui.screens.TodayCare
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.Instant
import java.time.ZoneId
import com.haebi.petworld.data.CareDraft
import com.haebi.petworld.data.CareHistoryPage
import com.haebi.petworld.data.CareHistoryRequest
import com.haebi.petworld.data.CareType
import com.haebi.petworld.data.PetDraft
import com.haebi.petworld.data.room.CareEntity
import com.haebi.petworld.data.PetLoadStatus
import com.haebi.petworld.data.PetPhotoStore
import com.haebi.petworld.data.PetProfile
import com.haebi.petworld.ui.components.PetAvatar
import com.haebi.petworld.ui.components.PetSettingsAction
import com.haebi.petworld.ui.components.PetEmptyState
import com.haebi.petworld.ui.components.PetPrimaryButton
import com.haebi.petworld.ui.components.PetSurfaceCard
import com.haebi.petworld.ui.components.PetSecondaryButton
import com.haebi.petworld.ui.icons.PetIcons
import com.haebi.petworld.ui.screens.CareRange
import com.haebi.petworld.ui.screens.CareRecordList
import com.haebi.petworld.ui.screens.CareRecordDetail
import com.haebi.petworld.ui.screens.CareRecordEditor
import com.haebi.petworld.ui.screens.CareStatisticsScreen
import com.haebi.petworld.ui.screens.accepts
import com.haebi.petworld.ui.screens.PetHomeScreen
import com.haebi.petworld.ui.screens.PetHealthScreen
import com.haebi.petworld.ui.screens.PetManagerScreen
import com.haebi.petworld.ui.screens.PetProfileEditor
import com.haebi.petworld.ui.screens.PetSwitcherSheet
import com.haebi.petworld.ui.screens.PetWelcomeScreen
import com.haebi.petworld.ui.screens.PetBackupSection
import com.haebi.petworld.ui.screens.PetBackupUiState
import com.haebi.petworld.ui.theme.PetSpacing
import com.haebi.petworld.ui.theme.useCompactPetLayout
import com.haebi.petworld.ui.theme.useExpandedPetLayout
import com.haebi.petworld.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

private enum class PrimaryTab(
    val label: String,
    val imageVector: ImageVector,
) {
    HOME("홈", PetIcons.Home),
    RECORDS("기록", PetIcons.Records),
    HEALTH("건강", PetIcons.Health),
    INSIGHTS("통계", PetIcons.Statistics),
    MORE("더보기", PetIcons.More),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PetWorldApp(
    observeHealth: (String) -> Flow<HealthState>,
    healthCounts: Flow<Map<String, Int>?>,
    saveHealth: suspend (HealthChange) -> Result<Unit>,
    routines: RoutineState,
    recent: List<CareEntity>,
    onChange: ChangeRoutine,
    retryRoutines: () -> Unit,
    reminder: ReminderTarget?,
    consumeReminder: () -> Unit,
    themeMode: ThemeMode,
    petState: PetUiState,
    careFeed: CareFeedState,
    photoStore: PetPhotoStore,
    onThemeModeChange: (ThemeMode) -> Unit,
    onSelectPet: (String) -> Unit,
    onSavePet: suspend (PetDraft) -> Result<PetProfile>,
    onSaveAdoptionChecklist: suspend (String, AdoptionChecklist) -> Result<Unit>,
    onArchivedChange: suspend (String, Boolean) -> Result<Unit>,
    onDeletePet: suspend (String) -> Result<Unit>,
    onRetry: () -> Unit,
    onSaveCare: suspend (CareDraft) -> Result<CareEntity>,
    onDeleteCare: suspend (String, String) -> Result<Unit>,
    onRetryCare: () -> Unit,
    onCareReadScopeChange: (CareReadScope) -> Unit,
    observeCareHistory: (CareHistoryRequest) -> Flow<CareHistoryPage>,
    restoring: Boolean,
    backupUi: PetBackupUiState,
    onPickRestore: () -> Unit,
) {
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val fontScale = LocalDensity.current.fontScale
    val compactUi = useCompactPetLayout(screenWidthDp, fontScale)
    val expandedUi = useExpandedPetLayout(screenWidthDp, fontScale)
    var tab by rememberSaveable { mutableStateOf(PrimaryTab.HOME) }
    var showSwitcher by rememberSaveable { mutableStateOf(false) }
    var showManager by rememberSaveable { mutableStateOf(false) }
    var showEditor by rememberSaveable { mutableStateOf(false) }
    var editingPetId by rememberSaveable { mutableStateOf<String?>(null) }
    var editorFromManager by rememberSaveable { mutableStateOf(false) }
    var choosingCareType by rememberSaveable { mutableStateOf(false) }
    var careEditorType by rememberSaveable { mutableStateOf<CareType?>(null) }
    var careEditId by rememberSaveable { mutableStateOf<String?>(null) }
    var careDetailId by rememberSaveable { mutableStateOf<String?>(null) }
    var requestedMealId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedTypeFilter by rememberSaveable { mutableStateOf<CareType?>(null) }
    var selectedRange by rememberSaveable { mutableStateOf(CareRange.SEVEN) }
    var statisticsRange by rememberSaveable { mutableStateOf(CareRange.THIRTY) }
    val ready = petState.loadStatus == PetLoadStatus.Ready
    val current = petState.activePet
    var topic by rememberSaveable { mutableStateOf(HealthTopic.GROWTH) }
    var pendingSymptom by rememberSaveable { mutableStateOf<String?>(null) }
    var healthTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var healthOwner by rememberSaveable { mutableStateOf<String?>(null) }
    var healthTime by rememberSaveable { mutableStateOf<String?>(null) }
    var healthRetry by remember { mutableStateOf(0) }
    val book = if (current == null) HealthState("") else key(current.id, healthRetry) {
        remember(current.id, healthRetry) { observeHealth(current.id) }
            .collectAsStateWithLifecycle(initialValue = HealthState(current.id)).value
    }
    fun clearHealthTarget() {
        healthTarget = null
        healthOwner = null
        healthTime = null
    }
    val requested = remember(book, healthOwner, healthTarget) {
        val target = healthTarget
        if (target == null || book.petId != healthOwner || !book.ready) null else book.entries.find {
            it.petId == healthOwner && (it.id == target || target.startsWith(it.alarmPrefix()))
        }
    }
    LaunchedEffect(tab, book, healthTarget, healthOwner) {
        if (tab != PrimaryTab.HEALTH) clearHealthTarget()
        else if (book.ready && healthOwner == book.petId) {
            topic = when (requested?.kind) {
                VISIT -> HealthTopic.CLINIC
                MEDICINE -> HealthTopic.MEDS
                PREVENTION -> HealthTopic.PREVENTION_BOOK
                else -> { clearHealthTarget(); topic }
            }
        }
    }
    val today = observedLocalDate()
    var now by remember { mutableStateOf(Instant.now()) }
    LifecycleResumeEffect(Unit) {
        now = Instant.now()
        onPauseOrDispose { }
    }
    LaunchedEffect(today) {
        while (true) {
            now = Instant.now()
            kotlinx.coroutines.delay(60_000L - now.toEpochMilli() % 60_000L)
        }
    }
    val zone = ZoneId.systemDefault()
    val allDue = remember(petState.profiles, routines, now, zone) {
        upcomingCare(petState.activeProfiles, routines.rows, routines.events, now, zone)
    }
    val due = allDue.filterNot { it.routine.isHealthAlarm() }
    var routinePage by rememberSaveable { mutableStateOf<RoutinePage?>(null) }
    var routinePet by rememberSaveable { mutableStateOf("") }
    var routineId by rememberSaveable { mutableStateOf<String?>(null) }
    var completions by rememberSaveable { mutableStateOf(false) }
    var firstStepsPet by rememberSaveable { mutableStateOf<String?>(null) }
    var firstWeightPet by rememberSaveable { mutableStateOf<String?>(null) }
    var allPets by rememberSaveable { mutableStateOf(false) }
    val allHome = allPets && tab == PrimaryTab.HOME && petState.activeProfiles.size > 1
    fun openHealth(petId: String, id: String, slot: String? = null) {
        if (petId != current?.id) onSelectPet(petId)
        healthOwner = petId
        healthTarget = id
        healthTime = slot
        allPets = false
        tab = PrimaryTab.HEALTH
    }
    var pickForRecord by rememberSaveable { mutableStateOf(false) }
    var pendingType by rememberSaveable { mutableStateOf<CareType?>(null) }
    var targetPet by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingRecord by rememberSaveable { mutableStateOf<String?>(null) }

    fun openSchedule(page: RoutinePage, petId: String, scheduleId: String? = null) {
        routinePet = petId
        routineId = scheduleId
        routinePage = page
    }
    fun recordFor(petId: String, type: CareType? = null, recordId: String? = null) {
        requestedMealId = null
        targetPet = petId
        pendingType = type
        pendingRecord = recordId
        pickForRecord = false
        showSwitcher = false
        allPets = false
        onSelectPet(petId)
    }
    fun quick(type: CareType?) {
        if (allHome) {
            pendingType = type
            pickForRecord = true
            showSwitcher = true
        } else if (current != null) recordFor(current.id, type)
    }
    LaunchedEffect(targetPet, current?.id) {
        if (targetPet != null && targetPet == current?.id) {
            when {
                pendingRecord != null -> careDetailId = pendingRecord
                pendingType != null -> careEditorType = pendingType
                else -> choosingCareType = true
            }
            targetPet = null
            pendingType = null
            pendingRecord = null
        }
    }
    val careInputs = remember { mutableStateMapOf<Any, Boolean>() }
    val freeToNavigate = ready && careInputs.isEmpty() && !backupUi.reviewReminders && !restoring && backupUi.stage == BackupStage.Idle &&
        !showEditor && !showManager && !showSwitcher && routinePage == null &&
        !choosingCareType && careEditorType == null && careDetailId == null && targetPet == null
    LaunchedEffect(reminder, freeToNavigate, routines, allDue) {
        if (reminder != null && freeToNavigate && routines.ready) {
            val match = allDue.find {
                it.routine.id == reminder.routineId && it.routine.petId == reminder.petId &&
                    it.scheduledAt == reminder.scheduledAt && it.occurrence?.notifiedAt != null &&
                    it.routine.notify && it.routine.confirmed
            }
            if (match != null) {
                if (match.routine.isHealthAlarm()) {
                    openHealth(reminder.petId, match.routine.id, match.scheduledAt)
                } else {
                    onSelectPet(reminder.petId)
                    allPets = false
                    tab = PrimaryTab.HOME
                }
            }
            consumeReminder()
        }
    }
    val tabContentScroll = key(tab, current?.id, if (tab == PrimaryTab.HEALTH) topic else null) { rememberScrollState() }
    val timelineState = key(current?.id, selectedTypeFilter, selectedRange, today) {
        rememberSaveableStateHolder()
    }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val recordList: @Composable (PetProfile, Modifier) -> Unit = { pet, modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(PetSpacing.medium)) {
            PetSegmentedOptions(listOf("관찰 기록", "돌봄 완료"),
                if (completions) "돌봄 완료" else "관찰 기록", { it }) {
                completions = it == "돌봄 완료"
                careDetailId = null
            }
            if (!completions) CompositionLocalProvider(LocalCareInputs provides careInputs) {
                Row {
                    TextButton(onClick = {
                        pendingSymptom = pet.id
                        topic = HealthTopic.CLINIC
                        tab = PrimaryTab.HEALTH
                    }) { Text("증상 기록") }
                    SymptomHistory(pet, book, selectedRange, today, photoStore, saveHealth) { healthRetry++ }
                }
            }
            if (completions) {
                CompletionHistory(pet, routines, onChange, { recordFor(it) }, retryRoutines)
            } else timelineState.SaveableStateProvider("history") {
                CareRecordList(
                    petName = pet.name,
                    petId = pet.id,
                    observeHistory = observeCareHistory,
                    selectedType = selectedTypeFilter,
                    selectedRange = selectedRange,
                    today = today,
                    onTypeChange = { selectedTypeFilter = it },
                    onRangeChange = { selectedRange = it },
                    onAdd = { choosingCareType = true },
                    onView = { careDetailId = it },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
    val readScope = if (tab == PrimaryTab.RECORDS) {
        CareReadScope.Timeline(careEditId ?: careDetailId)
    } else CareReadScope.All
    LaunchedEffect(readScope) { onCareReadScopeChange(readScope) }
    val petFeed = (careFeed as? CareFeedState.Ready)?.takeIf { it.petId == current?.id }
    val scopedFeed = petFeed?.takeIf { it.scope == readScope }
    val records = scopedFeed?.entries.orEmpty()
    // Timeline entries may contain only the current detail. Query one meal independently of its filters.
    // Keep the same collection while the sheet hands the chosen meal to the editor.
    val recentFood = if (current != null && (choosingCareType ||
            (careEditorType == CareType.FOOD && careEditId == null))) {
        key(current.id) {
            val latest = remember(current.id) {
                observeCareHistory(CareHistoryRequest(current.id, CareType.FOOD, null, null, limit = 1))
                    .map { page -> page.entries.firstOrNull { it.petId == current.id && it.type == CareType.FOOD.name } }
                    .catch { emit(null) }
            }
            latest.collectAsStateWithLifecycle(initialValue = null).value
        }
    } else null
    val recordCounts = petFeed?.recordCounts.orEmpty()
    val bookCounts = if (showManager) healthCounts.collectAsStateWithLifecycle(null).value else null
    val timelineVisible = tab == PrimaryTab.RECORDS && careEditorType == null &&
        (careDetailId == null || expandedUi)
    val needsCareFeed = !timelineVisible && when {
        careEditId != null || careDetailId != null -> true
        careEditorType != null -> false
        else -> tab != PrimaryTab.MORE && tab != PrimaryTab.RECORDS
    }
    val detailBackLabel = when (tab) {
        PrimaryTab.HOME -> "홈으로"
        PrimaryTab.HEALTH -> "건강으로"
        else -> "목록으로"
    }
    fun startCare(type: CareType, existingId: String? = null, mealId: String? = null) {
        requestedMealId = mealId
        careEditorType = type
        careEditId = existingId
        choosingCareType = false
        careDetailId = null
    }
    fun openFilteredRecords(type: CareType) {
        completions = false
        selectedTypeFilter = type
        selectedRange = CareRange.TODAY
        tab = PrimaryTab.RECORDS
    }
    BackHandler(enabled = careDetailId != null && careEditorType == null) {
        careDetailId = null
    }

    fun openEditor(id: String?, returnToManager: Boolean) {
        editingPetId = id
        editorFromManager = returnToManager
        showEditor = true
        showManager = false
        showSwitcher = false
    }

    fun locatePhoto(petId: String, recordId: String?) {
        val pet = petState.profiles.firstOrNull { it.id == petId } ?: return
        when {
            pet.isArchived -> showManager = true
            recordId == null -> openEditor(petId, returnToManager = false)
            else -> {
                if (current?.id != petId) onSelectPet(petId)
                tab = PrimaryTab.RECORDS
                completions = false
                selectedRange = CareRange.ALL
                selectedTypeFilter = null
                careDetailId = recordId
            }
        }
    }

    fun returnFromEditor() {
        showEditor = false
        showManager = editorFromManager
    }

    var later by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(current?.id) { if (current != null) later = false }
    val emptyHome = current == null && later && petState.profiles.isEmpty()
    val showTabs = ready && routinePage == null && (current != null || emptyHome) && !showEditor && !showManager &&
        careEditorType == null && (careDetailId == null || (expandedUi && tab == PrimaryTab.RECORDS))
    val hasPageHeader = ready && (routinePage != null || showEditor || showManager || careEditorType != null ||
        (careDetailId != null && !(expandedUi && tab == PrimaryTab.RECORDS)))
    val showWelcomeHeader = ready && current == null && !emptyHome && !hasPageHeader
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(modifier = Modifier.statusBarsPadding()) {
                if (!hasPageHeader) {
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .padding(horizontal = PetSpacing.large, vertical = PetSpacing.xSmall),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
                    ) {
                        val switchable = showTabs && current != null && tab != PrimaryTab.MORE
                        val hideName = switchable && (screenWidthDp < 340 || fontScale >= 1.3f)
                        Image(
                            painter = painterResource(id = R.drawable.petworld_brand_mark),
                            contentDescription = if (hideName) "PetWorld" else null,
                            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurface),
                            modifier = Modifier.size(36.dp),
                        )
                        if (!hideName) {
                            Text("PetWorld", style = MaterialTheme.typography.titleLarge)
                        }
                        if (switchable && current != null) {
                            val name = if (allHome) "전체 · ${petState.activeProfiles.size}마리"
                                else current.identity(petState.activeProfiles)
                            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                                Row(
                                    modifier = Modifier.clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surface)
                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                                        .heightIn(min = PetSpacing.minTouchTarget)
                                        .clickable(role = Role.Button) { pickForRecord = false; showSwitcher = true }
                                        .semantics(mergeDescendants = true) { contentDescription = "반려동물 전환: $name" }
                                        .padding(horizontal = PetSpacing.small, vertical = PetSpacing.xSmall),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(PetSpacing.xSmall),
                                ) {
                                    if (!allHome) PetAvatar(photoStore, current.name, current.photoFile, size = 28.dp)
                                    Text(name, style = MaterialTheme.typography.labelLarge,
                                        modifier = Modifier.weight(1f, fill = false), maxLines = 2,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                    Icon(PetIcons.Expand, contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                if (!hasPageHeader && !showWelcomeHeader) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        },
        bottomBar = {
            if (showTabs) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                    PrimaryTab.entries.forEach { item ->
                        NavigationBarItem(
                            selected = tab == item,
                            onClick = {
                                tab = item
                                if (item != PrimaryTab.RECORDS) careDetailId = null
                            },
                            icon = {
                                Icon(if (tab == item) PetIcons.selectedNavigation[item.ordinal] else item.imageVector,
                                    contentDescription = null)
                            },
                            label = {
                                Text(item.label, fontWeight = if (tab == item) FontWeight.Bold else FontWeight.Medium)
                            },
                            alwaysShowLabel = true,
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                indicatorColor = MaterialTheme.colorScheme.surfaceVariant,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            val maxContentWidth = if (showTabs && expandedUi && tab in listOf(
                PrimaryTab.HOME, PrimaryTab.RECORDS, PrimaryTab.INSIGHTS
            )) PetSpacing.expandedContentMaxWidth else PetSpacing.contentMaxWidth
            Box(modifier = Modifier.widthIn(max = maxContentWidth).fillMaxSize()) {
                when {
                    petState.loadStatus == PetLoadStatus.Loading -> {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            CircularProgressIndicator()
                            Text("프로필 확인 중", modifier = Modifier.padding(PetSpacing.large))
                        }
                    }
                    petState.loadStatus is PetLoadStatus.Failed -> {
                        Column(
                            modifier = Modifier.padding(PetSpacing.xLarge),
                            verticalArrangement = Arrangement.spacedBy(PetSpacing.large),
                        ) {
                            Text("프로필을 불러오지 못했습니다.",
                                style = MaterialTheme.typography.titleLarge)
                            Text((petState.loadStatus as PetLoadStatus.Failed).message)
                            PetPrimaryButton(label = "다시 시도", onClick = onRetry)
                        }
                    }
                    routinePage != null -> RoutineScreen(
                        routinePage!!, routinePet, routineId, petState.activeProfiles,
                        routines, onChange, retryRoutines, onClose = { routinePage = null },
                    )
                    showEditor -> PetProfileEditor(
                        existing = petState.profiles.firstOrNull { it.id == editingPetId },
                        photoStore = photoStore,
                        onSave = onSavePet,
                        onSaved = { saved ->
                            val old = petState.profiles.firstOrNull { it.id == editingPetId }
                            if (old == null && !saved.isArchived) firstStepsPet = saved.id
                            if (!saved.isArchived && (old == null || old.species != saved.species ||
                                    old.speciesDetail != saved.speciesDetail)) {
                                openSchedule(RoutinePage.SUGGEST, saved.id)
                            }
                            allPets = false
                            showEditor = false
                            showManager = false
                            tab = PrimaryTab.HOME
                        },
                        onBack = ::returnFromEditor,
                    )
                    showManager -> PetManagerScreen(
                        profiles = petState.profiles,
                        photoStore = photoStore,
                        onEdit = { openEditor(it, returnToManager = true) },
                        onAdd = { openEditor(null, returnToManager = true) },
                        onArchivedChange = onArchivedChange,
                        onDelete = onDeletePet,
                        recordCounts = recordCounts,
                        healthCounts = bookCounts.orEmpty(),
                        scheduleCounts = petState.profiles.associate { it.id to schedulesFor(it, routines.rows).size },
                        recordsLoaded = petFeed != null && bookCounts != null && routines.ready && !routines.failed && !restoring,
                        onBack = { showManager = false },
                    )
                    emptyHome -> Column(
                        Modifier.fillMaxSize().verticalScroll(tabContentScroll).padding(PetSpacing.large),
                        verticalArrangement = Arrangement.spacedBy(PetSpacing.large),
                    ) {
                        val title = when (tab) {
                            PrimaryTab.HOME -> "오늘의 돌봄"
                            PrimaryTab.RECORDS -> "생활 기록"
                            PrimaryTab.HEALTH -> "건강"
                            PrimaryTab.INSIGHTS -> "기록 통계"
                            PrimaryTab.MORE -> "더보기"
                        }
                        Text(title, style = MaterialTheme.typography.headlineLarge)
                        Text(when (tab) {
                            PrimaryTab.HOME -> "반려동물을 등록하면 오늘 챙길 일과 최근 기록이 여기에 표시돼요."
                            PrimaryTab.RECORDS -> "첫 반려동물을 등록하고 관찰한 모습을 기록해 보세요."
                            PrimaryTab.HEALTH -> "등록 후 체중과 병원 일정을 함께 확인할 수 있어요."
                            PrimaryTab.INSIGHTS -> "등록 후 직접 남긴 기록으로 변화를 확인할 수 있어요."
                            PrimaryTab.MORE -> "이 기기에 저장한 기록이 없어요. 이전에 만든 백업을 가져올 수 있어요."
                        })
                        PetPrimaryButton("반려동물 등록", { openEditor(null, false) }, Modifier.fillMaxWidth())
                        PetBackupSection(backupUi, onPickRestore, ::locatePhoto, canExport = false)
                        TextButton(onClick = { tab = PrimaryTab.HOME; later = false }) { Text("시작 화면으로") }
                    }
                    current == null -> PetWelcomeScreen(
                        onLater = { tab = PrimaryTab.HOME; later = true },
                        onLocatePhoto = ::locatePhoto,
                        archivedCount = petState.profiles.count { it.isArchived },
                        onStart = { openEditor(null, returnToManager = false) },
                        onManageArchived = { showManager = true },
                        backupUi = backupUi,
                        onPickRestore = onPickRestore,
                    )
                    needsCareFeed && careFeed is CareFeedState.Failed -> Column(
                        modifier = Modifier.padding(PetSpacing.large),
                        verticalArrangement = Arrangement.spacedBy(PetSpacing.large),
                    ) {
                        Text("기록을 불러오지 못했습니다.", style = MaterialTheme.typography.titleLarge)
                        Text(careFeed.message, style = MaterialTheme.typography.bodyMedium)
                        PetPrimaryButton(label = "다시 시도", onClick = onRetryCare)
                        if (careDetailId != null || careEditId != null) {
                            PetSecondaryButton(label = detailBackLabel, onClick = {
                                careDetailId = null
                                careEditId = null
                                careEditorType = null
                            })
                        }
                    }
                    needsCareFeed && scopedFeed == null -> Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator()
                        Text("기록 확인 중", modifier = Modifier.padding(PetSpacing.large))
                    }
                    careEditorType != null -> {
                        val chosenType = careEditorType!!
                        val existingCare = careEditId?.let { targetId ->
                            records.firstOrNull { it.id == targetId && it.petId == current.id }
                        }
                        if (careEditId != null && existingCare == null) {
                            Column(modifier = Modifier.padding(PetSpacing.large)) {
                                Text("기록을 찾을 수 없습니다.")
                                PetSecondaryButton(label = "목록으로", onClick = {
                                    careEditorType = null; careEditId = null; tab = PrimaryTab.RECORDS
                                })
                            }
                        } else CareRecordEditor(
                            pet = current,
                            targetLabel = current.identity(petState.activeProfiles),
                            type = chosenType,
                            existing = existingCare,
                            recentFood = recentFood,
                            prefillFood = recentFood != null && requestedMealId == recentFood.id,
                            photoStore = photoStore,
                            onSave = onSaveCare,
                            onSaved = { saved ->
                                val isNewRecord = careEditId == null
                                careDetailId = saved.id
                                careEditId = null
                                careEditorType = null
                                if (isNewRecord && firstWeightPet == current.id && chosenType == CareType.WEIGHT) {
                                    firstWeightPet = null
                                    careDetailId = null
                                    tab = PrimaryTab.HOME
                                } else if (isNewRecord) {
                                    completions = false
                                    val type = CareType.valueOf(saved.type)
                                    if (selectedTypeFilter != null) selectedTypeFilter = type
                                    if (!selectedRange.accepts(saved, today)) {
                                        selectedRange = CareRange.entries.first { it.accepts(saved, today) }
                                    }
                                    tab = PrimaryTab.RECORDS
                                }
                                scope.launch { snackbar.showSnackbar("기록을 저장했습니다.") }
                            },
                            onBack = {
                                firstWeightPet = null
                                careDetailId = careEditId
                                careEditId = null
                                careEditorType = null
                            },
                        )
                    }
                    careDetailId != null && !(expandedUi && tab == PrimaryTab.RECORDS) -> {
                        val record = records.firstOrNull { it.id == careDetailId && it.petId == current.id }
                        Column(
                            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                                .padding(PetSpacing.large),
                            verticalArrangement = Arrangement.spacedBy(PetSpacing.large),
                        ) {
                            if (record == null) {
                                Text("기록을 찾을 수 없습니다.", style = MaterialTheme.typography.bodyLarge)
                                PetSecondaryButton(label = detailBackLabel, onClick = { careDetailId = null })
                            } else CareRecordDetail(
                                petName = current.name,
                                record = record,
                                photoStore = photoStore,
                                onBack = { careDetailId = null },
                                onEdit = { startCare(CareType.valueOf(record.type), record.id) },
                                onDelete = onDeleteCare,
                                onDeleted = { careDetailId = null },
                                backLabel = detailBackLabel,
                            )
                        }
                    }
                    else -> if (expandedUi && tab == PrimaryTab.RECORDS && !completions) {
                        Row(
                            modifier = Modifier.fillMaxSize().padding(PetSpacing.large),
                            horizontalArrangement = Arrangement.spacedBy(PetSpacing.large),
                        ) {
                            recordList(current, Modifier.weight(1f).fillMaxHeight())
                            Column(
                                modifier = Modifier.weight(1f).fillMaxHeight()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(PetSpacing.medium),
                            ) {
                                val record = records.firstOrNull { it.id == careDetailId && it.petId == current.id }
                                if (careDetailId != null && careFeed is CareFeedState.Failed) {
                                    Text("기록을 불러오지 못했습니다.")
                                    Text(careFeed.message)
                                    PetPrimaryButton(label = "다시 시도", onClick = onRetryCare)
                                    PetSecondaryButton(label = "목록으로", onClick = { careDetailId = null })
                                } else if (careDetailId != null && scopedFeed == null) {
                                    CircularProgressIndicator()
                                    Text("기록 확인 중")
                                } else if (careDetailId != null && record == null) {
                                    Text("기록을 찾을 수 없습니다.")
                                    PetSecondaryButton(label = "목록으로", onClick = { careDetailId = null })
                                } else if (record == null) {
                                    PetEmptyState(
                                        title = "기록을 선택해 주세요",
                                        detail = "왼쪽 목록에서 기록을 선택하면 상세 내용을 볼 수 있습니다.",
                                    )
                                } else {
                                    CareRecordDetail(
                                        petName = current.name,
                                        record = record,
                                        photoStore = photoStore,
                                        onBack = { careDetailId = null },
                                        onEdit = { startCare(CareType.valueOf(record.type), record.id) },
                                        onDelete = onDeleteCare,
                                        onDeleted = { careDetailId = null },
                                    )
                                }
                            }
                        }
                    } else if (tab == PrimaryTab.RECORDS) {
                        recordList(current, Modifier.fillMaxSize().padding(PetSpacing.large))
                    } else Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(tabContentScroll)
                            .padding(PetSpacing.large),
                        verticalArrangement = Arrangement.spacedBy(
                            if (tab == PrimaryTab.HOME ||
                                tab == PrimaryTab.MORE
                            ) PetSpacing.medium else PetSpacing.xLarge
                        ),
                    ) {
                        when (tab) {
                            PrimaryTab.HOME -> CompositionLocalProvider(LocalCareInputs provides careInputs) {
                                PetHomeScreen(
                                    selected = current,
                                    growth = book.growth,
                                    all = allHome,
                                    profiles = petState.activeProfiles,
                                    recent = recent,
                                    schedule = {
                                        if (firstStepsPet == current.id && !allHome) key(current.id) {
                                            FirstHealthSteps(current, book, today,
                                                records.any { it.petId == current.id && it.weightGrams != null },
                                                photoStore, saveHealth,
                                                weigh = {
                                                    firstWeightPet = current.id
                                                    startCare(CareType.WEIGHT)
                                                }, dismiss = { firstStepsPet = null })
                                        }
                                        val books = if (!allHome) listOf(book) else petState.activeProfiles.map { pet ->
                                            if (pet.id == current.id) book else key(pet.id, healthRetry) {
                                                remember(pet.id, healthRetry) { observeHealth(pet.id) }
                                                    .collectAsStateWithLifecycle(initialValue = HealthState(pet.id)).value
                                            }
                                        }
                                        TodayCare(
                                            petState.activeProfiles, if (allHome) null else current.id,
                                            routines, due, today, { openSchedule(RoutinePage.MANAGE, current.id) },
                                            retryRoutines, onChange,
                                            { openSchedule(RoutinePage.EDIT, it.petId, it.id) },
                                            { recordFor(it) },
                                            onFirstSchedule = {
                                                openSchedule(if (allHome) RoutinePage.MANAGE else RoutinePage.SUGGEST, current.id)
                                            },
                                            books = books, now = now.atZone(zone).toLocalDateTime(),
                                            retryHealth = { healthRetry++ },
                                            onHealth = { task -> openHealth(task.entry.petId, task.entry.id, task.at.toString()) },
                                        )
                                    },
                                    onAddType = { quick(it) },
                                    onOpenRecent = { recordFor(it.petId, recordId = it.id) },
                                    records = records,
                                    today = today,
                                    onEdit = { openEditor(current.id, returnToManager = false) },
                                    onQuickAdd = { quick(null) },
                                    onViewRecord = { careDetailId = it },
                                    onViewType = ::openFilteredRecords,
                                    onSaveChecklist = { onSaveAdoptionChecklist(current.id, it) },
                                    expandedLayout = expandedUi,
                                )
                            }
                            PrimaryTab.RECORDS -> Unit
                            PrimaryTab.HEALTH -> CompositionLocalProvider(LocalCareInputs provides careInputs) {
                                PetHealthScreen(
                                    upcoming = allDue,
                                    sources = remember(book.entries) {
                                        book.entries.filter { it.kind == PREVENTION || it.kind == VISIT }.associate {
                                            (it.alarmPrefix() + "0") to if (it.kind == VISIT) "재진" else it.prevention().category
                                        }
                                    },
                                    routines = routines,
                                    retryRoutines = retryRoutines,
                                    today = today,
                                    onVisit = { openSchedule(RoutinePage.VISIT, current.id) },
                                    onEdit = {
                                        if (it.isHealthAlarm()) openHealth(it.petId, it.id)
                                        else openSchedule(RoutinePage.EDIT, it.petId, it.id)
                                    },
                                    petName = current.name,
                                    petId = current.id,
                                    checklist = current.adoptionChecklist,
                                    onSaveChecklist = { onSaveAdoptionChecklist(current.id, it) },
                                    records = records,
                                    onAddWeight = { startCare(CareType.WEIGHT) },
                                    growth = {
                                        if (book.ready) key(current.id) {
                                            GrowthSection(current, book.growth, records, today, book.entries) {
                                                saveHealth(HealthChange(it, book.growth))
                                            }
                                        }
                                    },
                                    showOverview = topic == HealthTopic.GROWTH,
                                    healthBook = {
                                        when {
                                            book.failed -> PetSecondaryButton("건강수첩 다시 불러오기", { healthRetry++ })
                                            !book.ready -> CircularProgressIndicator()
                                            else -> key(current.id) {
                                                PetFormOptions("", HealthTopic.entries, topic, { it.label }) {
                                                    clearHealthTarget()
                                                    topic = it
                                                }
                                                when (topic) {
                                                    HealthTopic.GROWTH -> Unit
                                                    HealthTopic.REPORT -> VisitSummarySection(
                                                        current, book.entries, records, today, photoStore, { careDetailId = it },
                                                        if (routines.ready && !routines.failed) due.filter {
                                                            it.routine.petId == current.id && it.routine.zoneId != null
                                                        } else null)
                                                    HealthTopic.MEDS -> MedicationSection(
                                                        retryRoutines,
                                                        current, book, routines, now.atZone(zone).toLocalDateTime(), saveHealth,
                                                        requested?.takeIf { it.kind == MEDICINE }?.id, healthTime, ::clearHealthTarget)
                                                    HealthTopic.CLINIC -> ClinicalSection(
                                                        retryRoutines,
                                                        current, book, routines, records, today, photoStore, saveHealth,
                                                        pendingSymptom == current.id, { pendingSymptom = null },
                                                        requested?.takeIf { it.kind == VISIT }?.id, ::clearHealthTarget)
                                                    HealthTopic.PREVENTION_BOOK -> PreventionSection(
                                                        retryRoutines,
                                                        current, book, routines, today, photoStore, records, saveHealth,
                                                        requested?.takeIf { it.kind == PREVENTION }?.id, ::clearHealthTarget)
                                                }
                                            }
                                        }
                                    },
                                    onViewRecord = { careDetailId = it },
                                )
                            }
                            PrimaryTab.INSIGHTS -> CareStatisticsScreen(
                                petName = current.name,
                                petId = current.id,
                                health = book.entries.takeIf { book.ready && !book.failed },
                                onOpenHealth = { openHealth(current.id, it) },
                                onRetryHealth = { healthRetry++ },
                                records = records,
                                period = statisticsRange,
                                today = today,
                                onPeriodChange = { statisticsRange = it },
                                expandedLayout = expandedUi,
                            )
                            PrimaryTab.MORE -> SettingsContent(
                                onSchedules = { openSchedule(RoutinePage.MANAGE, current.id) },
                                onLocatePhoto = ::locatePhoto,
                                themeMode = themeMode,
                                profileCount = petState.profiles.size,
                                onThemeModeChange = onThemeModeChange,
                                onManage = { showManager = true },
                                onAdd = { openEditor(null, returnToManager = false) },
                                backupUi = backupUi,
                                onPickRestore = onPickRestore,
                            )
                        }
                    }
                }
            }
        }
    }

    if (choosingCareType && current != null && (scopedFeed != null || timelineVisible)) {
        ModalBottomSheet(
            onDismissRequest = { choosingCareType = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = RoundedCornerShape(topStart = PetCorners.sheet, topEnd = PetCorners.sheet),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(
                    start = PetSpacing.large,
                    end = PetSpacing.large,
                    bottom = PetSpacing.xLarge,
                ),
                verticalArrangement = Arrangement.spacedBy(PetSpacing.medium),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
                ) {
                    val target = if (petState.activeProfiles.count { it.name == current.name } > 1)
                        current.identity(petState.activeProfiles) else current.name
                    Text(
                        "${target}의 기록 추가",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    if (petState.activeProfiles.size > 1) TextButton(onClick = {
                        choosingCareType = false
                        pickForRecord = true
                        pendingType = null
                        showSwitcher = true
                    }) { Text("변경") }
                    TextButton(onClick = { choosingCareType = false }) { Text("닫기") }
                }
                if (recentFood != null) {
                    val meal = CareDraft(petId = current.id, type = CareType.FOOD,
                        occurredAt = now.toEpochMilli(), timezoneId = zone.id).withRecentFood(recentFood)
                    if (meal != null) {
                        PetSecondaryButton(
                            label = "최근 ${meal.foodKind.label} ${meal.amount}${meal.foodUnit.label} 불러오기",
                            onClick = { startCare(CareType.FOOD, mealId = recentFood.id) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Column(
                    Modifier.fillMaxWidth()
                        .clip(MaterialTheme.shapes.large)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large),
                ) {
                    PetIcons.careOptions.forEachIndexed { index, (type, glyph) ->
                        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .clickable(role = Role.Button) { startCare(type) }
                                .semantics { contentDescription = "${type.label} 기록 추가" }
                                .padding(horizontal = PetSpacing.medium, vertical = PetSpacing.small),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(PetSpacing.medium),
                        ) {
                            Icon(glyph, null, modifier = Modifier.background(MaterialTheme.colorScheme.surfaceVariant,
                                CircleShape).padding(PetSpacing.small).size(20.dp))
                            Column(Modifier.weight(1f)) {
                                Text(type.label, style = MaterialTheme.typography.titleSmall)
                                if (!compactUi) {
                                    Text(
                                        when (type) {
                                            CareType.FOOD -> "사료, 습식, 간식 급여량"
                                            CareType.WATER -> "물 섭취량"
                                            CareType.ELIMINATION -> "소변·대변 횟수와 상태"
                                            CareType.ACTIVITY -> "놀이, 산책 시간"
                                            CareType.WEIGHT -> "몸무게 측정과 변화"
                                        },
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                            Icon(PetIcons.Chevron, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    if (backupUi.reviewReminders && ready && !restoring) {
        ReminderReview(petState.activeProfiles, routines, allDue, now, zone, onChange, retryRoutines) {
            backupUi.reviewReminders = false
        }
    }
    PlayUpdateDialog {
        freeToNavigate && tab == PrimaryTab.HOME && reminder == null
    }

    if (restoring) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
        ) {
            PetSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                CircularProgressIndicator()
                Text("백업 복원 중", style = MaterialTheme.typography.titleLarge)
                Text("데이터를 교체하고 있습니다. 완료될 때까지 앱을 종료하지 마세요.")
            }
        }
    }

    if (showSwitcher && showTabs) {
        PetSwitcherSheet(
            profiles = petState.activeProfiles,
            selectedId = if (allHome || pickForRecord) null else current?.id,
            onAll = if (tab == PrimaryTab.HOME && !pickForRecord && petState.activeProfiles.size > 1) {
                { allPets = true; showSwitcher = false }
            } else null,
            photoStore = photoStore,
            onSelect = {
                if (pickForRecord) recordFor(it, pendingType) else {
                    allPets = false
                    clearHealthTarget()
                    onSelectPet(it)
                }
                careDetailId = null
                showSwitcher = false
            },
            onAdd = { openEditor(null, returnToManager = false) },
            onManage = { showSwitcher = false; showManager = true },
            onDismiss = { showSwitcher = false; pickForRecord = false; pendingType = null },
        )
    }
}

@Composable
private fun SettingsContent(
    onSchedules: () -> Unit,
    onLocatePhoto: (String, String?) -> Unit,
    themeMode: ThemeMode,
    profileCount: Int,
    onThemeModeChange: (ThemeMode) -> Unit,
    onManage: () -> Unit,
    onAdd: () -> Unit,
    backupUi: PetBackupUiState,
    onPickRestore: () -> Unit,
) {
    val context = LocalContext.current
    val compactActions = useCompactPetLayout(
        LocalConfiguration.current.screenWidthDp,
        LocalDensity.current.fontScale,
    )
    Text("더보기", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
    Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.xSmall)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("반려동물 관리", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() })
            TextButton(onClick = onAdd, modifier = Modifier.semantics { contentDescription = "반려동물 추가" }) {
                Icon(PetIcons.Add, null, modifier = Modifier.size(20.dp))
                Text(if (compactActions) "추가" else "반려동물 추가")
            }
        }
        PetSurfaceCard(Modifier.fillMaxWidth()) {
            PetSettingsAction("프로필 관리", onManage, value = "등록 ${profileCount}개", icon = PetIcons.Profile)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            PetSettingsAction("일정과 알림", onSchedules, icon = PetIcons.Calendar)
            PetSettingsAction("복원한 알림 다시 설정", { backupUi.reviewReminders = true },
                icon = PetIcons.Notifications)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("화면 모드", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text("이 기기 전체", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        PetSegmentedOptions(
            options = listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK),
            selected = themeMode,
            label = { mode ->
                when (mode) {
                    ThemeMode.SYSTEM -> "시스템"
                    ThemeMode.LIGHT -> "라이트"
                    ThemeMode.DARK -> "다크"
                }
            },
            onSelect = onThemeModeChange,
        )
    }
    PetBackupSection(backupUi, onPickRestore, onLocatePhoto)
    PetSurfaceCard(Modifier.fillMaxWidth()) {
        PetSettingsAction(
            label = "개인정보처리방침",
            icon = PetIcons.Lock,
            onClick = {
                try {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://hebi10.github.io/PetWorld/privacy-policy.html"))
                    )
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, "브라우저 앱을 찾을 수 없습니다.", Toast.LENGTH_SHORT).show()
                }
            },
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        val version = remember(context) {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "${info.versionName} (${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(info)})"
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = PetSpacing.minTouchTarget),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
        ) {
            Icon(PetIcons.Info, null, Modifier.size(22.dp))
            Text("앱 버전", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(version, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
