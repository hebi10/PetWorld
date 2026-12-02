package com.haebi.petworld.data.backup

import com.haebi.petworld.data.room.CareEntity
import com.haebi.petworld.data.room.PetEntity
import java.io.File
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream

internal val backupPhotoName = Regex("pet_[a-z0-9-]+\\.jpg")

internal fun backupPhotoReferences(pets: List<PetEntity>, entries: List<CareEntity>): Set<String> =
    (pets.mapNotNull { it.photoFile } + entries.mapNotNull { it.photoFile }).toSet()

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
        require(++fileCount <= 10_000) { "백업 항목이 너무 많습니다." }
        return FileBudget(if (path == "data.json") 128 * MIB else 50 * MIB)
    }

    inner class FileBudget(private val limit: Long) {
        var bytes: Long = 0L
            private set

        fun add(count: Int) {
            bytes += count
            totalBytes += count
            require(bytes <= limit && totalBytes <= 1_024 * MIB) {
                "백업 파일이 허용 크기를 초과합니다."
            }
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
    require(remaining >= 0) { "백업 파일이 허용 크기를 초과합니다." }
}
