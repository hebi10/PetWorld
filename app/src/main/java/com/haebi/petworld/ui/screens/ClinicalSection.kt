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

import java.time.LocalTime
import java.time.temporal.ChronoUnit

@Composable
internal fun ClinicalSection(
    retryRoutines: () -> Unit,
    pet: PetProfile, book: HealthState, routines: RoutineState, records: List<CareEntity>,
    today: LocalDate, store: PetPhotoStore, save: suspend (HealthChange) -> Result<Unit>,
    openSymptom: Boolean, consumed: () -> Unit,
    requested: String? = null, opened: () -> Unit = {},
) {
    var editor by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(requested) {
        if (requested != null) {
            editor = requested
            opened()
        }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var limit by rememberSaveable(query) { mutableIntStateOf(10) }
    LaunchedEffect(openSymptom) {
        if (openSymptom) {
            editor = "newSymptom"
            consumed()
        }
    }
    val rows = remember(book.entries) { book.entries.filter { it.kind == SYMPTOM || it.kind == VISIT } }
    val byId = remember(rows) { rows.associateBy { it.id } }
    val byCare = remember(records, pet.id) { records.filter { it.petId == pet.id }.associateBy { it.id } }
    val matches = remember(rows, query) {
        val term = query.trim()
        rows.filter { it.title.contains(term, true) || it.detail.contains(term, true) || it.date.contains(term) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
        Text("증상과 진료", style = MaterialTheme.typography.titleLarge)
        PetPrimaryButton("증상 기록", { editor = "newSymptom" }, Modifier.fillMaxWidth())
        PetSecondaryButton("진료·검사 기록", { editor = "newVisit" }, Modifier.fillMaxWidth())
        if (rows.isEmpty()) Text("평소와 다른 점이 보이면 관찰한 내용만 남겨도 돼요. 진료를 받은 뒤 관련 기록을 묶을 수 있어요.")
        else HealthText("증상·병원·날짜 찾기", query, { query = it })
        if (matches.isEmpty() && rows.isNotEmpty()) Text("검색어에 맞는 기록이 없어요.")
        matches.take(limit).forEach { row ->
            HorizontalDivider()
            if (row.kind == SYMPTOM) {
                val symptom = row.symptom()
                Text("관찰 · ${row.date} ${symptom.time}", style = MaterialTheme.typography.labelLarge)
                Text(row.title, style = MaterialTheme.typography.titleMedium)
                val more = listOf(symptom.duration, symptom.frequency, symptom.note).filter { it.isNotBlank() }
                if (more.isNotEmpty()) Text(more.joinToString(" · "))
            } else {
                val visit = row.visit()
                Text("${visit.category} · ${row.date} · ${visit.status}", style = MaterialTheme.typography.labelLarge)
                Text(row.title, style = MaterialTheme.typography.titleMedium)
                if (visit.clinic.isNotEmpty()) Text(visit.clinic)
                if (visit.reason.isNotEmpty()) Text("방문 이유  ${visit.reason}")
                if (visit.assessment.isNotEmpty()) Text("병원 설명  ${visit.assessment}")
                if (visit.subject.isNotEmpty()) Text("관리 주제  ${visit.subject}")
                if (visit.tests.isNotEmpty()) Text("검사 결과  ${visit.tests}")
                visit.readings.forEach { Text(it.label()) }
                if (visit.prescription.isNotEmpty()) Text("처방  ${visit.prescription}")
                if (visit.followUp.isNotEmpty()) {
                    val reminder = routines.healthReminder { it.id.startsWith(row.alarmPrefix()) }
                    Text("재진  ${visit.followUp} ${visit.time} · ${healthReminderLabel(reminder, routines.failed)}")
                }
                for (id in visit.links) byId[id]?.let { link ->
                    TextButton(onClick = { editor = id }) { Text("연결된 기록 · ${link.date} ${link.title}") }
                }
                for (id in visit.careIds) {
                    val item = byCare[id]
                    Text(if (item == null) "연결한 생활 기록을 찾을 수 없어요."
                        else "${item.displayDateTime()} · ${item.displayValue()}")
                }
            }
            TextButton(onClick = { editor = row.id }) {
                Text(if (row.photoFile == null) "기록 수정" else "사진 보기 · 기록 수정")
            }
        }
        if (limit < matches.size) TextButton(onClick = { limit += 10 }) { Text("이전 기록 더 보기") }
    }
    editor?.let { id ->
        val current = byId[id]
        key(id) {
            when {
                id == "newSymptom" || current?.kind == SYMPTOM ->
                    SymptomEditor(pet, current, today, store, save) { editor = null }
                id == "newVisit" || current?.kind == VISIT -> {
                    val reminder = if (current != null && current.visit().followUp.isNotEmpty()) {
                        routines.healthReminder { it.id.startsWith(current.alarmPrefix()) }
                    } else HealthReminderState()
                    if (reminder == null) {
                        HealthReminderUnavailableDialog(routines.failed, retryRoutines) { editor = null }
                    } else {
                        VisitEditor(pet, current, rows, records, today, store, reminder.enabled, save, { editor = null })
                    }
                }
            }
        }
    }
}

@Composable
internal fun SymptomEditor(
    pet: PetProfile, old: HealthEntryEntity?, today: LocalDate, store: PetPhotoStore,
    save: suspend (HealthChange) -> Result<Unit>, close: () -> Unit,
) {
    val previous = old?.symptom()
    var title by rememberSaveable { mutableStateOf(old?.title.orEmpty()) }
    var date by rememberSaveable { mutableStateOf(old?.date ?: today.toString()) }
    var clock by rememberSaveable { mutableStateOf(previous?.time ?: LocalTime.now().truncatedTo(ChronoUnit.MINUTES).toString()) }
    var note by rememberSaveable { mutableStateOf(previous?.note.orEmpty()) }
    var duration by rememberSaveable { mutableStateOf(previous?.duration.orEmpty()) }
    var frequency by rememberSaveable { mutableStateOf(previous?.frequency.orEmpty()) }
    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    HealthDialog("${pet.name}의 증상", close, onSave = {
        if (title.isBlank()) throw HealthInputError("관찰한 변화를 입력해 주세요.")
        if (LocalDate.parse(date).atTime(LocalTime.parse(clock)) > java.time.LocalDateTime.now()) {
            throw HealthInputError("관찰한 날짜와 시각이 미래로 설정되어 있어요.")
        }
        val row = Symptom(clock, note.trim(), duration.trim(), frequency.trim()).row(pet.id, title, date, old)
        save(HealthChange(row, old, photo))
    }) {
        HealthText("관찰한 변화", title, { title = it }, 80)
        HealthDate("관찰일", date, { date = it })
        HealthTime("관찰 시각", clock) { clock = it }
        HealthText("지속 시간 (선택)", duration, { duration = it }, 80)
        HealthText("반복 횟수 (선택)", frequency, { frequency = it }, 80)
        HealthText("평소와 다른 점 (선택)", note, { note = it }, 1000, true)
        HealthPhoto(store, old?.photoFile, photo) { photo = it }
    }
}
