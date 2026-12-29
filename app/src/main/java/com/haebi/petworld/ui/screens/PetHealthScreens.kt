package com.haebi.petworld.ui.screens

import com.haebi.petworld.data.isHealthAlarm
import androidx.compose.material3.LinearProgressIndicator
import com.haebi.petworld.data.RoutineState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.haebi.petworld.data.AdoptionChecklist
import com.haebi.petworld.data.CareDue
import com.haebi.petworld.data.WeightUnit
import com.haebi.petworld.data.displayValue
import com.haebi.petworld.data.localDate
import com.haebi.petworld.data.room.CareEntity
import com.haebi.petworld.data.room.RoutineEntity
import com.haebi.petworld.data.weightText
import com.haebi.petworld.data.weightUnit
import com.haebi.petworld.ui.components.PetIcon
import com.haebi.petworld.ui.components.PetPrimaryButton
import com.haebi.petworld.ui.components.PetSecondaryButton
import com.haebi.petworld.ui.components.PetSettingsAction
import com.haebi.petworld.ui.components.PetSurfaceCard
import com.haebi.petworld.ui.icons.PetIcons
import com.haebi.petworld.ui.theme.PetSpacing
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal data class RecentWeightSummary(
    val entries: List<CareEntity>,
    val latest: CareEntity?,
    val previous: CareEntity?,
    val differenceGrams: Long?,
)

internal fun recentWeightSummary(records: List<CareEntity>): RecentWeightSummary {
    val measured = weightTrendData(records).entries
    val latest = measured.lastOrNull()
    val previous = measured.getOrNull(measured.size - 2)
    val difference = latest?.weightGrams?.let { current ->
        previous?.weightGrams?.let { current - it }
    }
    return RecentWeightSummary(measured, latest, previous, difference)
}

internal fun formatWeightDifference(grams: Long, unit: WeightUnit = WeightUnit.KG): String =
    (if (grams > 0L) "+" else "") + weightText(grams, unit)

internal fun healthAppointments(upcoming: List<CareDue>, petId: String, today: LocalDate): List<CareDue> =
    upcoming.filter {
        it.routine.petId == petId && (it.routine.zoneId != null || it.routine.source == "vaccine" ||
            (it.routine.isHealthAlarm() && it.routine.weekdays == 0)) &&
            it.localTime().toLocalDate() >= today
    }.sortedBy { it.dueAt }.take(3)

