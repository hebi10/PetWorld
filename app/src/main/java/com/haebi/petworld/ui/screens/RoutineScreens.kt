package com.haebi.petworld.ui.screens

import com.haebi.petworld.data.keepPendingConsent
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import com.haebi.petworld.data.isHealthAlarm
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.haebi.petworld.data.*
import com.haebi.petworld.data.room.RoutineEntity
import com.haebi.petworld.reminders.CareReminders
import com.haebi.petworld.reminders.rememberReminderPermission
import com.haebi.petworld.ui.components.*
import com.haebi.petworld.ui.icons.PetIcons
import com.haebi.petworld.ui.theme.PetSpacing
import java.time.*
import java.util.UUID
import kotlinx.coroutines.launch

internal typealias ChangeRoutine = suspend (RoutineChange) -> Result<Unit>

internal enum class RoutinePage { MANAGE, SUGGEST, EDIT, VISIT }

private val days = listOf("월", "화", "수", "목", "금", "토", "일")

internal fun repeatLabel(mask: Int) = when (mask) {
    0 -> "한 번"
    127 -> "매일"
    else -> days.filterIndexed { index, _ -> mask and (1 shl index) != 0 }.joinToString("·")
}

// A restored selection can outlive its proposals. Never silently save only a subset.
internal fun RoutineState.selectedSuggestions(pet: PetProfile, keys: List<String>): List<Suggestion>? {
    if (keys.isEmpty()) return emptyList()
    return suggestions(pet).filter { it.key in keys }.takeIf { it.size == keys.size }
}

