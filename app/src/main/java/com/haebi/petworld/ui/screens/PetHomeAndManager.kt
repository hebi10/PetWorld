package com.haebi.petworld.ui.screens

import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import com.haebi.petworld.ui.theme.PetCorners
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haebi.petworld.data.AdoptionChecklist
import com.haebi.petworld.data.CareType
import com.haebi.petworld.data.latestCareByType
import com.haebi.petworld.data.localDate
import com.haebi.petworld.data.summarizeCare
import com.haebi.petworld.data.room.CareEntity
import com.haebi.petworld.data.PetPhotoStore
import com.haebi.petworld.data.PetProfile
import com.haebi.petworld.data.growthAge
import com.haebi.petworld.data.room.HealthEntryEntity
import com.haebi.petworld.data.identity
import com.haebi.petworld.data.displayValue
import com.haebi.petworld.ui.components.PetAvatar
import com.haebi.petworld.ui.components.PetIcon
import com.haebi.petworld.ui.components.PetPrimaryButton
import com.haebi.petworld.ui.components.PetSecondaryButton
import com.haebi.petworld.ui.components.PetSurfaceCard
import com.haebi.petworld.ui.icons.PetIcons
import com.haebi.petworld.ui.theme.PetSpacing
import com.haebi.petworld.ui.theme.useCompactPetLayout
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val homeDayFormat = DateTimeFormatter.ofPattern("M월 d일 EEEE", Locale.KOREAN)
private val homeTimeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.KOREAN)
private val homeMonthDayTimeFormat = DateTimeFormatter.ofPattern("M/d HH:mm", Locale.KOREAN)
private val homeFullTimeFormat = DateTimeFormatter.ofPattern("yyyy/M/d HH:mm", Locale.KOREAN)

private fun homeRecordTimeLabel(record: CareEntity, today: LocalDate): String {
    val observation = Instant.ofEpochMilli(record.occurredAt).atZone(record.displayRecordZone())
    val day = observation.toLocalDate()
    return when {
        day == today -> observation.format(homeTimeFormat)
        day == today.minusDays(1) -> "어제 ${observation.format(homeTimeFormat)}"
        day.year == today.year -> observation.format(homeMonthDayTimeFormat)
        else -> observation.format(homeFullTimeFormat)
    }
}

@Composable
fun PetHomeScreen(
    selected: PetProfile,
    records: List<CareEntity>,
    all: Boolean,
    profiles: List<PetProfile>,
    recent: List<CareEntity>,
    schedule: @Composable () -> Unit,
    onAddType: (CareType) -> Unit,
    onOpenRecent: (CareEntity) -> Unit,
    onEdit: () -> Unit,
    onQuickAdd: () -> Unit,
    onViewRecord: (String) -> Unit,
    onViewType: (CareType) -> Unit,
    onSaveChecklist: suspend (AdoptionChecklist) -> Result<Unit>,
    growth: HealthEntryEntity? = null,
    expandedLayout: Boolean = false,
    today: LocalDate = LocalDate.now(),
) {
    val petRecords = remember(records, selected.id) { records.filter { it.petId == selected.id } }
    val todayRecords = remember(petRecords, today) { petRecords.filter { it.localDate() == today } }
    val latestByType = remember(petRecords, selected.id) { latestCareByType(petRecords, selected.id) }
    val recentSection: @Composable () -> Unit = {
        PetHomeRecentRecords(
            records = if (all) recent else petRecords, today = today,
            profiles = if (all) profiles else emptyList(),
            onOpen = { if (all) onOpenRecent(it) else onViewRecord(it.id) },
        )
    }
    val mainContent: @Composable () -> Unit = {
        if (all) Text("모두의 하루", style = MaterialTheme.typography.headlineMedium)
        else PetHomeIntro(selected, today, todayRecords.size, growth, onEdit)
        schedule()
        QuickActions(onQuickAdd, onAddType)
        if (!expandedLayout) recentSection()
        if (!all) {
            if (petRecords.isNotEmpty()) {
                PetHomeDailySummary(today, todayRecords, latestByType, onViewType, onViewRecord)
            }
            val checklist = selected.adoptionChecklist
            val completed = checklist.vaccinationHistoryChecked && checklist.firstCheckupBooked &&
                checklist.clinicPhone.isNotBlank()
            var expanded by remember(selected.id, completed) { mutableStateOf(!completed) }
            if (completed) {
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "입양 체크리스트 접기" else "완료한 입양 체크리스트 보기")
                }
            }
            if (expanded) PetAdoptionChecklistCard(selected.id, checklist, onSaveChecklist)
        }
    }

    if (expandedLayout) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PetSpacing.large),
            verticalAlignment = Alignment.Top,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(PetSpacing.medium),
            ) {
                mainContent()
            }
            Column(modifier = Modifier.weight(1f)) {
                recentSection()
            }
        }
    } else {
        mainContent()

    }
}

