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