@Composable
internal fun ReminderReview(
    pets: List<PetProfile>, state: RoutineState, due: List<CareDue>, now: Instant, zone: ZoneId,
    change: ChangeRoutine, retry: () -> Unit, close: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val allowed = reminderAllowed()
    val context = LocalContext.current
    var pending by remember { mutableStateOf<RoutineEntity?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val request = rememberReminderPermission { granted ->
        val row = pending
        if (row != null && granted && CareReminders.allowed(context)) {
            scope.launch {
                val result = change(RoutineChange.Reconfirm(row))
                if (result.isFailure) error = "일정이 바뀌었어요. 다시 확인해 주세요."
                pending = null
            }
        } else {
            error = "기기 알림을 허용한 뒤 다시 선택해 주세요."
            pending = null
        }
    }
    val next = remember(due, now) { nextRestoredReminders(due, now) }
    val candidates = remember(pets, state, next, now, zone) {
        pets.filterNot { it.isArchived }.flatMap { pet ->
            schedulesFor(pet, state.rows).filter { row ->
                row.notify && !row.confirmed && !row.paused &&
                    ((pet.id to row.id) in next || (row.weekdays != 0 && row.hasDatesBeyondWindow(now, zone)))
            }.sortedBy { next[pet.id to it.id]?.dueAt ?: Long.MAX_VALUE }.map { pet.identity(pets) to it }
        }
    }
    AlertDialog(
        onDismissRequest = close, title = { Text("알림 다시 설정") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                item {
                    Text("이 기기에서 선택한 알림만 켜져요. 보관한 프로필은 보관 해제 후 확인해 주세요.")
                    ReminderStatus(!allowed)
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
                when {
                    state.failed -> item { PetSecondaryButton("일정 다시 불러오기", retry) }
                    !state.ready -> item { LinearProgressIndicator() }
                    candidates.isEmpty() -> item { Text("다시 설정할 알림이 없어요.") }
                    else -> items(candidates, key = { it.second.id }) { (name, row) ->
                        Text(name + if (row.isHealthAlarm()) " · 건강수첩" else " · 돌봄")
                        val upcoming = next[row.petId to row.id]?.let {
                            val local = Instant.ofEpochMilli(it.dueAt).atZone(zone)
                            "다음 알림 ${local.toLocalDate()} ${local.toLocalTime().withSecond(0).withNano(0)}"
                        } ?: "이후 반복 일정부터 알림을 받아요."
                        Text("${row.title} · ${repeatLabel(row.weekdays)}")
                        Text(upcoming)
                        PetSecondaryButton("이 알림 켜기", {
                            error = null
                            pending = row
                            request()
                        }, Modifier.fillMaxWidth().semantics {
                            contentDescription = "$name ${row.title} $upcoming 알림 켜기"
                        }, pending == null)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("닫기") } },
    )
}

@Composable
internal fun reminderAllowed(): Boolean {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(CareReminders.allowed(context)) }
    LifecycleResumeEffect(context) {
        allowed = CareReminders.allowed(context)
        onPauseOrDispose { }
    }
    return allowed
}

@Composable
private fun ReminderStatus(blocked: Boolean) {
    val context = LocalContext.current
    val failed by CareReminders.failed.collectAsStateWithLifecycle()
    var cannotOpen by remember { mutableStateOf(false) }
    if (blocked) {
        Text("기기에서 알림이 꺼져 있어요. 일정은 앱에서 확인할 수 있어요.")
        TextButton(onClick = { cannotOpen = !CareReminders.openSettings(context) }) { Text("기기 알림 설정") }
        if (cannotOpen) Text("휴대전화 설정에서 PetWorld 알림을 확인해 주세요.")
    }
    if (failed) {
        Text("알림을 예약하지 못했어요.", color = MaterialTheme.colorScheme.error)
        TextButton(onClick = { CareReminders.reconcile(context) }) { Text("예약 다시 시도") }
    }
}

internal fun RoutineEntity.alertLabel(allowed: Boolean) = when {
    paused -> "일시 정지"
    !notify -> "알림 끔"
    !confirmed -> "알림 재확인 필요"
    !allowed -> "기기에서 알림 차단"
    else -> "알림 켬"
}

@Composable
internal fun RoutineScreen(
    initial: RoutinePage,
    initialPetId: String,
    initialRoutineId: String?,
    profiles: List<PetProfile>,
    state: RoutineState,
    onChange: ChangeRoutine,
    onRetry: () -> Unit,
    onClose: () -> Unit,
) {
    var page by rememberSaveable { mutableStateOf(initial) }
    var id by rememberSaveable { mutableStateOf(initialPetId) }
    var editId by rememberSaveable { mutableStateOf(initialRoutineId) }
    var selected by rememberSaveable { mutableStateOf(listOf<String>()) }
    var choosePet by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val pet = profiles.find { it.id == id }
    val editor = page == RoutinePage.EDIT || page == RoutinePage.VISIT
    val goBack = {
        if (!saving) {
            error = null
            when {
                choosePet -> choosePet = false
                page == initial -> onClose()
                editor && selected.isNotEmpty() -> page = RoutinePage.SUGGEST
                else -> page = initial
            }
        }
    }
    fun submit(change: RoutineChange, after: () -> Unit = {}) {
        if (saving) return
        saving = true
        error = null
        scope.launch {
            val result = onChange(change)
            saving = false
            result.fold(onSuccess = { after() }, onFailure = { error = it.message ?: "저장하지 못했어요." })
        }
    }
    fun edit(row: RoutineEntity? = null, visit: Boolean = false) {
        selected = emptyList()
        editId = row?.id
        page = if (visit) RoutinePage.VISIT else RoutinePage.EDIT
        error = null
    }
    BackHandler { goBack() }
    Column(
        Modifier.fillMaxSize().wrapContentWidth(Alignment.CenterHorizontally)
            .widthIn(max = PetSpacing.careFormMaxWidth).fillMaxWidth()
            .imePadding().padding(horizontal = PetSpacing.large),
    ) {
        val heading = when {
            choosePet -> "반려동물 선택"
            page == RoutinePage.MANAGE -> "일정과 알림"
            page == RoutinePage.SUGGEST -> "무엇을 챙겨드릴까요?"
            editId != null -> "일정 수정"
            page == RoutinePage.VISIT -> "병원 일정 추가"
            else -> "일정 만들기"
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(heading, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            TextButton(enabled = !saving, onClick = goBack) { Text(if (page == initial) "닫기" else "뒤로") }
        }
        if (error != null) Text(
            error.orEmpty(), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
        )
        when {
            state.failed -> PetSecondaryButton("일정 다시 불러오기", onRetry)
            !state.ready -> CircularProgressIndicator()
            pet == null -> Text("활성 프로필을 찾을 수 없어요. 프로필을 확인해 주세요.")
            choosePet -> Column(Modifier.verticalScroll(rememberScrollState())) {
                profiles.forEach { target ->
                    TextButton(onClick = { id = target.id; choosePet = false; selected = emptyList() }) {
                        Text(target.identity(profiles))
                    }
                }
            }
            else -> {
                val rows = schedulesFor(pet, state.rows).filterNot { it.isHealthAlarm() }
                val editing = rows.find { it.id == editId }
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = PetSpacing.minTouchTarget),
                    horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(PetIcons.Profile, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        pet.identity(profiles), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    if (profiles.size > 1 && page == RoutinePage.MANAGE) {
                        TextButton(onClick = { choosePet = true }) { Text("변경") }
                    }
                }
                when {
                    editor && editId != null && editing == null -> Text("일정이 변경되었어요. 다시 열어 주세요.")
                    editor -> key(id, editId) {
                        val choices = state.selectedSuggestions(pet, selected)
                        if (choices == null) {
                            if (saving) CircularProgressIndicator() else {
                                Text("돌봄 제안이 바뀌었어요. 항목을 다시 선택해 주세요.")
                                PetSecondaryButton("제안 다시 보기", {
                                    selected = emptyList()
                                    page = RoutinePage.SUGGEST
                                }, Modifier.fillMaxWidth())
                            }
                        } else RoutineEditor(pet, editing, page == RoutinePage.VISIT, choices, saving) { updates ->
                            submit(RoutineChange.Save(updates)) {
                                if (initial == RoutinePage.MANAGE) {
                                    page = RoutinePage.MANAGE
                                    editId = null
                                    selected = emptyList()
                                } else onClose()
                            }
                        }
                    }
                    page == RoutinePage.SUGGEST -> {
                        val options = state.suggestions(pet)
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                            Text(
                                if (options.isEmpty()) "새로 제안할 항목이 없어요. 필요한 일정을 직접 만들 수 있어요."
                                else "챙길 일을 고르면 다음 화면에서 시각과 반복을 정할 수 있어요. 알림은 선택 사항이에요.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            options.forEach { item ->
                                SuggestionRow(item, item.key in selected, enabled = !saving,
                                    toggle = { selected = if (item.key in selected) selected - item.key else selected + item.key },
                                    hide = {
                                        submit(RoutineChange.Hide(id, item.key)) { selected = selected - item.key }
                                    })
                            }
                            PetSecondaryButton("직접 추가", { edit() }, Modifier.fillMaxWidth(), !saving)
                            if (state.hidden.any { it.petId == id }) {
                                TextButton(onClick = { submit(RoutineChange.Hide(id, null)) }, enabled = !saving) {
                                    Text("숨긴 제안 다시 보기")
                                }
                            }
                        }
                        if (selected.isNotEmpty()) PetPrimaryButton("${selected.size}개 일정 설정하기",
                            { editId = null; page = RoutinePage.EDIT }, Modifier.fillMaxWidth(), !saving)
                        TextButton(onClick = goBack, enabled = !saving, modifier = Modifier.fillMaxWidth()) {
                            Text("나중에 하기")
                        }
                    }
                    else -> key(id) {
                        val allowed = reminderAllowed()
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = PetSpacing.medium),
                            verticalArrangement = Arrangement.spacedBy(PetSpacing.medium)) {
                            PetPrimaryButton("돌봄 제안 보기", { page = RoutinePage.SUGGEST }, Modifier.fillMaxWidth())
                            Row(horizontalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                                PetSecondaryButton("직접 추가", { edit() }, Modifier.weight(1f))
                                PetSecondaryButton("병원 일정 추가", { edit(visit = true) }, Modifier.weight(1f))
                            }
                            ReminderStatus(rows.any { it.notify && it.confirmed } && !allowed)
                            if (rows.isEmpty()) Text(
                                "등록한 일정이 없어요. 제안을 고르거나 직접 추가해 보세요.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (rows.any { it.notify && !it.confirmed }) {
                                Text("복원하거나 보관을 해제한 일정은 다시 열어서 이 기기의 알림을 확인해 주세요.")
                            }
                            if (rows.isNotEmpty()) {
                                PetSurfaceCard(Modifier.fillMaxWidth()) {
                                    rows.sortedWith(compareBy({ it.paused }, { it.time })).forEachIndexed { index, row ->
                                        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                        RoutineSummaryRow(row, allowed) { edit(row) }
                                    }
                                }
                            }
                            Text("알림은 선택한 일정에만 보내요. 절전 모드나 기기 설정에 따라 늦어질 수 있어요.",
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoutineSummaryRow(row: RoutineEntity, allowed: Boolean, onEdit: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = PetSpacing.minTouchTarget)
            .clickable(role = Role.Button, onClickLabel = "일정 수정", onClick = onEdit)
            .padding(vertical = PetSpacing.xSmall),
        horizontalArrangement = Arrangement.spacedBy(PetSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(row.title, style = MaterialTheme.typography.titleMedium)
            val repeat = if (row.weekdays == 0) row.startDate else repeatLabel(row.weekdays)
            Text("$repeat · ${row.time}", style = MaterialTheme.typography.bodyLarge)
            Text(
                row.alertLabel(allowed), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(PetIcons.Chevron, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SuggestionRow(
    item: Suggestion, selected: Boolean, enabled: Boolean, toggle: () -> Unit, hide: () -> Unit,
) {
    var expanded by rememberSaveable(item.key) { mutableStateOf(false) }
    val context = LocalContext.current
    PetSurfaceCard(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = PetSpacing.minTouchTarget)
                .toggleable(selected, enabled = enabled, role = Role.Checkbox) { toggle() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PetSpacing.medium),
        ) {
            Checkbox(checked = selected, onCheckedChange = null, enabled = enabled)
            Text(item.title, style = MaterialTheme.typography.titleMedium)
        }
        FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(enabled = enabled, onClick = { expanded = !expanded }) {
                Text(if (expanded) "설명 접기" else "왜 필요한가요?")
            }
            TextButton(enabled = enabled, onClick = hide) { Text("숨기기") }
        }
        if (expanded) {
            Text(item.reason)
            val url = Uri.parse(item.reference)
            var error by remember { mutableStateOf(false) }
            TextButton(onClick = { error = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url)) }.isFailure }) {
                Text("참고 자료 · ${url.host}")
            }
            if (error) Text("브라우저에서 열 수 없어요. ${item.reference}")
        }
    }
}

@Composable
private fun ColumnScope.RoutineEditor(
    pet: PetProfile, row: RoutineEntity?, visit: Boolean, choices: List<Suggestion>, saving: Boolean,
    onSave: (List<RoutineEntity>) -> Unit,
) {
    val context = LocalContext.current
    val vaccine = row?.source == "vaccine"
    val fixed = visit || vaccine || row?.zoneId != null
    val zone = row?.zoneId ?: ZoneId.systemDefault().id
    val initial = remember { LocalDateTime.now(ZoneId.of(zone)).plusHours(1).withMinute(0).withSecond(0).withNano(0) }
    var title by rememberSaveable { mutableStateOf(row?.title ?: if (visit) "병원 예약" else choices.singleOrNull()?.title.orEmpty()) }
    var date by rememberSaveable { mutableStateOf(row?.startDate ?: initial.toLocalDate().toString()) }
    var time by rememberSaveable { mutableStateOf(row?.time ?: initial.toLocalTime().toString()) }
    var mask by rememberSaveable { mutableIntStateOf(row?.weekdays ?: 0) }
    var custom by rememberSaveable { mutableStateOf(mask in 1..126) }
    var paused by rememberSaveable { mutableStateOf(row?.paused == true) }
    var notify by rememberSaveable { mutableStateOf(row?.notify == true && row.confirmed) }
    var reminderEdited by rememberSaveable { mutableStateOf(false) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val allowed = reminderAllowed()
    val request = rememberReminderPermission { denied = !it }
    val valid = (choices.size > 1 || title.isNotBlank() && title.trim().length <= 80) && (!custom || mask > 0)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = PetSpacing.medium),
        verticalArrangement = Arrangement.spacedBy(PetSpacing.medium)) {
        if (choices.size > 1) {
            Text(choices.joinToString(" · ") { it.title }, style = MaterialTheme.typography.titleLarge)
            Text("선택한 항목마다 같은 시간에 일정을 하나씩 만들어요.")
        } else {
            OutlinedTextField(title, { title = it.take(81) }, Modifier.fillMaxWidth(),
                enabled = !saving && !vaccine, label = { Text("일정 이름") }, singleLine = true,
                shape = MaterialTheme.shapes.medium, isError = title.trim().length > 80)
            if (title.trim().length > 80) Text("80자 이내로 입력해 주세요.")
        }
        if (vaccine) Text("접종일은 건강 탭에서 변경할 수 있어요.")
        val pickDate: () -> Unit = {
            val d = LocalDate.parse(date)
            DatePickerDialog(context, { _, year, month, day ->
                date = LocalDate.of(year, month + 1, day).toString()
            }, d.year, d.monthValue - 1, d.dayOfMonth).show()
        }
        val pickTime: () -> Unit = {
            val t = LocalTime.parse(time)
            TimePickerDialog(context, { _, h, m -> time = LocalTime.of(h, m).toString() }, t.hour, t.minute, true).show()
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth >= 328.dp && LocalDensity.current.fontScale < 1.3f) {
                Row(horizontalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                    PetSecondaryButton("시작일  $date", pickDate, Modifier.weight(1.4f), !vaccine && !saving)
                    PetSecondaryButton("시각  $time", pickTime, Modifier.weight(1f), !saving)
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                    PetSecondaryButton("시작일  $date", pickDate, Modifier.fillMaxWidth(), !vaccine && !saving)
                    PetSecondaryButton("시각  $time", pickTime, Modifier.fillMaxWidth(), !saving)
                }
            }
        }
        if (fixed) Text("병원 일정은 $zone 기준으로 유지해요.") else {
            PetFormOptions("반복", listOf("한 번", "매일", "요일 선택"),
                if (custom) "요일 선택" else repeatLabel(mask), { it }, !saving) {
                if (!custom || it != "요일 선택") {
                    custom = it == "요일 선택"
                    mask = if (it == "매일") 127 else 0
                }
            }
            if (custom) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    days.forEachIndexed { index, label ->
                        val flag = 1 shl index
                        FilterChip(mask and flag != 0, { mask = mask xor flag }, { Text(label) },
                            modifier = Modifier.heightIn(min = PetSpacing.minTouchTarget), enabled = !saving)
                    }
                }
                if (mask == 0) Text("반복할 요일을 골라 주세요.")
            }
        }
        PetSurfaceCard(Modifier.fillMaxWidth()) {
            if (row != null) {
                ToggleSetting("일정 일시 정지", paused, enabled = !saving) { paused = it }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            if (row?.notify == true && !row.confirmed && !notify) {
                Text("이 기기에서 알림을 받으려면 다시 선택해 주세요.", style = MaterialTheme.typography.bodyMedium)
            }
            ToggleSetting("이 일정 알림", notify, !paused && !saving) {
                reminderEdited = true
                notify = it
                if (it) request()
            }
            if (notify && !paused) {
                ReminderStatus(!allowed || denied && !CareReminders.allowed(context))
                Text(
                    "절전 모드나 기기 설정에 따라 알림이 늦어질 수 있어요.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (LocalDateTime.parse("${date}T$time").atZone(ZoneId.of(zone)).toInstant() <= Instant.now()) {
            Text("이미 지난 시간에는 알림을 보내지 않아요.", style = MaterialTheme.typography.bodyMedium)
        }
    }
    PetPrimaryButton(if (saving) "저장 중…" else "일정 저장", {
        fun build(name: String, source: String?) = RoutineEntity(
            id = row?.id ?: UUID.randomUUID().toString(), petId = pet.id, title = name.trim(),
            startDate = date, time = time, weekdays = mask, zoneId = zone.takeIf { fixed },
            paused = paused, notify = notify, confirmed = notify && !paused, source = source,
        ).keepPendingConsent(row, reminderEdited)
        onSave(if (choices.size > 1) choices.map { build(it.title, it.key) }
            else listOf(build(title, row?.source ?: choices.singleOrNull()?.key)))
    }, Modifier.fillMaxWidth().padding(vertical = PetSpacing.small), valid && !saving)
}

@Composable
private fun ToggleSetting(title: String, value: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = PetSpacing.minTouchTarget)
        .toggleable(value, enabled, Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Switch(value, onCheckedChange = null, enabled = enabled)
    }
}
