package com.haebi.petworld.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.RectangleShape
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
import com.haebi.petworld.data.milliText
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

fun CareRange.accepts(record: CareEntity, today: LocalDate = LocalDate.now()): Boolean {
    val date = record.localDate()
    return when (this) {
        CareRange.TODAY -> date == today
        CareRange.SEVEN -> date >= today.minusDays(6) && date <= today
        CareRange.THIRTY -> date >= today.minusDays(29) && date <= today
        CareRange.ALL -> true
    }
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
    val firstDay = when (selectedRange) {
        CareRange.TODAY -> today
        CareRange.SEVEN -> today.minusDays(6)
        CareRange.THIRTY -> today.minusDays(29)
        CareRange.ALL -> null
    }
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
            val threshold = (page.entries.size + 3 - 5).coerceAtLeast(0)
            snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                .first { it >= threshold }
            limit = minOf(page.totalCount.toLong(), limit.toLong() + CARE_HISTORY_PAGE_SIZE).toInt()
        }
    }

    LazyColumn(
        modifier = modifier,
        state = if (page == null) placeholderListState else listState,
        verticalArrangement = Arrangement.spacedBy(PetSpacing.small),
    ) {
        item(key = "record-title") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
            ) {
                Text(
                    "${petName}의 생활 기록",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                PetPrimaryButton(label = "기록 추가", onClick = onAdd)
            }
        }
        item(key = "record-filters") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
            ) {
                PetSecondaryButton(
                    label = "기간: ${selectedRange.label}",
                    onClick = { showRangePicker = true },
                    modifier = Modifier.weight(1f),
                )
                PetSecondaryButton(
                    label = "유형: ${selectedType?.label ?: "전체"}",
                    onClick = { showTypePicker = true },
                    modifier = Modifier.weight(1f),
                )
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
            item(key = "record-count") {
                Text(
                    "기록 ${page.totalCount}건",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (page.entries.isEmpty()) {
                item(key = "record-empty") {
                    PetEmptyState(
                        title = "해당 기간에 기록이 없습니다",
                        detail = "기간 또는 종류를 변경하거나 새로운 기록을 추가해 주세요.",
                    )
                }
            } else {
                // Keep each heading inside its first row so paging indices and scroll keys stay stable.
                itemsIndexed(page.entries, key = { _, record -> "care-${record.id}" }) { index, record ->
                    Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                        if (startsRecordDay(page.entries, index)) {
                            Text(record.localDate().format(historyDay),
                                modifier = Modifier.semantics { heading() },
                                style = MaterialTheme.typography.titleSmall)
                        }
                        CareRecordCompactRow(record = record, onClick = { onView(record.id) })
                    }
                }
                if (loaded?.request != request) {
                    item(key = "record-loading-more") { CircularProgressIndicator() }
                }
            }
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
        shape = RectangleShape,
        text = {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .selectableGroup(),
            ) {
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
private fun CareRecordCompactRow(record: CareEntity, onClick: () -> Unit) {
    val type = CareType.valueOf(record.type)
    androidx.compose.material3.Surface(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick),
        shape = androidx.compose.ui.graphics.RectangleShape,
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(
            1.dp, MaterialTheme.colorScheme.outlineVariant
        ),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .heightIn(min = PetSpacing.minTouchTarget)
                .padding(horizontal = PetSpacing.medium, vertical = PetSpacing.small),
            verticalArrangement = Arrangement.spacedBy(PetSpacing.xSmall),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Text(type.label, style = MaterialTheme.typography.labelLarge)
                if (record.photoFile != null) {
                    PetIcon(PetIcons.Attachment, contentDescription = "사진 첨부", modifier = Modifier.size(18.dp))
                }
                Text(
                    record.historyClock(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    maxLines = 1,
                )
            }
            Text(
                record.displayValue(),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            if (record.note.isNotBlank()) {
                Text(
                    record.note,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun CareRecordRow(record: CareEntity, onClick: () -> Unit) {
    val type = CareType.valueOf(record.type)
    PetSurfaceCard(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
            Text(type.label, style = MaterialTheme.typography.labelLarge)
            Text(
                record.displayDateTime(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(record.displayValue(), style = MaterialTheme.typography.bodyLarge)
        if (record.note.isNotBlank()) {
            Text(
                record.note,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }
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
    Text("${petName}의 ${type.label} 기록", style = MaterialTheme.typography.headlineMedium)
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
    }
    PetSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        RecordMetadataField("발생 시각", record.displayDateTime())
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        RecordMetadataField("시간대", record.displayRecordZone().id)
    }
    if (record.photoFile != null || record.note.isNotBlank()) {
        PetSurfaceCard(modifier = Modifier.fillMaxWidth()) {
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
    PetSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        RecordMetadataField("작성 시각", record.displayRecordTime(record.createdAt))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        RecordMetadataField(
            "수정 시각",
            if (record.hasBeenEdited()) record.displayRecordTime(record.updatedAt)
            else "수정 내역 없음",
        )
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
        label = "기록 삭제", enabled = !deleting,
        onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth(),
    )
    PetSecondaryButton(label = backLabel, onClick = onBack,
        enabled = !deleting, modifier = Modifier.fillMaxWidth())

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { if (!deleting) confirmDelete = false },
            title = { Text("${petName}의 ${type.label} 기록을 삭제할까요?") },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RectangleShape,
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(PetSpacing.small),
                ) {
                    Text("삭제 대상 · ${type.label} 기록", style = MaterialTheme.typography.titleMedium)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RectangleShape,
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
                    Text("삭제한 기록은 복구할 수 없으며, 홈 집계에서도 제외됩니다.")
                }
            },
            confirmButton = {
                OutlinedButton(
                    modifier = Modifier.heightIn(min = PetSpacing.minTouchTarget),
                    shape = RectangleShape,
                    enabled = !deleting,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = {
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
                ) { Text(if (deleting) "삭제 중" else "삭제") }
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
)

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
    val pattern = if (includeYear) "yyyy.M.d" else "M/d"
    return record.localDate().format(DateTimeFormatter.ofPattern(pattern, Locale.KOREAN))
}

@Composable
fun CareStatisticsScreen(
    petName: String,
    records: List<CareEntity>,
    period: CareRange,
    onPeriodChange: (CareRange) -> Unit,
    expandedLayout: Boolean = false,
    today: LocalDate = LocalDate.now(),
) {
    val selected = remember(records, period, today) { records.filter { period.accepts(it, today) } }
    val weights = weightTrendData(selected)
    val summaryTypes = CareType.entries.filter { it != CareType.WEIGHT }
    val twoColumns = !expandedLayout && LocalConfiguration.current.screenWidthDp >= 360 &&
        LocalDensity.current.fontScale < 1.3f

    Text("${petName}의 기록 통계", style = MaterialTheme.typography.headlineLarge)
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
    ) {
        listOf(CareRange.SEVEN, CareRange.THIRTY, CareRange.ALL).forEach { range ->
            FilterChip(
                selected = period == range,
                onClick = { onPeriodChange(range) },
                label = { Text(range.label) },
            )
        }
    }

    val weightSection: @Composable () -> Unit = {
        PetSurfaceCard(modifier = Modifier.fillMaxWidth()) {
            Text("체중 변화", style = MaterialTheme.typography.titleLarge)
            val latest = weights.latest
            if (latest == null) {
                Text(
                    "선택한 기간에 체중 기록이 없습니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "체중 추이는 측정값 2개 이상부터 표시됩니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    "최근 측정 ${milliText(latest.weightGrams!!)}kg",
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    "${latest.displayDateTime()} · 측정 ${weights.entries.size}건",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (weights.entries.size >= 2) {
                    val first = weights.entries.first()
                    val startGrams = requireNotNull(first.weightGrams)
                    val change = requireNotNull(latest.weightGrams) - startGrams
                    val crossesYear = first.localDate().year != latest.localDate().year
                    Text(
                        "기간 첫 측정 ${milliText(startGrams)}kg 대비 ${formatWeightDifference(change)}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    WeightTrend(weights.entries)
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            weightAxisDate(first, includeYear = crossesYear),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            weightAxisDate(latest, includeYear = crossesYear),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    Text(
                        "체중 추이는 측정값 2개 이상부터 표시됩니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "최저 ${milliText(weights.minimumGrams!!)}kg · 최고 ${milliText(weights.maximumGrams!!)}kg",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }

    val summarySection: @Composable () -> Unit = {
        Text("생활 기록 요약", style = MaterialTheme.typography.titleLarge)
        if (twoColumns) {
            summaryTypes.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
                ) {
                    pair.forEach { type ->
                        CareStatisticsSummaryCard(
                            type = type,
                            records = selected,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        } else {
            summaryTypes.forEach { type ->
                CareStatisticsSummaryCard(
                    type = type,
                    records = selected,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Text(
            "미측정값과 기록이 없는 날짜는 0으로 계산하지 않습니다. 입력된 자료의 요약이며 건강 진단이 아닙니다.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (expandedLayout) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PetSpacing.large),
        ) {
            Column(modifier = Modifier.weight(1.15f)) { weightSection() }
            Column(modifier = Modifier.weight(1f)) { summarySection() }
        }
    } else {
        weightSection()
        summarySection()
    }
}

@Composable
private fun CareStatisticsSummaryCard(
    type: CareType,
    records: List<CareEntity>,
    modifier: Modifier,
) {
    PetSurfaceCard(modifier = modifier) {
        Text(type.label, style = MaterialTheme.typography.titleMedium)
        Text(summarizeCare(type, records), style = MaterialTheme.typography.bodyMedium)
        Text(
            "${records.count { it.type == type.name }}건의 기록",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
private fun WeightTrend(weights: List<CareEntity>) {
    val first = weights.first()
    val last = weights.last()
    val lowest = weights.minOf { it.weightGrams!! }
    val highest = weights.maxOf { it.weightGrams!! }
    val scale = weightChartScale(lowest, highest)
    val span = (scale.top - scale.bottom).toDouble()
    val timeSpan = last.occurredAt - first.occurredAt
    val lineColor = MaterialTheme.colorScheme.onSurface
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val dotColor = MaterialTheme.colorScheme.surface
    val labelStyle = MaterialTheme.typography.labelMedium
    val labelInset = with(LocalDensity.current) { labelStyle.lineHeight.toDp() / 2 }
    val chartHeight = if (LocalDensity.current.fontScale >= 1.3f) 144.dp else 120.dp
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
        verticalAlignment = Alignment.Top) {
        Column(modifier = Modifier.height(chartHeight), verticalArrangement = Arrangement.SpaceBetween) {
            scale.ticks.forEach { value ->
                Text("${milliText(value)}kg", style = labelStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Canvas(modifier = Modifier.fillMaxWidth().height(chartHeight)) {
                val xInset = 5.dp.toPx()
                val yInset = labelInset.toPx()
                val plotWidth = (size.width - 2 * xInset).coerceAtLeast(1f)
                val plotHeight = (size.height - 2 * yInset).coerceAtLeast(1f)
                repeat(scale.ticks.size) { tick ->
                    val y = yInset + plotHeight * tick / 4f
                    drawLine(gridColor, Offset(xInset, y), Offset(xInset + plotWidth, y), strokeWidth = 1.dp.toPx())
                }
                drawLine(gridColor, Offset(xInset, yInset), Offset(xInset, yInset + plotHeight), strokeWidth = 1.dp.toPx())
                val vertices = weights.mapIndexed { index, record ->
                    val fraction = if (timeSpan > 0L) ((record.occurredAt - first.occurredAt).toDouble() / timeSpan).toFloat()
                        else index.toFloat() / (weights.size - 1)
                    Offset(xInset + fraction.coerceIn(0f, 1f) * plotWidth,
                        yInset + plotHeight * (1 - ((record.weightGrams!! - scale.bottom) / span).toFloat().coerceIn(0f, 1f)))
                }
                vertices.zipWithNext { from, to ->
                    drawLine(lineColor, from, to, strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                }
                vertices.forEach { point ->
                    drawCircle(lineColor, radius = 4.dp.toPx(), center = point)
                    drawCircle(dotColor, radius = 2.3.dp.toPx(), center = point)
                }
            }
        }
    }
}
