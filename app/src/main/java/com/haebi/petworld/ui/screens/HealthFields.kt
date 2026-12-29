package com.haebi.petworld.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.haebi.petworld.data.HealthReminderState
import com.haebi.petworld.data.PetPhotoStore
import com.haebi.petworld.reminders.CareReminders
import com.haebi.petworld.reminders.rememberReminderPermission
import com.haebi.petworld.ui.components.PetAvatar
import com.haebi.petworld.ui.components.PetPrimaryButton
import com.haebi.petworld.ui.components.PetSecondaryButton
import com.haebi.petworld.ui.theme.PetSpacing
import java.io.IOException
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val LocalHealthSaving = staticCompositionLocalOf { false }

@Composable
internal fun HealthDate(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    optional: Boolean = false,
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val change by rememberUpdatedState(onChange)
    val editable = !LocalHealthSaving.current
    var open by rememberSaveable { mutableStateOf(false) }
    PetSecondaryButton("$label  ${value.ifBlank { "날짜 선택" }}", {
        focus.clearFocus()
        open = true
    }, Modifier.fillMaxWidth(), editable)
    if (optional && value.isNotBlank()) {
        TextButton(onClick = { change("") }, enabled = editable) { Text("$label 선택 해제") }
    }
    if (open) DisposableEffect(context, label) {
        val date = runCatching { LocalDate.parse(value) }.getOrElse { LocalDate.now() }
        val zone = ZoneId.systemDefault()
        val picker = DatePickerDialog(context, { _, year, month, day ->
            change(LocalDate.of(year, month + 1, day).toString())
        }, date.year, date.monthValue - 1, date.dayOfMonth)
        picker.datePicker.minDate = LocalDate.of(1900, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        picker.datePicker.maxDate = LocalDate.of(9999, 12, 31).atStartOfDay(zone).toInstant().toEpochMilli()
        picker.updateDate(date.year, date.monthValue - 1, date.dayOfMonth)
        picker.setTitle(label)
        picker.setOnDismissListener { open = false }
        picker.show()
        onDispose {
            picker.setOnDismissListener(null)
            picker.dismiss()
        }
    }
}

@Composable
internal fun HealthTime(label: String, value: String, onChange: (String) -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val change by rememberUpdatedState(onChange)
    var open by rememberSaveable { mutableStateOf(false) }
    PetSecondaryButton("$label  ${value.ifBlank { "시각 선택" }}", {
        focus.clearFocus()
        open = true
    }, Modifier.fillMaxWidth(), !LocalHealthSaving.current)
    if (open) DisposableEffect(context, label) {
        val time = runCatching { LocalTime.parse(value) }.getOrElse { LocalTime.now() }
        val picker = TimePickerDialog(context, { _, hour, minute ->
            change(LocalTime.of(hour, minute).toString())
        }, time.hour, time.minute, true)
        picker.setTitle(label)
        picker.setOnDismissListener { open = false }
        picker.show()
        onDispose {
            picker.setOnDismissListener(null)
            picker.dismiss()
        }
    }
}

@Composable
internal fun HealthText(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    max: Int = 120,
    multiline: Boolean = false,
) {
    var tooLong by remember(label, max) { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = {
            tooLong = it.length > max
            if (!tooLong || it.length < value.length) onChange(it)
        },
        label = { Text(label) },
        enabled = !LocalHealthSaving.current,
        modifier = Modifier.fillMaxWidth(),
        singleLine = !multiline,
        minLines = if (multiline) 3 else 1,
        maxLines = if (multiline) 6 else 1,
        isError = tooLong || value.length > max,
        supportingText = if (tooLong || value.length > max) {
            { Text("${max}자 이내로 입력해 주세요.") }
        } else null,
    )
}

@Composable
internal fun HealthPhoto(
    store: PetPhotoStore,
    existing: String?,
    picked: String?,
    onPick: (String?) -> Unit,
) {
    val focus = LocalFocusManager.current
    val editable = !LocalHealthSaving.current
    var failed by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        failed = uri != null && uri.scheme != "content"
        if (!failed) onPick(uri?.toString())
    }
    Text("사진 또는 증빙 이미지 (선택)", style = MaterialTheme.typography.labelLarge)
    if (existing != null) ObservationPhoto(store, existing, "저장된 건강 기록 사진")
    if (picked != null) {
        PetAvatar(
            photoStore = store, name = "건강 기록", photoFile = null, previewUri = picked,
            modifier = Modifier.clearAndSetSemantics { contentDescription = "새로 선택한 건강 기록 사진" },
            size = 112.dp, shape = MaterialTheme.shapes.medium, contentScale = ContentScale.Fit,
        )
        if (existing != null) Text("저장하면 새 사진이 이 기록에 연결돼요.")
        TextButton(onClick = { onPick(null) }, enabled = editable) { Text("새 사진 선택 취소") }
    }
    PetSecondaryButton(if (existing == null && picked == null) "사진 선택" else "다른 사진 선택", {
        focus.clearFocus()
        failed = runCatching {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }.isFailure
    }, Modifier.fillMaxWidth(), editable)
    if (failed) Text("사진을 선택하지 못했어요. 다시 시도해 주세요.", color = MaterialTheme.colorScheme.error)
}

