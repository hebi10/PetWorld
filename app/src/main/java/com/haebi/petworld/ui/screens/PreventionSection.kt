package com.haebi.petworld.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import com.haebi.petworld.data.*
import com.haebi.petworld.data.room.CareEntity
import com.haebi.petworld.data.room.HealthEntryEntity
import com.haebi.petworld.ui.components.*
import com.haebi.petworld.ui.theme.PetSpacing
import java.time.LocalDate

internal enum class HealthTopic(val label: String) {
    GROWTH("성장"), PREVENTION_BOOK("예방수첩"), CLINIC("증상·진료"), MEDS("투약"), REPORT("진료 요약"),
}

@Composable
internal fun PreventionSection(
    retryRoutines: () -> Unit,
    pet: PetProfile, book: HealthState, routines: RoutineState, today: LocalDate,
    store: PetPhotoStore, records: List<CareEntity>, save: suspend (HealthChange) -> Result<Unit>,
    requested: String? = null, opened: () -> Unit = {},
) {
    var linkId by rememberSaveable { mutableStateOf<String?>(null) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(requested) {
        if (requested != null) {
            editId = requested
            opened()
        }
    }
    var limit by rememberSaveable { mutableIntStateOf(12) }
    val legacy = pet.adoptionChecklist.nextVaccinationDate?.toString()
    val list = remember(book.entries) {
        val (plans, history) = book.entries.filter { it.kind == PREVENTION }
            .partition { it.prevention().status == "예정" }
        plans.sortedBy { it.date } + history.sortedByDescending { it.date }
    }
    val following = remember(list) { list.groupBy { it.prevention().previousId } }
    Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
        Text("예방수첩", style = MaterialTheme.typography.titleLarge)
        Text("병원에서 확인한 날짜를 입력해 주세요. 지난 기록만 남길 수도 있어요.")
        PetPrimaryButton("접종·검진·구충 추가", { editId = "new" }, Modifier.fillMaxWidth())
        if (legacy != null) {
            Text("기존 접종 예정 · $legacy · 종류 미상")
            PetSecondaryButton("예방수첩으로 옮기기", { editId = "legacy" })
        }
        list.take(limit).forEach { item ->
            val event = item.prevention()
            val pending = event.status == "예정"
            val status = if (pending && item.date < today.toString()) "실시 여부 확인" else event.status
            HorizontalDivider()
            Text("${event.category} · ${item.title} ${event.dose}".trim(), style = MaterialTheme.typography.titleMedium)
            Text("$status  ${item.date}" + if (pending) "  ${event.time}" else "")
            if (pending) {
                val reminder = routines.healthReminder { it.id == item.alarmPrefix() + "0" }
                Text(healthReminderLabel(reminder, routines.failed))
            }
            if (event.status == "실시") {
                if (following[item.id].orEmpty().none { it.prevention().status != "취소" }) {
                    TextButton(onClick = { linkId = item.id }) { Text("다음 차수 연결") }
                }
                val measures = records.filter { it.petId == pet.id && it.weightGrams != null &&
                    it.localDate().toString() == item.date }
                if (measures.isNotEmpty()) Text("같은 날 체중  " + measures.joinToString { it.displayValue() })
            }
            if (event.scheduled.isNotEmpty() && event.scheduled != item.date) Text("처음 예정일  ${event.scheduled}")
            if (event.clinic.isNotBlank()) Text(event.clinic)
            following[item.id].orEmpty().forEach { linked ->
                Text("다음 기록  ${linked.date} · ${linked.title} ${linked.prevention().dose} · ${linked.prevention().status}")
            }
            if (event.memo.isNotBlank()) Text(event.memo)
            TextButton(onClick = { editId = item.id }) {
                Text((if (pending) "실시 기록 · 일정 변경" else "기록 보기 및 수정") +
                    if (item.photoFile != null) " · 증빙 사진" else "")
            }
        }
        if (list.size > limit) TextButton(onClick = { limit += 12 }) { Text("이전 내역 더 보기") }
    }
    linkId?.let { id ->
        list.find { it.id == id }?.let { parent ->
            key(parent.id) { NextPrevention(pet, parent, list, save) { linkId = null } }
        }
    }
    editId?.let { id ->
        val old = list.find { it.id == id }
        val transfer = legacy.takeIf { id == "legacy" }
        if (id == "new" || old != null || transfer != null) key(id) {
            val alarmId = when {
                transfer != null -> vaccineId(pet.id)
                old != null && old.prevention().status == "예정" -> old.alarmPrefix() + "0"
                else -> null
            }
            val reminder = if (alarmId == null) HealthReminderState()
                else routines.healthReminder { it.id == alarmId }
            if (reminder == null) {
                HealthReminderUnavailableDialog(routines.failed, retryRoutines) { editId = null }
            } else {
                PreventionEditor(pet, old, transfer, today, reminder.enabled, reminder.time, store,
                    save, { editId = null })
            }
        }
    }
}

