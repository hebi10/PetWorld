package com.haebi.petworld.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.haebi.petworld.data.ThemePreferences
import com.haebi.petworld.data.backup.BackupPreview
import com.haebi.petworld.data.backup.BackupProblem
import com.haebi.petworld.data.backup.MissingLocalPhoto
import com.haebi.petworld.data.backup.PetWorldBackupExporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

internal sealed interface BackupStage {
    data object Idle : BackupStage
    data object ExportPassword : BackupStage
    data object AwaitingExportDestination : BackupStage
    data object Exporting : BackupStage
    data object AwaitingRestoreFile : BackupStage
    data class RestorePassword(val source: Uri, val error: String? = null) : BackupStage
    data object CheckingBackup : BackupStage
    data class PendingConfirmation(val source: Uri, val fileName: String, val preview: BackupPreview) : BackupStage
    data object Restoring : BackupStage
    data class Restored(val summary: String, val hasSchedules: Boolean = false) : BackupStage
}

internal const val MIN_EXPORT_PASSWORD_LENGTH = 8

internal fun exportPasswordReady(password: String, confirmation: String): Boolean =
    password.length >= MIN_EXPORT_PASSWORD_LENGTH && password == confirmation

internal data class BackupFeedback(
    val message: String,
    val error: Boolean = false,
    val missingPhoto: MissingLocalPhoto? = null,
)

private fun Exception.backupFeedback(fallback: String): BackupFeedback {
    val problem = generateSequence<Throwable>(this) { it.cause }.filterIsInstance<BackupProblem>().firstOrNull()
    return BackupFeedback(problem?.guidance ?: fallback, error = true, missingPhoto = problem as? MissingLocalPhoto)
}

