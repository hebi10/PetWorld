package com.haebi.petworld

import com.haebi.petworld.data.DETAIL_HEADING
import com.haebi.petworld.data.LabReading
import com.haebi.petworld.data.corrections
import android.content.Context
import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.haebi.petworld.data.CareDraft
import com.haebi.petworld.data.CareType
import com.haebi.petworld.data.EliminationKind
import com.haebi.petworld.data.GrowthFacts
import com.haebi.petworld.data.HealthChange
import com.haebi.petworld.data.HealthRepository
import com.haebi.petworld.data.Prescription
import com.haebi.petworld.data.Prevention
import com.haebi.petworld.data.Symptom
import com.haebi.petworld.data.ThemePreferences
import com.haebi.petworld.data.Visit
import com.haebi.petworld.data.doseHistory
import com.haebi.petworld.data.doseRow
import com.haebi.petworld.data.prescription
import com.haebi.petworld.data.slots
import com.haebi.petworld.data.visit
import com.haebi.petworld.data.backup.PetWorldBackupExporter
import com.haebi.petworld.data.backup.PetWorldBackupRestorer
import com.haebi.petworld.data.backup.PetWorldMutationGate
import com.haebi.petworld.data.backup.PetWorldRecoveryJournal
import com.haebi.petworld.data.room.PetEntity
import com.haebi.petworld.data.room.PetWorldDatabase
import com.haebi.petworld.data.room.RoutineEntity
import com.haebi.petworld.data.toEntity
import com.haebi.petworld.ui.theme.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class BackupRestoreDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var database: PetWorldDatabase
    private lateinit var name: String
    private val settings by lazy { ThemePreferences(context) }

    @Before fun initialize() { runBlocking {
        name = "petworld-device-qa-${UUID.randomUUID()}.db"
        database = Room.databaseBuilder(context, PetWorldDatabase::class.java, name).build()
        settings.setThemeMode(ThemeMode.SYSTEM)
        settings.selectPet(null)
    }
    }

    @After fun cleanup() { runBlocking {
        database.close()
        context.deleteDatabase(name)
        settings.setThemeMode(ThemeMode.SYSTEM)
        settings.selectPet(null)
        val pending = PetWorldRecoveryJournal(context)
        if (pending.hasPending()) pending.complete()
    }
    }

    @Test fun encryptedRoundTripAndRefreshFromRoom() { runBlocking {
        val id = UUID.randomUUID().toString()
        val photoName = "pet_${UUID.randomUUID()}.jpg"
        val photo = File(context.filesDir, "pet_photos/$photoName")
        photo.parentFile!!.mkdirs()
        Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).also { bitmap ->
            photo.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            bitmap.recycle()
        }
        val originalPhoto = photo.readBytes()
        val originalPet = pet(id, photoName).copy(
            speciesDetail = "코리안 숏헤어",
            vaccinationHistoryChecked = true,
            nextVaccinationDate = "2026-12-05",
            firstCheckupBooked = true,
            clinicName = "우리동물병원",
            clinicPhone = "02-123-4567",
        )
        val stool = CareDraft(
            petId = id,
            type = CareType.ELIMINATION,
            occurredAt = 1L,
            timezoneId = "Asia/Seoul",
            amount = "1",
            eliminationKind = EliminationKind.STOOL,
            note = "관찰 메모",
        ).toEntity(now = 1L, photoFile = photoName).copy(stoolCondition = "FORMED")
        database.petDao().insert(originalPet)
        val routine = RoutineEntity(
            id = UUID.randomUUID().toString(), petId = id, title = "물그릇 확인",
            startDate = "2026-12-21", time = "09:30", weekdays = 127,
            zoneId = null, paused = false, notify = true, confirmed = true, source = null,
        )
        database.routineDao().insertRoutines(listOf(routine))
        database.careDao().insert(stool)
        settings.selectPet(id)
        settings.setThemeMode(ThemeMode.DARK)
        val bytes = ByteArrayOutputStream().also {
            PetWorldBackupExporter(context, database, settings)
                .exportToStream(it, "qa-secret-password".toCharArray())
        }.toByteArray()

        database.petDao().deleteAll()
        photo.delete()
        settings.selectPet(null)
        settings.setThemeMode(ThemeMode.LIGHT)
        PetWorldBackupRestorer(context, database, settings)
            .restoreFromStream(ByteArrayInputStream(bytes), "qa-secret-password".toCharArray())

        assertEquals(originalPet, database.petDao().list().single())
        assertEquals(routine.copy(confirmed = false), database.routineDao().routines().single())
        assertEquals(stool, database.careDao().listAll().single())
        assertEquals(id, settings.selectedPetId.first())
        assertEquals(ThemeMode.DARK, settings.themeMode.first())
        assertTrue(photo.readBytes().contentEquals(originalPhoto))
        photo.delete()
        assertFalse(PetWorldRecoveryJournal(context).hasPending())
    }
    }

    @Test fun healthReportStartsDetailsOnTheSecondPage() {
        val stream = ByteArrayOutputStream()
        val pages = runBlocking {
            com.haebi.petworld.ui.screens.writeHealthPdf(
                listOf("나비의 진료 요약", "기간", "최근 변화", DETAIL_HEADING, "체중 상세")
            ) { stream }
        }
        assertEquals(2, pages)
        assertTrue(stream.size() > 0)
    }

    @Test fun healthReportRendersLongKoreanTextAcrossPages() {
        val content = listOf("나비의 진료 요약", "2026-12-01 ~ 2026-12-30", "■ 체중") +
            List(180) { "생후 2개월 · 체중 측정 ${900 + it}g · 기록한 변화" }
        val stream = ByteArrayOutputStream()
        val pages = runBlocking { com.haebi.petworld.ui.screens.writeHealthPdf(content) { stream } }
        assertTrue(pages > 1)
        val bytes = stream.toByteArray()
        assertEquals("%PDF-", String(bytes, 0, 5, Charsets.US_ASCII))
        assertTrue(String(bytes.takeLast(64).toByteArray(), Charsets.US_ASCII).contains("%%EOF"))
    }

    @Test fun healthBookRoundTripPreservesPetLinksPhotosAndDoseHistoryWithoutAlarmConsent() {
        runBlocking {
            val a = pet(UUID.randomUUID().toString())
            val b = pet(UUID.randomUUID().toString()).copy(name = "QA 강아지", species = "DOG")
            database.petDao().insert(a)
            database.petDao().insert(b)
            val health = HealthRepository(database)
            val day = LocalDate.now().minusDays(5)
            val growth = GrowthFacts(day, day.minusDays(1), 2, "M").toRow(a.id)
            val other = GrowthFacts(day, day, 8, "W").toRow(b.id)
            health.save(HealthChange(growth))
            health.save(HealthChange(other))
            val photoName = "pet_${UUID.randomUUID()}.jpg"
            val photo = File(context.filesDir, "pet_photos/$photoName")
            photo.parentFile!!.mkdirs()
            val password = UUID.randomUUID().toString().toCharArray()
            try {
                val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
                try {
                    photo.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
                } finally {
                    bitmap.recycle()
                }
                val jpeg = photo.readBytes()
                val vaccine = Prevention("접종", "1차", "QA 병원", "수첩", "실시", "09:00")
                    .row(a.id, "접종 A", day.minusDays(1).toString()).copy(photoFile = photoName)
                // Only the vaccination owns this file. A profile or care photo cannot mask a lost reference.
                database.healthDao().insertAll(listOf(vaccine))
                val symptom = Symptom("07:00", "관찰", "1시간", "1회").row(a.id, "식욕 변화", day.toString())
                val visit = Visit("QA 병원", "상담", "설명", "검사", "기록", "경과 관찰",
                    day.plusDays(7).toString(), "10:00", listOf(symptom.id), emptyList(), "진료",
                    subject = "검사 경과", readings = listOf(LabReading(day.toString(), "항목", "1.20", "mg/dL")))
                    .row(a.id, "방문", day.toString())
                health.save(HealthChange(symptom))
                assertTrue(runCatching { health.save(HealthChange(visit.copy(petId = b.id))) }.isFailure)
                health.save(HealthChange(visit, notify = true))
                val plan = Prescription("처방 메모", day.plusDays(2).toString(),
                    listOf("08:00", "20:00"), "보호자", visit.id).row(a.id, "약 A", day.toString())
                health.save(HealthChange(plan, notify = true))
                val slots = plan.slots()
                assertEquals(6, slots.size)
                for (slot in slots.take(4)) {
                    health.save(HealthChange(doseRow(plan, slot, "실시", slot, "보호자", "")))
                }
                val skipped = doseRow(plan, slots[4], "건너뜀", "", "보호자", "")
                health.save(HealthChange(skipped))
                val duplicate = doseRow(plan, slots[4], "실시", slots[4], "보호자", "")
                assertTrue(runCatching { health.save(HealthChange(duplicate)) }.isFailure)
                assertTrue(runCatching { health.save(HealthChange(duplicate, skipped)) }.isFailure)
                health.save(HealthChange(duplicate, skipped, correctionReason = "담당자 확인"))
                val corrected = requireNotNull(database.healthDao().find(skipped.id))
                assertTrue(runCatching { health.save(HealthChange(duplicate, skipped, correctionReason = "재입력")) }.isFailure)
                health.save(HealthChange(skipped, corrected, correctionReason = "원본 대조"))
                val entries = database.healthDao().listAll()
                val alarms = database.routineDao().routines()
                val events = database.routineDao().occurrences()
                assertEquals(11, entries.size)
                assertEquals(3, alarms.size)
                assertTrue(alarms.all { it.confirmed && it.notify })
                assertEquals(5, events.size)
                val bytes = ByteArrayOutputStream().also {
                    PetWorldBackupExporter(context, database, settings).exportToStream(it, password)
                }.toByteArray()

                database.petDao().deleteAll()
                assertTrue(database.healthDao().listAll().isEmpty())
                assertTrue(photo.delete())
                PetWorldBackupRestorer(context, database, settings).restoreFromStream(bytes.inputStream(), password)
                assertEquals(setOf(a, b), database.petDao().list().toSet())
                assertEquals(entries, database.healthDao().listAll())
                assertEquals(listOf(other), database.healthDao().forPet(b.id))
                assertTrue(jpeg.contentEquals(photo.readBytes()))
                assertEquals(alarms.map { it.copy(confirmed = false) }.toSet(), database.routineDao().routines().toSet())
                assertEquals(events.toSet(), database.routineDao().occurrences().toSet())
                val restored = database.healthDao().forPet(a.id)
                assertEquals(listOf("담당자 확인", "원본 대조"),
                    restored.single { it.id == skipped.id }.corrections().map { it.reason })
                val restoredPlan = restored.single { it.id == plan.id }
                val linkedVisit = restored.single { it.id == restoredPlan.prescription().visitId }
                assertEquals(listOf(symptom.id), linkedVisit.visit().links)
                assertEquals("검사 경과", linkedVisit.visit().subject)
                assertEquals("1.20", linkedVisit.visit().readings.single().value)
                val history = doseHistory(restoredPlan, restored, day.plusDays(3).atStartOfDay())
                assertEquals(listOf("실시", "실시", "실시", "실시", "건너뜀", "미확인"), history.map { it.state })
                assertFalse(PetWorldRecoveryJournal(context).hasPending())
            } finally {
                password.fill('\u0000')
                photo.delete()
            }
        }
    }

    @Test fun interruptedRestoreRecoversPreviousStateAfterDatabaseReopen() { runBlocking {
        val original = UUID.randomUUID().toString()
        database.petDao().insert(pet(original))
        settings.selectPet(original)
        val journal = PetWorldRecoveryJournal(context)
        PetWorldMutationGate.mutex.withLock {
            journal.begin(database, settings)
            database.petDao().deleteAll()
            database.petDao().insert(pet(UUID.randomUUID().toString()))
            settings.applyRestoredSettings(ThemeMode.LIGHT, null)
        }
        assertTrue(journal.hasPending())
        database.close()
        database = Room.databaseBuilder(context, PetWorldDatabase::class.java, name).build()

        assertTrue(journal.recoverIfPending(database, settings))
        assertEquals(original, database.petDao().list().single().id)
        assertEquals(original, settings.selectedPetId.first())
        assertFalse(journal.hasPending())
    }
    }

    @Test fun wrongPasswordDoesNotReplaceData() { runBlocking {
        val original = UUID.randomUUID().toString()
        database.petDao().insert(pet(original))
        val output = ByteArrayOutputStream()
        PetWorldBackupExporter(context, database, settings)
            .exportToStream(output, "correct-password".toCharArray())
        val result = runCatching {
            PetWorldBackupRestorer(context, database, settings)
                .restoreFromStream(
                    ByteArrayInputStream(output.toByteArray()),
                    "incorrect-password".toCharArray(),
                )
        }
        assertTrue(result.isFailure)
        assertEquals(original, database.petDao().list().single().id)
        assertFalse(PetWorldRecoveryJournal(context).hasPending())
    }
    }

    private fun pet(id: String, photo: String? = null) = PetEntity(
        id = id, name = "QA 고양이", species = "CAT", breed = "",
        birthday = null, estimatedAgeYears = null, sex = "UNKNOWN",
        neuterStatus = "UNKNOWN", notes = "", photoFile = photo,
        isArchived = false, createdAt = 1L, updatedAt = 1L,
    )
}
