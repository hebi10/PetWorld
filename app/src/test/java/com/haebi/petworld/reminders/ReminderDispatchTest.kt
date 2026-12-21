package com.haebi.petworld.reminders

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.haebi.petworld.data.PetProfile
import com.haebi.petworld.data.PetSpecies
import com.haebi.petworld.data.room.PetWorldDatabase
import com.haebi.petworld.data.room.RoutineEntity
import com.haebi.petworld.data.room.toEntity
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The OS notification service is a Robolectric shadow. No device receives these reminders. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class ReminderDispatchTest {
    @Test fun deliveryIsIdempotentAndCompletionWithdrawsTheCardWithoutWritingAnObservation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PetWorldDatabase::class.java)
            .allowMainThreadQueries().build()
        val pet = PetProfile("p", "나비", PetSpecies.CAT, createdAt = 1, updatedAt = 1)
        val task = RoutineEntity("r", pet.id, "확인", "2098-12-21", "09:00", notify = true, confirmed = true)
        val due = Instant.parse("2098-12-21T00:00:00Z")
        val zone = ZoneId.of("Asia/Seoul")
        try {
            db.petDao().insert(pet.toEntity())
            db.routineDao().putRoutine(task)
            synchronizeReminders(context, db, false, due.minusSeconds(600), zone)
            assertTrue(db.routineDao().occurrences().isEmpty())
            synchronizeReminders(context, db, true, due, zone)
            val event = db.routineDao().occurrences().single()
            assertEquals("PENDING", event.status)
            assertEquals(due.toEpochMilli(), event.notifiedAt)
            assertEquals(1, context.notifications.activeNotifications.size)

            context.notifications.cancelAll()
            synchronizeReminders(context, db, true, due.plusSeconds(1), zone)
            assertTrue(context.notifications.activeNotifications.isEmpty())

            val later = due.plusSeconds(600)
            db.routineDao().putOccurrence(event.copy(snoozeUntil = later.toEpochMilli(), notifiedAt = null))
            synchronizeReminders(context, db, false, due.plusSeconds(30), zone)
            synchronizeReminders(context, db, true, later, zone)
            assertEquals(1, context.notifications.activeNotifications.size)
            db.routineDao().putOccurrence(event.copy(status = "DONE"))
            synchronizeReminders(context, db, false, later, zone)
            assertTrue(context.notifications.activeNotifications.isEmpty())
            assertTrue(db.careDao().listAll().isEmpty())
        } finally {
            db.close()
        }
    }
}