@Composable
internal fun HealthReminder(enabled: Boolean, onChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val allowed = reminderAllowed()
    val editable = !LocalHealthSaving.current
    var denied by rememberSaveable { mutableStateOf(false) }
    var settingsFailed by remember { mutableStateOf(false) }
    val request = rememberReminderPermission { granted ->
        denied = !granted
        onChange(granted)
    }
    Row(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = PetSpacing.minTouchTarget)
            .toggleable(value = enabled, enabled = editable, role = Role.Switch) {
                if (it) request() else onChange(false)
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PetSpacing.medium),
    ) {
        Text("이 일정 알림", Modifier.weight(1f))
        Switch(checked = enabled, onCheckedChange = null, enabled = editable)
    }
    if ((denied || enabled) && !allowed) {
        Text("기기 알림이 꺼져 있어요. 일정은 앱에서 확인할 수 있어요.",
            Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        TextButton(onClick = { settingsFailed = !CareReminders.openSettings(context) }, enabled = editable) {
            Text("기기 알림 설정")
        }
        if (settingsFailed) Text("휴대전화 설정에서 PetWorld 알림을 확인해 주세요.")
    }
}

// Only pass a static, user-facing message here. Platform exceptions may contain paths or provider details.
internal class HealthInputError(val guidance: String) : IllegalArgumentException(guidance)

private fun saveGuidance(error: Exception): String = when (error) {
    is HealthInputError -> error.guidance
    is DateTimeParseException -> "날짜와 시각을 확인한 뒤 다시 저장해 주세요."
    is SecurityException -> "사진 접근 권한을 확인하고 사진을 다시 선택해 주세요."
    is IOException -> "기기 저장 공간과 선택한 파일을 확인한 뒤 다시 시도해 주세요."
    is IllegalArgumentException -> "필수 항목과 입력한 값을 확인해 주세요."
    else -> "저장하지 못했어요. 입력 내용을 확인한 뒤 다시 시도해 주세요."
}

@Composable
internal fun HealthDialog(
    title: String,
    onDismiss: () -> Unit,
    onSave: suspend () -> Result<Unit>,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    KeepCareInputVisible(true)
    val close by rememberUpdatedState(onDismiss)
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!saving) close() },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                error?.let {
                    Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error)
                }
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(PetSpacing.small),
                ) {
                    CompositionLocalProvider(LocalHealthSaving provides saving) { content() }
                }
            }
        },
        confirmButton = {
            val focus = LocalFocusManager.current
            PetPrimaryButton(if (saving) "저장 중" else "저장", {
                if (!saving) {
                    saving = true
                    error = null
                    focus.clearFocus()
                    scope.launch {
                        try {
                            onSave().getOrThrow()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = saveGuidance(failure)
                            return@launch
                        } finally {
                            saving = false
                        }
                        close()
                    }
                }
            }, enabled = !saving)
        },
        dismissButton = {
            TextButton(onClick = { close() }, enabled = !saving) { Text("취소") }
        },
    )
}


@Composable
internal fun healthReminderLabel(reminder: HealthReminderState?, failed: Boolean): String = when {
    reminder == null && failed -> "알림 상태를 불러오지 못했어요."
    reminder == null -> "알림 상태 확인 중"
    reminder.enabled && !reminderAllowed() -> "기기에서 알림 차단"
    reminder.needsConsent && reminder.enabled -> "일부 알림 재확인 필요"
    reminder.needsConsent -> "알림 재확인 필요"
    reminder.enabled -> "알림 켜짐"
    else -> "알림 꺼짐"
}

@Composable
internal fun HealthReminderUnavailableDialog(failed: Boolean, retry: () -> Unit, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text("기존 알림 확인") },
        text = {
            Text(if (failed) "일정을 불러오지 못했어요. 다시 불러온 뒤 기록을 수정해 주세요."
                else "일정과 알림 설정을 불러오고 있어요.")
        },
        confirmButton = {
            if (failed) TextButton(onClick = retry) { Text("다시 불러오기") }
        },
        dismissButton = { TextButton(onClick = close) { Text("취소") } },
    )
}