@Composable
private fun NextPrevention(
    pet: PetProfile, parent: HealthEntryEntity, rows: List<HealthEntryEntity>,
    save: suspend (HealthChange) -> Result<Unit>, close: () -> Unit,
) {
    val initial = remember { parent }
    val event = remember { initial.prevention() }
    val choices = remember(rows) { rows.filter { it.canFollow(initial) } }
    var existingId by rememberSaveable { mutableStateOf<String?>(null) }
    var day by rememberSaveable { mutableStateOf("") }
    var time by rememberSaveable { mutableStateOf(event.time) }
    var dose by rememberSaveable { mutableStateOf("") }
    var notify by rememberSaveable { mutableStateOf(false) }
    HealthDialog("${pet.name}의 다음 차수 연결", close, onSave = {
        if (existingId == null) {
            if (day <= initial.date) throw HealthInputError("실시일 이후의 예정일을 선택해 주세요.")
            val next = Prevention(event.category, dose.trim(), event.clinic, "", "예정", time,
                previousId = initial.id).row(pet.id, initial.title, day)
            save(HealthChange(next, notify = notify, linkFrom = initial))
        } else {
            val selected = choices.find { it.id == existingId }
                ?: throw HealthInputError("예약이 바뀌었어요. 다시 선택해 주세요.")
            save(HealthChange(selected.linkAfter(initial), selected, linkFrom = initial))
        }
    }) {
        Text("${initial.date} 실시 · ${initial.title} ${event.dose}")
        if (choices.isNotEmpty()) {
            Text("저장된 예약을 선택하면 날짜와 알림은 그대로 유지돼요.")
            choices.forEach { item ->
                val value = item.prevention()
                FilterChip(selected = item.id == existingId, onClick = { existingId = item.id },
                    label = { Text("${item.date} ${value.time} · ${item.title} ${value.dose} · ${value.clinic}".trimEnd(' ', '·')) })
            }
            FilterChip(selected = existingId == null, onClick = { existingId = null }, label = { Text("새 일정 만들기") })
        }
        if (existingId == null) {
            HealthDate("다음 예정일", day, { day = it })
            HealthText("다음 차수 (선택)", dose, { dose = it }, 20)
            HealthTime("예정 시각", time) { time = it }
            HealthReminder(notify) { notify = it }
        }
    }
}

