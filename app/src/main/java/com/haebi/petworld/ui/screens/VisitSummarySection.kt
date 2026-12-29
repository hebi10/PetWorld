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

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import java.time.LocalDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun VisitSummarySection(
    pet: PetProfile, entries: List<HealthEntryEntity>, records: List<CareEntity>, today: LocalDate,
    photoStore: PetPhotoStore, viewCare: (String) -> Unit,
    bookings: List<CareDue>? = emptyList(),
) {
    var days by rememberSaveable { mutableIntStateOf(30) }
    var from by rememberSaveable { mutableStateOf(today.minusDays(29).toString()) }
    var to by rememberSaveable { mutableStateOf(today.toString()) }
    val clinicPreset = remember { ReportPart.entries.filterNot { it == ReportPart.BOOKINGS }.map { it.name } }
    var selected by rememberSaveable { mutableStateOf(clinicPreset) }
    var purpose by remember(pet.id) { mutableStateOf("") }
    val includeClinic = ReportPart.CLINIC.name in selected
    val older = remember(pet.id, from, entries) { importantVisits(pet.id, entries, from) }
    var chosen by remember(from, to, older, includeClinic) { mutableStateOf(emptySet<String>()) }
    var showOlder by rememberSaveable(from, to) { mutableStateOf(false) }
    var preview by remember(pet, entries, records, bookings) { mutableStateOf<VisitSummary?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    KeepCareInputVisible(busy || preview != null || (includeClinic && (purpose.isNotBlank() || chosen.isNotEmpty())))
    Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
        Text("진료 전 확인", style = MaterialTheme.typography.titleLarge)
        Text("${pet.name}의 기록만 포함해요. 미리보기에서 내용을 확인한 뒤 PDF로 저장할 수 있어요.")
        PetSegmentedOptions(listOf(7, 30, 90, 0), days, { if (it == 0) "직접" else "${it}일" }, enabled = !busy) {
            days = it
            if (it > 0) {
                from = today.minusDays(it - 1L).toString()
                to = today.toString()
            }
        }
        if (days == 0) {
            HealthDate("시작일", from, { from = it })
            HealthDate("종료일", to, { to = it })
        } else Text("$from ~ $to")
        TextButton(enabled = !busy, onClick = {
            selected = clinicPreset
            chosen = emptySet()
        }) {
            Text(if (selected == clinicPreset && chosen.isEmpty()) "✓ 진료실에서 보여 주기" else "진료실 기본 항목 선택")
        }
        Text("포함할 기록", style = MaterialTheme.typography.titleMedium)
        ReportPart.entries.chunked(2).forEach { parts ->
            Row(horizontalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                parts.forEach { option ->
                    val active = option.name in selected
                    FilterChip(selected = active, enabled = !busy, modifier = Modifier.weight(1f),
                        onClick = { selected = if (active) selected - option.name else selected + option.name },
                        label = { Text((if (active) "✓ " else "") + option.label) })
                }
            }
        }
        if (ReportPart.UPCOMING.name in selected || ReportPart.BOOKINGS.name in selected) {
            Text("다음 일정에는 선택한 예방·진료의 예정일이 들어가요. 병원 예약은 별도 선택하며 오늘부터 날짜순으로 최대 10건을 보여 줘요.")
        }
        if (includeClinic) {
            HealthText("이번 방문 이유 (선택)", purpose, { if (!busy) purpose = it }, 120)
            if (older.isNotEmpty()) {
                TextButton(onClick = { showOlder = !showOlder }, enabled = !busy) {
                    Text("기간 전 알레르기·약물 반응 · ${chosen.size}건 선택 " + if (showOlder) "접기" else "펼치기")
                }
                if (showOlder) {
                    Text("선택한 기록만 요약에 포함해요. 기간을 바꾸면 다시 선택해 주세요.")
                    LazyColumn(Modifier.heightIn(max = 200.dp)) {
                        items(older, key = { it.id }) { row ->
                            FilterChip(selected = row.id in chosen, enabled = !busy,
                                onClick = { chosen = if (row.id in chosen) chosen - row.id else chosen + row.id },
                                label = { Text("${row.date} · ${row.visit().category} · ${row.title}") })
                        }
                    }
                }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        PetPrimaryButton(if (busy) "준비 중" else "요약 만들기", {
            error = null
            when {
                from > to || to > today.toString() -> error = "시작일부터 오늘까지의 기간을 선택해 주세요."
                ReportPart.BOOKINGS.name in selected && bookings == null -> error = "병원 일정을 확인한 뒤 다시 시도해 주세요."
                selected.none { it != ReportPart.UPCOMING.name } -> error = "포함할 기록을 하나 이상 선택해 주세요."
                else -> {
                    busy = true
                    val options = ReportScope(
                        LocalDate.parse(from), LocalDate.parse(to), selected.map { ReportPart.valueOf(it) }.toSet(),
                        if (includeClinic) purpose.trim() else "", if (includeClinic) chosen else emptySet(),
                    )
                    scope.launch {
                        try {
                            preview = withContext(Dispatchers.Default) {
                                visitSummary(pet, records, entries, options, LocalDateTime.now(), bookings.orEmpty())
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            error = "기록을 읽지 못했어요. 날짜와 기록을 확인한 뒤 다시 시도해 주세요."
                        } finally {
                            busy = false
                        }
                    }
                }
            }
        }, Modifier.fillMaxWidth(), !busy)
        FollowUpHistory(entries.filter { it.petId == pet.id }, records, photoStore)
    }
    preview?.let { report ->
        var originals by remember { mutableStateOf(false) }
        var source by remember { mutableStateOf<HealthEntryEntity?>(null) }
        var writing by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!writing) preview = null },
            title = { Text("진료 요약 미리보기") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                    PetSegmentedOptions(listOf(false, true), originals, { if (it) "원본 보기" else "저장할 내용" },
                        enabled = !writing) { originals = it }
                    LazyColumn(Modifier.weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                        if (originals) {
                            item { Text("원본과 사진은 PDF에 첨부되지 않아요.") }
                            items(report.sources) { entry ->
                                TextButton(onClick = { source = entry }) { Text("${entry.date} · ${entry.title}") }
                            }
                            items(report.records) { row ->
                                TextButton(onClick = { preview = null; viewCare(row.id) }) {
                                    Text("${row.displayDateTime()} · ${row.displayValue()}")
                                }
                            }
                        } else items(report.printable) { value ->
                            Text(value.removePrefix("■ ").replace(Regex("([0-9])([일회건])"), "$1\u2060$2"), style = if (value.startsWith("■ "))
                                MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (!originals) HealthPdfExport(report.printable, true) { writing = it }
                }
            },
            confirmButton = { TextButton(onClick = { preview = null }, enabled = !writing) { Text("닫기") } },
        )
        source?.let { row -> HealthOriginal(row, photoStore) { source = null } }
    }
}

@Composable
private fun HealthOriginal(row: HealthEntryEntity, store: PetPhotoStore, close: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(row.title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
            Text(row.date)
            val values = when (row.kind) {
                VISIT -> row.visit().run {
                    listOf(category, status, clinic, reason, subject, assessment, tests, prescription, followUp) +
                        readings.map { it.label() }
                }
                SYMPTOM -> row.symptom().run { listOf(time, note, duration, frequency) }
                PREVENTION -> row.prevention().run { listOf(category, status, dose, clinic, memo) }
                MEDICINE -> row.prescription().run { listOf(method, times.joinToString(), end, stopped) }
                else -> emptyList()
            }
            values.filter { it.isNotBlank() }.forEach { Text(it) }
            row.photoFile?.let { ObservationPhoto(store, it, "기록에 첨부한 사진") }
        }
    }, confirmButton = { TextButton(onClick = close) { Text("원본 닫기") } })
}

