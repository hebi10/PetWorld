package com.haebi.petworld.data.backup

import android.content.Context
import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import androidx.room.withTransaction
import com.haebi.petworld.data.AdoptionChecklist
import com.haebi.petworld.data.CareType
import com.haebi.petworld.data.CareValidation
import com.haebi.petworld.data.toDraft
import com.haebi.petworld.data.room.toDomain
import com.haebi.petworld.data.EliminationKind
import com.haebi.petworld.data.StoolCondition
import com.haebi.petworld.data.ThemePreferences
import com.haebi.petworld.data.room.CareEntity
import com.haebi.petworld.data.room.HealthEntryEntity
import com.haebi.petworld.data.room.HiddenSuggestionEntity
import com.haebi.petworld.data.room.OccurrenceEntity
import com.haebi.petworld.data.room.PetEntity
import com.haebi.petworld.data.room.PetWorldDatabase
import com.haebi.petworld.data.room.RoutineEntity
import com.haebi.petworld.data.validateHealthData
import com.haebi.petworld.data.validateRoutineData
import com.haebi.petworld.data.validationError
import com.haebi.petworld.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.time.LocalDate
import java.util.zip.ZipInputStream

data class BackupPreview internal constructor(
    val createdAtMillis: Long?,
    val petNames: List<String>,
    val recordCount: Int,
    internal val fingerprint: String,
    val currentPetCount: Int = 0,
    val currentRecordCount: Int = 0,
    val archivedPetCount: Int = 0,
    val currentArchivedPetCount: Int = 0,
    val routineCount: Int = 0,
    val currentRoutineCount: Int = 0,
    val occurrenceCount: Int = 0,
    val currentOccurrenceCount: Int = 0,
    val vaccinationCount: Int = 0,
    val currentVaccinationCount: Int = 0,
    val photoCount: Int = 0,
    val currentPhotoCount: Int = 0,
    val healthCount: Int = 0,
    val currentHealthCount: Int = 0,
    internal val currentHealthFingerprint: String? = null,
)

/**
 * Reads and validates an encrypted backup before touching live Room rows or photo files.
 * Restore revalidates the selected archive and journals the current data before changing it.
 */
