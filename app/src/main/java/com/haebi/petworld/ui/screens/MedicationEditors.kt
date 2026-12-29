package com.haebi.petworld.ui.screens

import com.haebi.petworld.data.dose
import com.haebi.petworld.data.corrections
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.haebi.petworld.data.HealthChange
import com.haebi.petworld.data.PetProfile
import com.haebi.petworld.data.Prescription
import com.haebi.petworld.data.VISIT
import com.haebi.petworld.data.doseRow
import com.haebi.petworld.data.prescription
import com.haebi.petworld.data.room.HealthEntryEntity
import com.haebi.petworld.ui.components.PetFormOptions
import com.haebi.petworld.ui.components.PetSecondaryButton
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

@Composable
internal fun PrescriptionEditor(
    pet: PetProfile,
    entries: List<HealthEntryEntity>,
    today: LocalDate,
    save: suspend (HealthChange) -> Result<Unit>,
    close: () -> Unit,
) {
    key(pet.id) {
        var name by rememberSaveable { mutableStateOf("") }
        var method by rememberSaveable { mutableStateOf("") }
        var start by rememberSaveable { mutableStateOf(today.toString()) }
        var end by rememberSaveable { mutableStateOf("") }
        var times by rememberSaveable { mutableStateOf(arrayListOf("")) }
        var owner by rememberSaveable { mutableStateOf("") }
        var visitId by rememberSaveable { mutableStateOf("") }
        var notify by rememberSaveable { mutableStateOf(false) }
        val visits = remember(pet.id, entries, today, start) {
            val cutoff = minOf(start, today.toString())
            entries.filter { it.petId == pet.id && it.kind == VISIT && it.date <= cutoff }
                .sortedByDescending { it.date }
        }
        val days = if (end.isBlank()) 0L
            else ChronoUnit.DAYS.between(LocalDate.parse(start), LocalDate.parse(end)) + 1
        val chosenTimes = times.filter { it.isNotEmpty() }
        val duplicate = chosenTimes.distinct().size != chosenTimes.size
        HealthDialog("${pet.name}의 처방 등록", close, onSave = {
            if (name.isBlank()) throw HealthInputError("약 이름을 입력해 주세요.")
            if (method.isBlank()) throw HealthInputError("병원에서 확인한 투약 방법을 입력해 주세요.")
            if (end.isEmpty()) throw HealthInputError("처방받은 종료일을 선택해 주세요.")
            if (days !in 1L..366L) throw HealthInputError("시작일과 종료일을 포함해 1~366일로 설정해 주세요.")
            if (chosenTimes.size != times.size || chosenTimes.size !in 1..8) {
                throw HealthInputError("시각을 모두 선택하거나 빈 항목을 빼 주세요.")
            }
            if (duplicate) throw HealthInputError("같은 시각은 한 번만 등록할 수 있어요.")
            if (visitId.isNotBlank() && visits.none { it.id == visitId }) {
                throw HealthInputError("투약 시작일까지의 진료를 다시 선택하거나 연결을 해제해 주세요.")
            }
            val prescription = Prescription(
                method = method.trim(), end = end, times = chosenTimes.sorted(),
                owner = owner.trim(), visitId = visitId,
            )
            save(HealthChange(prescription.row(pet.id, name.trim(), start), notify = notify))
        }) {
            Text("처방받은 방법과 기간을 그대로 입력해 주세요.")
            HealthText("약 이름", name, { name = it }, 80)
            HealthText("병원에서 확인한 투약 방법", method, { method = it }, 1000, true)
            HealthDate("시작일", start, { start = it })
            HealthDate("종료일", end, { end = it })
            if (end.isNotEmpty() && days !in 1L..366L) {
                Text("종료일은 시작일부터 최대 366일 이내로 선택해 주세요.",
                    color = MaterialTheme.colorScheme.error)
            }
            HorizontalDivider()
            Text("매일 투약할 시각", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            times.forEachIndexed { index, time ->
                HealthTime("${index + 1}번째 시각", time) { selected ->
                    if (index in times.indices) times = ArrayList(times).apply { this[index] = selected }
                }
                if (times.size > 1) {
                    TextButton(onClick = {
                        if (times.size > 1 && index in times.indices) times = ArrayList(times).apply { removeAt(index) }
                    }) {
                        Text("${index + 1}번째 시각 빼기")
                    }
                }
            }
            if (duplicate) Text("같은 시각이 두 번 들어 있어요.", color = MaterialTheme.colorScheme.error)
            if (times.size < 8) {
                PetSecondaryButton("시각 추가", { times = ArrayList(times).apply { add("") } },
                    Modifier.fillMaxWidth(), enabled = chosenTimes.size == times.size)
            }
            if (days in 1L..366L && !duplicate && chosenTimes.size == times.size) {
                Text("총 ${days * times.size}회 · ${days}일 동안 매일 ${times.size}회",
                    style = MaterialTheme.typography.titleSmall)
                Text(chosenTimes.sorted().joinToString(" · "))
            }
            HealthReminder(notify) { notify = it }
            if (notify) Text("이미 지난 시각에는 알림을 보내지 않아요.")
            HealthText("담당자 (선택)", owner, { owner = it }, 60)
            PrescriptionVisitPicker(visits, visitId) { visitId = it }
        }
    }
}

@Composable
private fun PrescriptionVisitPicker(
    visits: List<HealthEntryEntity>,
    visitId: String,
    change: (String) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var limit by rememberSaveable { mutableIntStateOf(6) }
    val selected = visits.firstOrNull { it.id == visitId }
    if (visitId.isNotEmpty()) {
        if (selected == null) {
            Text("연결한 진료의 날짜를 다시 확인해 주세요.", color = MaterialTheme.colorScheme.error)
        } else {
            Text("연결한 진료 · ${selected.date} · ${selected.title}")
        }
        TextButton(onClick = { change("") }) { Text("진료 연결 해제") }
    }
    if (visits.isEmpty()) return
    PetSecondaryButton(if (expanded) "진료 목록 접기" else "관련 진료 연결 (선택)",
        { expanded = !expanded }, Modifier.fillMaxWidth())
    if (!expanded) return
    val matches = remember(visits, query) {
        visits.filter { "${it.date} ${it.title}".contains(query.trim(), ignoreCase = true) }
    }
    HealthText("진료 날짜 또는 제목 검색", query, { query = it; limit = 6 })
    if (matches.isEmpty()) Text("검색한 진료 기록이 없어요.")
    matches.take(limit).forEach { visit ->
        TextButton(onClick = { change(visit.id); expanded = false }) {
            Text("${visit.date} · ${visit.title}")
        }
    }
    if (matches.size > limit) TextButton(onClick = { limit += 6 }) { Text("이전 진료 더 보기") }
}

@Composable
internal fun DoseEditor(
    pet: PetProfile,
    plan: HealthEntryEntity,
    slot: String,
    original: HealthEntryEntity?,
    save: suspend (HealthChange) -> Result<Unit>,
    close: () -> Unit,
) {
    if (plan.petId != pet.id) {
        LaunchedEffect(pet.id, plan.id) { close() }
        return
    }
    key(pet.id, plan.id, slot) {
        val prescription = remember(plan) { plan.prescription() }
        val old = original?.dose()
        val previousTime = old?.actual?.takeIf { it.isNotBlank() }
        var status by rememberSaveable { mutableStateOf(old?.status) }
        var day by rememberSaveable { mutableStateOf(previousTime?.take(10) ?: slot.take(10)) }
        var time by rememberSaveable { mutableStateOf(previousTime?.takeLast(5).orEmpty()) }
        var owner by rememberSaveable { mutableStateOf(old?.owner ?: prescription.owner) }
        var note by rememberSaveable { mutableStateOf(old?.note.orEmpty()) }
        var reason by rememberSaveable { mutableStateOf("") }
        var checkedDay by rememberSaveable(day, status) { mutableStateOf(false) }
        val heading = if (old == null) "투약 확인" else "투약 기록 정정"
        HealthDialog("${pet.name}의 $heading", close, onSave = {
            val result = status ?: throw HealthInputError("실시 여부를 직접 선택해 주세요.")
            val actual = if (result == "실시") {
                if (time.isBlank()) throw HealthInputError("실제 투약한 시각을 선택해 주세요.")
                if (day != slot.take(10) && !checkedDay) throw HealthInputError("실제 투약일이 다른지 확인해 주세요.")
                val at = LocalDateTime.parse("${day}T$time")
                if (at > LocalDateTime.now()) throw HealthInputError("실제 투약 시각은 현재까지 선택할 수 있어요.")
                at.toString()
            } else ""
            val row = doseRow(plan, slot, result, actual, owner.trim(), note.trim())
            if (original != null) {
                if (reason.isBlank()) throw HealthInputError("정정 사유를 입력해 주세요.")
                if (row.dose() == old) throw HealthInputError("바꿀 내용을 입력해 주세요.")
            }
            save(HealthChange(row, original, correctionReason = reason.trim().takeIf { original != null }))
        }) {
            Text(plan.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text("예정 일시 · ${slot.replace('T', ' ')}", style = MaterialTheme.typography.titleMedium)
            Text(prescription.method)
            PetFormOptions("이번 회차", listOf("실시", "건너뜀"), status, { it }) { status = it }
            when (status) {
                "실시" -> {
                    HealthDate("실제 투약일", day, { day = it })
                    HealthTime("실제 투약 시각", time) { time = it }
                    TextButton(onClick = {
                        val now = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES)
                        day = now.toLocalDate().toString()
                        time = now.toLocalTime().toString()
                    }) { Text("지금 날짜와 시각 입력") }
                    if (day != slot.take(10)) {
                        PetSecondaryButton(if (checkedDay) "실제 날짜 확인함 · $day" else "예정일과 다른 $day 확인하기",
                            { checkedDay = !checkedDay }, Modifier.fillMaxWidth())
                    }
                }
                "건너뜀" -> Text("이번 회차만 건너뜀으로 기록해요.")
                else -> Text("투약 여부가 확실하지 않으면 취소해 미확인으로 남겨 두세요.")
            }
            HealthText("담당자 (선택)", owner, { owner = it }, 60)
            HealthText("메모 (선택)", note, { note = it }, 500, true)
            if (original != null) {
                HealthText("정정 사유 (필수)", reason, { reason = it }, 200)
                Text("기존 내용과 사유를 남기고 이 회차만 정정해요.")
                original.corrections().asReversed().forEach { item ->
                    val before = item.before
                    Text("정정 전 · " + listOf(before.status, before.actual.replace('T', ' '),
                        before.owner, before.note).filter { it.isNotBlank() }.joinToString(" · "))
                    Text("${item.changedAt.take(16).replace('T', ' ')} · ${item.reason}")
                }
            }
        }
    }
}
