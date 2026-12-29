package com.haebi.petworld.ui.screens

import com.haebi.petworld.ui.icons.PetIcons
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import com.haebi.petworld.data.isHealthAlarm
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.haebi.petworld.data.*
import com.haebi.petworld.data.room.OccurrenceEntity
import com.haebi.petworld.data.room.RoutineEntity
import com.haebi.petworld.ui.components.*
import com.haebi.petworld.ui.theme.PetSpacing
import kotlinx.coroutines.launch
import java.time.*
import java.time.format.DateTimeFormatter

// Dialogs can be hosted below the home route. Track each owner independently across disposal.
internal val LocalCareInputs = compositionLocalOf<MutableMap<Any, Boolean>?> { null }

@Composable
internal fun KeepCareInputVisible(active: Boolean) {
    val owners = LocalCareInputs.current ?: return
    if (active) DisposableEffect(owners) {
        val owner = Any()
        owners[owner] = true
        onDispose { owners.remove(owner) }
    }
}

internal fun CareDue.localTime(): LocalDateTime =
    Instant.ofEpochMilli(dueAt).atZone(ZoneId.systemDefault()).toLocalDateTime()

private val shortTime = DateTimeFormatter.ofPattern("HH:mm")
private val datedTime = DateTimeFormatter.ofPattern("M월 d일 HH:mm")

// Match the manager: vaccination dates live on the profile, including after a date is cleared.
internal fun hasCareSchedules(
    profiles: List<PetProfile>, selectedId: String?, rows: List<RoutineEntity>,
): Boolean = profiles.any { pet ->
    (selectedId == null || pet.id == selectedId) && schedulesFor(pet, rows).any { !it.isHealthAlarm() }
}