class PetWorldBackupRestorer(
    private val context: Context,
    private val database: PetWorldDatabase = PetWorldDatabase.get(context),
    private val preferences: ThemePreferences = ThemePreferences(context),
    private val codec: EncryptedBackupCodec = EncryptedBackupCodec(),
) {
    suspend fun previewFromUri(source: Uri, password: CharArray): BackupPreview = withContext(Dispatchers.IO) {
        openBackup(source).use { previewFromStream(it, password) }
    }

    suspend fun restoreFromUri(source: Uri, password: CharArray, expectedPreview: BackupPreview) =
        withContext(Dispatchers.IO) {
            openBackup(source).use { restoreFromStream(it, password, expectedPreview) }
        }

    private fun openBackup(source: Uri): InputStream = context.contentResolver.openInputStream(source)
        ?: throw IOException("백업 파일을 열 수 없습니다.")

    internal suspend fun previewFromStream(source: InputStream, password: CharArray): BackupPreview =
        PetWorldMutationGate.mutex.withLock {
            withVerifiedArchive(source, password) { it.preview.withCurrentCounts() }
        }

    private suspend fun BackupPreview.withCurrentCounts(): BackupPreview = database.withTransaction {
        val pets = database.petDao().list()
        val health = database.healthDao().listAll()
        copy(
            currentHealthCount = health.size,
            currentHealthFingerprint = health.snapshotFingerprint(),
            currentPetCount = pets.size,
            currentArchivedPetCount = pets.count { it.isArchived },
            currentVaccinationCount = pets.count { it.nextVaccinationDate != null },
            currentRecordCount = database.careDao().countAll(),
            currentPhotoCount = database.careDao().referencedPhotoNames().size,
            currentRoutineCount = database.routineDao().routines().size,
            currentOccurrenceCount = database.routineDao().occurrences().size,
        )
    }

    // Editing a dose or a visit need not change the row count. Do not overwrite an unseen edit.
    private fun List<HealthEntryEntity>.snapshotFingerprint(): String? {
        if (isEmpty()) return null
        val digest = MessageDigest.getInstance("SHA-256")
        sortedBy { it.id }.forEach { row ->
            digest.update(row.backupJson().toString().toByteArray(Charsets.UTF_8))
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    suspend fun restoreFromStream(
        source: InputStream,
        password: CharArray,
        expectedPreview: BackupPreview? = null,
    ) {
        PetWorldMutationGate.mutex.withLock {
            withVerifiedArchive(source, password) { archive ->
                require(expectedPreview == null || expectedPreview.fingerprint == archive.preview.fingerprint) {
                    "백업 파일 내용이 미리보기 이후 변경되었습니다. 파일을 다시 선택해 주세요."
                }
                if (expectedPreview != null && expectedPreview != archive.preview.withCurrentCounts()) {
                    throw BackupProblem("미리보기 이후 기기 자료가 변경되었습니다. 백업 파일을 다시 선택해 건수를 확인해 주세요.")
                }
                applyValidatedArchive(archive, createJournal = true)
            }
        }
    }

    /** Verifies the durable snapshot while the caller holds the global mutation gate. */
    internal suspend fun verifyJournalSnapshot(source: InputStream, password: CharArray) {
        withVerifiedArchive(source, password) { }
    }

    /** Called only by the startup recovery path while holding the global mutation gate. */
    internal suspend fun restoreFromJournal(source: InputStream, password: CharArray) {
        withVerifiedArchive(source, password) { applyValidatedArchive(it, createJournal = false) }
    }

    private suspend fun <T> withVerifiedArchive(
        source: InputStream,
        password: CharArray,
        useArchive: suspend (ValidatedArchive) -> T,
    ): T = withContext(Dispatchers.IO) {
        val workspace = File(context.cacheDir, "petworld-restore-${java.util.UUID.randomUUID()}")
        check(workspace.mkdirs()) { "복원 임시 폴더를 만들지 못했습니다." }
        try {
            val verified = codec.decryptToVerifiedFile(source.limitBackupEnvelope(), workspace, password)
            useArchive(readAndValidateArchive(verified, workspace))
        } finally {
            workspace.deleteRecursively()
        }
    }

    private data class ValidatedArchive(
        val rows: BackupRows,
        val mode: ThemeMode,
        val selectedPet: String?,
        val photos: Map<String, File>,
        val preview: BackupPreview,
    )

    private fun readAndValidateArchive(file: File, workspace: File): ValidatedArchive {
        val unpacked = File(workspace, "entries").apply { mkdirs() }
        val files = linkedMapOf<String, File>()
        val limits = BackupArchiveLimits()
        ZipInputStream(file.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val path = entry.name
                require(
                    path == "data.json" || path == "manifest.json" ||
                        (path.startsWith("photos/") && backupPhotoName.matches(path.removePrefix("photos/")))
                ) { "허용되지 않은 백업 경로입니다." }
                require(!entry.isDirectory && path !in files) { "중복되거나 잘못된 백업 항목입니다." }
                val budget = limits.startFile(path)
                val destination = File(unpacked, "entry-${files.size}")
                destination.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val read = zip.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        budget.add(read)
                        output.write(buffer, 0, read)
                    }
                }
                files[path] = destination
                zip.closeEntry()
            }
        }
        require(files.containsKey("manifest.json") && files.containsKey("data.json")) {
            "백업 데이터 또는 검증 정보가 없습니다."
        }
        val manifestBytes = files.getValue("manifest.json").readBytes()
        val manifest = JSONObject(manifestBytes.toString(Charsets.UTF_8))
        val schemaVersion = manifest.getInt("schemaVersion")
        require(manifest.getInt("formatVersion") == 1 && schemaVersion in 2..BACKUP_SCHEMA_VERSION) {
            "지원하지 않는 백업 형식입니다."
        }
        val indexed = mutableSetOf<String>()
        val manifestFiles = manifest.getJSONArray("files")
        for (index in 0 until manifestFiles.length()) {
            val record = manifestFiles.getJSONObject(index)
            val path = record.requiredString("path")
            val target = files[path] ?: error("백업 파일 목록이 실제 내용과 다릅니다.")
            require(path != "manifest.json" && indexed.add(path)) { "중복된 검증 항목입니다." }
            require(target.length() == record.getLong("bytes")) { "백업 파일 크기가 일치하지 않습니다." }
            val digest = target.inputStream().use { input ->
                val hash = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read > 0) hash.update(buffer, 0, read)
                }
                hash.digest().joinToString("") { "%02x".format(it) }
            }
            require(digest.equals(record.requiredString("sha256"), ignoreCase = true)) {
                "백업 파일 무결성이 일치하지 않습니다."
            }
        }
        require(indexed == files.keys.minus("manifest.json")) { "검증되지 않은 백업 항목이 있습니다." }

        val data = try {
            readData(files.getValue("data.json"), schemaVersion)
        } catch (invalid: IllegalArgumentException) {
            throw BackupProblem("백업의 프로필, 일정 또는 기록을 읽을 수 없습니다. 원본 앱에서 내용을 확인해 주세요.")
        } catch (invalid: java.time.DateTimeException) {
            throw BackupProblem("백업에 올바르지 않은 날짜가 있습니다. 원본 앱의 기록을 확인해 주세요.")
        }
        val (pets, entries) = data.rows
        val ids = pets.mapTo(mutableSetOf()) { it.id }
        require(ids.size == pets.size && ids.all { it.isNotBlank() }) { "중복된 반려동물 ID입니다." }
        require(entries.all { it.id.isNotBlank() } && entries.map { it.id }.distinct().size == entries.size) { "중복된 기록 ID입니다." }
        require(entries.all { it.petId in ids }) { "연결되지 않은 돌봄 기록이 있습니다." }
        val settings = data.settings
        val rawTheme = settings.requiredString("themeMode")
        val mode = ThemeMode.entries.singleOrNull { it.name == rawTheme }
            ?: error("지원하지 않는 테마 설정입니다.")
        val selected = settings.nullableString("selectedPetId")
        require(selected == null || selected in ids) { "선택된 반려동물이 없습니다." }
        val referenced = backupPhotoReferences(pets, entries, data.rows.health)
        require(referenced.all(backupPhotoName::matches)) { "잘못된 사진 파일명이 있습니다." }
        require(referenced == files.keys.filter { it.startsWith("photos/") }
            .map { it.removePrefix("photos/") }.toSet()) { "참조 사진 구성이 일치하지 않습니다." }
        return ValidatedArchive(
            data.rows, mode, selected,
            referenced.associateWith { files.getValue("photos/$it") },
            BackupPreview(
                createdAtMillis = manifest.optLong("createdAt").takeIf { it > 0L },
                petNames = pets.map { it.name },
                recordCount = entries.size,
                healthCount = data.rows.health.size,
                archivedPetCount = pets.count { it.isArchived },
                vaccinationCount = pets.count { it.nextVaccinationDate != null },
                routineCount = data.rows.routines.size,
                occurrenceCount = data.rows.occurrences.size,
                photoCount = referenced.size,
                fingerprint = MessageDigest.getInstance("SHA-256").digest(manifestBytes)
                    .joinToString("") { "%02x".format(it) },
            ),
        )
    }

    private suspend fun applyValidatedArchive(archive: ValidatedArchive, createJournal: Boolean) {
        currentCoroutineContext().ensureActive()
        withContext(NonCancellable) { replaceData(archive, createJournal) }
    }

    private suspend fun replaceData(archive: ValidatedArchive, createJournal: Boolean) {
        val photoDirectory = File(context.filesDir, "pet_photos").apply { mkdirs() }
        val newPhotos = mutableListOf<File>()
        val oldMode = preferences.themeMode.first()
        val oldSelected = preferences.selectedPetId.first()
        val journal = if (createJournal) PetWorldRecoveryJournal(context) else null
        val introducedPhotos = archive.photos.keys.filterNot { File(photoDirectory, it).exists() }.toSet()
        journal?.begin(database, preferences, introducedPhotos)
        val oldRecords = try {
            database.readBackupRows()
        } catch (error: Exception) {
            journal?.complete()
            throw error
        }
        var dbReplaced = false
        var completed = false
        var rollbackSafe = true
        try {
            for ((name, staging) in archive.photos) {
                val target = File(photoDirectory, name)
                if (target.exists()) {
                    require(target.isFile && filesMatch(target, staging)) {
                        "같은 이름의 사진 파일이 다릅니다. 기존 사진을 덮어쓰지 않습니다."
                    }
                } else {
                    newPhotos.add(target)
                    staging.copyTo(target, overwrite = false)
                    FileOutputStream(target, /* append = */ true).use { it.fd.sync() }
                }
            }
            // A user archive carries notification preferences, never consent for this device.
            // Only the private recovery journal can restore a previously confirmed alarm.
            val replacement = if (createJournal) archive.rows.copy(
                routines = archive.rows.routines.map { it.copy(confirmed = false) },
            ) else archive.rows
            database.replaceBackupRows(replacement)
            dbReplaced = true
            preferences.applyRestoredSettings(archive.mode, archive.selectedPet)
            journal?.complete()
            completed = true
        } catch (error: Exception) {
            if (dbReplaced) {
                try {
                    database.replaceBackupRows(oldRecords)
                    preferences.applyRestoredSettings(oldMode, oldSelected)
                } catch (rollback: Exception) {
                    rollbackSafe = false
                    error.addSuppressed(rollback)
                }
            }
            if (rollbackSafe) journal?.complete()
            throw error
        } finally {
            if (!completed && rollbackSafe) newPhotos.forEach { it.delete() }
        }
        if (createJournal) {
            val retired = backupPhotoReferences(oldRecords.pets, oldRecords.entries, oldRecords.health) - archive.photos.keys
            deleteBackupPhotos(photoDirectory, retired)
        }
    }

    private fun filesMatch(first: File, second: File): Boolean {
        if (first.length() != second.length()) return false
        fun hash(file: File): ByteArray {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { stream ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    if (read > 0) digest.update(buffer, 0, read)
                }
            }
            return digest.digest()
        }
        return hash(first).contentEquals(hash(second))
    }

    private fun JSONObject.requiredString(key: String): String =
        requireNotNull(opt(key) as? String)

    private fun JSONObject.nullableString(key: String): String? =
        if (isNull(key)) null else requiredString(key)

    private fun JSONObject.nullableLong(key: String): Long? =
        if (isNull(key)) null else requireNotNull(opt(key) as? Long)

    private fun JSONObject.nullableInt(key: String): Int? =
        nullableLong(key)?.also { require(it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) }?.toInt()

    private data class ArchiveData(
        val rows: BackupRows,
        val settings: JSONObject,
    )

    private fun readData(file: File, schema: Int): ArchiveData = JsonReader(file.reader(Charsets.UTF_8)).use { reader ->
        var version: Int? = null
        var pets: List<PetEntity>? = null
        var entries: List<CareEntity>? = null
        var health: List<HealthEntryEntity>? = null
        var routines: List<RoutineEntity>? = null
        var occurrences: List<OccurrenceEntity>? = null
        var hidden: List<HiddenSuggestionEntity>? = null
        var settings: JSONObject? = null
        reader.beginObject()
        val keys = mutableSetOf<String>()
        while (reader.hasNext()) {
            val key = reader.nextName()
            require(keys.add(key))
            when (key) {
                "schemaVersion" -> {
                    require(reader.peek() == JsonToken.NUMBER)
                    version = requireNotNull(reader.nextString().toIntOrNull())
                }
                "pets" -> pets = reader.readObjects { toPet(schema) }
                "careEntries" -> entries = reader.readObjects { toCare() }
                "healthEntries" -> health = reader.readObjects { toHealth() }
                "routines" -> routines = reader.readObjects { toRoutine() }
                "occurrences" -> occurrences = reader.readObjects { toOccurrence() }
                "hiddenSuggestions" -> hidden = reader.readObjects {
                    HiddenSuggestionEntity(requiredString("petId"), requiredString("source"))
                }
                "settings" -> settings = reader.readFields()
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        require(reader.peek() == JsonToken.END_DOCUMENT) { "백업 데이터 형식이 올바르지 않습니다." }
        require(version == schema) { "백업과 데이터 버전이 일치하지 않습니다." }
        if (schema >= 4) {
            require(routines != null && occurrences != null && hidden != null)
        } else {
            require(routines == null && occurrences == null && hidden == null)
        }
        require((schema >= 5) == (health != null))
        val rows = BackupRows(
            requireNotNull(pets), requireNotNull(entries), routines.orEmpty(), occurrences.orEmpty(), hidden.orEmpty(),
            health.orEmpty(),
        )
        validateRoutineData(rows.pets, rows.routines, rows.occurrences, rows.hidden)
        validateHealthData(rows.pets, rows.health)
        com.haebi.petworld.data.validateClinicalLinks(rows.health, rows.entries)
        com.haebi.petworld.data.validateDoses(rows.health)
        com.haebi.petworld.data.checkPreventionLinks(rows.health)
        ArchiveData(rows, requireNotNull(settings))
    }

    private fun <T> JsonReader.readObjects(transform: JSONObject.() -> T): List<T> {
        val objects = mutableListOf<T>()
        beginArray()
        while (hasNext()) objects.add(readFields().transform())
        endArray()
        return objects
    }

    private fun JsonReader.readFields(): JSONObject {
        val fields = JSONObject()
        beginObject()
        while (hasNext()) {
            val name = nextName()
            require(!fields.has(name))
            when (peek()) {
                JsonToken.STRING -> fields.put(name, nextString())
                JsonToken.NUMBER -> {
                    val number = nextString()
                    fields.put(name, requireNotNull(number.toLongOrNull()))
                }
                JsonToken.BOOLEAN -> fields.put(name, nextBoolean())
                JsonToken.NULL -> {
                    nextNull()
                    fields.put(name, JSONObject.NULL)
                }
                else -> throw IllegalArgumentException("잘못된 백업 필드입니다.")
            }
        }
        endObject()
        return fields
    }

    private fun JSONObject.toHealth(): HealthEntryEntity {
        require(has("photoFile"))
        return HealthEntryEntity(
            id = requiredString("id"),
            petId = requiredString("petId"),
            kind = requiredString("kind"),
            date = requiredString("date").also { LocalDate.parse(it) },
            title = requiredString("title"),
            detail = requiredString("detail"),
            photoFile = nullableString("photoFile"),
        )
    }

    private fun JSONObject.toRoutine(): RoutineEntity {
        // Even nullable fields are required: dropping the zone would silently change the alert time.
        require(has("zoneId") && has("source"))
        return RoutineEntity(
            id = requiredString("id"),
            petId = requiredString("petId"),
            title = requiredString("title"),
            startDate = requiredString("startDate"),
            time = requiredString("time"),
            weekdays = requireNotNull(nullableInt("weekdays")),
            zoneId = nullableString("zoneId"),
            paused = requireNotNull(opt("paused") as? Boolean),
            notify = requireNotNull(opt("notify") as? Boolean),
            confirmed = requireNotNull(opt("confirmed") as? Boolean),
            source = nullableString("source"),
        )
    }

    private fun JSONObject.toOccurrence(): OccurrenceEntity {
        require(has("snoozeUntil") && has("notifiedAt"))
        return OccurrenceEntity(
            petId = requiredString("petId"),
            routineId = requiredString("routineId"),
            scheduledAt = requiredString("scheduledAt"),
            status = requiredString("status"),
            title = requiredString("title"),
            note = requiredString("note"),
            snoozeUntil = nullableLong("snoozeUntil"),
            notifiedAt = nullableLong("notifiedAt"),
        )
    }

    private fun JSONObject.toPet(schema: Int): PetEntity {
        val rawDate = nullableString("nextVaccinationDate")
        val nextDate = rawDate?.let {
            runCatching { LocalDate.parse(it) }.getOrElse { throw IllegalArgumentException("접종 날짜 오류") }
        }
        val checklist = AdoptionChecklist(
            vaccinationHistoryChecked = has("vaccinationHistoryChecked") && requireNotNull(opt("vaccinationHistoryChecked") as? Boolean),
            nextVaccinationDate = nextDate,
            firstCheckupBooked = has("firstCheckupBooked") && requireNotNull(opt("firstCheckupBooked") as? Boolean),
            clinicName = nullableString("clinicName").orEmpty(),
            clinicPhone = nullableString("clinicPhone").orEmpty(),
        )
        require(checklist.validationError() == null) { "백업에 올바르지 않은 입양 체크리스트가 있습니다." }
        return PetEntity(
            id = requiredString("id"),
            name = requiredString("name"),
            species = requiredString("species"),
            speciesDetail = if (schema >= 4) requiredString("speciesDetail").also {
                require(it.length <= 60 && it == it.trim())
            } else "",
            breed = requiredString("breed"),
            birthday = nullableString("birthday"),
            estimatedAgeYears = nullableInt("estimatedAgeYears"),
            sex = requiredString("sex"),
            neuterStatus = requiredString("neuterStatus"),
            notes = requiredString("notes"),
            photoFile = nullableString("photoFile"),
            isArchived = requireNotNull(opt("isArchived") as? Boolean),
            createdAt = getLong("createdAt"),
            updatedAt = getLong("updatedAt"),
            vaccinationHistoryChecked = checklist.vaccinationHistoryChecked,
            nextVaccinationDate = nextDate?.toString(),
            firstCheckupBooked = checklist.firstCheckupBooked,
            clinicName = checklist.clinicName,
            clinicPhone = checklist.clinicPhone,
        ).also { pet ->
            pet.toDomain()
            require(pet.name.isNotBlank())
            pet.birthday?.let { LocalDate.parse(it) }
            require(pet.estimatedAgeYears == null || pet.estimatedAgeYears in 0..100)
            require(pet.birthday == null || pet.estimatedAgeYears == null)
        }
    }

    private fun JSONObject.toCare(): CareEntity {
        val type = requiredString("type")
        val kind = nullableString("eliminationKind")
        val stoolCondition = nullableString("stoolCondition")
        if (stoolCondition != null) {
            require(
                type == CareType.ELIMINATION.name && kind == EliminationKind.STOOL.name &&
                    StoolCondition.entries.any { it.name == stoolCondition }
            ) { "백업에 올바르지 않은 대변 상태가 있습니다." }
        }
        return CareEntity(
            id = requiredString("id"),
            petId = requiredString("petId"),
            type = type,
            occurredAt = getLong("occurredAt"),
            timezoneId = requiredString("timezoneId"),
            foodKind = nullableString("foodKind"),
            foodProductName = nullableString("foodProductName"),
            foodServedMilli = nullableLong("foodServedMilli"),
            foodConsumedMilli = nullableLong("foodConsumedMilli"),
            foodUnit = nullableString("foodUnit"),
            waterMl = nullableLong("waterMl"),
            eliminationKind = kind,
            eliminationCount = nullableInt("eliminationCount"),
            activityKind = nullableString("activityKind"),
            activityMinutes = nullableInt("activityMinutes"),
            weightGrams = nullableLong("weightGrams"),
            weightInputUnit = nullableString("weightInputUnit"),
            photoFile = nullableString("photoFile"),
            note = requiredString("note"),
            createdAt = getLong("createdAt"),
            updatedAt = getLong("updatedAt"),
            stoolCondition = stoolCondition,
        ).also { record ->
            // Do not let editor defaults fill in missing required fields from a damaged archive.
            val draft = record.toDraft()
            when (draft.type) {
                CareType.FOOD -> require(record.foodKind != null && record.foodUnit != null)
                CareType.ELIMINATION -> require(record.eliminationKind != null)
                CareType.ACTIVITY -> require(record.activityKind != null)
                CareType.WEIGHT -> require(record.weightInputUnit != null)
                CareType.WATER -> Unit
            }
            require(CareValidation.error(draft, now = record.occurredAt) == null)
        }
    }
}
