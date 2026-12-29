package com.haebi.petworld.ui.screens

import com.haebi.petworld.data.LabReading
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.haebi.petworld.data.CareType
import com.haebi.petworld.data.HealthChange
import com.haebi.petworld.data.PetPhotoStore
import com.haebi.petworld.data.PetProfile
import com.haebi.petworld.data.SYMPTOM
import com.haebi.petworld.data.VISIT
import com.haebi.petworld.data.Visit
import com.haebi.petworld.data.displayValue
import com.haebi.petworld.data.localDate
import com.haebi.petworld.data.room.CareEntity
import com.haebi.petworld.data.room.HealthEntryEntity
import com.haebi.petworld.data.visit
import com.haebi.petworld.ui.components.PetFormOptions
import com.haebi.petworld.ui.components.PetSecondaryButton
import com.haebi.petworld.ui.theme.PetSpacing
import java.time.LocalDate

private data class VisitChoice(val id: String, val date: String, val label: String)

// A previous visit must not lead back to the record being edited, including same-day visits.
private fun visitChoices(entries: List<HealthEntryEntity>, petId: String, editing: String?): List<VisitChoice> {
    val owned = entries.filter { it.petId == petId && (it.kind == SYMPTOM || it.kind == VISIT) }
    val excluded = mutableSetOf<String>()
    if (editing != null) {
        val dependents = mutableMapOf<String, MutableList<String>>()
        owned.filter { it.kind == VISIT }.forEach { row ->
            row.visit().links.forEach { id -> dependents.getOrPut(id) { mutableListOf() }.add(row.id) }
        }
        val queue = ArrayDeque<String>()
        queue.addLast(editing)
        while (queue.isNotEmpty()) {
            val id = queue.removeFirst()
            if (excluded.add(id)) dependents[id]?.forEach { queue.addLast(it) }
        }
    }
    return owned.asSequence().filter { it.id !in excluded }.sortedByDescending { it.date }.map {
        val type = if (it.kind == SYMPTOM) "증상" else "진료"
        VisitChoice(it.id, it.date, "${it.date} · $type · ${it.title}")
    }.toList()
}