@Composable
internal fun TodayCare(
    profiles: List<PetProfile>, selectedId: String?, state: RoutineState, allDue: List<CareDue>, today: LocalDate,
    onManage: () -> Unit, onRetry: () -> Unit, onChange: ChangeRoutine,
    onEdit: (RoutineEntity) -> Unit, onRecord: (String) -> Unit,
    onFirstSchedule: () -> Unit,
    books: List<HealthState>, now: LocalDateTime, retryHealth: () -> Unit,
    onHealth: (HealthTask) -> Unit,
) {
    val ids = selectedId?.let { listOf(it) } ?: profiles.map { it.id }
    val due = allDue.filter { it.routine.petId in ids }
    val scheduled = due.filter { it.localTime().toLocalDate() == today }
    val agenda = remember(books, now) { healthAgenda(books, now) }
    val booksReady = books.size == ids.size && books.all { it.ready && !it.failed }
    val pending = agenda.filter { it.at.toLocalDate() == today }
    val overdue = agenda.filter { it.at.toLocalDate() < today }
    val upcoming = agenda.firstOrNull { it.at.toLocalDate() > today }
    val todayItems = (scheduled.map { it.localTime() to it } + pending.map { it.at to it }).sortedBy { it.first }
    val done = state.events.filter {
        !it.routineId.startsWith("health:") && it.petId in ids && it.scheduledAt.take(10) == today.toString() && it.status != "PENDING"
    }
    val next = due.firstOrNull { it.localTime().toLocalDate() > today }
    val showEmptyNote = booksReady && overdue.isEmpty()
    var expanded by rememberSaveable(ids) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    fun update(item: OccurrenceEntity) {
        if (saving) return
        saving = true
        scope.launch {
            error = onChange(RoutineChange.Mark(item)).exceptionOrNull()?.message
            saving = false
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(PetSpacing.xSmall)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("오늘의 돌봄", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onManage) { Text("일정 관리") }
        }
        @Composable
        fun task(item: HealthTask) {
            val pet = profiles.firstOrNull { it.id == item.entry.petId } ?: return
            val time = item.at.format(if (item.at.toLocalDate() == today) shortTime else datedTime)
            PetSettingsAction(
                label = "$time · ${pet.identity(profiles)} · ${item.label} · ${item.entry.title}",
                onClick = { onHealth(item) },
            )
        }
        if (books.any { it.failed }) PetSecondaryButton("건강 일정 다시 불러오기", retryHealth)
        else if (!booksReady) LinearProgressIndicator(Modifier.fillMaxWidth())
        when {
            state.failed -> PetSecondaryButton("일정 다시 불러오기", onRetry)
            !state.ready -> LinearProgressIndicator(Modifier.fillMaxWidth())
            todayItems.isEmpty() && (showEmptyNote || next != null) -> {
                val hasPlan = hasCareSchedules(profiles, selectedId, state.rows)
                val finished = done.isNotEmpty()
                val first = !finished && next == null && upcoming == null && !hasPlan
                val largeText = LocalDensity.current.fontScale >= 1.3f
                val note = when {
                    finished && done.all { it.status == "DONE" } -> "오늘 할 일을 모두 마쳤어요."
                    finished -> "오늘 남은 할 일이 없어요."
                    first -> "아직 돌봄 일정이 없어요."
                    else -> "오늘 예정된 돌봄이 없어요."
                }
                Column(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.large)
                        .padding(horizontal = PetSpacing.medium, vertical = PetSpacing.small),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(PetSpacing.xSmall),
                ) {
                    if (showEmptyNote) {
                        if (!largeText && !finished) Icon(PetIcons.Calendar, contentDescription = null)
                        Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (first) {
                        PetPrimaryButton("첫 돌봄 만들기", onFirstSchedule)
                    } else if (next != null) {
                        val pet = profiles.first { it.id == next.routine.petId }
                        Text("다음 · ${next.localTime().format(datedTime)} · ${pet.identity(profiles)} · ${next.routine.title}",
                            style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { onEdit(next.routine) }) { Text("다음 일정 보기") }
                    }
                }
            }
            else -> {
                todayItems.take(if (expanded) todayItems.size else 3).forEach { (_, item) ->
                    when (item) {
                        is HealthTask -> key(item.entry.id, item.at) { task(item) }
                        is CareDue -> {
                            val pet = profiles.first { it.id == item.routine.petId }
                            key(item.routine.id, item.scheduledAt) {
                                DueRow(item, if (selectedId == null) pet.identity(profiles) else null, saving, ::update,
                                    onEdit = { onEdit(item.routine) }, onRecord = { onRecord(pet.id) })
                            }
                        }
                    }
                }
                if (todayItems.size > 3) TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "접기" else "남은 ${todayItems.size}건 모두 보기")
                }
            }
        }
        if (state.failed || !state.ready) pending.forEach { task(it) }
        if (overdue.isNotEmpty()) {
            var more by rememberSaveable(ids) { mutableStateOf(false) }
            Text("지난 일정 확인 · ${overdue.size}건", style = MaterialTheme.typography.titleMedium)
            overdue.asReversed().take(if (more) overdue.size else 1).forEach { task(it) }
            if (overdue.size > 1) TextButton(onClick = { more = !more }) {
                Text(if (more) "접기" else "지난 일정 모두 보기")
            }
        }
        if (upcoming != null) {
            Text("다음 건강 일정", style = MaterialTheme.typography.titleMedium)
            task(upcoming)
        }
        if (error != null) Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
        if (done.isNotEmpty()) {
            var showDone by rememberSaveable(ids) { mutableStateOf(false) }
            TextButton(onClick = { showDone = !showDone }) {
                Text("일반 돌봄 완료 ${done.count { it.status == "DONE" }} · 건너뜀 ${done.count { it.status == "SKIPPED" }}  " +
                    if (showDone) "접기" else "보기")
            }
            if (showDone) done.forEach { event ->
                val pet = profiles.first { it.id == event.petId }
                HistoryRow(event, pet.identity(profiles), !saving, ::update, onRecord)
            }
        }
    }
}

