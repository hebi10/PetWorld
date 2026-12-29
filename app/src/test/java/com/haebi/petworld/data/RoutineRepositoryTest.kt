package com.haebi.petworld.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.haebi.petworld.data.room.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoutineRepositoryTest {
    @Test fun editingOnlyTheTitleKeepsRestoredConsentPending() {
        val row = RoutineEntity("r", "p", "병원", "2026-12-30", "13:00", notify = true)
        val draft = row.copy(title = "검진 예약", notify = false)
        assertEquals(row.copy(title = draft.title), draft.keepPendingConsent(row, edited = false))
        assertEquals(draft, draft.keepPendingConsent(row, edited = true))
        assertFalse(draft.copy(time = "14:00").keepPendingConsent(row, edited = false).notify)
    }

    @Test fun reviewRestoredAlarmsRequiresExplicitSelectionAndCurrentSnapshot() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(),
            PetWorldDatabase::class.java).build()
        try {
            val pet = PetProfile("p", "나비", PetSpecies.CAT, createdAt = 1, updatedAt = 1)
            db.petDao().insert(pet.toEntity())
            val date = LocalDate.now().plusDays(1).toString()
            val pending = Prevention("접종", "1차", "", "", "예정", "10:00").row("p", "접종 A", date)
            HealthRepository(db).save(HealthChange(pending, notify = true))
            val other = RoutineEntity("other", "p", "일반", date, "11:00", notify = true)
            db.routineDao().putRoutine(other)
            db.routineDao().disarm("p")
            val consent = RoutineChange.Reconfirm(db.routineDao().routines().single { it.isHealthAlarm() })
            val repo = RoutineRepository(db)
            assertTrue(runCatching { repo.apply(RoutineChange.Reconfirm(other.copy(title = "오래된 값"))) }.isFailure)
            repo.apply(consent)
            assertEquals(listOf("접종 A"), db.routineDao().routines().filter { it.confirmed }.map { it.title })
            assertTrue(runCatching { repo.apply(consent) }.isFailure)
        } finally { db.close() }
    }

    @Test fun attachingExistingPreventionPreservesDisarmedReminderAndParent() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(),
            PetWorldDatabase::class.java).build()
        try {
            val pet = PetProfile("p", "나비", PetSpecies.CAT, createdAt = 1, updatedAt = 1)
            db.petDao().insert(pet.toEntity())
            val repo = HealthRepository(db)
            val parent = Prevention("접종", "1차", "", "", "실시", "09:00").row("p", "A", "2026-01-01")
            val child = Prevention("접종", "2차", "", "", "예정", "09:00").row("p", "A", "2026-02-01")
            repo.save(HealthChange(parent))
            repo.save(HealthChange(child, notify = true))
            db.routineDao().disarm("p")
            val rows = db.routineDao().routines()
            val updated = child.linkAfter(parent)
            repo.save(HealthChange(updated, child, linkFrom = parent))
            assertEquals(rows, db.routineDao().routines())
            assertEquals(parent, db.healthDao().find(parent.id))
            assertEquals(updated, db.healthDao().find(child.id))
            assertTrue(runCatching { repo.save(HealthChange(updated.copy(id = "copy"), linkFrom = parent)) }.isFailure)
            assertEquals(2, db.healthDao().forPet(pet.id).size)
            val edited = updated.prevention().copy(memo = "메모만 변경").row("p", "A", updated.date, updated)
            repo.save(HealthChange(edited, updated))
            assertEquals(rows, db.routineDao().routines())
            repo.save(HealthChange(edited, edited, reminderEdited = true))
            assertFalse(db.routineDao().routines().single().notify)
        } finally { db.close() }
    }

    @Test fun transactionsProtectPetIdentityAndActualMeasurements() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(app, PetWorldDatabase::class.java).build()
        try {
            val repo = RoutineRepository(db)
            val pet = PetProfile("p", "나비", PetSpecies.CAT, createdAt = 1, updatedAt = 1)
            db.petDao().insert(pet.toEntity())
            db.petDao().insert(pet.copy(id = "other").toEntity())
            val plan = RoutineEntity("litter", pet.id, "화장실 확인", LocalDate.now().toString(),
                "12:00", 127, notify = true, confirmed = true)
            repo.apply(RoutineChange.Save(listOf(plan)))
            assertTrue(runCatching { repo.apply(RoutineChange.Save(listOf(plan.copy(id = "copy")))) }.isFailure)
            assertTrue(runCatching { repo.apply(RoutineChange.Save(listOf(plan.copy(petId = "other")))) }.isFailure)
            val event = OccurrenceEntity(pet.id, plan.id, plan.startDate + "T12:00", "DONE", plan.title)
            repo.apply(RoutineChange.Mark(event))
            repo.apply(RoutineChange.Mark(event))
            assertEquals(listOf(event), db.routineDao().occurrences())
            assertEquals(0, db.careDao().countAll())
            repo.apply(RoutineChange.Mark(event.copy(status = "PENDING")))
            repo.apply(RoutineChange.Mark(event.copy(status = "SKIPPED")))
            assertEquals("SKIPPED", db.routineDao().occurrences().single().status)
            PetRepository(app, db).setArchived(pet.id, true)
            assertFalse(db.routineDao().routines().single().confirmed)
            assertTrue(runCatching { repo.apply(RoutineChange.Mark(event)) }.isFailure)
            assertEquals(2, db.petDao().countAll())
        } finally {
            db.close()
        }
    }
}
