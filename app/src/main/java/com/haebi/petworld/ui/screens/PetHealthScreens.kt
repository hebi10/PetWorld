package com.haebi.petworld.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.haebi.petworld.data.AdoptionChecklist
import com.haebi.petworld.data.milliText
import com.haebi.petworld.data.weightText
import com.haebi.petworld.data.weightUnit
import com.haebi.petworld.data.WeightUnit
import com.haebi.petworld.data.CareDue
import com.haebi.petworld.data.room.RoutineEntity
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import java.time.format.DateTimeFormatter
import java.time.LocalDate
import com.haebi.petworld.data.room.CareEntity
import com.haebi.petworld.ui.components.PetEmptyState
import com.haebi.petworld.ui.components.PetPrimaryButton
import com.haebi.petworld.ui.components.PetSurfaceCard
import com.haebi.petworld.ui.theme.PetSpacing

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

internal fun formatWeightDifference(grams: Long): String = when {
    grams > 0L -> "+${milliText(grams)}kg"
    grams < 0L -> "-${milliText(-grams)}kg"
    else -> "0kg"
}

@Composable
internal fun PetHealthScreen(
    upcoming: List<CareDue>,
    onVisit: () -> Unit,
    onEdit: (RoutineEntity) -> Unit,
    petName: String,
    records: List<CareEntity>,
    onAddWeight: () -> Unit,
    onViewRecord: (String) -> Unit,
    petId: String,
    checklist: AdoptionChecklist,
    onSaveChecklist: suspend (AdoptionChecklist) -> Result<Unit>,
) {
    val summary = recentWeightSummary(records)
    val measured = summary.entries

    Text(
        "${petName}의 체중·건강",
        modifier = Modifier.semantics { heading() },
        style = MaterialTheme.typography.headlineLarge,
    )

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("다가오는 일정", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        TextButton(onClick = onVisit) { Text("병원 일정 추가") }
    }
    val appointments = upcoming.filter {
        it.routine.petId == petId && (it.routine.zoneId != null || it.routine.source == "vaccine") &&
            it.localTime().toLocalDate() >= LocalDate.now()
    }
    val allowed = reminderAllowed()
    if (appointments.isEmpty()) Text("예정된 병원 일정이 없어요.",
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    appointments.take(3).forEach { item ->
        TextButton(onClick = { onEdit(item.routine) }) {
            val row = item.routine
            val date = item.localTime().format(DateTimeFormatter.ofPattern("M월 d일 HH:mm"))
            Text("$date · ${row.title} · ${row.alertLabel(allowed)}")
        }
    }
    PetSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Text("체중 요약", style = MaterialTheme.typography.titleLarge)
        val latest = summary.latest
        val previous = summary.previous
        val difference = summary.differenceGrams
        if (latest == null) {
            Text(
                "측정된 체중 기록이 없습니다.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                "최근 체중 ${weightText(latest.weightGrams!!, latest.weightUnit())}",
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                "최근 측정 ${latest.displayDateTime()}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (previous == null || difference == null) {
                Text(
                    "이전 측정값이 없어 변화량을 표시할 수 없습니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    "이전 체중 ${weightText(previous.weightGrams!!, previous.weightUnit())}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "이전 측정 ${previous.displayDateTime()}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "직전 측정 대비 " + if (latest.weightUnit() == WeightUnit.G)
                        (if (difference > 0) "+" else "") + "${difference}g" else formatWeightDifference(difference),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }

    PetPrimaryButton(
        label = "체중 기록",
        modifier = Modifier.fillMaxWidth(),
        onClick = onAddWeight,
    )
    PetAdoptionChecklistCard(
        petId = petId,
        checklist = checklist,
        onSave = onSaveChecklist,
        showAdoptionTasks = false,
    )
    Text("최근 체중 기록", style = MaterialTheme.typography.titleLarge)
    if (measured.isEmpty()) {
        PetEmptyState(
            title = "체중 기록이 없습니다",
            detail = "체중을 측정한 뒤 기록을 추가해 주세요.",
        )
    } else {
        measured.asReversed().take(5).forEach { record ->
            CareRecordRow(record, onClick = { onViewRecord(record.id) })
        }
    }
    Text(
        "체중의 이전 측정값과의 차이를 표시하며, 건강 진단이 아닙니다.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
