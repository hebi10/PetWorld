package com.haebi.petworld.ui.screens

import com.haebi.petworld.data.Milestone
import com.haebi.petworld.data.healthMilestones
import com.haebi.petworld.data.room.HealthEntryEntity
import com.haebi.petworld.ui.components.PetSettingsAction
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.material3.TextButton
import com.haebi.petworld.ui.components.PetSegmentedOptions
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import com.haebi.petworld.ui.theme.PetCorners
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haebi.petworld.data.CARE_HISTORY_PAGE_SIZE
import com.haebi.petworld.data.CareHistoryPage
import com.haebi.petworld.data.CareHistoryRequest
import com.haebi.petworld.data.CareType
import com.haebi.petworld.data.displayValue
import com.haebi.petworld.data.localDate
import com.haebi.petworld.data.WeightUnit
import com.haebi.petworld.data.weightText
import com.haebi.petworld.data.weightUnit
import com.haebi.petworld.data.summarizeCare
import com.haebi.petworld.data.room.CareEntity
import com.haebi.petworld.data.PetPhotoStore
import com.haebi.petworld.ui.components.PetEmptyState
import com.haebi.petworld.ui.components.PetPrimaryButton
import com.haebi.petworld.ui.components.PetSecondaryButton
import com.haebi.petworld.ui.components.PetSurfaceCard
import com.haebi.petworld.ui.components.PetIcon
import com.haebi.petworld.ui.icons.PetIcons
import com.haebi.petworld.ui.theme.PetSpacing
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class CareRange(val label: String) {
    TODAY("오늘"), SEVEN("7일"), THIRTY("30일"), ALL("전체")
}

internal fun CareRange.firstDay(today: LocalDate): LocalDate? = when (this) {
    CareRange.TODAY -> today
    CareRange.SEVEN -> today.minusDays(6)
    CareRange.THIRTY -> today.minusDays(29)
    CareRange.ALL -> null
}

fun CareRange.accepts(record: CareEntity, today: LocalDate = LocalDate.now()): Boolean {
    val first = firstDay(today) ?: return true
    return record.localDate() in first..today
}

internal fun CareRange.dates(records: List<CareEntity>, today: LocalDate): ClosedRange<LocalDate>? {
    firstDay(today)?.let { return it..today }
    // Entire history spans every kind of observation, in each entry's original time zone.
    var first = records.firstOrNull()?.localDate() ?: return null
    var last = first
    records.forEach { record ->
        val day = record.localDate()
        first = minOf(first, day)
        last = maxOf(last, day)
    }
    return first..last
}

internal fun filterCareRecords(
    records: List<CareEntity>,
    selectedType: CareType?,
    selectedRange: CareRange,
    today: LocalDate = LocalDate.now(),
): List<CareEntity> = records.filter {
    (selectedType == null || it.type == selectedType.name) && selectedRange.accepts(it, today)
}

internal fun CareEntity.displayRecordZone(): ZoneId =
    runCatching { ZoneId.of(timezoneId) }.getOrDefault(ZoneId.systemDefault())

internal fun CareEntity.observationZoneLabel(): String {
    val local = Instant.ofEpochMilli(occurredAt).atZone(displayRecordZone())
    val name = local.format(DateTimeFormatter.ofPattern("zzzz", Locale.KOREAN))
    val offset = if (local.offset.totalSeconds == 0) "UTC" else "UTC${local.offset.id}"
    return listOf(name, offset, timezoneId).distinct().joinToString(" · ")
}

internal fun CareEntity.displayRecordTime(instantMillis: Long): String {
    return Instant.ofEpochMilli(instantMillis).atZone(displayRecordZone())
        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.KOREAN))
}

fun CareEntity.displayDateTime(): String = displayRecordTime(occurredAt)

internal fun CareEntity.hasBeenEdited(): Boolean = updatedAt > createdAt

private sealed interface HistoryLoadState {
    data object Loading : HistoryLoadState
    data class Ready(val request: CareHistoryRequest, val page: CareHistoryPage) : HistoryLoadState
    data class Failed(val request: CareHistoryRequest, val message: String) : HistoryLoadState
}