@Composable
private fun PetHomeIntro(
    selected: PetProfile,
    today: LocalDate,
    todayCount: Int,
    growth: HealthEntryEntity?,
    onEdit: () -> Unit,
) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.large)
            .padding(horizontal = PetSpacing.large, vertical = PetSpacing.small),
    ) {
        val compactLayout = useCompactPetLayout(maxWidth.value.toInt(), LocalDensity.current.fontScale)
        Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.xSmall)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${selected.name}의 하루",
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = if (compactLayout) MaterialTheme.typography.headlineMedium
                        else MaterialTheme.typography.headlineLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton(
                    onClick = onEdit,
                    modifier = Modifier.semantics { contentDescription = "${selected.name} 프로필 수정" },
                ) { Text("수정") }
            }

            val profileSummary = listOfNotNull(
                today.format(homeDayFormat),
                selected.breed.takeIf { it.isNotBlank() },
                growthAge(selected, growth, today).takeUnless { it == "나이 미상" },
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(PetSpacing.xSmall),
            ) {
                Text(profileSummary.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("오늘 기록 ${todayCount}건",
                    modifier = Modifier.background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                        .padding(horizontal = PetSpacing.small, vertical = 2.dp),
                    style = MaterialTheme.typography.labelMedium)
            }
            if (selected.notes.isNotBlank()) {
                Text(
                    "주의사항 · ${selected.notes}",
                    modifier = Modifier.background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.extraSmall)
                        .padding(horizontal = PetSpacing.small, vertical = PetSpacing.xSmall),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PetHomeDailySummary(
    today: LocalDate,
    todayRecords: List<CareEntity>,
    latestByType: Map<String, CareEntity>,
    onViewType: (CareType) -> Unit,
    onViewRecord: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
        Text("오늘의 기록 요약", style = MaterialTheme.typography.titleLarge)
        val types = PetIcons.careOptions
        PetSurfaceCard(modifier = Modifier.fillMaxWidth()) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val columns = when {
                    maxWidth < 280.dp || (maxWidth < 400.dp && LocalDensity.current.fontScale >= 1.3f) -> 1
                    maxWidth < 400.dp || LocalDensity.current.fontScale >= 1.3f -> 2
                    else -> 3
                }
                Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                    types.chunked(columns).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
                        ) {
                            rowItems.forEach { (type, glyph) ->
                                TodayCareItem(
                                    type, glyph, today, todayRecords, latestByType[type.name],
                                    onViewType, onViewRecord, Modifier.weight(1f),
                                )
                            }
                            repeat(columns - rowItems.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TodayCareItem(
    type: CareType,
    icon: ImageVector,
    today: LocalDate,
    todayRecords: List<CareEntity>,
    latest: CareEntity?,
    onViewType: (CareType) -> Unit,
    onViewRecord: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .heightIn(min = PetSpacing.minTouchTarget)
                .clickable(
                    role = Role.Button,
                    onClickLabel = "오늘 ${type.label} 기록 보기",
                    onClick = { onViewType(type) },
                )
                .padding(vertical = PetSpacing.xSmall),
            verticalArrangement = Arrangement.spacedBy(PetSpacing.xSmall),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PetSpacing.xSmall),
            ) {
                PetIcon(imageVector = icon, contentDescription = null)
                Text(
                    "${type.label} · ${todayRecords.count { it.type == type.name }}건",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            Text(
                summarizeCare(type, todayRecords),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (latest != null) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .heightIn(min = PetSpacing.minTouchTarget)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "${type.label} 마지막 기록 열기",
                        onClick = { onViewRecord(latest.id) },
                    )
                    .semantics { contentDescription = "마지막 ${type.label} ${latest.displayDateTime()}" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "마지막 " + (if (latest.localDate() == today) "오늘 " else "") + homeRecordTimeLabel(latest, today),
                    modifier = Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                PetIcon(PetIcons.Chevron, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun QuickActions(onQuickAdd: () -> Unit, add: (CareType) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.xSmall)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("빠른 기록", modifier = Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onQuickAdd) {
                Text("빠른 기록 추가")
                Icon(PetIcons.Chevron, contentDescription = null)
            }
        }
        val icons = PetIcons.careOptions
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val count = if (maxWidth < 300.dp || LocalDensity.current.fontScale >= 1.3f) 3 else 5
            Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                icons.chunked(count).forEach { group ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                        group.forEach { (type, icon) ->
                            Surface(
                                modifier = Modifier.weight(1f),
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Column(
                                    Modifier.fillMaxWidth().heightIn(min = 68.dp)
                                        .clickable(role = Role.Button, onClickLabel = "${type.label} 기록 추가") { add(type) }
                                        .padding(vertical = PetSpacing.small),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(PetSpacing.xSmall, Alignment.CenterVertically),
                                ) {
                                    PetIcon(icon, contentDescription = null)
                                    Text(type.label, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                        repeat(count - group.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PetHomeRecentRecords(
    records: List<CareEntity>,
    today: LocalDate,
    profiles: List<PetProfile>,
    onOpen: (CareEntity) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
        Text("최근 기록", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        val items = records.asSequence()
            .filter { row -> profiles.isEmpty() || profiles.any { it.id == row.petId } }
            .take(5).toList()
        Surface(
            Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column {
                if (items.isEmpty()) {
                    Text("아직 입력한 기록이 없습니다. 위에서 첫 기록을 남겨 보세요.",
                        Modifier.padding(PetSpacing.large), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items.forEachIndexed { index, record ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val petLabel = profiles.find { it.id == record.petId }?.identity(profiles)
                    HomeRecordRow(record, today, petLabel) { onOpen(record) }
                }
            }
        }
    }
}

@Composable
private fun HomeRecordRow(record: CareEntity, today: LocalDate, petLabel: String?, onClick: () -> Unit) {
    val type = CareType.valueOf(record.type)
    val time = homeRecordTimeLabel(record, today)
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val stacked = LocalDensity.current.fontScale >= 1.3f
    Row(
        Modifier.fillMaxWidth().heightIn(min = PetSpacing.minTouchTarget)
            .clickable(role = Role.Button, onClickLabel = "${type.label} 기록 상세 보기", onClick = onClick)
            .padding(horizontal = PetSpacing.medium, vertical = PetSpacing.small),
        horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(PetIcons.forRecord(type), null, modifier = Modifier
            .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
            .padding(PetSpacing.small).size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(listOfNotNull(petLabel, type.label).joinToString(" · "), style = MaterialTheme.typography.titleSmall)
            Text(record.displayValue(), style = MaterialTheme.typography.bodyMedium, color = secondary)
            if (stacked) Text(time, style = MaterialTheme.typography.labelMedium, color = secondary)
        }
        if (record.photoFile != null) Icon(PetIcons.Attachment, "사진 첨부", modifier = Modifier.size(18.dp))
        if (!stacked) Text(time, style = MaterialTheme.typography.labelMedium, color = secondary)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PetSwitcherSheet(
    profiles: List<PetProfile>,
    selectedId: String?,
    photoStore: PetPhotoStore,
    onSelect: (String) -> Unit,
    onAdd: () -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit,
    onAll: (() -> Unit)? = null,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = PetCorners.sheet, topEnd = PetCorners.sheet),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.85f).dp)
                .verticalScroll(rememberScrollState())
                .padding(PetSpacing.large),
            verticalArrangement = Arrangement.spacedBy(PetSpacing.medium),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
            ) {
                Text("반려동물 선택", modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onDismiss) { Text("닫기") }
            }
            if (onAll != null) {
                TextButton(onClick = onAll, modifier = Modifier.fillMaxWidth()) {
                    Text(if (selectedId == null) "전체 · 선택됨" else "전체")
                }
            }
            profiles.forEach { pet ->
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clickable { onSelect(pet.id) }
                        .padding(vertical = PetSpacing.small),
                    horizontalArrangement = Arrangement.spacedBy(PetSpacing.medium),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PetAvatar(photoStore, pet.name, pet.photoFile, size = 44.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(pet.name, style = MaterialTheme.typography.bodyLarge)
                        Text(pet.identity(profiles).removePrefix("${pet.name} · "), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (selectedId == pet.id) {
                        Icon(PetIcons.Done, contentDescription = "현재 선택된 반려동물",
                            tint = MaterialTheme.colorScheme.primary)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            PetPrimaryButton(label = "반려동물 추가", onClick = onAdd, modifier = Modifier.fillMaxWidth())
            PetSecondaryButton(label = "전체 프로필 관리", onClick = onManage,
                modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun PetManagerScreen(
    profiles: List<PetProfile>,
    photoStore: PetPhotoStore,
    onEdit: (String) -> Unit,
    onAdd: () -> Unit,
    onArchivedChange: suspend (String, Boolean) -> Result<Unit>,
    onDelete: suspend (String) -> Result<Unit>,
    recordCounts: Map<String, Int>,
    healthCounts: Map<String, Int>,
    scheduleCounts: Map<String, Int>,
    recordsLoaded: Boolean,
    onBack: () -> Unit,
) {
    var deletePet by remember { mutableStateOf<PetProfile?>(null) }
    var deleteStage by remember { mutableStateOf(0) }
    var pendingId by remember { mutableStateOf<String?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    BackHandler { if (pendingId == null) onBack() }

    Column(
        modifier = Modifier.verticalScroll(rememberScrollState())
            .padding(PetSpacing.large),
        verticalArrangement = Arrangement.spacedBy(PetSpacing.medium),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "프로필 관리",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onBack, enabled = pendingId == null) { Text("닫기") }
        }
        PetPrimaryButton(
            label = "새 프로필 추가",
            onClick = onAdd,
            enabled = pendingId == null,
            modifier = Modifier.fillMaxWidth(),
        )
        if (errorText != null) {
            Text(
                errorText.orEmpty(),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text("보관한 프로필은 다시 꺼낼 수 있어요. 보관 중에는 일정과 알림이 멈추며, 해제한 뒤 알림을 다시 확인해 주세요.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val groups = listOf(
            false to profiles.filterNot { it.isArchived },
            true to profiles.filter { it.isArchived },
        )
        groups.forEach { (archived, group) ->
            Text(
                if (archived) "보관 프로필 (${group.size})" else "활성 프로필 (${group.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            if (group.isEmpty()) {
                Text(
                    if (archived) "보관한 프로필이 없습니다." else "사용 중인 프로필이 없습니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            group.forEach { pet ->
                val identity = pet.identity(profiles)
                PetSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(PetSpacing.medium),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PetAvatar(photoStore, pet.name, pet.photoFile, size = 44.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                pet.name,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${identity.removePrefix("${pet.name} · ")} · ${if (pet.isArchived) "보관됨" else "사용 중"}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(
                            onClick = { onEdit(pet.id) },
                            modifier = Modifier.semantics { contentDescription = "${pet.name} 프로필 수정" },
                            enabled = pendingId == null,
                        ) { Text("수정") }
                    }
                    val stacked = useCompactPetLayout(
                        LocalConfiguration.current.screenWidthDp, LocalDensity.current.fontScale,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        maxItemsInEachRow = if (stacked) 1 else 2,
                        horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
                        verticalArrangement = Arrangement.spacedBy(PetSpacing.xSmall),
                    ) {
                        PetSecondaryButton(
                            label = if (pet.isArchived) "보관 해제" else "프로필 보관",
                            modifier = Modifier.weight(1f).semantics {
                                contentDescription =
                                    if (pet.isArchived) "$identity 보관 해제" else "$identity 프로필 보관"
                            },
                            enabled = pendingId == null,
                            onClick = {
                                pendingId = pet.id
                                scope.launch {
                                    onArchivedChange(pet.id, !pet.isArchived).fold(
                                        onSuccess = { errorText = null },
                                        onFailure = {
                                            errorText = it.message ?: "프로필 상태 변경에 실패했습니다."
                                        },
                                    )
                                    pendingId = null
                                }
                            },
                        )
                        TextButton(
                            modifier = (if (stacked) Modifier.fillMaxWidth() else Modifier)
                                .semantics { contentDescription = "$identity 삭제 내용 확인" },
                            enabled = pendingId == null && recordsLoaded,
                            onClick = {
                                deletePet = pet
                                deleteStage = 1
                            },
                        ) { Text("삭제 내용 확인") }
                    }
                    if (!recordsLoaded) {
                        Text(
                            "기록을 불러오지 못한 상태에서는 삭제할 수 없습니다.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    val target = deletePet
    if (target != null && deleteStage > 0) {
        AlertDialog(
            onDismissRequest = { if (pendingId == null) { deletePet = null; deleteStage = 0 } },
            title = {
                Text(if (deleteStage == 1) "프로필 삭제 확인" else "최종 삭제 확인")
            },
            text = {
                Text(
                    modifier = Modifier.verticalScroll(androidx.compose.runtime.key(deleteStage) { rememberScrollState() }),
                    text = if (!recordsLoaded) "건수를 불러올 때까지 삭제할 수 없어요."
                    else buildString {
                        append(target.identity(profiles))
                        append("\n생활 기록 ${recordCounts[target.id] ?: 0}건")
                        append("\n건강수첩 ${healthCounts[target.id] ?: 0}건")
                        append("\n일정 ${scheduleCounts[target.id] ?: 0}건")
                        append("\n\n프로필과 위 내용, 첨부 사진을 함께 영구 삭제합니다.")
                        append(if (deleteStage == 1) " 기록을 남기려면 취소한 뒤 보관해 주세요." else " 복구할 수 없습니다.")
                    }
                )
            },
            confirmButton = {
                TextButton(
                    enabled = pendingId == null && recordsLoaded,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = if (deleteStage == 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    ),
                    onClick = {
                        if (deleteStage == 1) {
                            deleteStage = 2
                        } else {
                            pendingId = target.id
                            scope.launch {
                                onDelete(target.id).fold(
                                    onSuccess = { errorText = null },
                                    onFailure = {
                                        errorText = it.message ?: "프로필 삭제에 실패했습니다."
                                    },
                                )
                                deletePet = null
                                deleteStage = 0
                                pendingId = null
                            }
                        }
                    },
                ) { Text(if (deleteStage == 1) "계속" else "영구 삭제") }
            },
            dismissButton = {
                TextButton(
                    enabled = pendingId == null,
                    onClick = { deletePet = null; deleteStage = 0 },
                ) { Text("취소") }
            },
        )
    }
}