// Only links or a subject entered by this guardian establish a group.
@Composable
private fun FollowUpHistory(entries: List<HealthEntryEntity>, records: List<CareEntity>, store: PetPhotoStore) {
    val visits = remember(entries) { entries.filter { it.kind == VISIT }.sortedByDescending { it.date } }
    if (visits.isEmpty()) return
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val current = visits.find { it.id == selected } ?: visits.first()
    val subject = current.visit().subject
    var bySubject by rememberSaveable(current.id) { mutableStateOf(subject.isNotBlank()) }
    var source by remember { mutableStateOf<HealthEntryEntity?>(null) }
    val chain = remember(current, visits, bySubject) {
        if (bySubject && subject.isNotEmpty()) return@remember subjectHistory(current, visits)
        val related = mutableSetOf(current.id)
        val graph = mutableMapOf<String, MutableList<String>>()
        val ids = visits.mapTo(hashSetOf()) { it.id }
        visits.forEach { visit ->
            visit.visit().links.filter { it in ids }.forEach { previous ->
                graph.getOrPut(previous) { mutableListOf() }.add(visit.id)
                graph.getOrPut(visit.id) { mutableListOf() }.add(previous)
            }
        }
        val queue = ArrayDeque(related)
        while (queue.isNotEmpty()) graph[queue.removeFirst()].orEmpty().forEach {
            if (related.add(it)) queue.addLast(it)
        }
        visits.filter { it.id in related }
    }
    HorizontalDivider()
    Text("장기 관리 · 진료별 경과", style = MaterialTheme.typography.titleLarge)
    Text("연결한 진료의 검사와 처방을 전체 기간에서 비교해요. 이 화면은 PDF에 추가되지 않아요.")
    LazyColumn(Modifier.heightIn(max = 160.dp)) {
        items(visits) { row ->
            TextButton(onClick = { selected = row.id }) {
                Text((if (row == current) "✓ " else "") + "${row.date}  ${row.title} · ${row.visit().status}")
            }
        }
    }
    if (subject.isNotBlank()) {
        PetSegmentedOptions(listOf(true, false), bySubject, { if (it) "같은 주제" else "연결한 진료" }) {
            bySubject = it
        }
        if (bySubject) Text("관리 주제 · $subject")
    }
    val series = remember(chain) { labSeries(chain) }
    if (series.isNotEmpty()) {
        Text("검사 수치 · 같은 항목과 단위끼리 표시", style = MaterialTheme.typography.titleMedium)
        series.forEach { (item, values) ->
            Text("${item.first} (${item.second})", style = MaterialTheme.typography.titleSmall)
            values.forEach { Text("${it.date}  ${it.value} ${it.unit}") }
        }
    }
    source?.let { row -> HealthOriginal(row, store) { source = null } }
    chain.forEach { row ->
        val visit = row.visit()
        TextButton(onClick = { source = row }) { Text("${row.date}  ${row.title} · 원본 보기") }
        if (visit.tests.isNotBlank()) Text("검사  ${visit.tests}")
        if (visit.assessment.isNotBlank()) Text("병원 설명  ${visit.assessment}")
        if (visit.prescription.isNotBlank()) Text("처방  ${visit.prescription}")
        if (visit.followUp.isNotBlank()) Text("재진  ${visit.followUp}")
        entries.filter { it.kind == MEDICINE && it.prescription().visitId == row.id }.forEach {
            val rx = it.prescription()
            val end = if (rx.stopped.isBlank()) "종료 예정 ${rx.end}" else "중단 ${rx.stopped.replace('T', ' ')}"
            Text("${it.title} · 시작 ${it.date} · $end")
        }
        records.filter { it.petId == row.petId && it.id in visit.careIds }.forEach {
            Text("${it.localDate()} · ${it.displayValue()}")
        }
    }
}
