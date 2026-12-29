package com.haebi.petworld.data.backup

import android.content.Context
import android.net.Uri
import android.util.JsonWriter
import com.haebi.petworld.data.ThemePreferences
import com.haebi.petworld.data.room.CareEntity
import com.haebi.petworld.data.room.OccurrenceEntity
import com.haebi.petworld.data.room.PetEntity
import com.haebi.petworld.data.room.PetWorldDatabase
import com.haebi.petworld.data.room.RoutineEntity
import com.haebi.petworld.data.validateHealthData
import com.haebi.petworld.data.validateRoutineData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal const val BACKUP_SCHEMA_VERSION = 5

/**
 * Creates a password-encrypted logical Room snapshot with referenced photos and settings.
 * There is no plaintext archive on disk; the ZIP stream is encrypted as it is produced.
 * The receiving UI must delete an incomplete destination document when this method fails.
 */
class PetWorldBackupExporter(
    private val context: Context,
    private val database: PetWorldDatabase = PetWorldDatabase.get(context),
    private val preferences: ThemePreferences = ThemePreferences(context),
    private val codec: EncryptedBackupCodec = EncryptedBackupCodec(),
) {
    suspend fun exportToUri(destination: Uri, password: CharArray) {
        withContext(Dispatchers.IO) {
            val output = context.contentResolver.openOutputStream(destination, "wt")
                ?: throw IOException("백업 파일을 열 수 없습니다.")
            output.use { exportToStream(it, password) }
        }
    }

    suspend fun exportToStream(output: OutputStream, password: CharArray) =
        PetWorldMutationGate.mutex.withLock { exportUnderGate(output, password) }

    /** Caller must already own the mutation gate (used by the recovery journal). */
    internal suspend fun exportUnderGate(output: OutputStream, password: CharArray) = withContext(Dispatchers.IO) {
        require(password.isNotEmpty()) { "백업 암호를 입력해 주세요." }

        val rows = database.readBackupRows()
        val (pets, entries) = rows
        require(pets.all { it.speciesDetail == it.speciesDetail.trim() && it.speciesDetail.length <= 60 })
        validateRoutineData(pets, rows.routines, rows.occurrences, rows.hidden)
        validateHealthData(pets, rows.health)
        com.haebi.petworld.data.validateClinicalLinks(rows.health, rows.entries)
        com.haebi.petworld.data.validateDoses(rows.health)
        com.haebi.petworld.data.checkPreventionLinks(rows.health)
        val themeMode = preferences.themeMode.first().name
        val selectedPetId = preferences.selectedPetId.first()?.takeIf { selected ->
            pets.any { it.id == selected }
        }

        val referencedPhotos = backupPhotoReferences(pets, entries, rows.health).sorted()
        val photoDirectory = File(context.filesDir, "pet_photos")
        val photos = referencedPhotos.map { name ->
            require(backupPhotoName.matches(name)) {
                "올바르지 않은 사진 파일명입니다."
            }
            val file = File(photoDirectory, name)
            if (!file.isFile || !file.canRead() || file.length() == 0L) {
                val owner = pets.firstOrNull { it.photoFile == name }
                val record = if (owner == null) entries.firstOrNull { it.photoFile == name } else null
                if (owner == null && record == null && rows.health.any { it.photoFile == name }) {
                    throw BackupProblem("건강수첩의 사진을 읽을 수 없습니다. 해당 기록에서 사진을 다시 선택하거나 첨부를 해제해 주세요.")
                }
                val pet = owner ?: pets.firstOrNull { it.id == record?.petId }
                    ?: throw BackupProblem("사진에 연결된 반려동물 정보를 확인해 주세요.")
                val source = if (record == null) "프로필" else "관찰 기록"
                throw MissingLocalPhoto(pet.id, record?.id, "${pet.name} $source")
            }
            name to file
        }

        coroutineScope {
            val pipedInput = PipedInputStream(64 * 1024)
            val producer = async(Dispatchers.IO) {
                PipedOutputStream(pipedInput).use { pipe ->
                    writeArchive(pipe, rows, themeMode, selectedPetId, photos)
                }
            }
            try {
                codec.encrypt(pipedInput, output.limitBackupEnvelope(), password)
                producer.await()
            } finally {
                pipedInput.close()
                producer.cancel()
            }
        }
    }

    private fun writeArchive(
        output: OutputStream,
        rows: BackupRows,
        themeMode: String,
        selectedPetId: String?,
        photos: List<Pair<String, File>>,
    ) {
        val items = JSONArray()
        val limits = BackupArchiveLimits()
        ZipOutputStream(output).use { zip ->
            fun addFile(name: String, writeFile: (OutputStream) -> Unit) {
                val budget = limits.startFile(name)
                val digest = MessageDigest.getInstance("SHA-256")
                zip.putNextEntry(ZipEntry(name).apply { time = 0L })
                val entry = object : OutputStream() {
                    override fun write(value: Int) {
                        budget.add(1)
                        digest.update(value.toByte())
                        zip.write(value)
                    }

                    override fun write(buffer: ByteArray, offset: Int, count: Int) {
                        budget.add(count)
                        digest.update(buffer, offset, count)
                        zip.write(buffer, offset, count)
                    }
                }
                writeFile(entry)
                zip.closeEntry()
                items.put(JSONObject().apply {
                    put("path", name)
                    put("bytes", budget.bytes)
                    put("sha256", digest.digest().joinToString("") { "%02x".format(it) })
                })
            }
            addFile("data.json") { entry ->
                val writer = JsonWriter(entry.bufferedWriter(Charsets.UTF_8))
                writer.beginObject()
                writer.name("schemaVersion").value(BACKUP_SCHEMA_VERSION.toLong())
                writer.name("pets").beginArray()
                rows.pets.forEach { writer.writeFields(petJson(it)) }
                writer.endArray()
                writer.name("careEntries").beginArray()
                rows.entries.forEach { writer.writeFields(careJson(it)) }
                writer.endArray()
                writer.name("healthEntries").beginArray()
                rows.health.forEach { writer.writeFields(it.backupJson()) }
                writer.endArray()
                writer.name("routines").beginArray()
                rows.routines.forEach { writer.writeFields(routineJson(it)) }
                writer.endArray()
                writer.name("occurrences").beginArray()
                rows.occurrences.forEach { writer.writeFields(occurrenceJson(it)) }
                writer.endArray()
                writer.name("hiddenSuggestions").beginArray()
                rows.hidden.forEach {
                    writer.writeFields(JSONObject().put("petId", it.petId).put("source", it.source))
                }
                writer.endArray()
                writer.name("settings").beginObject()
                writer.name("themeMode").value(themeMode)
                writer.name("selectedPetId").value(selectedPetId)
                writer.endObject()
                writer.endObject()
                writer.flush()
            }
            photos.forEach { (name, file) ->
                addFile("photos/$name") { entry -> file.inputStream().use { it.copyTo(entry) } }
            }
            val manifest = JSONObject().apply {
                put("formatVersion", 1)
                put("schemaVersion", BACKUP_SCHEMA_VERSION)
                put("createdAt", System.currentTimeMillis())
                put("files", items)
            }.toString().toByteArray(Charsets.UTF_8)
            limits.startFile("manifest.json").add(manifest.size)
            zip.putNextEntry(ZipEntry("manifest.json").apply { time = 0L })
            zip.write(manifest)
            zip.closeEntry()
        }
    }

    private fun JsonWriter.writeFields(fields: JSONObject) {
        beginObject()
        for (key in fields.keys()) {
            name(key)
            when (val field = fields.get(key)) {
                JSONObject.NULL -> nullValue()
                is Boolean -> value(field)
                is Number -> value(field)
                is String -> value(field)
                else -> error("지원하지 않는 백업 필드입니다: $key")
            }
        }
        endObject()
    }

    private fun JSONObject.putValue(key: String, value: Any?) {
        put(key, value ?: JSONObject.NULL)
    }

    private fun routineJson(value: RoutineEntity): JSONObject = JSONObject().apply {
        putValue("id", value.id)
        putValue("petId", value.petId)
        putValue("title", value.title)
        putValue("startDate", value.startDate)
        putValue("time", value.time)
        putValue("weekdays", value.weekdays)
        putValue("zoneId", value.zoneId)
        putValue("paused", value.paused)
        putValue("notify", value.notify)
        putValue("confirmed", value.confirmed)
        putValue("source", value.source)
    }

    private fun occurrenceJson(value: OccurrenceEntity): JSONObject = JSONObject().apply {
        putValue("petId", value.petId)
        putValue("routineId", value.routineId)
        putValue("scheduledAt", value.scheduledAt)
        putValue("status", value.status)
        putValue("title", value.title)
        putValue("note", value.note)
        putValue("snoozeUntil", value.snoozeUntil)
        putValue("notifiedAt", value.notifiedAt)
    }

    private fun petJson(value: PetEntity): JSONObject = JSONObject().apply {
            putValue("id", value.id)
            putValue("name", value.name)
            putValue("species", value.species)
            putValue("speciesDetail", value.speciesDetail)
            putValue("breed", value.breed)
            putValue("birthday", value.birthday)
            putValue("estimatedAgeYears", value.estimatedAgeYears)
            putValue("sex", value.sex)
            putValue("neuterStatus", value.neuterStatus)
            putValue("notes", value.notes)
            putValue("photoFile", value.photoFile)
            putValue("isArchived", value.isArchived)
            putValue("vaccinationHistoryChecked", value.vaccinationHistoryChecked)
            putValue("nextVaccinationDate", value.nextVaccinationDate)
            putValue("firstCheckupBooked", value.firstCheckupBooked)
            putValue("clinicName", value.clinicName)
            putValue("clinicPhone", value.clinicPhone)
            putValue("createdAt", value.createdAt)
            putValue("updatedAt", value.updatedAt)
    }

    private fun careJson(value: CareEntity): JSONObject = JSONObject().apply {
            putValue("id", value.id)
            putValue("petId", value.petId)
            putValue("type", value.type)
            putValue("occurredAt", value.occurredAt)
            putValue("timezoneId", value.timezoneId)
            putValue("foodKind", value.foodKind)
            putValue("foodProductName", value.foodProductName)
            putValue("foodServedMilli", value.foodServedMilli)
            putValue("foodConsumedMilli", value.foodConsumedMilli)
            putValue("foodUnit", value.foodUnit)
            putValue("waterMl", value.waterMl)
            putValue("eliminationKind", value.eliminationKind)
            putValue("eliminationCount", value.eliminationCount)
            putValue("stoolCondition", value.stoolCondition)
            putValue("activityKind", value.activityKind)
            putValue("activityMinutes", value.activityMinutes)
            putValue("weightGrams", value.weightGrams)
            putValue("weightInputUnit", value.weightInputUnit)
            putValue("photoFile", value.photoFile)
            putValue("note", value.note)
            putValue("createdAt", value.createdAt)
            putValue("updatedAt", value.updatedAt)
    }
}
