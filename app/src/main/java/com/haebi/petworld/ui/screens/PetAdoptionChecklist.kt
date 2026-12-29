package com.haebi.petworld.ui.screens

import android.app.DatePickerDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.haebi.petworld.data.AdoptionChecklist
import com.haebi.petworld.data.validationError
import com.haebi.petworld.ui.components.PetSecondaryButton
import com.haebi.petworld.ui.components.PetSettingsAction
import com.haebi.petworld.ui.components.PetSurfaceCard
import com.haebi.petworld.ui.theme.PetSpacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

private val checklistDateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    .withLocale(Locale.KOREAN)

private enum class ChecklistDialog { VaccinationHelp, VaccinationDate, Clinic, Emergency }

@Composable
fun PetAdoptionChecklistCard(
    petId: String,
    checklist: AdoptionChecklist,
    onSave: suspend (AdoptionChecklist) -> Result<Unit>,
    showAdoptionTasks: Boolean = true,
) {
    key(petId) {
        val scope = rememberCoroutineScope()
        var savedChecklist by remember(checklist) { mutableStateOf(checklist) }
        var dialog by rememberSaveable { mutableStateOf<ChecklistDialog?>(null) }
        var saving by remember { mutableStateOf(false) }
        var saveError by remember { mutableStateOf<String?>(null) }
        KeepCareInputVisible(dialog != null || saving)

        fun openDialog(target: ChecklistDialog) {
            saveError = null
            dialog = target
        }

        fun save(updated: AdoptionChecklist, afterSave: () -> Unit = {}) {
            if (saving) return
            saveError = updated.validationError()
            if (saveError != null) return
            saving = true
            scope.launch {
                try {
                    onSave(updated).getOrThrow()
                    savedChecklist = updated
                    afterSave()
                } catch (exception: CancellationException) {
                    throw exception
                } catch (_: Exception) {
                    saveError = "저장하지 못했습니다. 다시 시도해 주세요."
                } finally {
                    saving = false
                }
            }
        }

        PetSurfaceCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                if (showAdoptionTasks) "입양 초기 체크리스트" else "접종·병원",
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            Column {
                if (showAdoptionTasks) {
                    ChecklistToggle("접종 이력 확인", savedChecklist.vaccinationHistoryChecked, !saving) {
                        save(savedChecklist.copy(vaccinationHistoryChecked = it))
                    }
                }
                val vaccinationDate = savedChecklist.nextVaccinationDate
                Text(
                    if (vaccinationDate != null && vaccinationDate.isBefore(LocalDate.now()))
                        "저장한 접종일이 지났습니다. 다음 일정을 확인해 주세요."
                    else "보호자가 입력한 접종일만 표시해요. 건강 탭에서 알림을 선택할 수 있어요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val dateLabel = vaccinationDate?.let { "다음 접종일 ${it.format(checklistDateFormat)}" }
                    ?: "다음 접종일 등록"
                FlowRow(horizontalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                    if (showAdoptionTasks) {
                        if (!savedChecklist.vaccinationHistoryChecked || vaccinationDate == null) {
                            TextButton(onClick = { openDialog(ChecklistDialog.VaccinationHelp) }) {
                                Text("병원에 확인")
                            }
                        }
                        PetSecondaryButton(
                            label = dateLabel,
                            onClick = { openDialog(ChecklistDialog.VaccinationDate) },
                            enabled = !saving,
                        )
                    } else {
                        PetSettingsAction(
                            label = dateLabel,
                            onClick = { openDialog(ChecklistDialog.VaccinationDate) },
                            enabled = !saving,
                        )
                    }
                    if (vaccinationDate != null) {
                        TextButton(
                            onClick = { save(savedChecklist.copy(nextVaccinationDate = null)) },
                            enabled = !saving,
                        ) { Text("다음 접종일 지우기") }
                    }
                }
            }
            if (showAdoptionTasks) {
                ChecklistToggle("첫 검진 예약", savedChecklist.firstCheckupBooked, !saving) {
                    save(savedChecklist.copy(firstCheckupBooked = it))
                }
            }
            val clinicPhone = savedChecklist.clinicPhone
            if (clinicPhone.isNotBlank()) {
                Text(
                    listOf(savedChecklist.clinicName, clinicPhone)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            val contactLabel = if (clinicPhone.isBlank()) "병원 연락처 저장" else "병원 연락처 수정"
            if (showAdoptionTasks) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                    PetSecondaryButton(
                        label = contactLabel,
                        onClick = { openDialog(ChecklistDialog.Clinic) },
                        enabled = !saving,
                    )
                    TextButton(onClick = { openDialog(ChecklistDialog.Emergency) }) {
                        Text("응급 진료 안내")
                    }
                }
            } else {
                PetSettingsAction(
                    label = contactLabel,
                    onClick = { openDialog(ChecklistDialog.Clinic) },
                    enabled = !saving,
                )
                if (clinicPhone.isNotBlank()) ClinicDialAction(clinicPhone)
                ClinicGuidanceActions(
                    onVaccinationHelp = { openDialog(ChecklistDialog.VaccinationHelp) },
                    onEmergency = { openDialog(ChecklistDialog.Emergency) },
                )
            }
            if (dialog != ChecklistDialog.Clinic) {
                if (saving) Text("저장 중…", style = MaterialTheme.typography.bodyMedium)
                saveError?.let { ChecklistError(it) }
            }
        }

        when (dialog) {
            ChecklistDialog.VaccinationDate -> VaccinationDatePicker(
                initialDate = savedChecklist.nextVaccinationDate ?: LocalDate.now(),
                onDateSelected = { save(savedChecklist.copy(nextVaccinationDate = it)) },
                onDismiss = { dialog = null },
            )
            ChecklistDialog.Clinic -> ClinicContactDialog(
                checklist = savedChecklist,
                saving = saving,
                error = saveError,
                onEdit = { saveError = null },
                onDismiss = {
                    dialog = null
                    saveError = null
                },
                onSave = { updated -> save(updated) { dialog = null } },
            )
            ChecklistDialog.VaccinationHelp, ChecklistDialog.Emergency -> ClinicGuidanceDialog(
                checklist = savedChecklist,
                isEmergency = dialog == ChecklistDialog.Emergency,
                onDismiss = { dialog = null },
            )
            null -> Unit
        }
    }
}

