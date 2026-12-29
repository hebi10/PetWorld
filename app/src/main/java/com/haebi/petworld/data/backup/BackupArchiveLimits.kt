package com.haebi.petworld.data.backup

import com.haebi.petworld.data.room.CareEntity
import com.haebi.petworld.data.room.HealthEntryEntity
import com.haebi.petworld.data.room.PetEntity
import java.io.File
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream

internal open class BackupProblem(val guidance: String) : IllegalArgumentException(guidance)

internal class MissingLocalPhoto(
    val petId: String,
    val recordId: String?,
    description: String,
) : BackupProblem("${description}의 사진을 읽을 수 없습니다. 사진을 다시 선택하거나 첨부를 해제한 후 다시 시도해 주세요.")

internal val backupPhotoName = Regex("pet_[a-z0-9-]+\\.jpg")

internal fun backupPhotoReferences(
    pets: List<PetEntity>,
    entries: List<CareEntity>,
    health: List<HealthEntryEntity>,
): Set<String> = buildSet {
    pets.mapNotNullTo(this) { it.photoFile }
    entries.mapNotNullTo(this) { it.photoFile }
    health.mapNotNullTo(this) { it.photoFile }
}

/** Callers pass only known paths no longer referenced by the active or recovery data. */
internal fun deleteBackupPhotos(directory: File, names: Set<String>) {
    names.filter(backupPhotoName::matches).forEach { name ->
        runCatching {
            val photo = File(directory, name)
            if (photo.isFile) photo.delete()
        }
    }
}

/** The ZIP limits apply to actual uncompressed bytes on both write and read. */
internal class BackupArchiveLimits {
    private var totalBytes = 0L
    private var fileCount = 0

    fun startFile(path: String): FileBudget {
        if (++fileCount > 10_000) throw BackupProblem("백업 항목은 최대 10,000개까지 지원합니다.")
        return FileBudget(if (path == "data.json") 128 * MIB else 50 * MIB)
    }

    inner class FileBudget(private val limit: Long) {
        var bytes: Long = 0L
            private set

        fun add(count: Int) {
            bytes += count
            totalBytes += count
            if (bytes > limit) throw BackupProblem("백업 항목 하나가 허용 크기 ${limit / MIB}MiB를 초과합니다.")
            if (totalBytes > 1_024 * MIB) throw BackupProblem("압축 전 백업 크기가 1GiB를 초과합니다.")
        }
    }

    private companion object {
        const val MIB = 1_024L * 1_024L
    }
}

// Allow for ZIP metadata, compression expansion and the encrypted envelope above the ZIP payload cap.
private const val MAX_ENCRYPTED_BACKUP_BYTES = 1_056L * 1_024L * 1_024L

internal fun InputStream.limitBackupEnvelope(): InputStream = object : FilterInputStream(this) {
    private var remaining = MAX_ENCRYPTED_BACKUP_BYTES

    override fun read(): Int = super.read().also { if (it >= 0) consume(1) }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        super.read(buffer, offset, minOf(length.toLong(), remaining + 1).toInt())
            .also { if (it > 0) consume(it) }

    private fun consume(count: Int) {
        remaining -= count
        checkEnvelopeSize(remaining)
    }
}

internal fun OutputStream.limitBackupEnvelope(): OutputStream = object : FilterOutputStream(this) {
    private var remaining = MAX_ENCRYPTED_BACKUP_BYTES

    override fun write(value: Int) {
        checkEnvelopeSize(--remaining)
        out.write(value)
    }

    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        remaining -= length
        checkEnvelopeSize(remaining)
        out.write(buffer, offset, length)
    }
}

private fun checkEnvelopeSize(remaining: Long) {
    if (remaining < 0) throw BackupProblem("암호화 백업 크기가 1,056MiB를 초과합니다.")
}
