package com.haebi.petworld.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.haebi.petworld.data.ThemePreferences
import com.haebi.petworld.data.room.CareEntity
import com.haebi.petworld.data.room.PetEntity
import com.haebi.petworld.data.room.PetWorldDatabase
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
import java.util.UUID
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

    @Test fun inspectingEncryptedBackupDoesNotRestoreOrChangeGuestData() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, PetWorldDatabase::class.java)
            .allowMainThreadQueries().build()
        val prefs = ThemePreferences(context)
        val photoName = "pet_" + UUID.randomUUID().toString() + ".jpg"
        val photo = File(context.filesDir, "pet_photos/" + photoName)
        photo.parentFile!!.mkdirs()
        val password = "qa-backup-verify-only".toCharArray()
        try {
            photo.writeBytes(byteArrayOf(1, 5, 9, 3))
            database.petDao().insert(pet("verify-cat", photoName))
            database.careDao().insert(care("verify-water", "verify-cat"))
            prefs.selectPet("verify-cat")
            val encrypted = ByteArrayOutputStream()
            PetWorldBackupExporter(context, database, prefs).exportToStream(encrypted, password)
            val backup = encrypted.toByteArray()
            val inspector = PetWorldBackupRestorer(context, database, prefs)
            val summary = inspector.inspectStreamWithoutRestore(ByteArrayInputStream(backup), password)
            assertEquals(listOf("verify-cat"), summary.pets.map { it.id })
            assertEquals(listOf("verify-water"), summary.records.map { it.id })
            assertEquals("verify-cat", summary.selectedPetId)
            val expectedHash = MessageDigest.getInstance("SHA-256").digest(photo.readBytes())
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            assertEquals(mapOf(photoName to expectedHash), summary.photoSha256)
            assertEquals(listOf("verify-cat"), database.petDao().list().map { it.id })
            assertEquals("verify-cat", prefs.selectedPetId.first())

            val tampered = backup.copyOf().also {
                it[it.lastIndex - 6] = (it[it.lastIndex - 6].toInt() xor 1).toByte()
            }
            for ((bytes, key) in listOf(
                backup to "wrong-password".toCharArray(),
                tampered to password,
            )) {
                try {
                    inspector.inspectStreamWithoutRestore(ByteArrayInputStream(bytes), key)
                    fail("검증 실패 파일이 승인됐습니다.")
                } catch (_: Exception) {
                    assertEquals(listOf("verify-cat"), database.petDao().list().map { it.id })
                    assertEquals("verify-cat", prefs.selectedPetId.first())
                }
            }
        } finally {
            database.close()
            photo.delete()
            prefs.selectPet(null)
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
        change: (JSONObject) -> Unit = {},
    ): ByteArray {
        val source = """
            {
              "schemaVersion": 2,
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
            .put("schemaVersion", 2)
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
