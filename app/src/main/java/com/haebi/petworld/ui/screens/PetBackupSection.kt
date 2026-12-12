package com.haebi.petworld.ui.screens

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.haebi.petworld.ui.components.PetPrimaryButton
import com.haebi.petworld.ui.components.PetSecondaryButton
import com.haebi.petworld.ui.components.PetSurfaceCard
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
    PetSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Text("데이터 관리", style = MaterialTheme.typography.titleMedium)
        if (canExport) {
            val lastBackup by state.lastBackupMillis.collectAsStateWithLifecycle(initialValue = null)
            Text(
                lastBackup?.let { millis ->
                    "최근 백업 생성 · " + BACKUP_DATE.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))
                } ?: "최근 백업 생성 일시가 없습니다.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PetPrimaryButton(
                label = "암호화 백업 생성",
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled,
                onClick = state::startExport,
            )
        }
        PetSecondaryButton(
            label = "백업 파일 복원",
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            onClick = { state.chooseRestoreFile(onPickRestore) },
        )
        Text(
            if (canExport) "프로필·생활 기록·사진·설정을 암호화합니다. 복원 시 현재 데이터를 교체하며 암호를 잊으면 파일을 열 수 없습니다."
            else "기존 PetWorld 백업 파일과 암호가 있으면 기록을 복원할 수 있습니다.",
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
        else -> Unit
    }
}

@Composable
private fun ExportPasswordDialog(state: PetBackupUiState, launchExport: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    val mismatch = confirmation.isNotEmpty() && password != confirmation
    AlertDialog(
        onDismissRequest = state::dismissDialog,
        title = { Text("백업 암호 설정") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PetSpacing.medium),
            ) {
                Text("백업 복원에 사용할 암호를 입력하세요. 암호는 기기에 저장되지 않습니다.")
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("암호") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    supportingText = { Text("8자 이상 입력해 주세요.") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = confirmation,
                    onValueChange = { confirmation = it },
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("암호 확인") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    supportingText = {
                        Text(if (mismatch) "암호가 일치하지 않습니다." else "암호와 확인 값이 일치해야 합니다.")
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = mismatch,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = password.length >= 8 && password == confirmation,
                onClick = {
                    val secret = password.toCharArray()
                    password = ""
                    confirmation = ""
                    state.chooseExportDestination(secret, launchExport)
                },
            ) { Text("저장 위치 선택") }
        },
        dismissButton = { TextButton(onClick = state::dismissDialog) { Text("취소") } },
    )
}

@Composable
private fun RestorePasswordDialog(state: PetBackupUiState, error: String?) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = state::dismissDialog,
        title = { Text("백업 암호 입력") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PetSpacing.medium),
            ) {
                Text("선택한 PetWorld 백업 파일의 암호를 입력해 주세요.")
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text("백업 암호") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    isError = error != null,
                    supportingText = { if (error != null) Text(error) },
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = password.isNotEmpty(),
                onClick = {
                    val secret = password.toCharArray()
                    password = ""
                    state.checkRestore(secret)
                },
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
        title = { Text("기존 데이터를 교체할까요?") },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp),
                verticalArrangement = Arrangement.spacedBy(PetSpacing.medium),
            ) {
                item {
                    Text("현재 프로필·생활 기록·사진 연결·화면 설정이 백업 내용으로 교체됩니다.",
                        color = MaterialTheme.colorScheme.error)
                }
                item { Text("현재 기기 · 반려동물 ${preview.currentPetCount}마리 · 생활 기록 ${preview.currentRecordCount}건") }
                item { Text("확인한 백업", style = MaterialTheme.typography.titleSmall) }
                item { Text(stage.fileName) }
                item { Text("백업 생성일 · $createdAt") }
                item { Text("반려동물 ${preview.petNames.size}마리 · 생활 기록 ${preview.recordCount}건") }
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