@Composable
fun CareRecordList(
    petName: String,
    petId: String,
    observeHistory: (CareHistoryRequest) -> Flow<CareHistoryPage>,
    selectedType: CareType?,
    selectedRange: CareRange,
    onTypeChange: (CareType?) -> Unit,
    onRangeChange: (CareRange) -> Unit,
    onAdd: () -> Unit,
    onView: (String) -> Unit,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now(),
) {
    var showRangePicker by remember { mutableStateOf(false) }
    var showTypePicker by remember { mutableStateOf(false) }
    var limit by rememberSaveable(petId, selectedType?.name, selectedRange.name, today.toEpochDay()) {
        mutableStateOf(CARE_HISTORY_PAGE_SIZE)
    }
    var retry by remember { mutableStateOf(0) }
    val firstDay = selectedRange.firstDay(today)
    val request = CareHistoryRequest(petId, selectedType, firstDay, firstDay?.let { today }, limit)
    val historyFlow = remember(request, retry) {
        observeHistory(request).map<CareHistoryPage, HistoryLoadState> {
            HistoryLoadState.Ready(request, it)
        }.catch { error ->
            emit(HistoryLoadState.Failed(request, error.message ?: "기록을 불러오지 못했습니다."))
        }
    }
    val loadState by historyFlow.collectAsStateWithLifecycle(initialValue = HistoryLoadState.Loading)
    val loaded = (loadState as? HistoryLoadState.Ready)?.takeIf { it.request.sameFilter(request) }
    val failure = (loadState as? HistoryLoadState.Failed)?.takeIf { it.request == request }
    val page = loaded?.page
    val listState = rememberLazyListState()
    // Loading has too few rows for the saved scroll position. Keep it until the page is ready.
    val placeholderListState = remember { LazyListState() }
    LaunchedEffect(loaded, request) {
        if (loaded?.request == request && page != null && page.entries.size < page.totalCount) {
            // Title and filters precede the entries. Prefetch before the user reaches the last rows.
            val threshold = (page.entries.size + 2 - 5).coerceAtLeast(0)
            snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                .first { it >= threshold }
            limit = minOf(page.totalCount.toLong(), limit.toLong() + CARE_HISTORY_PAGE_SIZE).toInt()
        }
    }

    Column(modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            state = if (page == null) placeholderListState else listState,
            contentPadding = PaddingValues(bottom = PetSpacing.small),
        ) {
            item(key = "record-title") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
                ) {
                    Text(
                        "${petName}의 생활 기록",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    if (page != null && failure == null) {
                        Text(
                            "기록 ${page.totalCount}건",
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item(key = "record-filters") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = PetSpacing.small),
                    horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
                ) {
                    val bounds = Modifier.weight(1f, fill = LocalDensity.current.fontScale >= 1.3f)
                    HistoryFilter("기간: ${selectedRange.label}", bounds) { showRangePicker = true }
                    HistoryFilter("유형: ${selectedType?.label ?: "전체"}", bounds) { showTypePicker = true }
                }
            }
            if (failure != null) {
                item(key = "record-error") {
                    Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                        Text("기록을 불러오지 못했습니다.")
                        Text(failure.message, style = MaterialTheme.typography.bodyMedium)
                        PetSecondaryButton(label = "다시 시도", onClick = { retry++ })
                    }
                }
            } else if (page == null) {
                item(key = "record-loading") {
                    CircularProgressIndicator()
                }
            } else {
                if (page.entries.isEmpty()) {
                    item(key = "record-empty") {
                        if (page.hasAnyRecords) {
                            PetEmptyState(
                                title = "선택한 조건에 맞는 기록이 없습니다",
                                detail = "기간이나 유형을 바꿔 보세요.",
                            )
                            PetSecondaryButton(label = "필터 초기화", onClick = {
                                onTypeChange(null)
                                onRangeChange(CareRange.ALL)
                            })
                        } else {
                            PetEmptyState(
                                title = "아직 관찰 기록이 없습니다",
                                detail = "아래 기록 추가를 눌러 첫 기록을 남겨 보세요.",
                            )
                        }
                    }
                } else {
                    // Keep each heading inside its first row so paging indices and scroll keys stay stable.
                    itemsIndexed(page.entries, key = { _, record -> "care-${record.id}" }) { index, record ->
                        val first = startsRecordDay(page.entries, index)
                        val last = index == page.entries.lastIndex || startsRecordDay(page.entries, index + 1)
                        Column {
                            if (first) {
                                Text(record.localDate().format(historyDay),
                                    modifier = Modifier.padding(top = PetSpacing.medium, bottom = PetSpacing.small)
                                        .semantics { heading() },
                                    style = MaterialTheme.typography.titleSmall)
                            }
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                color = MaterialTheme.colorScheme.surface,
                                shape = groupedRowShape(first, last),
                            ) {
                                Column {
                                    if (!first) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    CareRecordCompactRow(record = record, onClick = { onView(record.id) })
                                }
                            }
                        }
                    }
                    if (loaded?.request != request) {
                        item(key = "record-loading-more") { CircularProgressIndicator() }
                    }
                }
            }
        }
        Button(
            onClick = onAdd,
            modifier = Modifier.align(Alignment.End).heightIn(min = PetSpacing.minTouchTarget),
            shape = CircleShape,
            elevation = null,
        ) {
            Icon(PetIcons.Add, contentDescription = null)
            Text("기록 추가", modifier = Modifier.padding(start = PetSpacing.small))
        }
    }

    if (showRangePicker) {
        RecordFilterPicker(
            title = "조회 기간",
            options = CareRange.entries,
            selected = selectedRange,
            label = { it.label },
            onDismiss = { showRangePicker = false },
            onSelect = { range ->
                onRangeChange(range)
                showRangePicker = false
            },
        )
    }

    if (showTypePicker) {
        RecordFilterPicker(
            title = "기록 유형",
            options = listOf<CareType?>(null) + CareType.entries,
            selected = selectedType,
            label = { it?.label ?: "전체 유형" },
            onDismiss = { showTypePicker = false },
            onSelect = { type ->
                onTypeChange(type)
                showTypePicker = false
            },
        )
    }
}

