package com.haebi.petworld.ui.screens

import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import com.haebi.petworld.ui.components.PetSurfaceCard
import com.haebi.petworld.ui.icons.PetIcons
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.catch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.haebi.petworld.ui.components.PetSettingsAction
import com.haebi.petworld.ui.components.PetSecondaryButton
import com.haebi.petworld.ui.theme.PetSpacing
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun PetBackupSection(
    state: PetBackupUiState,
    onPickRestore: () -> Unit,
    onLocatePhoto: (String, String?) -> Unit,
    canExport: Boolean = true,
) {
    val stage = state.stage
    val enabled = stage == BackupStage.Idle
    val progress = when (stage) {
        BackupStage.AwaitingExportDestination -> "저장 위치를 선택해 주세요."
        BackupStage.Exporting -> "암호화 백업을 저장하는 중입니다."
        BackupStage.AwaitingRestoreFile -> "복원할 백업 파일을 선택해 주세요."
        BackupStage.CheckingBackup -> "백업 파일과 암호를 확인하는 중입니다."
        BackupStage.Restoring -> "백업 데이터를 복원하는 중입니다."
        else -> null
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PetSpacing.small),
    ) {
        if (canExport) {
            Text(
                "데이터 관리",
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            val history = remember(state) {
                state.lastBackupMillis.map { time ->
                    if (time == null) "이 기기에 백업 기록 없음"
                    else "최근 백업 생성 · " + BACKUP_DATE.format(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()))
                }.catch { emit("백업 기록을 불러오지 못했어요.") }
            }
            val statusLabel by history.collectAsStateWithLifecycle(initialValue = "백업 확인 중")
            PetSurfaceCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PetSpacing.small),
                ) {
                    Icon(PetIcons.Info, null, Modifier.size(22.dp))
                    Column(Modifier.weight(1f)) {
                        Text("백업 상태", style = MaterialTheme.typography.titleSmall)
                        Text(statusLabel, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PetSettingsAction("암호화 백업 생성", state::startExport, enabled, icon = PetIcons.Lock)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PetSettingsAction("백업 파일 복원", { state.chooseRestoreFile(onPickRestore) }, enabled,
                    icon = PetIcons.Import)
            }
        } else PetSecondaryButton(
            label = "백업 파일 복원",
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            onClick = { state.chooseRestoreFile(onPickRestore) },
        )
        if (canExport) Text(
            "프로필, 기록, 사진, 일정과 설정을 암호화합니다. 복원하면 현재 자료가 교체됩니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val feedback = state.feedback
        val status = progress ?: feedback?.message
        if (status != null) {
            Text(
                status,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
                color = if (progress == null && feedback?.error == true) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
            if (enabled) feedback?.missingPhoto?.let { missing ->
                PetSecondaryButton(
                    label = if (missing.recordId == null) "프로필 확인" else "해당 기록 확인",
                    onClick = { onLocatePhoto(missing.petId, missing.recordId) },
                )
            }
        }
    }
}

@Composable
fun PetBackupDialogs(state: PetBackupUiState, launchExport: (String) -> Unit) {
    when (val stage = state.stage) {
        BackupStage.ExportPassword -> ExportPasswordDialog(state, launchExport)
        is BackupStage.RestorePassword -> RestorePasswordDialog(state, stage.error)
        is BackupStage.PendingConfirmation -> RestoreConfirmationDialog(state, stage)
        is BackupStage.Restored -> AlertDialog(
            onDismissRequest = state::dismissDialog,
            title = { Text("복원 완료") },
            text = { Text(stage.summary, modifier = Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                if (stage.hasSchedules) TextButton(onClick = {
                    state.dismissDialog()
                    state.reviewReminders = true
                }) { Text("알림 다시 설정") }
                else TextButton(onClick = state::dismissDialog) { Text("확인") }
            },
            dismissButton = {
                if (stage.hasSchedules) TextButton(onClick = state::dismissDialog) { Text("나중에") }
            },
        )
        else -> Unit
    }
}

@Composable
private fun ExportPasswordDialog(state: PetBackupUiState, launchExport: (String) -> Unit) {
    val password = state.passwordInput
    val confirmation = state.confirmationInput
    val mismatch = confirmation.isNotEmpty() && password != confirmation
    AlertDialog(
        onDismissRequest = state::dismissDialog,
        title = { Text("백업 암호 설정") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PetSpacing.medium),
            ) {
                Text("PetWorld는 암호를 저장하지 않습니다. 암호를 잊으면 백업을 복원할 수 없습니다.")
                OutlinedTextField(
                    value = password,
                    onValueChange = { state.passwordInput = it },
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("암호") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
                    supportingText = {
                        Text(
                            if (password.length < MIN_EXPORT_PASSWORD_LENGTH) "${MIN_EXPORT_PASSWORD_LENGTH}자 이상 입력해 주세요."
                            else "암호 길이 조건을 충족했습니다.",
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = confirmation,
                    onValueChange = { state.confirmationInput = it },
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("암호 확인") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    supportingText = {
                        Text(
                            when {
                                confirmation.isEmpty() -> "같은 암호를 한 번 더 입력해 주세요."
                                mismatch -> "두 암호가 다릅니다. 다시 확인해 주세요."
                                else -> "두 암호가 일치합니다."
                            },
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = mismatch,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = exportPasswordReady(password, confirmation),
                onClick = { state.chooseExportDestination(password.toCharArray(), launchExport) },
            ) { Text("저장 위치 선택") }
        },
        dismissButton = { TextButton(onClick = state::dismissDialog) { Text("취소") } },
    )
}

@Composable
private fun RestorePasswordDialog(state: PetBackupUiState, error: String?) {
    val password = state.passwordInput
    AlertDialog(
        onDismissRequest = state::dismissDialog,
        title = { Text("백업 암호 입력") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PetSpacing.medium),
            ) {
                Text("백업할 때 설정한 암호를 입력해 주세요. 내용을 확인한 뒤 복원 여부를 결정할 수 있습니다.")
                OutlinedTextField(
                    value = password,
                    onValueChange = { state.passwordInput = it },
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("백업 암호") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    isError = error != null && password.isEmpty(),
                    supportingText = {
                        if (error != null && password.isEmpty()) Text(
                            error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    },
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = password.isNotEmpty(),
                onClick = { state.checkRestore(password.toCharArray()) },
            ) { Text("백업 내용 확인") }
        },
        dismissButton = { TextButton(onClick = state::dismissDialog) { Text("취소") } },
    )
}

@Composable
private fun RestoreConfirmationDialog(state: PetBackupUiState, stage: BackupStage.PendingConfirmation) {
    val preview = stage.preview
    val createdAt = preview.createdAtMillis?.let {
        BACKUP_DATE.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))
    } ?: "생성일 정보 없음 (이전 백업)"
    AlertDialog(
        onDismissRequest = state::dismissDialog,
        title = {
            Text("기존 데이터를 교체할까요?", color = MaterialTheme.colorScheme.error)
        },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp),
                verticalArrangement = Arrangement.spacedBy(PetSpacing.medium),
            ) {
                item {
                    Text("현재 프로필, 기록, 사진, 일정과 화면 설정이 백업 내용으로 교체됩니다. 이 작업은 되돌릴 수 없습니다.",
                        color = MaterialTheme.colorScheme.error)
                }
                item {
                    Text(stage.fileName, style = MaterialTheme.typography.titleMedium)
                    Text("백업 생성일 · $createdAt", style = MaterialTheme.typography.bodyMedium)
                }
                item {
                    Text("현재 기기 → 복원 후", modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleMedium)
                }
                item { Text("반려동물  ${preview.currentPetCount}마리 → ${preview.petNames.size}마리") }
                item { Text("보관 중  ${preview.currentArchivedPetCount}마리 → ${preview.archivedPetCount}마리") }
                item { Text("생활 기록  ${preview.currentRecordCount}건 → ${preview.recordCount}건") }
                item { Text("건강수첩  ${preview.currentHealthCount}건 → ${preview.healthCount}건") }
                item { Text("사진  ${preview.currentPhotoCount}장 → ${preview.photoCount}장") }
                item { Text("접종일  ${preview.currentVaccinationCount}건 → ${preview.vaccinationCount}건") }
                item { Text("돌봄 일정  ${preview.currentRoutineCount}건 → ${preview.routineCount}건") }
                item { Text("회차 이력  ${preview.currentOccurrenceCount}건 → ${preview.occurrenceCount}건") }
                if (preview.routineCount > 0) {
                    item { Text("복원한 일정은 이 기기에서 알림을 다시 켜야 알려드립니다.") }
                }
                if (preview.petNames.isNotEmpty()) {
                    item { Text("복원할 반려동물", modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleMedium) }
                }
                items(preview.petNames) { name -> Text(name) }
            }
        },
        confirmButton = {
            TextButton(
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                onClick = state::confirmRestore,
            ) { Text("데이터 교체 및 복원") }
        },
        dismissButton = { TextButton(onClick = state::dismissDialog) { Text("취소") } },
    )
}

private val BACKUP_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.KOREAN)