@Composable
internal fun PreventionEditor(
    pet: PetProfile, old: HealthEntryEntity?, legacy: String?, today: LocalDate,
    armed: Boolean, alarmTime: String?, store: PetPhotoStore,
    save: suspend (HealthChange) -> Result<Unit>, close: () -> Unit,
    past: Boolean = false,
) {
    val start = old?.prevention()
    val originalDay = old?.date ?: legacy ?: today.toString()
    var status by rememberSaveable { mutableStateOf(start?.status ?: if (past) "실시" else "예정") }
    var type by rememberSaveable { mutableStateOf(start?.category ?: "접종") }
    var title by rememberSaveable { mutableStateOf(old?.title.orEmpty()) }
    var day by rememberSaveable { mutableStateOf(if (past) "" else originalDay) }
    var dose by rememberSaveable { mutableStateOf(start?.dose.orEmpty()) }
    var clinic by rememberSaveable { mutableStateOf(start?.clinic.orEmpty()) }
    var memo by rememberSaveable { mutableStateOf(start?.memo.orEmpty()) }
    var next by rememberSaveable { mutableStateOf("") }
    var nextDose by rememberSaveable { mutableStateOf("") }
    var time by rememberSaveable { mutableStateOf(start?.time ?: alarmTime ?: "09:00") }
    var notify by rememberSaveable { mutableStateOf(armed) }
    var reminderEdited by rememberSaveable { mutableStateOf(false) }
    var image by rememberSaveable { mutableStateOf<String?>(null) }
    val done = status == "실시"
    val planned = status == "예정"
    val addingNext = done && next.isNotEmpty() && start?.status != "실시"
    HealthDialog("${pet.name}의 예방 기록", close, onSave = {
        if (title.isBlank()) throw HealthInputError("항목 이름을 입력해 주세요.")
        if (day.isEmpty()) throw HealthInputError("확인한 접종일을 선택해 주세요.")
        if (done && day > today.toString()) throw HealthInputError("실시일은 오늘까지 선택해 주세요.")
        if (addingNext && next <= day) throw HealthInputError("다음 예정일은 실시일 이후로 선택해 주세요.")
        val scheduled = start?.scheduled?.ifBlank { null } ?:
            originalDay.takeIf { start?.status == "예정" || legacy != null }.orEmpty()
        val entry = Prevention(type, dose.trim(), clinic.trim(), memo.trim(), status, time, scheduled, start?.previousId.orEmpty())
        val row = entry.row(pet.id, title, day, old)
        val followUp = if (addingNext) Prevention(type, nextDose.trim(), clinic.trim(), "", "예정", time, previousId = row.id)
            .row(pet.id, title, next) else null
        save(HealthChange(row, old, image,
            notify && (planned || addingNext), followUp, legacy, reminderEdited = reminderEdited))
    }) {
        if (legacy != null) Text("저장하면 기존 예정일을 이 수첩에서 관리합니다. 돌봄 완료 내역은 유지돼요.")
        PetFormOptions("유형", listOf("접종", "검진", "구충"), type, { it }) { type = it }
        val options = when {
            past || start?.status == "실시" -> listOf("실시")
            start == null && legacy == null -> listOf("예정", "실시")
            else -> listOf("예정", "실시", "취소")
        }
        PetFormOptions("상태", options, status, { it }) {
            status = it
            if (it == "실시" && day > today.toString()) day = today.toString()
        }
        HealthText("항목 이름", title, { title = it }, 80)
        HealthText("차수 (선택)", dose, { dose = it }, 20)
        HealthDate(if (done) "실시일" else "예정일", day, { day = it })
        HealthText("병원 (선택)", clinic, { clinic = it }, 80)
        HealthText("관찰 메모 (선택)", memo, { memo = it }, 1000, true)
        HealthPhoto(store, old?.photoFile, image) { image = it }
        if (done && start?.status != "실시") {
            HealthDate("다음 예정일", next, { next = it }, true)
            if (addingNext) HealthText("다음 차수 (선택)", nextDose, { nextDose = it }, 20)
        }
        if (planned || addingNext) {
            HealthTime("예정 시각", time) { time = it }
            HealthReminder(notify) {
                if (notify != it) reminderEdited = true
                notify = it
            }
            if (day != originalDay && planned) Text("이전 일정의 알림은 새 날짜 설정으로 바뀝니다.")
            if ((if (addingNext) next else day) < today.toString()) Text("지난 일정은 알림을 보내지 않아요.")
        }
    }
}