private fun groupedRowShape(first: Boolean, last: Boolean): RoundedCornerShape {
    val top = if (first) PetCorners.group else 0.dp
    val bottom = if (last) PetCorners.group else 0.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

@Composable
private fun HistoryFilter(label: String, modifier: Modifier, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = PetSpacing.minTouchTarget),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surface),
        contentPadding = PaddingValues(horizontal = PetSpacing.medium, vertical = PetSpacing.small),
        shape = CircleShape,
    ) {
        Text(label, modifier = Modifier.weight(1f, fill = false))
        Icon(PetIcons.Expand, contentDescription = null, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun <T> RecordFilterPicker(
    title: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onDismiss: () -> Unit,
    onSelect: (T) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.large,
        text = {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .selectableGroup(),
            ) {
                Text(
                    "선택하면 바로 적용됩니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = PetSpacing.small),
                )
                options.forEachIndexed { index, option ->
                    val isSelected = option == selected
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .heightIn(min = PetSpacing.minTouchTarget)
                            .selectable(
                                selected = isSelected,
                                onClick = { onSelect(option) },
                                role = Role.RadioButton,
                            )
                            .padding(vertical = PetSpacing.small),
                        horizontalArrangement = Arrangement.spacedBy(PetSpacing.medium),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = isSelected, onClick = null)
                        Text(
                            if (isSelected) "${label(option)} · 선택됨" else label(option),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                    if (index != options.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        },
        confirmButton = {
            PetSecondaryButton(
                label = "닫기",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    )
}

private val historyDay = DateTimeFormatter.ofPattern("yyyy년 M월 d일 (E)", Locale.KOREAN)
private val historyTime = DateTimeFormatter.ofPattern("HH:mm", Locale.KOREAN)

internal fun CareEntity.historyClock(): String =
    Instant.ofEpochMilli(occurredAt).atZone(displayRecordZone()).format(historyTime)

internal fun startsRecordDay(entries: List<CareEntity>, index: Int): Boolean =
    index == 0 || entries[index - 1].localDate() != entries[index].localDate()

@Composable
private fun CareTypeIcon(type: CareType) {
    Icon(PetIcons.forRecord(type), contentDescription = null, modifier = Modifier
        .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
        .padding(PetSpacing.small).size(20.dp))
}

@Composable
private fun CareRecordCompactRow(
    record: CareEntity,
    onClick: () -> Unit,
    showDate: Boolean = false,
) {
    val type = CareType.valueOf(record.type)
    val time = if (showDate) record.displayDateTime() else record.historyClock()
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = "${type.label} 기록 상세 보기", onClick = onClick)
            .heightIn(min = PetSpacing.minTouchTarget)
            .padding(horizontal = PetSpacing.medium, vertical = PetSpacing.small),
        contentAlignment = Alignment.CenterStart,
    ) {
        val stacked = showDate || maxWidth < 260.dp || LocalDensity.current.fontScale >= 1.3f
        val subtle = MaterialTheme.colorScheme.onSurfaceVariant
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PetSpacing.medium),
        ) {
            CareTypeIcon(type)
            Column(Modifier.weight(1f)) {
                Text(type.label, style = MaterialTheme.typography.titleSmall)
                Text(record.displayValue(), style = MaterialTheme.typography.bodyMedium)
                if (record.note.isNotBlank()) {
                    Text(record.note, style = MaterialTheme.typography.bodySmall, color = subtle,
                        maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                if (stacked) Text(time, style = MaterialTheme.typography.labelMedium, color = subtle)
            }
            if (record.photoFile != null) {
                PetIcon(PetIcons.Attachment, contentDescription = "사진 첨부", modifier = Modifier.size(18.dp))
            }
            if (!stacked) Text(time, style = MaterialTheme.typography.labelLarge, color = subtle)
        }
    }
}

@Composable
fun CareRecordRow(record: CareEntity, onClick: () -> Unit) {
    CareRecordCompactRow(record, onClick, showDate = true)
}

@Composable
fun CareRecordDetail(
    petName: String,
    record: CareEntity,
    photoStore: PetPhotoStore,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: suspend (String, String) -> Result<Unit>,
    onDeleted: () -> Unit,
    backLabel: String = "목록으로",
) {
    var confirmDelete by remember(record.petId, record.id, record.updatedAt) { mutableStateOf(false) }
    var deleting by remember(record.petId, record.id, record.updatedAt) { mutableStateOf(false) }
    var error by remember(record.petId, record.id, record.updatedAt) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val type = CareType.valueOf(record.type)
    Text("${petName}의 ${type.label} 기록", style = MaterialTheme.typography.headlineMedium,
        modifier = Modifier.semantics { heading() })
    PetSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            if (type == CareType.WATER) "음수량" else "기록 값",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            record.displayValue(),
            style = if (type == CareType.FOOD) MaterialTheme.typography.titleLarge
                else MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.SemiBold,
        )
        RecordMetadataField("발생 시각", record.displayDateTime())
        RecordMetadataField("시간대", record.observationZoneLabel())
    }
    if (record.photoFile != null || record.note.isNotBlank()) {
        Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
            if (record.photoFile != null) {
                Text("관찰 사진", style = MaterialTheme.typography.labelLarge)
                ObservationPhoto(photoStore, record.photoFile, "${petName}의 ${type.label} 관찰 사진")
            }
            if (record.photoFile != null && record.note.isNotBlank()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            if (record.note.isNotBlank()) {
                Text("관찰 메모", style = MaterialTheme.typography.labelLarge)
                Text(record.note, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.xSmall)) {
        Text("작성 시각 · ${record.displayRecordTime(record.createdAt)}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(if (record.hasBeenEdited()) "수정 시각 · ${record.displayRecordTime(record.updatedAt)}"
            else "수정 내역 없음", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (error != null) {
        Text(error.orEmpty(), color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium)
    }
    PetPrimaryButton(
        label = "수정", enabled = !deleting,
        onClick = onEdit, modifier = Modifier.fillMaxWidth(),
    )
    PetSecondaryButton(
        label = "삭제 내용 확인", enabled = !deleting,
        onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth(),
    )
    PetSecondaryButton(label = backLabel, onClick = onBack,
        enabled = !deleting, modifier = Modifier.fillMaxWidth())

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { if (!deleting) confirmDelete = false },
            title = { Text("${petName}의 ${type.label} 기록을 삭제할까요?") },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.large,
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(PetSpacing.small),
                ) {
                    Text("삭제 대상 · ${type.label} 기록", style = MaterialTheme.typography.titleMedium)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = MaterialTheme.shapes.large,
                    ) {
                        Column(
                            modifier = Modifier.padding(PetSpacing.medium),
                            verticalArrangement = Arrangement.spacedBy(PetSpacing.xSmall),
                        ) {
                            Text("기록 값", style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(record.displayValue(), style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold)
                            Text("발생 시각 · ${record.displayDateTime()}", style = MaterialTheme.typography.bodyMedium)
                            Text("시간대 · ${record.displayRecordZone().id}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider()
                    Text("삭제한 기록은 복구할 수 없으며 홈과 통계에서 제외됩니다. 돌봄 완료 이력은 유지됩니다.")
                }
            },
            confirmButton = {
                OutlinedButton(
                    modifier = Modifier.heightIn(min = PetSpacing.minTouchTarget),
                    shape = MaterialTheme.shapes.medium,
                    enabled = !deleting,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        if (deleting) return@OutlinedButton
                        deleting = true
                        scope.launch {
                            onDelete(record.id, record.petId).fold(
                                onSuccess = { onDeleted() },
                                onFailure = {
                                    error = it.message ?: "삭제하지 못했습니다."
                                },
                            )
                            deleting = false
                            confirmDelete = false
                        }
                    },
                ) { Text(if (deleting) "삭제 중" else "영구 삭제") }
            },
            dismissButton = {
                PetSecondaryButton(label = "취소", onClick = { confirmDelete = false }, enabled = !deleting)
            },
        )
    }
}

@Composable
private fun RecordMetadataField(label: String, value: String) {
    Text(label, style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.bodyLarge)
}

internal data class WeightTrendData(
    val entries: List<CareEntity>,
    val latest: CareEntity?,
    val minimumGrams: Long?,
    val maximumGrams: Long?,
) {
    val measuredDays: Int by lazy { entries.mapTo(mutableSetOf()) { it.localDate() }.size }
    val changeGrams: Long?
        get() = if (entries.size < 2) null else
            requireNotNull(entries.last().weightGrams) - requireNotNull(entries.first().weightGrams)
}

internal fun weightTrendData(records: List<CareEntity>): WeightTrendData {
    val measured = records.filter {
        it.type == CareType.WEIGHT.name && it.weightGrams != null
    }.sortedWith(
        compareBy<CareEntity> { it.occurredAt }
            .thenBy { it.createdAt }
            .thenBy { it.id }
    )
    return WeightTrendData(
        entries = measured,
        latest = measured.lastOrNull(),
        minimumGrams = measured.minOfOrNull { it.weightGrams!! },
        maximumGrams = measured.maxOfOrNull { it.weightGrams!! },
    )
}

internal fun weightAxisDate(record: CareEntity, includeYear: Boolean = false): String {
    return axisDate(record.localDate(), includeYear)
}

private fun axisDate(date: LocalDate, includeYear: Boolean): String {
    val pattern = if (includeYear) "yyyy.M.d" else "M/d"
    return date.format(DateTimeFormatter.ofPattern(pattern, Locale.KOREAN))
}

internal data class WeightPoint(val grams: Long, val fraction: Float, val joinsPrevious: Boolean)

internal fun weightChartPoints(
    trend: WeightTrendData,
    dates: ClosedRange<LocalDate>,
): List<WeightPoint> {
    if (trend.entries.size < 2) return emptyList()
    val start = dates.start.toEpochDay()
    val span = dates.endInclusive.toEpochDay() - start
    // A change of time zone can put observations in a different calendar order.
    val readings = trend.entries.map { it.localDate().toEpochDay() to requireNotNull(it.weightGrams) }
        .sortedBy { it.first }
    return readings.mapIndexed { index, (day, grams) ->
        WeightPoint(
            grams,
            fraction = if (span == 0L) 0.5f else (day - start).toFloat() / span,
            joinsPrevious = index > 0 && day - readings[index - 1].first == 1L,
        )
    }
}

internal fun trendChangeText(trend: WeightTrendData): String {
    val change = trend.changeGrams ?: return ""
    val unit = if (trend.entries.any { it.weightUnit() == WeightUnit.G }) WeightUnit.G else WeightUnit.KG
    return formatWeightDifference(change, unit)
}

@Composable
fun CareStatisticsScreen(
    petName: String,
    records: List<CareEntity>,
    period: CareRange,
    onPeriodChange: (CareRange) -> Unit,
    expandedLayout: Boolean = false,
    today: LocalDate = LocalDate.now(),
    petId: String? = null,
    health: List<HealthEntryEntity>? = emptyList(),
    onOpenHealth: (String) -> Unit = {},
    onRetryHealth: () -> Unit = {},
) {
    val selected = remember(records, period, today) { records.filter { period.accepts(it, today) } }
    var showEvents by rememberSaveable(petId) { mutableStateOf(false) }
    val markers = remember(showEvents, health, period, today, petId) {
        if (showEvents && petId != null && health != null) {
            val first = period.firstDay(today)
            healthMilestones(petId, health).filter { it.day <= today && (first == null || it.day >= first) }
        } else emptyList()
    }
    val dates = remember(selected, period, today, markers) {
        val measured = period.dates(selected, today)
        if (markers.isEmpty()) measured else {
            val start = markers.first().day
            val end = markers.last().day
            minOf(measured?.start ?: start, start)..maxOf(measured?.endInclusive ?: end, end)
        }
    }
    val weights = remember(selected) { weightTrendData(selected) }

    Text("${petName}의 기록 통계", style = MaterialTheme.typography.headlineLarge,
        modifier = Modifier.semantics { heading() })
    PetSegmentedOptions(
        options = listOf(CareRange.SEVEN, CareRange.THIRTY, CareRange.ALL),
        selected = period,
        label = { it.label },
        modifier = Modifier.fillMaxWidth(),
        onSelect = onPeriodChange,
    )
    if (petId != null) {
        FilterChip(selected = showEvents, onClick = { showEvents = !showEvents },
            label = { Text((if (showEvents) "✓ " else "") + "접종·진료·처방 표시") })
        if (showEvents && health == null) PetSecondaryButton("건강 기록 다시 불러오기", onRetryHealth)
        else if (showEvents && markers.isEmpty()) Text("이 기간에는 표시할 건강 기록이 없어요.")
    }
    if (expandedLayout) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PetSpacing.large),
        ) {
            Column(Modifier.weight(1.15f)) { WeightStatisticsCard(weights, dates, markers, onOpenHealth) }
            Column(Modifier.weight(1f)) { DailySummaryCards(selected) }
        }
    } else {
        WeightStatisticsCard(weights, dates, markers, onOpenHealth)
        DailySummaryCards(selected)
    }
}