@Composable
private fun ClinicGuidanceActions(onVaccinationHelp: () -> Unit, onEmergency: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 288.dp || LocalDensity.current.fontScale >= 1.3f) {
            Column(verticalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                PetSecondaryButton("병원에 확인", onVaccinationHelp, Modifier.fillMaxWidth())
                PetSecondaryButton("응급 진료 안내", onEmergency, Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PetSpacing.small)) {
                PetSecondaryButton("병원에 확인", onVaccinationHelp, Modifier.weight(1f))
                PetSecondaryButton("응급 진료 안내", onEmergency, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ChecklistToggle(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = PetSpacing.minTouchTarget)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = PetSpacing.xSmall),
        horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun VaccinationDatePicker(
    initialDate: LocalDate,
    onDateSelected: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val selectDate by rememberUpdatedState(onDateSelected)
    val dismiss by rememberUpdatedState(onDismiss)
    DisposableEffect(context) {
        val zone = ZoneId.systemDefault()
        val datePicker = DatePickerDialog(
            context,
            { _, year, month, day -> selectDate(LocalDate.of(year, month + 1, day)) },
            initialDate.year,
            initialDate.monthValue - 1,
            initialDate.dayOfMonth,
        )
        datePicker.datePicker.minDate = LocalDate.of(1900, 1, 1)
            .atStartOfDay(zone).toInstant().toEpochMilli()
        datePicker.datePicker.maxDate = LocalDate.of(9999, 12, 31)
            .atStartOfDay(zone).toInstant().toEpochMilli()
        datePicker.updateDate(initialDate.year, initialDate.monthValue - 1, initialDate.dayOfMonth)
        datePicker.setTitle("병원에서 확인한 다음 접종일")
        datePicker.setOnDismissListener { dismiss() }
        datePicker.show()
        onDispose {
            datePicker.setOnDismissListener(null)
            datePicker.dismiss()
        }
    }
}

@Composable
private fun ClinicContactDialog(
    checklist: AdoptionChecklist,
    saving: Boolean,
    error: String?,
    onEdit: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (AdoptionChecklist) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(checklist.clinicName) }
    var phone by rememberSaveable { mutableStateOf(checklist.clinicPhone) }
    val updated = checklist.copy(clinicName = name.trim(), clinicPhone = phone.trim())
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("병원 연락처") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PetSpacing.small),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        onEdit()
                    },
                    label = { Text("병원 이름 (선택)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = !saving,
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = {
                        phone = it
                        onEdit()
                    },
                    label = { Text("병원 전화번호") },
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    enabled = !saving,
                )
                error?.let { ChecklistError(it) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(updated) }, enabled = !saving && updated != checklist) {
                Text(if (saving) "저장 중…" else "저장")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text("취소") }
        },
    )
}

@Composable
private fun ClinicGuidanceDialog(
    checklist: AdoptionChecklist,
    isEmergency: Boolean,
    onDismiss: () -> Unit,
) {
    val phone = checklist.clinicPhone
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isEmergency) "응급 진료 안내" else "접종 이력과 일정 확인") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PetSpacing.medium),
            ) {
                if (isEmergency) {
                    Text(
                        "다음 증상이 있으면 즉시 응급 진료가 가능한 동물병원으로 가세요.",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text("반려동물이 숨쉬기 어려워합니다.")
                    Text("고양이가 반복해서 배뇨를 시도하지만 소변이 거의 또는 전혀 나오지 않습니다.")
                } else {
                    Text("접종 이력이나 다음 접종일이 확실하지 않으면 동물병원에 확인하세요.")
                }
                if (phone.isNotBlank()) {
                    Text("${checklist.clinicName.ifBlank { "저장한 동물병원" }} · $phone")
                    ClinicDialAction(phone)
                } else {
                    Text(
                        if (isEmergency) {
                            "저장된 병원 번호가 없습니다. 지도에서 가까운 24시간 동물병원이나 응급 동물병원을 찾아 바로 이동하세요."
                        } else {
                            "저장된 병원 번호가 없습니다. 평소 이용하는 동물병원에 문의해 주세요."
                        }
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("닫기") } },
    )
}

@Composable
private fun ClinicDialAction(phone: String) {
    val context = LocalContext.current
    var dialError by remember(phone) { mutableStateOf(false) }
    PetSecondaryButton(
        label = "병원 전화 앱 열기",
        modifier = Modifier.fillMaxWidth(),
        onClick = {
            val digits = phone.filter { it in '0'..'9' }
            val dialNumber = if (phone.startsWith('+')) "+$digits" else digits
            val intent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", dialNumber, null))
            dialError = try {
                context.startActivity(intent)
                false
            } catch (_: ActivityNotFoundException) {
                true
            } catch (_: SecurityException) {
                true
            }
        },
    )
    if (dialError) ChecklistError("전화 앱을 열지 못했습니다. 표시된 번호로 직접 연락해 주세요.")
}

@Composable
private fun ChecklistError(message: String) {
    Text(
        message,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
    )
}