@Composable
private fun DueRow(
    item: CareDue, identity: String?, saving: Boolean, onUpdate: (OccurrenceEntity) -> Unit,
    onEdit: () -> Unit, onRecord: () -> Unit,
) {
    val routine = item.routine
    var opened by rememberSaveable { mutableStateOf(false) }
    var note by rememberSaveable { mutableStateOf(item.occurrence?.note.orEmpty()) }
    KeepCareInputVisible(opened || saving)
    fun mark(status: String, snooze: Long? = null) {
        onUpdate(OccurrenceEntity(routine.petId, routine.id, item.scheduledAt, status,
            routine.title, note.trim(), snooze))
        opened = false
    }
    val label = item.localTime().format(shortTime)
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.large)
        .padding(horizontal = PetSpacing.medium, vertical = PetSpacing.small),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button,
            onClickLabel = "메모, 미루기와 건너뛰기") { opened = true }) {
            val delayed = if (item.occurrence?.snoozeUntil != null) " · 미룸" else ""
            Text(listOfNotNull(label, identity).joinToString(" · ") + delayed, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(routine.title, style = MaterialTheme.typography.titleMedium)
        }
        TextButton(onClick = { opened = true }, enabled = !saving) { Text("미루기") }
        PetPrimaryButton("완료", { mark("DONE") }, enabled = !saving)
    }
    if (opened) AlertDialog(
        onDismissRequest = { opened = false },
        title = { Text(routine.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(listOfNotNull(identity, label).joinToString(" · "))
                OutlinedTextField(note, { note = it.take(500) }, label = { Text("이번 돌봄 메모 (선택)") },
                    minLines = 2, maxLines = 4)
                Text("완료해도 생활 기록은 따로 입력해야 해요.", style = MaterialTheme.typography.bodyMedium)
                FlowRow {
                    listOf(10, 30, 60).forEach { delay ->
                        TextButton(onClick = {
                            mark("PENDING", maxOf(System.currentTimeMillis(), item.dueAt) + delay * 60_000L)
                        }) { Text("${delay}분 미루기") }
                    }
                }
                TextButton(onClick = { mark("SKIPPED") }) { Text("이번만 건너뛰기") }
                TextButton(onClick = { opened = false; onRecord() }) { Text("생활 기록 남기기") }
                TextButton(onClick = { opened = false; onEdit() }) { Text("일정과 알림 수정") }
            }
        },
        dismissButton = { TextButton(onClick = { opened = false }) { Text("닫기") } },
        confirmButton = { TextButton(onClick = { mark("DONE") }) { Text("완료") } },
    )
}

@Composable
private fun HistoryRow(
    event: OccurrenceEntity, identity: String, enabled: Boolean,
    undo: (OccurrenceEntity) -> Unit, onRecord: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = PetSpacing.small)) {
        Text("$identity · ${event.scheduledAt.takeLast(5)}", style = MaterialTheme.typography.bodyMedium)
        Text(event.title + if (event.status == "DONE") " · 완료" else " · 건너뜀",
            style = MaterialTheme.typography.titleMedium)
        if (event.note.isNotBlank()) Text(event.note)
        FlowRow {
            TextButton(onClick = { undo(event.copy(status = "PENDING", snoozeUntil = null)) }, enabled = enabled) {
                Text("되돌리기")
            }
            TextButton(onClick = { onRecord(event.petId) }) { Text("기록 남기기") }
        }
        HorizontalDivider()
    }
}

@Composable
internal fun CompletionHistory(
    pet: PetProfile, state: RoutineState, onChange: ChangeRoutine, onRecord: (String) -> Unit, retry: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val entries = remember(pet.id, state.events) {
        state.events.filter { it.petId == pet.id && !it.routineId.startsWith("health:") && it.status != "PENDING" }.groupBy { it.scheduledAt.take(10) }
    }
    if (state.failed) PetSecondaryButton("일정 다시 불러오기", retry)
    else if (!state.ready) CircularProgressIndicator()
    else if (entries.isEmpty()) PetEmptyState("완료한 돌봄이 없어요", "완료하거나 건너뛴 일정이 여기에 표시돼요.")
    else {
        if (error != null) Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
        LazyColumn {
            entries.forEach { (date, events) ->
                item { Text(date, style = MaterialTheme.typography.titleLarge) }
                items(events) { event ->
                    HistoryRow(event, pet.name, !saving, {
                        saving = true
                        scope.launch {
                            error = onChange(RoutineChange.Mark(it)).exceptionOrNull()?.message
                            saving = false
                        }
                    }, onRecord)
                }
            }
        }
    }
}
