package com.haebi.petworld.data.backup

import android.content.Context
import android.util.AtomicFile
import androidx.room.withTransaction
import com.haebi.petworld.data.ThemePreferences
import com.haebi.petworld.data.room.PetWorldDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.SecureRandom

/**
 * One process-wide write gate. All profile, care and preferences writes acquire this mutex.
 * Backup snapshot collection and restore also acquire it; do not acquire recursively.
 */
object PetWorldMutationGate {
    val mutex = Mutex()
}

/**
 * Durable pre-restore snapshot. The marker is committed only after a complete, fsynced backup.
 * Keeping the marker until after DB, photos and settings are committed makes restart recovery
 * repeatable if the process is killed midway through restore.
 */
class PetWorldRecoveryJournal(private val context: Context) {
    private val directory = File(context.noBackupFilesDir, "petworld_restore_journal")
    private val archive get() = File(directory, "previous.petworld")
    private val introducedPhotos get() = File(directory, "introduced-photos.txt")
    private val legacyOriginalPhotos get() = File(directory, "original-photos.txt")
    private val marker get() = AtomicFile(File(directory, "pending"))

    suspend fun begin(
        database: PetWorldDatabase,
        preferences: ThemePreferences,
        incomingNewPhotos: Set<String> = emptySet(),
    ) {
        check(!hasPending()) { "이전 복원을 먼저 복구해야 합니다." }
        require(incomingNewPhotos.all(backupPhotoName::matches)) { "복구 사진 이름이 올바르지 않습니다." }
        if (directory.exists()) check(directory.deleteRecursively())
        check(directory.mkdirs()) { "복구 저널 폴더를 만들 수 없습니다." }
        val secret = ByteArray(32).also(SecureRandom()::nextBytes)
        val password = secret.joinToString("") { "%02x".format(it) }.toCharArray()
        try {
            archive.outputStream().use { stream ->
                PetWorldBackupExporter(context, database, preferences)
                    .exportUnderGate(stream, password)
                stream.fd.sync()
            }
            archive.inputStream().use { snapshot ->
                PetWorldBackupRestorer(context, database, preferences).verifyJournalSnapshot(snapshot, password)
            }
            introducedPhotos.outputStream().use { index ->
                index.write(incomingNewPhotos.sorted().joinToString("\n").toByteArray(Charsets.US_ASCII))
                index.fd.sync()
            }
            val output = marker.startWrite()
            try {
                output.write(password.concatToString().toByteArray(Charsets.US_ASCII))
                marker.finishWrite(output)
            } catch (error: Exception) {
                marker.failWrite(output)
                throw error
            }
        } catch (error: Exception) {
            if (!hasPending()) directory.deleteRecursively()
            throw error
        } finally {
            secret.fill(0)
            password.fill('\u0000')
        }
    }

    fun hasPending(): Boolean = File(directory, "pending").exists()

    suspend fun cleanAbandonedIfIdle() = withContext(Dispatchers.IO) {
        if (PetWorldMutationGate.mutex.tryLock()) {
            try {
                cleanAbandonedRestoreWorkspaces(context.cacheDir)
            } finally {
                PetWorldMutationGate.mutex.unlock()
            }
        }
    }

    suspend fun recoverIfPending(database: PetWorldDatabase, preferences: ThemePreferences): Boolean =
        PetWorldMutationGate.mutex.withLock {
            cleanAbandonedRestoreWorkspaces(context.cacheDir)
            if (!hasPending()) return@withLock false
            check(archive.isFile) { "복구 저널 데이터가 없습니다. 앱 데이터를 수정하지 않습니다." }
            val cleanupCandidates = if (introducedPhotos.isFile) {
                introducedPhotos.readNames()
            } else {
                // Older journals lack an incoming-file list. Clean only files linked by the interrupted DB.
                check(legacyOriginalPhotos.isFile) { "복구 사진 목록을 찾을 수 없습니다." }
                referencedPhotos(database) - legacyOriginalPhotos.readNames()
            }
            val password = marker.openRead().use {
                String(it.readBytes(), Charsets.US_ASCII).toCharArray()
            }
            try {
                archive.inputStream().use {
                    PetWorldBackupRestorer(context, database, preferences)
                        .restoreFromJournal(it, password)
                }
                deleteBackupPhotos(File(context.filesDir, "pet_photos"), cleanupCandidates - referencedPhotos(database))
                complete()
                true
            } finally {
                password.fill('\u0000')
            }
        }

    private suspend fun referencedPhotos(database: PetWorldDatabase): Set<String> =
        database.withTransaction {
            backupPhotoReferences(
                database.petDao().list(), database.careDao().listAll(), database.healthDao().listAll(),
            )
        }

    private fun File.readNames(): Set<String> = readLines(Charsets.US_ASCII)
        .filter(backupPhotoName::matches).toSet()

    fun complete() {
        // Commit recovery completion first. Orphaned archives are harmless without a marker.
        marker.delete()
        check(!hasPending()) { "복구 완료 표시를 정리하지 못했습니다." }
        directory.deleteRecursively()
    }
}

private val restoreWorkspaceName = Regex("petworld-restore-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")

private fun cleanAbandonedRestoreWorkspaces(cache: File) {
    cache.listFiles()?.filter { it.isDirectory && restoreWorkspaceName.matches(it.name) }
        ?.forEach { workspace -> runCatching { workspace.deleteRecursively() } }
}