@Composable
internal fun VisitEditor(
    pet: PetProfile,
    old: HealthEntryEntity?,
    entries: List<HealthEntryEntity>,
    records: List<CareEntity>,
    today: LocalDate,
    store: PetPhotoStore,
    armed: Boolean,
    save: suspend (HealthChange) -> Result<Unit>,
    close: () -> Unit,
) {
    if (old != null && (old.petId != pet.id || old.kind != VISIT)) {
        LaunchedEffect(pet.id, old.id) { close() }
        return
    }
    key(pet.id, old?.id) {
        // Keep the version that the user opened for the repository's conflict check.
        val original = remember { old }
        val start = remember { original?.visit() }
        var title by rememberSaveable { mutableStateOf(original?.title.orEmpty()) }
        var date by rememberSaveable { mutableStateOf(original?.date ?: today.toString()) }
        var category by rememberSaveable { mutableStateOf(start?.category ?: "진료") }
        var clinic by rememberSaveable { mutableStateOf(start?.clinic.orEmpty()) }
        var reason by rememberSaveable { mutableStateOf(start?.reason.orEmpty()) }
        var assessment by rememberSaveable { mutableStateOf(start?.assessment.orEmpty()) }
        var subject by rememberSaveable { mutableStateOf(start?.subject.orEmpty()) }
        val subjects = remember(entries, pet.id) {
            entries.filter { it.petId == pet.id && it.kind == VISIT }.map { it.visit().subject }
                .filter { it.isNotBlank() }.distinct()
        }
        var readings by rememberSaveable {
            mutableStateOf(ArrayList(start?.readings.orEmpty().flatMap { listOf(it.date, it.name, it.value, it.unit) }))
        }
        var tests by rememberSaveable { mutableStateOf(start?.tests.orEmpty()) }
        var prescription by rememberSaveable { mutableStateOf(start?.prescription.orEmpty()) }
        var status by rememberSaveable { mutableStateOf(start?.status ?: "진행 중") }
        var followUp by rememberSaveable { mutableStateOf(start?.followUp.orEmpty()) }
        var time by rememberSaveable { mutableStateOf(start?.time?.ifBlank { null } ?: "09:00") }
        var notify by rememberSaveable { mutableStateOf(armed) }
        var reminderEdited by rememberSaveable { mutableStateOf(false) }
        var image by rememberSaveable { mutableStateOf<String?>(null) }
        var links by rememberSaveable { mutableStateOf(ArrayList(start?.links.orEmpty())) }
        var careIds by rememberSaveable { mutableStateOf(ArrayList(start?.careIds.orEmpty())) }
        val choices = remember(entries, pet.id, original?.id) { visitChoices(entries, pet.id, original?.id) }
        val care = remember(records, pet.id) {
            records.asSequence().filter { it.petId == pet.id }.sortedByDescending { it.occurredAt }.map {
                val label = "${it.displayDateTime()} · ${CareType.valueOf(it.type).label} · ${it.displayValue()}"
                VisitChoice(it.id, it.localDate().toString(), label)
            }.toList()
        }
        val cutoff = minOf(date, today.toString())
        val invalid = remember(choices, care, links, careIds, cutoff) {
            choices.any { it.id in links && it.date > cutoff } ||
                care.any { it.id in careIds && it.date > cutoff }
        }
        HealthDialog("${pet.name}의 진료 기록", close, onSave = {
            if (title.isBlank()) throw HealthInputError("진료 내용을 구분할 제목을 입력해 주세요.")
            if (date > today.toString()) throw HealthInputError("방문일은 오늘까지 선택해 주세요.")
            if (invalid) throw HealthInputError("방문일보다 늦은 기록의 연결을 해제하거나 방문일을 확인해 주세요.")
            if (followUp.isNotEmpty() && followUp <= date) {
                throw HealthInputError("재진 예정일은 방문일 다음 날부터 선택해 주세요.")
            }
            val results = readings.chunked(4).mapIndexed { index, fields ->
                if (fields[0] > today.toString()) throw HealthInputError("검사일은 오늘까지 선택해 주세요.")
                runCatching { LabReading(fields[0], fields[1].trim(), fields[2].trim(), fields[3].trim()) }
                    .getOrElse { throw HealthInputError("검사 ${index + 1}의 항목·숫자·단위를 확인해 주세요. 문자 결과는 원문에 남겨 주세요.") }
            }
            val visit = Visit(
                clinic = clinic.trim(), reason = reason.trim(), assessment = assessment.trim(),
                tests = tests.trim(), prescription = prescription.trim(), status = status,
                followUp = followUp, time = time, links = links.toList(), careIds = careIds.toList(),
                category = category, subject = subject.trim(), readings = results,
            )
            val row = visit.row(pet.id, title.trim(), date, original)
            save(HealthChange(row, original, imageUri = image, notify = followUp.isNotBlank() && notify,
                reminderEdited = reminderEdited))
        }) {
            PetFormOptions("유형", listOf("진료", "검진", "수술", "알레르기", "약물 반응"),
                category, { it }) { category = it }
            HealthText("기록 제목", title, { title = it }, 80)
            HealthDate("방문일", date, { date = it })
            HealthText("병원 이름 (선택)", clinic, { clinic = it }, 80)
            Text("보호자 관찰", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            HealthText("방문 이유와 경과 (선택)", reason, { reason = it }, 1000, true)
            Text("방문일까지의 기록을 여러 건 연결할 수 있어요.", style = MaterialTheme.typography.bodyMedium)
            if (invalid) Text("방문일 이후에 남긴 기록이 연결돼 있어요.", color = MaterialTheme.colorScheme.error)
            VisitLinks("증상과 이전 진료", choices, cutoff, links) { links = it }
            VisitLinks("생활 기록", care, cutoff, careIds) { careIds = it }

            HorizontalDivider()
            Text("병원에서 확인한 내용", Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium)
            Text("병명이 정해지지 않았어도 저장할 수 있어요.", style = MaterialTheme.typography.bodyMedium)
            HealthText("진단 또는 설명 (선택)", assessment, { assessment = it }, 1000, true)
            HealthText("확인한 질환 또는 관리 주제 (선택)", subject, { subject = it }, 60)
            subjects.filter { it != subject && it.contains(subject.trim(), ignoreCase = true) }.take(4).forEach { name ->
                TextButton(onClick = { subject = name }) { Text("이어서 관리 · $name") }
            }
            HealthText("검사 결과 원문 (선택)", tests, { tests = it }, 1000, true)
            readings.chunked(4).forEachIndexed { index, fields ->
                val offset = index * 4
                fun editField(field: Int, value: String) {
                    readings = ArrayList(readings).apply { set(offset + field, value) }
                }
                HorizontalDivider()
                Text("수치 검사 ${index + 1}", style = MaterialTheme.typography.titleMedium)
                HealthDate("검사일", fields[0], { editField(0, it) })
                HealthText("검사 항목", fields[1], { editField(1, it) }, 48)
                HealthText("측정값", fields[2], { editField(2, it) }, 24)
                HealthText("단위", fields[3], { editField(3, it) }, 24)
                TextButton(onClick = {
                    readings = ArrayList(readings).apply { subList(offset, offset + 4).clear() }
                }) { Text("검사 ${index + 1} 입력 취소") }
            }
            if (readings.size < 120) TextButton(onClick = {
                readings = ArrayList(readings).apply { addAll(listOf(date, "", "", "")) }
            }) { Text("비교할 검사 수치 추가") }
            HealthText("처방과 주의사항 (선택)", prescription, { prescription = it }, 1000, true)
            HealthPhoto(store, original?.photoFile, image) { image = it }

            HorizontalDivider()
            PetFormOptions("현재 상태", listOf("진행 중", "경과 관찰", "종료"), status, { it }) { status = it }
            HealthDate("재진 예정일", followUp, {
                followUp = it
                if (it.isBlank()) notify = false
            }, optional = true)
            if (followUp.isNotBlank()) {
                HealthTime("재진 시각", time) { time = it }
                HealthReminder(notify) {
                    if (notify != it) reminderEdited = true
                    notify = it
                }
                if (followUp < today.toString()) Text("지난 일정에는 알림을 보내지 않아요.")
            }
        }
    }
}

private const val VISIT_PAGE_SIZE = 6

@Composable
private fun VisitLinks(
    label: String,
    choices: List<VisitChoice>,
    cutoff: String,
    selection: ArrayList<String>,
    onChange: (ArrayList<String>) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var onlySelected by rememberSaveable { mutableStateOf(false) }
    PetSecondaryButton("$label · ${selection.size}건 연결" + if (open) " 접기" else " 보기",
        { open = !open }, Modifier.fillMaxWidth())
    if (!open) return
    val found = remember(choices, selection, cutoff, query, onlySelected) {
        val selected = selection.toSet()
        choices.filter {
            (it.date <= cutoff || it.id in selected) && (!onlySelected || it.id in selected) &&
                it.label.contains(query.trim(), ignoreCase = true)
        }
    }
    val missing = remember(choices, selection) { selection.toSet() - choices.map { it.id }.toSet() }
    if (missing.isNotEmpty()) {
        Text("현재 목록에 없는 기존 연결 ${missing.size}건도 그대로 보관해요.")
    }
    HealthText("$label 검색", query, { query = it; page = 0 })
    TextButton(onClick = { onlySelected = !onlySelected; page = 0 }) {
        Text(if (onlySelected) "전체 보기" else "연결한 기록만 보기")
    }
    if (selection.size >= 100) Text("최대 100건까지 연결할 수 있어요.")
    val last = (found.size - 1).coerceAtLeast(0) / VISIT_PAGE_SIZE
    val current = page.coerceAtMost(last)
    if (found.isEmpty()) Text("표시할 기록이 없어요.")
    found.asSequence().drop(current * VISIT_PAGE_SIZE).take(VISIT_PAGE_SIZE).toList().forEach { choice ->
        val checked = choice.id in selection
        val enabled = checked || (selection.size < 100 && choice.date <= cutoff)
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = PetSpacing.minTouchTarget)
                .toggleable(checked, enabled = enabled, role = Role.Checkbox) { include ->
                    onChange(ArrayList(selection).apply { if (include) add(choice.id) else remove(choice.id) })
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
        ) {
            Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
            Text(if (choice.date > cutoff) "방문일 이후 · ${choice.label}" else choice.label,
                style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (last > 0) {
        Text("${current + 1} / ${last + 1} 페이지 · ${found.size}건")
        if (current > 0) TextButton(onClick = { page = current - 1 }) { Text("이전 기록 목록") }
        if (current < last) TextButton(onClick = { page = current + 1 }) { Text("다음 기록 목록") }
    }
}
