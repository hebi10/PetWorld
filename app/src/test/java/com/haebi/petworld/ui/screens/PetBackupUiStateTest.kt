package com.haebi.petworld.ui.screens

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.haebi.petworld.data.backup.BackupPreview
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PetBackupUiStateTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val source = Uri.parse("file:///chosen.petworld")
    private val preview = BackupPreview(null, listOf("나비"), 3, "test-fingerprint")

    @Test fun exportRequiresMatchingPasswordsOfAtLeastEightCharacters() {
        assertFalse(exportPasswordReady("", ""))
        assertFalse(exportPasswordReady("1234567", "1234567"))
        assertFalse(exportPasswordReady("12345678", "12345679"))
        assertTrue(exportPasswordReady("12345678", "12345678"))
    }

    @Test fun draftPasswordsAreClearedWhenLeavingEitherDialog() = runBlocking {
        val state = PetBackupUiState(
            context, this,
            previewRestore = { _, _ -> error("No preview requested") },
            restore = { _, _, _ -> error("No replacement requested") },
        )
        state.startExport()
        state.passwordInput = "draft-example"
        state.confirmationInput = state.passwordInput
        state.dismissDialog()
        assertTrue(state.passwordInput.isEmpty() && state.confirmationInput.isEmpty())
        state.chooseRestoreFile {}
        state.onRestoreFile(source)
        state.passwordInput = "restore-example"
        state.dismissDialog()
        assertTrue(state.passwordInput.isEmpty())
    }

    @Test fun confirmationCannotRunTwiceWhileRestoreIsInProgress() = runBlocking {
        var replacements = 0
        val gate = CompletableDeferred<Unit>()
        val state = PetBackupUiState(
            context, this,
            previewRestore = { _, _ -> Result.success(preview.copy(routineCount = 2)) },
            restore = { _, _, _ ->
                replacements++
                gate.await()
                Result.success(Unit)
            },
        )
        state.chooseRestoreFile {}
        state.onRestoreFile(source)
        state.checkRestore("verify-restore".toCharArray())
        state.confirmRestore()
        state.confirmRestore()
        state.dismissDialog()
        assertEquals(BackupStage.Restoring, state.stage)
        assertEquals(1, replacements)
        gate.complete(Unit)
        coroutineContext[Job]!!.children.toList().forEach { it.join() }
        val result = state.stage as BackupStage.Restored
        assertTrue(result.summary.contains("일정 2건"))
        assertTrue(result.summary.contains("알림"))
        state.dismissDialog()
        assertEquals(BackupStage.Idle, state.stage)
    }

    @Test fun previewWaitsForExplicitConfirmationAndCancelClearsPassword() = runBlocking {
        var restored = 0
        val state = PetBackupUiState(
            context, this,
            previewRestore = { uri, _ ->
                assertEquals(source, uri)
                Result.success(preview)
            },
            restore = { _, _, _ ->
                restored++
                Result.success(Unit)
            },
        )
        state.chooseRestoreFile {}
        state.onRestoreFile(source)
        val password = "test-backup-password".toCharArray()
        state.checkRestore(password)
        coroutineContext[Job]!!.children.toList().forEach { it.join() }

        val confirmation = state.stage as BackupStage.PendingConfirmation
        assertSame(preview, confirmation.preview)
        assertEquals("chosen.petworld", confirmation.fileName)
        assertEquals(0, restored)

        state.dismissDialog()
        assertEquals(BackupStage.Idle, state.stage)
        assertTrue(password.all { it == '\u0000' })
        state.confirmRestore()
        assertEquals(0, restored)
    }

    @Test fun confirmUsesTheVerifiedPreviewAndClearsPasswordAfterRestore() = runBlocking {
        var restored = 0
        val state = PetBackupUiState(
            context, this,
            previewRestore = { _, _ -> Result.success(preview) },
            restore = { uri, secret, expected ->
                assertEquals(source, uri)
                assertSame(preview, expected)
                assertEquals("test-backup-password", secret.concatToString())
                restored++
                Result.success(Unit)
            },
        )
        state.chooseRestoreFile {}
        state.onRestoreFile(source)
        val password = "test-backup-password".toCharArray()
        state.checkRestore(password)
        coroutineContext[Job]!!.children.toList().forEach { it.join() }

        state.confirmRestore()
        coroutineContext[Job]!!.children.toList().forEach { it.join() }
        assertEquals(1, restored)
        assertTrue(state.stage is BackupStage.Restored)
        state.dismissDialog()
        assertEquals(BackupStage.Idle, state.stage)
        assertTrue(password.all { it == '\u0000' })
    }

    @Test fun exportContinuesInOwnerScopeAfterPickerResultWithoutUiCollector() = runBlocking {
        val write = CompletableDeferred<Unit>()
        val state = PetBackupUiState(
            context, this,
            previewRestore = { _, _ -> error("Restore was not requested") },
            restore = { _, _, _ -> error("Restore was not requested") },
            export = { uri, secret ->
                assertEquals(source, uri)
                assertEquals("test-backup-password", secret.concatToString())
                write.await()
            },
        )
        val password = "test-backup-password".toCharArray()
        state.startExport()
        state.chooseExportDestination(password) {}
        assertEquals(BackupStage.AwaitingExportDestination, state.stage)

        state.onExportDestination(source)
        assertEquals(BackupStage.Exporting, state.stage)
        write.complete(Unit)
        coroutineContext[Job]!!.children.toList().forEach { it.join() }

        assertEquals(BackupStage.Idle, state.stage)
        assertEquals("암호화 백업 파일을 저장했습니다.", state.feedback?.message)
        assertTrue(requireNotNull(state.lastBackupMillis.first()) > 0)
        assertTrue(password.all { it == '\u0000' })
    }

    @Test fun canceledExportPickerClearsPasswordWithoutStartingExport() = runBlocking {
        val state = PetBackupUiState(
            context, this,
            previewRestore = { _, _ -> error("Restore was not requested") },
            restore = { _, _, _ -> error("Restore was not requested") },
            export = { _, _ -> error("The canceled export must not start") },
        )
        val password = "test-backup-password".toCharArray()
        state.startExport()
        state.chooseExportDestination(password) {}
        state.onExportDestination(null)

        assertEquals(BackupStage.Idle, state.stage)
        assertTrue(password.all { it == '\u0000' })
    }
}
