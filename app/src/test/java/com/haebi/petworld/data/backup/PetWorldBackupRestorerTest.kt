package com.haebi.petworld.data.backup

import android.content.Context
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

    private fun encryptedLegacyArchive(password: CharArray): ByteArray {
        val payload = """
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
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256").digest(payload)
            .joinToString("") { "%02x".format(it) }
        val entry = JSONObject()
            .put("path", "data.json")
            .put("bytes", payload.size)
            .put("sha256", digest)
        val manifest = JSONObject()
            .put("formatVersion", 1)
            .put("schemaVersion", 2)
            .put("createdAt", 5L)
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