@Composable
internal fun PetHealthScreen(
    upcoming: List<CareDue>,
    routines: RoutineState,
    retryRoutines: () -> Unit,
    today: LocalDate,
    onVisit: () -> Unit,
    onEdit: (RoutineEntity) -> Unit,
    petName: String,
    records: List<CareEntity>,
    onAddWeight: () -> Unit,
    onViewRecord: (String) -> Unit,
    petId: String,
    checklist: AdoptionChecklist,
    onSaveChecklist: suspend (AdoptionChecklist) -> Result<Unit>,
    growth: @Composable () -> Unit = {},
    showOverview: Boolean = true,
    sources: Map<String, String> = emptyMap(),
    healthBook: @Composable () -> Unit = {},
) {
    val summary = remember(records) { recentWeightSummary(records) }
    Text(
        if (showOverview) "${petName}의 체중·건강" else "${petName}의 건강수첩",
        modifier = Modifier.semantics { heading() },
        style = MaterialTheme.typography.headlineLarge,
    )
    healthBook()
    if (!showOverview) return
    Text("다가오는 일정", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    when {
        routines.failed -> PetSurfaceCard(Modifier.fillMaxWidth()) {
            Text("병원 일정을 불러오지 못했어요.", style = MaterialTheme.typography.bodyMedium)
            PetSecondaryButton("일정 다시 불러오기", retryRoutines)
        }
        !routines.ready -> LinearProgressIndicator(Modifier.fillMaxWidth())
        else -> AppointmentPanel(healthAppointments(upcoming, petId, today), onVisit, onEdit, sources)
    }
    HealthWeightSummary(summary, onAddWeight)
    growth()
    PetAdoptionChecklistCard(
        petId = petId,
        checklist = checklist,
        onSave = onSaveChecklist,
        showAdoptionTasks = false,
    )
    if (summary.entries.isNotEmpty()) {
        Text("최근 체중 기록", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        PetSurfaceCard(Modifier.fillMaxWidth()) {
            summary.entries.asReversed().take(5).forEachIndexed { index, record ->
                if (index > 0) HorizontalDivider()
                CareRecordRow(record, onClick = { onViewRecord(record.id) })
            }
        }
    }
    Text(
        "체중 변화는 직전 측정값과의 차이이며 건강 진단이 아닙니다.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun AppointmentPanel(
    appointments: List<CareDue>,
    onVisit: () -> Unit,
    onEdit: (RoutineEntity) -> Unit,
    sources: Map<String, String>,
) {
    val allowed = reminderAllowed()
    PetSurfaceCard(Modifier.fillMaxWidth()) {
        if (appointments.isEmpty()) {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(PetSpacing.small),
            ) {
                PetIcon(PetIcons.Calendar, contentDescription = null)
                Text("예정된 병원 일정이 없어요.", color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium)
                PetSecondaryButton("병원 일정 추가", onClick = onVisit)
            }
        } else {
            appointments.forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider()
                val row = item.routine
                val date = item.localTime().format(DateTimeFormatter.ofPattern("M월 d일 HH:mm"))
                val source = sources[row.id] ?: when {
                    row.source == "vaccine" -> "기존 접종"
                    row.isHealthAlarm() -> "건강수첩"
                    else -> "병원 예약"
                }
                PetSettingsAction(
                    label = "$date · $source · ${row.title} · ${row.alertLabel(allowed)}",
                    onClick = { onEdit(row) },
                )
            }
            PetSecondaryButton("병원 일정 추가", onClick = onVisit, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun HealthWeightSummary(summary: RecentWeightSummary, onAddWeight: () -> Unit) {
    val latest = summary.latest
    val previous = summary.previous
    val difference = summary.differenceGrams
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    PetSurfaceCard(Modifier.fillMaxWidth()) {
        Text("체중 요약", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        if (latest == null) {
            Text("측정한 체중을 기록하면 변화를 확인할 수 있어요.",
                color = secondary, style = MaterialTheme.typography.bodyMedium)
        } else {
            Text("최근 측정 ${latest.displayDateTime()}", color = secondary, style = MaterialTheme.typography.bodyMedium)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val value = latest.displayValue()
                val stacked = maxWidth < 288.dp || LocalDensity.current.fontScale >= 1.3f || value.length > 7
                val valueStyle = MaterialTheme.typography.headlineLarge
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(PetSpacing.xSmall)) {
                        Text(
                            buildAnnotatedString {
                                append("최근 체중 ")
                                withStyle(valueStyle.toSpanStyle()) { append(value) }
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = valueStyle.lineHeight),
                        )
                        if (difference != null) {
                            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) {
                                Text(
                                    "직전 측정 대비 ${formatWeightDifference(difference, latest.weightUnit())}",
                                    modifier = Modifier.padding(horizontal = PetSpacing.small, vertical = PetSpacing.xSmall),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                        if (stacked && previous != null) {
                            RecentWeightGraph(summary.entries, Modifier.fillMaxWidth())
                        }
                    }
                    if (!stacked && previous != null) {
                        RecentWeightGraph(summary.entries, Modifier.width(92.dp))
                    }
                }
            }
            if (previous != null) {
                Text("이전 체중 ${previous.displayValue()} · ${previous.displayDateTime()}",
                    color = secondary, style = MaterialTheme.typography.bodyMedium)
            }
        }
        PetPrimaryButton(
            label = if (latest == null) "첫 체중 기록" else "체중 기록",
            onClick = onAddWeight,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun RecentWeightGraph(entries: List<CareEntity>, modifier: Modifier) {
    val trend = remember(entries) { weightTrendData(entries.takeLast(5)) }
    val days = trend.entries.map { it.localDate() }
    WeightPlot(
        trend = trend,
        dates = days.min()..days.max(),
        scale = weightChartScale(requireNotNull(trend.minimumGrams), requireNotNull(trend.maximumGrams)),
        modifier = modifier.height(48.dp),
        drawGrid = false,
    )
}