/** Holds pending picker results and active operations in the Activity ViewModel's memory. */
class PetBackupUiState(
    appContext: Context,
    private val scope: CoroutineScope,
    private val previewRestore: suspend (Uri, CharArray) -> Result<BackupPreview>,
    private val restore: suspend (Uri, CharArray, BackupPreview) -> Result<Unit>,
    private val export: suspend (Uri, CharArray) -> Unit = PetWorldBackupExporter(appContext)::exportToUri,
) {
    private val context = appContext.applicationContext
    private val preferences = ThemePreferences(context)
    internal val lastBackupMillis = preferences.lastBackupMillis
    private var pendingPassword: CharArray? = null
    // Keep drafts in the ViewModel across rotation, never in persisted Activity state.
    internal var passwordInput by mutableStateOf("")
    internal var confirmationInput by mutableStateOf("")

    internal var reviewReminders by mutableStateOf(false)
    internal var stage: BackupStage by mutableStateOf(BackupStage.Idle)
        private set
    internal var feedback: BackupFeedback? by mutableStateOf(null)
        private set

    internal fun startExport() {
        if (stage != BackupStage.Idle) return
        feedback = null
        stage = BackupStage.ExportPassword
    }

    internal fun chooseExportDestination(password: CharArray, launch: (String) -> Unit) {
        if (stage != BackupStage.ExportPassword) {
            password.fill('\u0000')
            return
        }
        clearInputs()
        pendingPassword = password
        stage = BackupStage.AwaitingExportDestination
        try {
            launch("PetWorld-${LocalDate.now()}.petworld")
        } catch (_: Exception) {
            clear()
            feedback = BackupFeedback("저장 위치 선택기를 열지 못했습니다.", error = true)
        }
    }

    fun onExportDestination(destination: Uri?) {
        if (stage != BackupStage.AwaitingExportDestination) {
            if (stage == BackupStage.Idle && destination != null) {
                feedback = BackupFeedback("백업이 중단되었습니다. 새로 백업을 시작해 주세요.", error = true)
            }
            return
        }
        val password = takePassword()
        if (destination == null || password == null) {
            password?.fill('\u0000')
            stage = BackupStage.Idle
            return
        }

        stage = BackupStage.Exporting
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                export(destination, password)
                // Export already succeeded. A timestamp failure must never remove the saved document.
                val marked = withContext(NonCancellable) {
                    runCatching { preferences.markBackupCreated() }.isSuccess
                }
                feedback = BackupFeedback(if (marked) "암호화 백업 파일을 저장했습니다."
                    else "백업 파일을 저장했지만 최근 백업 일시는 기록하지 못했습니다.")
            } catch (cancelled: CancellationException) {
                removeIncompleteExport(destination)
                throw cancelled
            } catch (failure: Exception) {
                removeIncompleteExport(destination)
                feedback = failure.backupFeedback("백업 파일을 저장하지 못했습니다. 저장 위치를 확인해 주세요.")
            } finally {
                password.fill('\u0000')
                stage = BackupStage.Idle
            }
        }
    }

    internal fun chooseRestoreFile(launch: () -> Unit) {
        if (stage != BackupStage.Idle) return
        feedback = null
        stage = BackupStage.AwaitingRestoreFile
        try {
            launch()
        } catch (_: Exception) {
            stage = BackupStage.Idle
            feedback = BackupFeedback("백업 파일 선택기를 열지 못했습니다.", error = true)
        }
    }

    fun onRestoreFile(source: Uri?) {
        if (stage != BackupStage.AwaitingRestoreFile && stage != BackupStage.Idle) return
        stage = if (source == null) BackupStage.Idle else BackupStage.RestorePassword(source)
    }

    internal fun checkRestore(password: CharArray) {
        val request = stage as? BackupStage.RestorePassword
        if (request == null || password.isEmpty()) {
            password.fill('\u0000')
            return
        }
        clearInputs()
        stage = BackupStage.CheckingBackup
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val preview = previewRestore(request.source, password).getOrThrow()
                val fileName = restoreFileName(request.source)
                pendingPassword = password
                stage = BackupStage.PendingConfirmation(request.source, fileName, preview)
            } catch (cancelled: CancellationException) {
                stage = BackupStage.Idle
                throw cancelled
            } catch (failure: Exception) {
                stage = request.copy(error = failure.backupFeedback("백업을 열지 못했습니다. 암호와 파일을 확인해 주세요.").message)
            } finally {
                if (pendingPassword !== password) password.fill('\u0000')
            }
        }
    }

    internal fun confirmRestore() {
        val confirmation = stage as? BackupStage.PendingConfirmation ?: return
        val password = takePassword() ?: return clear()
        stage = BackupStage.Restoring
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                restore(confirmation.source, password, confirmation.preview).getOrThrow()
                val data = confirmation.preview
                val summary = "반려동물 ${data.petNames.size}마리, 생활 기록 ${data.recordCount}건, " +
                    "건강수첩 ${data.healthCount}건, 돌봄 일정 ${data.routineCount}건을 복원했습니다."
                stage = BackupStage.Restored(
                    if (data.routineCount == 0) summary
                    else "$summary\n\n기존 알림은 꺼져 있어요. 지금 또는 더보기에서 받을 알림을 다시 선택해 주세요.",
                    hasSchedules = data.routineCount > 0,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                feedback = failure.backupFeedback("백업 복원에 실패했습니다. 현재 데이터를 확인해 주세요.")
            } finally {
                password.fill('\u0000')
                if (stage == BackupStage.Restoring) stage = BackupStage.Idle
            }
        }
    }

    internal fun dismissDialog() {
        when (stage) {
            BackupStage.ExportPassword, is BackupStage.RestorePassword,
            is BackupStage.PendingConfirmation, is BackupStage.Restored -> clear()
            else -> Unit
        }
    }

    fun clear() {
        clearInputs()
        takePassword()?.fill('\u0000')
        stage = BackupStage.Idle
    }

    private fun clearInputs() {
        passwordInput = ""
        confirmationInput = ""
    }

    private fun takePassword(): CharArray? = pendingPassword.also { pendingPassword = null }

    private suspend fun restoreFileName(source: Uri): String {
        if (source.scheme == "file") return source.lastPathSegment.orEmpty().ifBlank { "선택한 백업 파일" }
        val name = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor ->
                        val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
                    }
            }.getOrNull()
        }
        return name.orEmpty().ifBlank { "선택한 백업 파일" }
    }

    private suspend fun removeIncompleteExport(destination: Uri) {
        withContext(NonCancellable + Dispatchers.IO) {
            // CreateDocument returns a new document, even if its suggested name already exists.
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, destination) }
        }
    }
}