@Composable
private fun WeightStatisticsCard(
    trend: WeightTrendData, dates: ClosedRange<LocalDate>?, markers: List<Milestone>, onOpen: (String) -> Unit,
) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    PetSurfaceCard(Modifier.fillMaxWidth()) {
        Text("체중 변화", style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() })
        if (dates != null) {
            val days = dates.endInclusive.toEpochDay() - dates.start.toEpochDay() + 1
            val periodLabel = if (days == 1L) axisDate(dates.start, true)
                else "${axisDate(dates.start, true)} ~ ${axisDate(dates.endInclusive, true)}"
            Text(
                "$periodLabel · ${days}일 중 ${trend.measuredDays}일 측정 · ${trend.entries.size}건",
                style = MaterialTheme.typography.bodyMedium, color = secondary,
            )
        }
        val latest = trend.latest
        val change = trend.changeGrams
        if (latest == null || dates == null) {
            Text("선택한 기간에 체중 기록이 없습니다.",
                style = MaterialTheme.typography.bodyMedium, color = secondary)
        } else if (change == null) {
            Text("최근 측정 ${latest.displayValue()}", style = MaterialTheme.typography.headlineMedium)
            Text(latest.displayDateTime(), style = MaterialTheme.typography.bodyMedium, color = secondary)
        } else {
            val unit = latest.weightUnit()
            WeightStatisticsValues(
                latest = latest.displayValue(),
                minimum = weightText(requireNotNull(trend.minimumGrams), unit),
                maximum = weightText(requireNotNull(trend.maximumGrams), unit),
            )
            val firstDate = weightAxisDate(trend.entries.first(), dates.start.year != dates.endInclusive.year)
            Text(
                "기간 첫 측정 대비 ${trendChangeText(trend)} · ${firstDate} 기준",
                style = MaterialTheme.typography.labelLarge,
            )
            WeightTrend(trend, dates, unit, markers)
            Text(
                if (trend.measuredDays < trend.entries.size)
                    "같은 날 여러 번 잰 값은 한 날짜에 표시합니다."
                else "체중을 잰 날에만 점을 표시합니다.",
                style = MaterialTheme.typography.labelMedium, color = secondary,
            )
        }
        if (markers.isNotEmpty()) {
            var limit by rememberSaveable(markers.first().entryId, markers.size) { mutableStateOf(6) }
            Text(if (change == null) "같은 기간의 건강 기록" else "그래프 위 짧은 선은 건강 기록이 있는 날이에요.",
                style = MaterialTheme.typography.bodyMedium)
            markers.asReversed().take(limit).forEach { marker ->
                PetSettingsAction("${marker.day} · ${marker.label} · ${marker.title}", { onOpen(marker.entryId) })
            }
            if (markers.size > limit) TextButton(onClick = { limit += 12 }) { Text("건강 기록 더 보기") }
        }
        if (change != null && latest != null) WeightReadingRows(trend.entries, latest.weightUnit())
    }
}

