package com.haebi.petworld.data.room

import android.content.Context
import com.haebi.petworld.data.*
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LegacyRoomMigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "petworld_migration_test.db"
    private lateinit var database: PetWorldDatabase

    @Before fun prepareLegacyV1() {
        context.deleteDatabase(name)
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { legacy ->
            legacy.execSQL(
                """CREATE TABLE pets (
                   id TEXT PRIMARY KEY NOT NULL,
                   name TEXT NOT NULL,
                   species TEXT NOT NULL,
                   breed TEXT NOT NULL DEFAULT '',
                   birthday TEXT,
                   estimated_age_years INTEGER,
                   sex TEXT NOT NULL,
                   neuter_status TEXT NOT NULL,
                   notes TEXT NOT NULL DEFAULT '',
                   photo_file TEXT,
                   is_archived INTEGER NOT NULL DEFAULT 0,
                   created_at INTEGER NOT NULL,
                   updated_at INTEGER NOT NULL
                )""".trimIndent()
            )
            legacy.execSQL(
                "CREATE INDEX idx_pets_archived_updated ON pets(is_archived, updated_at DESC)"
            )
            legacy.execSQL(
                """INSERT INTO pets (
                    id, name, species, breed, birthday, estimated_age_years, sex,
                    neuter_status, notes, photo_file, is_archived, created_at, updated_at
                   ) VALUES (
                    'cat-1','나비','CAT','코리안숏헤어',NULL,4,'FEMALE','YES',
                    '주의사항','pet_test.jpg',0,100,100
                   )""".trimIndent()
            )
            legacy.execSQL(
                """INSERT INTO pets (
                    id, name, species, breed, birthday, estimated_age_years, sex,
                    neuter_status, notes, photo_file, is_archived, created_at, updated_at
                   ) VALUES (
                    'dog-2','초코','DOG','믹스','2020-01-01',NULL,'MALE','NO',
                    '',NULL,1,200,200
                   )""".trimIndent()
            )
            legacy.version = 1
        }
    }

    private fun openRoom() {
        database = Room.databaseBuilder(context, PetWorldDatabase::class.java, name)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
            .build()
    }

    @After fun cleanUp() {
        if (::database.isInitialized) database.close()
        context.deleteDatabase(name)
    }

    @Test fun healthBookStartsEmptyAndRejectsStaleAndArchivedEdits() = runBlocking {
        openRoom()
        val book = database.healthDao()
        assertTrue(book.listAll().isEmpty())
        val growth = HealthEntryEntity("growth:cat-1", "cat-1", "GROWTH",
            "2026-01-02", "성장 정보", """{"adopted":"2026-01-02"}""")
        val repository = com.haebi.petworld.data.HealthRepository(database)
        repository.save(com.haebi.petworld.data.HealthChange(growth))
        assertEquals(listOf(growth), book.listAll())
        val stale = com.haebi.petworld.data.HealthChange(growth.copy(date = "2026-01-03"))
        assertTrue(runCatching { repository.save(stale) }.isFailure)
        val archived = growth.copy(id = "growth:dog-2", petId = "dog-2")
        assertTrue(runCatching {
            repository.save(com.haebi.petworld.data.HealthChange(archived))
        }.isFailure)
        assertEquals(listOf(growth), book.listAll())
    }

    @Test fun transferringAnUnknownDateAndReschedulingOnlyOneVaccinePreservesHistory() = runBlocking {
        openRoom()
        val id = "cat-1"
        val first = "2026-01-01"
        val next = "2026-03-01"
        val dao = database.petDao()
        val routines = database.routineDao()
        val repo = HealthRepository(database)
        dao.update(requireNotNull(dao.find(id)).copy(nextVaccinationDate = first))
        val event = OccurrenceEntity(id, vaccineId(id), first + "T09:00", "DONE", "예방접종")
        routines.putOccurrence(event)
        val entry = Prevention("접종", "1차", "", "", "실시", "09:00", first)
            .row(id, "접종 A", "2026-01-02")
        val planned = Prevention("접종", "2차", "", "", "예정", "09:00", previousId = entry.id)
        val second = planned.row(id, "접종 A", next)
        val other = planned.copy(previousId = "").row(id, "접종 B", next)
        repo.save(HealthChange(entry, notify = true, next = second, legacyDate = first))
        repo.save(HealthChange(other, notify = true))
        assertNull(dao.find(id)?.nextVaccinationDate)
        val moved = second.copy(date = "2026-03-10")
        repo.save(HealthChange(moved, second))
        assertFalse(routines.routines().single { it.id.startsWith(second.alarmPrefix()) }.notify)
        assertTrue(routines.routines().single { it.id.startsWith(other.alarmPrefix()) }.confirmed)
        repo.save(HealthChange(second, moved, notify = true))
        assertEquals(2, routines.routines().count { it.startDate == next && it.confirmed && !it.paused })
        assertEquals(listOf(event), routines.occurrences())
        assertEquals(setOf(entry, second, other), database.healthDao().forPet(id).toSet())
    }

    @Test fun anActualDoseAndItsAlarmAreCommittedOnlyOnce() = runBlocking {
        openRoom()
        val repo = HealthRepository(database)
        val day = "2025-01-20"
        val plan = Prescription("병원 안내", day, listOf("10:00", "17:00"), "", "")
            .row("cat-1", "처방 A", day)
        repo.save(HealthChange(plan, notify = true))
        val slot = day + "T10:00"
        val actual = doseRow(plan, slot, "실시", day + "T10:11", "가족", "")
        repo.save(HealthChange(actual))
        assertTrue(runCatching { repo.save(HealthChange(actual)) }.isFailure)
        val stored = database.healthDao().forPet("cat-1")
        assertEquals(2, stored.size)
        assertEquals(day + "T10:11", stored.single { it.kind == DOSE }.dose().actual)
        val event = database.routineDao().occurrences().single()
        assertEquals("DONE", event.status)
        assertEquals(slot, event.scheduledAt)
        assertTrue(database.healthDao().forPet("dog-2").isEmpty())
    }

    @Test fun existingProfilesSurviveAndRoomCanAddCareRecords() = runBlocking {
        openRoom()
        val pets = database.petDao().list()
        assertEquals(2, pets.size)
        val cat = pets.first { it.id == "cat-1" }
        assertEquals("나비", cat.name)
        assertEquals("pet_test.jpg", cat.photoFile)
        assertEquals(4, cat.estimatedAgeYears)
        assertFalse(cat.isArchived)
        assertSetupDefaults(cat)
        assertTrue(pets.first { it.id == "dog-2" }.isArchived)

        database.careDao().insert(
            CareEntity(
                id = "care-1", petId = "cat-1", type = "WATER",
                occurredAt = 1_700_000_000_000L,
                timezoneId = "Asia/Seoul",
                foodKind = null, foodServedMilli = null, foodConsumedMilli = null,
                foodUnit = null, waterMl = 0L,
                eliminationKind = null, eliminationCount = null,
                activityKind = null, activityMinutes = null,
                weightGrams = null, weightInputUnit = null,
                note = "", createdAt = 10L, updatedAt = 10L,
            )
        )
        assertEquals(1, database.careDao().countForPet("cat-1"))
        assertEquals(0, database.careDao().countForPet("dog-2"))
        assertEquals(1, database.petDao().delete("cat-1"))
        assertEquals(0, database.careDao().countForPet("cat-1"))
        assertEquals(1, database.petDao().list().size)
    }

    @Test fun profileUpdateDoesNotDiscardOriginalUuidOrPhoto() = runBlocking {
        openRoom()
        val cat = database.petDao().find("cat-1")!!
        assertEquals(1, database.petDao().update(cat.copy(name = "나비 수정")))
        val updated = database.petDao().find("cat-1")!!
        assertEquals("나비 수정", updated.name)
        assertEquals("pet_test.jpg", updated.photoFile)
        assertEquals("cat-1", updated.id)
    }

    @Test fun v2CareRecordAndPhotoReferencesSurviveMigration() = runBlocking {
        seedV2CareRecord()
        openRoom()

        val cat = requireNotNull(database.petDao().find("cat-1"))
        assertEquals("pet_test.jpg", cat.photoFile)
        assertSetupDefaults(cat)

        val record = requireNotNull(database.careDao().find("care-v2"))
        assertEquals("cat-1", record.petId)
        assertEquals("ELIMINATION", record.type)
        assertEquals(1_700_000_000_000L, record.occurredAt)
        assertEquals("Asia/Seoul", record.timezoneId)
        assertEquals("STOOL", record.eliminationKind)
        assertEquals(2, record.eliminationCount)
        assertEquals("care_test.jpg", record.photoFile)
        assertEquals("배변 메모", record.note)
        assertNull(record.stoolCondition)
    }

    @Test fun v3PreservesOtherSpeciesNamesArchiveDatesAndSharedPhotosWithoutGuessingDetails() = runBlocking {
        seedV2CareRecord()
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name)
            .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                override fun onCreate(db: SupportSQLiteDatabase) = error("Expected v2")

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                    check(oldVersion == 2 && newVersion == 3)
                    MIGRATION_2_3.migrate(db)
                }
            })
            .build()
        FrameworkSQLiteOpenHelperFactory().create(config).use {
            val v3 = it.writableDatabase
            v3.execSQL("UPDATE pets SET name = '나비', species = 'OTHER', " +
                "breed = '토끼', photo_file = 'pet_test.jpg', next_vaccination_date = '2026-12-30' " +
                "WHERE id = 'dog-2'")
            v3.execSQL("UPDATE care_entries SET stool_condition = 'FORMED' WHERE id = 'care-v2'")
        }

        openRoom()
        val profiles = database.petDao().list()
        assertEquals(2, profiles.count { it.name == "나비" })
        assertTrue(profiles.all { it.photoFile == "pet_test.jpg" && it.speciesDetail.isEmpty() })
        val other = profiles.single { it.id == "dog-2" }
        assertEquals("OTHER", other.species)
        assertEquals("토끼", other.breed)
        assertTrue(other.isArchived)
        assertEquals("2026-12-30", other.nextVaccinationDate)
        assertTrue(database.routineDao().routines().isEmpty())
        assertTrue(database.routineDao().occurrences().isEmpty())
        assertTrue(database.routineDao().hidden().isEmpty())
        val care = database.careDao().listAll().single()
        assertEquals("cat-1", care.petId)
        assertEquals("care_test.jpg", care.photoFile)
        assertEquals("FORMED", care.stoolCondition)
        assertEquals(1_700_000_000_000L, care.occurredAt)

        val revised = other.copy(species = "SMALL_MAMMAL", speciesDetail = "토끼")
        assertEquals(1, database.petDao().update(revised.toDomain().toEntity()))
        assertEquals(revised, database.petDao().find(other.id))
    }

    private fun seedV2CareRecord() {
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name)
            .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    error("Expected the existing v1 database")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                    check(oldVersion == 1 && newVersion == 2)
                    MIGRATION_1_2.migrate(db)
                }
            })
            .build()
        FrameworkSQLiteOpenHelperFactory().create(configuration).use { legacy ->
            legacy.writableDatabase.execSQL(
                """INSERT INTO care_entries (
                    id, pet_id, type, occurred_at, timezone_id, elimination_kind,
                    elimination_count, photo_file, note, created_at, updated_at
                   ) VALUES (
                    'care-v2', 'cat-1', 'ELIMINATION', 1700000000000, 'Asia/Seoul', 'STOOL',
                    2, 'care_test.jpg', '배변 메모', 300, 400
                   )""".trimIndent()
            )
        }
    }

    private fun assertSetupDefaults(pet: PetEntity) {
        assertEquals("", pet.speciesDetail)
        assertFalse(pet.vaccinationHistoryChecked)
        assertNull(pet.nextVaccinationDate)
        assertFalse(pet.firstCheckupBooked)
        assertEquals("", pet.clinicName)
        assertEquals("", pet.clinicPhone)
    }
}
