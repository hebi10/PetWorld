package com.haebi.petworld.ui.screens

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import com.haebi.petworld.data.*
import com.haebi.petworld.data.room.HealthEntryEntity
import com.haebi.petworld.ui.components.*
import com.haebi.petworld.ui.theme.PetSpacing

import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

@Composable
internal fun MedicationSection(
    retryRoutines: () -> Unit,
    pet: PetProfile, book: HealthState, routines: RoutineState, now: LocalDateTime,
    save: suspend (HealthChange) -> Result<Unit>,
    requested: String? = null, slot: String? = null, opened: () -> Unit = {},
) {
    val today = now.toLocalDate()
    var create by rememberSaveable { mutableStateOf(false) }
    val plans = remember(book.entries, today) {
        book.entries.filter { it.kind == MEDICINE }.sortedBy {
            val rx = it.prescription()
            rx.stopped.isNotBlank() || rx.end < today.toString()
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
        Text("처방과 투약", style = MaterialTheme.typography.titleLarge)
        PetPrimaryButton("처방 등록", { create = true }, Modifier.fillMaxWidth())
        if (plans.isEmpty()) Text("확인한 처방 방법과 시각을 입력하면 회차별로 투약 여부를 기록할 수 있어요.")
        plans.forEach { plan ->
            key(plan.id) {
                HorizontalDivider()
                PrescriptionDetails(pet, plan, book.entries, routines, now, save, retryRoutines,
                    plan.id == requested, slot, opened)
            }
        }
    }
    if (create) PrescriptionEditor(pet, book.entries, today, save) { create = false }
}

@Composable
private fun PrescriptionDetails(
    pet: PetProfile, plan: HealthEntryEntity, entries: List<HealthEntryEntity>,
    routines: RoutineState, now: LocalDateTime, save: suspend (HealthChange) -> Result<Unit>,
    retryRoutines: () -> Unit, requested: Boolean, slot: String?, opened: () -> Unit,
) {
    val rx = remember(plan) { plan.prescription() }
    val today = now.toLocalDate().toString()
    val stopped = rx.stopped.isNotEmpty()
    val ended = stopped || rx.end < today
    val reminder = routines.healthReminder { it.id.startsWith(plan.alarmPrefix()) }
    val history = remember(plan, entries, now) { doseHistory(plan, entries, now) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var expand by rememberSaveable { mutableStateOf(false) }
    var day by rememberSaveable { mutableStateOf(today.coerceIn(plan.date, rx.end)) }
    var filter by rememberSaveable { mutableStateOf(false) }
    var count by rememberSaveable { mutableIntStateOf(10) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var stop by rememberSaveable { mutableStateOf(false) }
    var showPlan by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(requested, slot) {
        if (requested) {
            val match = history.find { it.slot == slot }
            if (match != null && match.state == "미확인") selected = match.slot
            else showPlan = true
            opened()
        }
    }
    if (showPlan) AlertDialog(
        onDismissRequest = { showPlan = false },
        title = { Text("${pet.name} · ${plan.title}") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("${plan.date} ~ ${rx.end} · ${rx.times.joinToString()}")
            Text(rx.method)
            if (rx.stopped.isNotEmpty()) Text("처방 중단 · ${rx.stopped.replace('T', ' ')}")
            else Text("예정 시간이 지나면 투약 여부를 확인할 수 있어요.")
        } },
        confirmButton = { TextButton(onClick = { showPlan = false }) { Text("닫기") } },
    )
    Text(plan.title, style = MaterialTheme.typography.titleMedium)
    Text("${plan.date} ~ ${rx.end} · ${rx.times.joinToString()}")
    Text(rx.method)
    if (rx.owner.isNotBlank()) Text("담당  ${rx.owner}")
    entries.find { it.id == rx.visitId }?.let { Text("처방 진료  ${it.date} · ${it.title}") }
    when {
        stopped -> Text("중단  ${rx.stopped.replace('T', ' ')}")
        ended -> Text("기간 종료")
        else -> {
            Text(healthReminderLabel(reminder, routines.failed))
            Row {
                TextButton(onClick = { settings = true }) { Text("알림 설정") }
                TextButton(onClick = { stop = true }) { Text("처방 중단") }
            }
        }
    }
    val missed = history.filter { it.state == "미확인" }
    Text("총 ${history.size}회 · 실시 ${history.count { it.state == "실시" }} · 건너뜀 ${history.count { it.state == "건너뜀" }} · 미확인 ${missed.size}")
    if (missed.isNotEmpty()) Text("미확인은 입력되지 않은 회차예요. 실제 투약 여부를 확인해 주세요.")
    TextButton(onClick = { expand = !expand }) { Text(if (expand) "회차 접기" else "날짜별 내역과 미확인 보기") }
    if (expand) {
        PetSegmentedOptions(listOf(false, true), filter, { if (it) "미확인" else "날짜별" }) { filter = it }
        if (!filter) HealthDate("조회 날짜", day, { day = it })
    }
    val rows = when {
        !expand -> history.filter { it.slot.startsWith(today) }
        filter -> missed.asReversed().take(count)
        else -> history.filter { it.slot.startsWith(day) }
    }
    if (expand && rows.isEmpty()) Text("해당 회차가 없어요.")
    rows.forEach { dose ->
        val label = dose.slot.replace('T', ' ')
        if (dose.state == "미확인") {
            PetSecondaryButton("$label · 투약 여부 확인", { selected = dose.slot })
        } else {
            Text("$label · ${dose.state}", style = MaterialTheme.typography.titleSmall)
            dose.record?.let { event ->
                val detail = listOf(event.actual.replace('T', ' '), event.owner, event.note)
                    .filter { it.isNotBlank() }.joinToString(" · ")
                if (detail.isNotBlank()) Text(detail)
                TextButton(onClick = { selected = dose.slot }) { Text("기록 정정 · 이력 보기") }
            }
        }
    }
    if (expand && filter && missed.size > count) TextButton(onClick = { count += 10 }) { Text("미확인 더 보기") }
    selected?.let { slot ->
        val original = entries.find { it.kind == DOSE && it.id == doseKey(plan.id, slot) }
        DoseEditor(pet, plan, slot, original, save) { selected = null }
    }
    if (settings) {
        if (reminder == null) {
            HealthReminderUnavailableDialog(routines.failed, retryRoutines) { settings = false }
        } else {
            val enabledTimes = routines.rows.filter {
                it.id.startsWith(plan.alarmPrefix()) && it.confirmed && it.notify && !it.paused
            }.map { it.time }
            val allEnabled = enabledTimes.size == rx.times.size
            var choice by rememberSaveable { mutableStateOf<Boolean?>(null) }
            HealthDialog("투약 알림", { settings = false }, {
                val selected = choice
                if (selected == null) Result.success(Unit)
                else save(HealthChange(plan, plan, notify = selected))
            }) {
                Text("${plan.title} · ${rx.times.joinToString()}")
                Text("현재 켜진 시각 · " + enabledTimes.joinToString().ifBlank { "없음" })
                Text("변경하면 이 처방의 모든 시각에 적용돼요. 복원한 알림은 더보기에서 하나씩 켤 수 있어요.")
                HealthReminder(choice ?: allEnabled) { if (it || choice == true || allEnabled) choice = it }
                if (!allEnabled && enabledTimes.isNotEmpty()) {
                    TextButton(onClick = { choice = false }) { Text("모든 시각 끄기") }
                }
                choice?.let { Text(if (it) "전체 알림을 켭니다." else "전체 알림을 끕니다.") }
            }
        }
    }
    if (stop) AlertDialog(
        onDismissRequest = { stop = false },
        title = { Text("이 처방을 중단할까요?") },
        text = { Text("기존 기록을 유지하고 앞으로의 시각과 알림을 종료합니다. 다시 시작할 때는 새 처방을 등록해 주세요.") },
        confirmButton = {
            val scope = rememberCoroutineScope()
            var saving by remember { mutableStateOf(false) }
            var failed by remember { mutableStateOf(false) }
            TextButton(enabled = !saving, onClick = {
                saving = true
                scope.launch {
                    val end = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES).toString()
                    val updated = rx.copy(stopped = end).row(pet.id, plan.title, plan.date, plan)
                    failed = save(HealthChange(updated, plan)).isFailure
                    saving = false
                    if (!failed) stop = false
                }
            }) { Text(if (failed) "중단 다시 시도" else "중단") }
        },
        dismissButton = { TextButton(onClick = { stop = false }) { Text("취소") } },
    )
}