@Composable
private fun WeightStatisticsValues(latest: String, minimum: String, maximum: String) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 288.dp || LocalDensity.current.fontScale >= 1.3f ||
            maxOf(latest.length, minimum.length, maximum.length) > 7
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.xSmall)) {
                Text("최근 측정 $latest", style = MaterialTheme.typography.titleLarge)
                Text("최저 $minimum · 최고 $maximum", style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            // Read the three label/value pairs together, in visual order.
            Row(
                Modifier.fillMaxWidth().clearAndSetSemantics {
                    text = AnnotatedString("최근 측정 $latest · 최저 $minimum · 최고 $maximum")
                },
                horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
            ) {
                listOf("최근 측정" to latest, "최저" to minimum, "최고" to maximum).forEach { (label, value) ->
                    Column(Modifier.weight(1f)) {
                        Text(label, color = secondary, style = MaterialTheme.typography.labelLarge)
                        Text(value, style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun WeightReadingRows(entries: List<CareEntity>, unit: WeightUnit) {
    val latestFirst = entries.asReversed()
    if (entries.size <= 3) {
        latestFirst.forEach { WeightReadingRow(it, unit) }
    } else {
        var showReadings by remember(entries) { mutableStateOf(false) }
        TextButton(onClick = { showReadings = true }, modifier = Modifier.fillMaxWidth()) {
            Text("측정값 ${entries.size}건 보기")
        }
        if (showReadings) {
            AlertDialog(
                onDismissRequest = { showReadings = false },
                title = { Text("체중 측정값 ${entries.size}건") },
                text = {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(PetSpacing.medium)) {
                        itemsIndexed(latestFirst, key = { _, record -> record.id }) { _, record ->
                            WeightReadingRow(record, unit)
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showReadings = false }) { Text("닫기") } },
            )
        }
    }
}

@Composable
private fun WeightReadingRow(record: CareEntity, unit: WeightUnit) {
    val value = weightText(requireNotNull(record.weightGrams), unit)
    Text("${record.displayDateTime()} · $value", style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun DailySummaryCards(records: List<CareEntity>) {
    val types = CareType.entries.filter { it != CareType.WEIGHT }
    Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
        Text("생활 기록 요약", style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() })
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (maxWidth < 320.dp || LocalDensity.current.fontScale >= 1.3f) 1 else 2
            Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                types.chunked(columns).forEach { row ->
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
                    ) {
                        row.forEach { type ->
                            CareStatisticsSummaryCard(type, records, Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                }
            }
        }
        Text(
            "미측정값과 기록이 없는 날짜는 0으로 계산하지 않습니다. 입력된 자료의 요약이며 건강 진단이 아닙니다.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CareStatisticsSummaryCard(type: CareType, records: List<CareEntity>, modifier: Modifier) {
    val count = remember(type, records) { records.count { it.type == type.name } }
    val value = remember(type, records) { summarizeCare(type, records) }
    PetSurfaceCard(modifier.semantics(mergeDescendants = true) {}) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
            CareTypeIcon(type)
            Text("${type.label} · ${count}건", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(value, style = MaterialTheme.typography.titleSmall)
    }
}

internal data class WeightChartScale(val bottom: Long, val step: Long) {
    val top: Long get() = bottom + step * 4
    val ticks: List<Long> get() = (4 downTo 0).map { bottom + step * it }
}

/** Five evenly spaced labels; leave headroom without exaggerating tiny weight changes. */
internal fun weightChartScale(lowest: Long, highest: Long): WeightChartScale {
    require(lowest in 1L..highest && highest <= 1_000_000_000L)
    val desired = maxOf(1.0, (highest - lowest) / 2.0, highest * 0.025)
    val magnitude = 10.0.pow(floor(log10(desired)))
    val step = (listOf(1.0, 2.0, 5.0, 10.0).first { it * magnitude >= desired } * magnitude)
        .toLong().coerceAtLeast(1L)
    val bottom = ((lowest / step - 1L) * step).coerceAtLeast(0L)
    return WeightChartScale(bottom, step)
}

@Composable
private fun WeightTrend(
    trend: WeightTrendData, dates: ClosedRange<LocalDate>, unit: WeightUnit, markers: List<Milestone>,
) {
    val scale = weightChartScale(requireNotNull(trend.minimumGrams), requireNotNull(trend.maximumGrams))
    val labelStyle = MaterialTheme.typography.labelMedium
    val labelInset = with(LocalDensity.current) { labelStyle.lineHeight.toDp() / 2 }
    val chartHeight = maxOf(120.dp, labelInset * 12)
    val first = dates.start
    val last = dates.endInclusive
    val days = last.toEpochDay() - first.toEpochDay()
    val crossesYear = first.year != last.year
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
        Column(modifier = Modifier.height(chartHeight), verticalArrangement = Arrangement.SpaceBetween) {
            scale.ticks.forEach { value ->
                Text(weightText(value, unit), style = labelStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            WeightPlot(
                trend = trend,
                dates = dates,
                scale = scale,
                modifier = Modifier.fillMaxWidth().height(chartHeight),
                drawGrid = true,
                markerDays = markers.map { it.day }.distinct(),
            )
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(axisDate(first, crossesYear), style = labelStyle, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = if (days == 0L) TextAlign.Center else TextAlign.Start,
                    modifier = Modifier.weight(1f))
                if (days > 0L) {
                    Text(axisDate(last, crossesYear), style = labelStyle, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
internal fun WeightPlot(
    trend: WeightTrendData,
    dates: ClosedRange<LocalDate>,
    scale: WeightChartScale,
    modifier: Modifier,
    drawGrid: Boolean,
    markerDays: List<LocalDate> = emptyList(),
) {
    val points = remember(trend, dates) { weightChartPoints(trend, dates) }
    val span = (scale.top - scale.bottom).toDouble()
    val lineColor = MaterialTheme.colorScheme.onSurface
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val dotColor = MaterialTheme.colorScheme.surface
    val labelHeight = MaterialTheme.typography.labelMedium.lineHeight
    val labelInset = if (drawGrid) with(LocalDensity.current) { labelHeight.toDp() / 2 } else 5.dp
    val description = if (trend.measuredDays == 1) "하루에 측정한 체중 ${points.size}건"
        else "체중 그래프. ${trend.measuredDays}일에 측정한 ${points.size}건, 연속한 측정일만 연결됩니다."
    val descriptionWithEvents = if (markerDays.isEmpty()) description else
        "$description 건강 기록 ${markerDays.size}일. 아래 목록에서 원본을 열 수 있습니다."
    Canvas(modifier.semantics { contentDescription = descriptionWithEvents }) {
        val xInset = 5.dp.toPx()
        val yInset = labelInset.toPx()
        val plotWidth = (size.width - 2 * xInset).coerceAtLeast(1f)
        val plotHeight = (size.height - 2 * yInset).coerceAtLeast(1f)
        if (drawGrid) {
            repeat(scale.ticks.size) { tick ->
                val y = yInset + plotHeight * tick / 4f
                drawLine(gridColor, Offset(xInset, y), Offset(xInset + plotWidth, y), strokeWidth = 1.dp.toPx())
            }
            drawLine(gridColor, Offset(xInset, yInset), Offset(xInset, yInset + plotHeight), strokeWidth = 1.dp.toPx())
        }
        if (markerDays.isNotEmpty()) {
            val start = dates.start.toEpochDay()
            val duration = dates.endInclusive.toEpochDay() - start
            markerDays.forEach { day ->
                val fraction = if (duration == 0L) 0.5f else (day.toEpochDay() - start).toFloat() / duration
                val x = xInset + fraction * plotWidth
                drawLine(lineColor, Offset(x, 0f), Offset(x, yInset * 0.8f), strokeWidth = 2.dp.toPx())
            }
        }
        var previous = Offset.Zero
        points.forEach { point ->
            val level = ((point.grams - scale.bottom) / span).toFloat().coerceIn(0f, 1f)
            val here = Offset(xInset + point.fraction * plotWidth, yInset + plotHeight * (1 - level))
            if (point.joinsPrevious) {
                drawLine(lineColor, previous, here, strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            }
            drawCircle(lineColor, radius = 4.dp.toPx(), center = here)
            drawCircle(dotColor, radius = 2.3.dp.toPx(), center = here)
            previous = here
        }
    }
}
