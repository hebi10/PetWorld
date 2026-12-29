package com.haebi.petworld.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.haebi.petworld.data.ThemePreferences
import com.haebi.petworld.data.room.CareEntity
import com.haebi.petworld.data.room.HealthEntryEntity
import com.haebi.petworld.data.room.HiddenSuggestionEntity
import com.haebi.petworld.data.room.OccurrenceEntity
import com.haebi.petworld.data.room.PetEntity
import com.haebi.petworld.data.room.PetWorldDatabase
import com.haebi.petworld.data.room.RoutineEntity
import com.haebi.petworld.ui.theme.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PetWorldBackupRestorerTest {
    @Test fun previewsLegacyMetadataWithoutApplyingItAndRechecksTheFileOnRestore() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, PetWorldDatabase::class.java).build()
        val prefs = ThemePreferences(context)
        val password = "legacy-backup-password".toCharArray()
        val document = File.createTempFile("petworld-preview-test-", ".petworld", context.cacheDir)
        val source = Uri.fromFile(document)
        val restorer = PetWorldBackupRestorer(context, database, prefs)
        try {
            database.petDao().insert(pet("original", null))
            prefs.setThemeMode(ThemeMode.LIGHT)
            prefs.selectPet("original")
            val originalBackup = encryptedLegacyArchive(password, createdAt = null)
            document.writeBytes(originalBackup)

            val preview = restorer.previewFromUri(source, password)

            assertNull(preview.createdAtMillis)
            assertEquals(listOf("기존 반려동물"), preview.petNames)
            assertEquals(1, preview.recordCount)
            assertEquals(0, preview.routineCount)
            assertEquals("original", database.petDao().list().single().id)
            assertEquals(ThemeMode.LIGHT, prefs.themeMode.first())
            assertEquals("original", prefs.selectedPetId.first())
            assertFalse(PetWorldRecoveryJournal(context).hasPending())

            document.writeBytes(encryptedLegacyArchive(password, createdAt = 5L))
            assertEquals(5L, restorer.previewFromUri(source, password).createdAtMillis)
            val changed = runCatching { restorer.restoreFromUri(source, password, preview) }
            assertTrue(changed.exceptionOrNull()?.message.orEmpty().contains("미리보기 이후"))
            assertEquals("original", database.petDao().list().single().id)
            assertFalse(PetWorldRecoveryJournal(context).hasPending())

            document.writeBytes(originalBackup)
            restorer.restoreFromUri(source, password, preview)
            assertEquals("legacy-pet", database.petDao().list().single().id)
            assertEquals("legacy-stool", database.careDao().listAll().single().id)
        } finally {
            database.close()
            document.delete()
            prefs.setThemeMode(ThemeMode.SYSTEM)
            prefs.selectPet(null)
        }
    }

    @Test fun roundTripsNineThousandRecordsWithLongKoreanNotes() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, PetWorldDatabase::class.java).build()
        val password = "large-backup-password".toCharArray()
        val note = "관찰".repeat(1_000)
        try {
            database.petDao().insert(pet("cat", null))
            database.careDao().insertAll((1..9_000).map { index ->
                care("entry-$index", "cat").copy(occurredAt = index.toLong(), note = note)
            })
            val backup = ByteArrayOutputStream().also {
                PetWorldBackupExporter(context, database).exportToStream(it, password)
            }.toByteArray()
            database.careDao().update(care("entry-1", "cat").copy(note = "백업 이후 수정한 메모"))

            PetWorldBackupRestorer(context, database).restoreFromStream(backup.inputStream(), password)

            val records = database.careDao().listAll()
            assertEquals(9_000, records.size)
            assertTrue(records.all { it.note == note && it.petId == "cat" })
            assertEquals("entry-9000", records.maxBy { it.occurredAt }.id)
        } finally {
            database.close()
        }
    }

    @Test fun successfulRestoreRemovesOnlyPhotosPreviouslyReferencedByReplacedData() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, PetWorldDatabase::class.java).build()
        val photoDirectory = File(context.filesDir, "pet_photos").apply { mkdirs() }
        val (retained, retired, unrelated) = List(3) {
            File(photoDirectory, "pet_${java.util.UUID.randomUUID()}.jpg").apply {
                writeBytes(byteArrayOf(1, 2, 3))
            }
        }
        val password = "photo-cleanup-password".toCharArray()
        try {
            database.petDao().insert(pet("archive", retained.name))
            val backup = ByteArrayOutputStream().also {
                PetWorldBackupExporter(context, database).exportToStream(it, password)
            }.toByteArray()
            database.careDao().insert(care("new-record", "archive").copy(photoFile = retired.name))

            PetWorldBackupRestorer(context, database).restoreFromStream(backup.inputStream(), password)

            assertTrue(retained.isFile)
            assertTrue(unrelated.isFile)
            assertFalse(retired.exists())
            assertTrue(database.careDao().listAll().isEmpty())
        } finally {
            database.close()
            listOf(retained, retired, unrelated).forEach { it.delete() }
        }
    }

    @Test fun encryptedBackupRestoresHealthChecklistStoolStateAndExistingData() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, PetWorldDatabase::class.java)
            .allowMainThreadQueries().build()
        val prefs = ThemePreferences(context)
        val photoName = "pet_22222222-2222-2222-2222-222222222222.jpg"
        val photo = File(context.filesDir, "pet_photos/$photoName")
        photo.parentFile!!.mkdirs()
        val password = "secure-backup-password".toCharArray()
        val photoBytes = byteArrayOf(4, 5, 6, 7)
        val cat = pet("cat", photoName).copy(
            vaccinationHistoryChecked = true,
            nextVaccinationDate = "2026-12-05",
            firstCheckupBooked = true,
            clinicName = "우리동물병원",
            clinicPhone = "02-123-4567",
        )
        val dog = pet("dog", null)
        val water = care("water", "dog")
        val stool = care("stool", "cat").copy(
            type = "ELIMINATION",
            waterMl = null,
            eliminationKind = "STOOL",
            eliminationCount = 1,
            stoolCondition = "SOFT",
            photoFile = photoName,
            note = "관찰 메모",
        )
        try {
            photo.writeBytes(photoBytes)
            database.petDao().insert(cat)
            database.petDao().insert(dog)
            database.careDao().insertAll(listOf(water, stool))
            prefs.setThemeMode(ThemeMode.DARK)
            prefs.selectPet("dog")

            val output = ByteArrayOutputStream()
            PetWorldBackupExporter(context, database, prefs).exportToStream(output, password)
            database.petDao().deleteAll()
            prefs.setThemeMode(ThemeMode.SYSTEM)
            prefs.selectPet(null)
            photo.delete()

            PetWorldBackupRestorer(context, database, prefs)
                .restoreFromStream(ByteArrayInputStream(output.toByteArray()), password)
            assertEquals(setOf(cat, dog), database.petDao().list().toSet())
            assertEquals(setOf(water, stool), database.careDao().listAll().toSet())
            assertEquals(ThemeMode.DARK, prefs.themeMode.first())
            assertEquals("dog", prefs.selectedPetId.first())
            assertArrayEquals(photoBytes, photo.readBytes())
        } finally {
            database.close()
            photo.delete()
            prefs.setThemeMode(ThemeMode.SYSTEM)
            prefs.selectPet(null)
        }
    }

    @Test fun legacySchemaTwoBackupRestoresWithoutHealthChecklistOrStoolState() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, PetWorldDatabase::class.java)
            .allowMainThreadQueries().build()
        val prefs = ThemePreferences(context)
        val password = "legacy-backup-password".toCharArray()
        val backup = encryptedLegacyArchive(password)
        try {
            PetWorldBackupRestorer(context, database, prefs)
                .restoreFromStream(backup.inputStream(), password)

            val pet = database.petDao().list().single()
            assertEquals("legacy-pet", pet.id)
            assertEquals("기존 반려동물", pet.name)
            assertEquals("", pet.speciesDetail)
            assertFalse(pet.vaccinationHistoryChecked)
            assertNull(pet.nextVaccinationDate)
            assertFalse(pet.firstCheckupBooked)
            assertEquals("", pet.clinicName)
            assertEquals("", pet.clinicPhone)

            val stool = database.careDao().listAll().single()
            assertEquals("legacy-stool", stool.id)
            assertEquals(pet.id, stool.petId)
            assertEquals("ELIMINATION", stool.type)
            assertEquals("STOOL", stool.eliminationKind)
            assertEquals(2, stool.eliminationCount)
            assertEquals("기존 기록", stool.note)
            assertNull(stool.stoolCondition)
            assertEquals(ThemeMode.DARK, prefs.themeMode.first())
            assertEquals(pet.id, prefs.selectedPetId.first())
        } finally {
            database.close()
            prefs.setThemeMode(ThemeMode.SYSTEM)
            prefs.selectPet(null)
        }
    }

    @Test fun v5RoundTripKeepsHealthChoicesAndHistoryButRequiresConsentOnThisDevice() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PetWorldDatabase::class.java).build()
        val prefs = ThemePreferences(context)
        val original = pet("cat", null).copy(name = "나비", species = "BIRD", speciesDetail = "왕관앵무")
        val archived = pet("dog", null).copy(name = "초코", species = "OTHER", isArchived = true)
        val growth = HealthEntryEntity(
            id = "growth:cat", petId = original.id, kind = "GROWTH", date = "2026-01-01",
            title = "성장 정보", detail = """{"adopted":"2026-01-01"}""", photoFile = null,
        )
        val routine = dailyWater(original.id)
        val done = OccurrenceEntity(
            petId = original.id, routineId = routine.id, scheduledAt = "2026-12-21T09:30",
            status = "DONE", title = routine.title, note = "그릇 세척", snoozeUntil = null, notifiedAt = null,
        )
        val hidden = HiddenSuggestionEntity(original.id, "water-check")
        val password = "round-trip".toCharArray()
        try {
            db.petDao().insert(original)
            db.petDao().insert(archived)
            db.healthDao().insertAll(listOf(growth))
            db.routineDao().insertRoutines(listOf(routine))
            db.routineDao().insertOccurrences(listOf(done))
            db.routineDao().insertHidden(listOf(hidden))
            val output = ByteArrayOutputStream()
            PetWorldBackupExporter(context, db, prefs).exportToStream(output, password)
            db.petDao().deleteAll()
            assertTrue(db.routineDao().routines().isEmpty())
            assertTrue(db.routineDao().occurrences().isEmpty())
            assertTrue(db.routineDao().hidden().isEmpty())
            assertTrue(db.healthDao().listAll().isEmpty())

            val restorer = PetWorldBackupRestorer(context, db, prefs)
            val backup = output.toByteArray()
            val preview = restorer.previewFromStream(backup.inputStream(), password)
            assertEquals(1, preview.healthCount)
            assertEquals(0, preview.currentHealthCount)
            assertEquals(1, preview.archivedPetCount)
            assertEquals(1, preview.routineCount)
            assertEquals(0, preview.currentRoutineCount)
            assertEquals(0, preview.recordCount)
            restorer.restoreFromStream(backup.inputStream(), password, preview)
            assertEquals(setOf(original, archived), db.petDao().list().toSet())
            assertEquals(listOf(routine.copy(confirmed = false)), db.routineDao().routines())
            assertEquals(listOf(growth), db.healthDao().listAll())
            assertEquals(listOf(done), db.routineDao().occurrences())
            assertEquals(listOf(hidden), db.routineDao().hidden())
            assertTrue(db.careDao().listAll().isEmpty())
        } finally {
            db.close()
            prefs.setThemeMode(ThemeMode.SYSTEM)
            prefs.selectPet(null)
        }
    }

    @Test fun changedLocalRoutineCountRequiresAnotherPreviewBeforeReplacement() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PetWorldDatabase::class.java).build()
        val password = "check-preview".toCharArray()
        val archive = encryptedLegacyArchive(password)
        val before = pet("local", null)
        val newRoutine = dailyWater(before.id)
        try {
            db.petDao().insert(before)
            val restorer = PetWorldBackupRestorer(context, db)
            val preview = restorer.previewFromStream(archive.inputStream(), password)
            db.routineDao().insertRoutines(listOf(newRoutine))
            val result = runCatching { restorer.restoreFromStream(archive.inputStream(), password, preview) }
            assertTrue(result.isFailure)
            assertEquals(before, db.petDao().list().single())
            assertEquals(newRoutine, db.routineDao().routines().single())
            assertFalse(PetWorldRecoveryJournal(context).hasPending())
        } finally {
            db.close()
        }
    }

    @Test fun legacySchemaThreePreservesOtherSpeciesHealthAndArchivedDataWithoutCreatingSchedules() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PetWorldDatabase::class.java).build()
        val prefs = ThemePreferences(context)
        val password = "test-legacy-three".toCharArray()
        val backup = encryptedLegacyArchive(password, version = 3) { json ->
            json.getJSONArray("pets").getJSONObject(0)
                .put("species", "OTHER").put("name", "초코").put("isArchived", true)
                .put("vaccinationHistoryChecked", true).put("nextVaccinationDate", "2026-12-30")
                .put("firstCheckupBooked", false).put("clinicName", "").put("clinicPhone", "")
            json.getJSONArray("careEntries").getJSONObject(0).put("stoolCondition", "SOFT")
        }
        try {
            db.petDao().insert(pet("before", null))
            db.routineDao().insertRoutines(listOf(dailyWater("before")))
            val restorer = PetWorldBackupRestorer(context, db, prefs)
            val preview = restorer.previewFromStream(backup.inputStream(), password)
            assertEquals(0, preview.routineCount)
            assertEquals(1, preview.currentRoutineCount)
            assertEquals(1, preview.archivedPetCount)
            restorer.restoreFromStream(backup.inputStream(), password, preview)
            assertTrue(db.routineDao().routines().isEmpty())
            val pet = db.petDao().list().single()
            assertEquals("OTHER", pet.species)
            assertEquals("초코", pet.name)
            assertEquals("", pet.speciesDetail)
            assertTrue(pet.isArchived)
            assertTrue(pet.vaccinationHistoryChecked)
            assertEquals("2026-12-30", pet.nextVaccinationDate)
            assertEquals("SOFT", db.careDao().listAll().single().stoolCondition)
        } finally {
            db.close()
            prefs.setThemeMode(ThemeMode.SYSTEM)
            prefs.selectPet(null)
        }
    }

    @Test fun v4HasNoHealthHistoryAndHealthChangesInvalidateTheRestorePreview() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PetWorldDatabase::class.java).build()
        val password = "v4-preview".toCharArray()
        val archive = encryptedLegacyArchive(password, version = 4) { data ->
            data.put("routines", JSONArray()).put("occurrences", JSONArray()).put("hiddenSuggestions", JSONArray())
            data.getJSONArray("pets").getJSONObject(0)
                .put("speciesDetail", "").put("nextVaccinationDate", "2026-01-01")
        }
        val local = pet("local", null)
        val growth = HealthEntryEntity(
            id = "growth:local", petId = local.id, kind = "GROWTH", date = "2026-01-01",
            title = "성장 정보", detail = """{"adopted":"2026-01-01"}""", photoFile = null,
        )
        try {
            db.petDao().insert(local)
            val restore = PetWorldBackupRestorer(context, db)
            val preview = restore.previewFromStream(archive.inputStream(), password)
            assertEquals(1, preview.vaccinationCount)
            assertEquals(0, preview.healthCount)
            db.healthDao().insertAll(listOf(growth))
            assertTrue(runCatching { restore.restoreFromStream(archive.inputStream(), password, preview) }.isFailure)
            assertEquals(listOf(growth), db.healthDao().listAll())
            assertFalse(PetWorldRecoveryJournal(context).hasPending())
            val afterInsert = restore.previewFromStream(archive.inputStream(), password)
            assertEquals(1, afterInsert.currentHealthCount)
            val corrected = growth.copy(date = "2026-01-02", detail = """{"adopted":"2026-01-02"}""")
            db.petDao().deleteAll()
            db.petDao().insert(local)
            db.healthDao().insertAll(listOf(corrected))
            assertTrue(runCatching { restore.restoreFromStream(archive.inputStream(), password, afterInsert) }.isFailure)
            assertEquals(listOf(corrected), db.healthDao().listAll())
            val fresh = restore.previewFromStream(archive.inputStream(), password)
            restore.restoreFromStream(archive.inputStream(), password, fresh)
            assertTrue(db.healthDao().listAll().isEmpty())
            assertEquals("2026-01-01", db.petDao().list().single().nextVaccinationDate)
        } finally {
            db.close()
            ThemePreferences(context).applyRestoredSettings(ThemeMode.SYSTEM, null)
        }
    }

    @Test fun v5HealthRowsMustBeCompleteAndOwnedByTheArchivedPetBeforeReplacement() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PetWorldDatabase::class.java).build()
        val password = "invalid-record".toCharArray()
        val local = pet("local", null)
        val restorer = PetWorldBackupRestorer(context, db)
        try {
            db.petDao().insert(local)
            for (failure in listOf("missing", "owner", "duplicate", "photoFile", "invalidDate")) {
                val bytes = encryptedLegacyArchive(password, version = 5) { data ->
                    data.put("routines", JSONArray()).put("occurrences", JSONArray()).put("hiddenSuggestions", JSONArray())
                    data.getJSONArray("pets").getJSONObject(0).put("speciesDetail", "")
                    val row = JSONObject().put("id", "growth:legacy-pet").put("petId", "legacy-pet")
                        .put("kind", "GROWTH").put("date", "2026-01-01").put("title", "성장 정보")
                        .put("detail", """{"adopted":"2026-01-01"}""").put("photoFile", JSONObject.NULL)
                    val rows = JSONArray().put(row)
                    when (failure) {
                        "owner" -> row.put("petId", "unknown")
                        "duplicate" -> rows.put(row)
                        "photoFile" -> row.remove("photoFile")
                        "invalidDate" -> row.put("date", "2026-02-29")
                    }
                    if (failure != "missing") data.put("healthEntries", rows)
                }
                assertTrue(failure, runCatching { restorer.previewFromStream(bytes.inputStream(), password) }.isFailure)
                assertTrue(failure, runCatching { restorer.restoreFromStream(bytes.inputStream(), password) }.isFailure)
                assertEquals(local, db.petDao().list().single())
                assertFalse(PetWorldRecoveryJournal(context).hasPending())
            }
        } finally {
            db.close()
        }
    }

    @Test fun incompleteV4CannotPreviewOrReplaceCurrentProfiles() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PetWorldDatabase::class.java).build()
        val password = "test-incomplete".toCharArray()
        val before = pet("cat", null).copy(name = "나비", speciesDetail = "코리안 숏헤어")
        try {
            db.petDao().insert(before)
            val restorer = PetWorldBackupRestorer(context, db)
            for (key in listOf("routines", "occurrences", "hiddenSuggestions", "speciesDetail", "tooLong")) {
                val bytes = encryptedLegacyArchive(password, version = 4) { data ->
                    data.put("routines", JSONArray()).put("occurrences", JSONArray()).put("hiddenSuggestions", JSONArray())
                    val profile = data.getJSONArray("pets").getJSONObject(0)
                    profile.put("speciesDetail", if (key == "tooLong") "가".repeat(61) else "")
                    if (key == "speciesDetail") profile.remove(key) else data.remove(key)
                }
                assertTrue(key, runCatching { restorer.previewFromStream(bytes.inputStream(), password) }.isFailure)
                assertTrue(key, runCatching { restorer.restoreFromStream(bytes.inputStream(), password) }.isFailure)
                assertEquals(before, db.petDao().list().single())
                assertFalse(PetWorldRecoveryJournal(context).hasPending())
            }
        } finally {
            db.close()
        }
    }

    @Test fun wrongPasswordAndTamperedDataDoNotChangeExistingRows() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, PetWorldDatabase::class.java)
            .allowMainThreadQueries().build()
        val password = "correct-password".toCharArray()
        try {
            database.petDao().insert(pet("original", null))
            val output = ByteArrayOutputStream()
            PetWorldBackupExporter(context, database).exportToStream(output, password)
            val restorer = PetWorldBackupRestorer(context, database)
            val encrypted = output.toByteArray()
            fun assertOriginal() = runBlocking {
                assertEquals(listOf("original"), database.petDao().list().map { it.id })
            }
            try {
                restorer.restoreFromStream(
                    ByteArrayInputStream(encrypted), "wrong-password".toCharArray(),
                )
                fail("잘못된 암호로 복원했습니다.")
            } catch (_: Exception) {
                assertOriginal()
            }
            val corrupted = encrypted.copyOf().also {
                it[it.size - 6] = (it[it.size - 6].toInt() xor 1).toByte()
            }
            try {
                restorer.restoreFromStream(ByteArrayInputStream(corrupted), password)
                fail("변조된 파일을 복원했습니다.")
            } catch (_: Exception) {
                assertOriginal()
            }
        } finally {
            database.close()
        }
    }

    @Test fun unsupportedBackupCannotReplaceOrPreviewExistingData() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, PetWorldDatabase::class.java).build()
        val restorer = PetWorldBackupRestorer(context, database)
        val password = "backup-test-secret".toCharArray()
        try {
            database.petDao().insert(pet("existing", null))
            database.careDao().insert(care("keep", "existing"))
            for ((key, value) in listOf(
                "species" to "NEW", "sex" to "INVALID", "neuterStatus" to "INVALID",
                "type" to "FUTURE", "eliminationKind" to "FUTURE", "eliminationCount" to 0,
                "eliminationCount" to 4294967297L, "weightInputUnit" to "OZ",
                "timezoneId" to "Not/AZone",
            )) {
                val bytes = encryptedLegacyArchive(password) { json ->
                    val pet = key in setOf("species", "sex", "neuterStatus")
                    json.getJSONArray(if (pet) "pets" else "careEntries").getJSONObject(0).put(key, value)
                }
                val preview = runCatching { restorer.previewFromStream(bytes.inputStream(), password) }
                assertTrue(key, preview.exceptionOrNull() is BackupProblem)
                val result = runCatching { restorer.restoreFromStream(bytes.inputStream(), password) }
                assertTrue(key, result.exceptionOrNull() is BackupProblem)
                assertEquals("existing", database.petDao().list().single().id)
                assertEquals("keep", database.careDao().listAll().single().id)
                assertFalse(PetWorldRecoveryJournal(context).hasPending())
            }
        } finally {
            database.close()
        }
    }

    @Test fun missingLocalPhotoKeepsOriginalAndCanBeRepairedBeforeRestore() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PetWorldDatabase::class.java).build()
        val password = "backup-test-secret".toCharArray()
        val restorer = PetWorldBackupRestorer(context, db)
        val exporter = PetWorldBackupExporter(context, db)
        val bytes = encryptedLegacyArchive(password)
        try {
            db.petDao().insert(pet("cat", null))
            val row = care("observation", "cat").copy(type = "ELIMINATION", waterMl = null,
                eliminationKind = "STOOL", eliminationCount = 1, photoFile = "pet_missing-pw02.jpg")
            db.careDao().insert(row)
            val error = runCatching { exporter.exportToStream(ByteArrayOutputStream(), password) }.exceptionOrNull()
            assertTrue(error is MissingLocalPhoto)
            assertEquals("observation", (error as MissingLocalPhoto).recordId)
            assertFalse(error.message.orEmpty().contains("pet_missing"))
            assertTrue(runCatching { restorer.restoreFromStream(bytes.inputStream(), password) }
                .exceptionOrNull() is MissingLocalPhoto)
            assertEquals(row, db.careDao().find(row.id))
            assertFalse(PetWorldRecoveryJournal(context).hasPending())
            db.careDao().update(row.copy(photoFile = null))
            exporter.exportToStream(ByteArrayOutputStream(), password)
            val preview = restorer.previewFromStream(bytes.inputStream(), password)
            assertEquals(1, preview.currentPetCount)
            assertEquals(1, preview.currentRecordCount)
            restorer.restoreFromStream(bytes.inputStream(), password, preview)
            assertEquals("legacy-pet", db.petDao().list().single().id)
        } finally {
            db.close()
        }
    }

    private fun encryptedLegacyArchive(
        password: CharArray,
        createdAt: Long? = 5L,
        version: Int = 2,
        change: (JSONObject) -> Unit = {},
    ): ByteArray {
        val source = """
            {
              "schemaVersion": $version,
              "pets": [{
                "id": "legacy-pet", "name": "기존 반려동물", "species": "CAT", "breed": "",
                "birthday": null, "estimatedAgeYears": null, "sex": "UNKNOWN",
                "neuterStatus": "UNKNOWN", "notes": "", "photoFile": null,
                "isArchived": false, "createdAt": 1, "updatedAt": 2
              }],
              "careEntries": [{
                "id": "legacy-stool", "petId": "legacy-pet", "type": "ELIMINATION",
                "occurredAt": 3, "timezoneId": "Asia/Seoul", "foodKind": null,
                "foodProductName": null, "foodServedMilli": null, "foodConsumedMilli": null,
                "foodUnit": null, "waterMl": null, "eliminationKind": "STOOL",
                "eliminationCount": 2, "activityKind": null, "activityMinutes": null,
                "weightGrams": null, "weightInputUnit": null, "photoFile": null,
                "note": "기존 기록", "createdAt": 3, "updatedAt": 4
              }],
              "settings": {"themeMode": "DARK", "selectedPetId": "legacy-pet"}
            }
        """.trimIndent()
        val payload = JSONObject(source).apply(change).toString().toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256").digest(payload)
            .joinToString("") { "%02x".format(it) }
        val entry = JSONObject()
            .put("path", "data.json")
            .put("bytes", payload.size)
            .put("sha256", digest)
        val manifest = JSONObject()
            .put("formatVersion", 1)
            .put("schemaVersion", version)
            .apply { if (createdAt != null) put("createdAt", createdAt) }
            .put("files", JSONArray().put(entry))
            .toString().toByteArray(Charsets.UTF_8)
        val zipBytes = ByteArrayOutputStream()
        ZipOutputStream(zipBytes).use { zip ->
            for ((name, bytes) in listOf("data.json" to payload, "manifest.json" to manifest)) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return ByteArrayOutputStream().apply {
            EncryptedBackupCodec().encrypt(zipBytes.toByteArray().inputStream(), this, password)
        }.toByteArray()
    }

    private fun pet(id: String, photo: String?) = PetEntity(
        id = id, name = id, species = "CAT", breed = "",
        birthday = null, estimatedAgeYears = null, sex = "UNKNOWN",
        neuterStatus = "UNKNOWN", notes = "", photoFile = photo,
        isArchived = false, createdAt = 1L, updatedAt = 1L,
    )

    private fun dailyWater(petId: String) = RoutineEntity(
        id = "daily-water", petId = petId, title = "물그릇 확인",
        startDate = "2026-12-21", time = "09:30", weekdays = 127,
        zoneId = null, paused = false, notify = true, confirmed = true, source = null,
    )

    private fun care(id: String, petId: String) = CareEntity(
        id = id, petId = petId, type = "WATER", occurredAt = 1L,
        timezoneId = "Asia/Seoul", foodKind = null,
        foodServedMilli = null, foodConsumedMilli = null,
        foodUnit = null, waterMl = 120, eliminationKind = null,
        eliminationCount = null, activityKind = null,
        activityMinutes = null, weightGrams = null,
        weightInputUnit = null, photoFile = null, note = "",
        createdAt = 1L, updatedAt = 1L,
    )
}
