package com.haebi.petworld.ui.screens

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.haebi.petworld.data.CareDraft
import com.haebi.petworld.data.CareHistoryReader
import com.haebi.petworld.data.CareHistoryRequest
import com.haebi.petworld.data.CareType
import com.haebi.petworld.data.room.PetEntity
import com.haebi.petworld.data.room.PetWorldDatabase
import com.haebi.petworld.data.toEntity
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CareRecordPageTest {
    @Test fun emptyPetAndFilteredResultsStayDistinctAcrossTheFiftyRowBoundary() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PetWorldDatabase::class.java).build()
        try {
            val reader = CareHistoryReader(db)
            for (pet in listOf("first", "second")) {
                db.petDao().insert(
                    PetEntity(pet, "같은 이름", "OTHER", "", null, null, "UNKNOWN", "UNKNOWN",
                        "", null, false, 1L, 1L),
                )
            }
            val day = LocalDate.parse("2026-11-10")
            val at = Instant.parse("2026-11-09T15:00:00Z").toEpochMilli()
            val request = CareHistoryRequest("first", CareType.WATER, day, day)
            val row = CareDraft(
                petId = "first", type = CareType.WATER, occurredAt = at, timezoneId = "Asia/Seoul", amount = "0",
            ).toEntity(now = at)
            db.careDao().insertAll(
                (1..51).map { row.copy(id = "row-$it") } +
                    row.copy(id = "outside", timezoneId = "UTC"),
            )
            val first = reader.read(request)
            val next = reader.read(request.copy(limit = 100))
            assertEquals(51, first.totalCount)
            assertEquals(50, first.entries.size)
            assertEquals(first.entries, next.entries.take(50))
            assertEquals(51, next.entries.map { it.id }.distinct().size)
            assertFalse(next.entries.any { it.id == "outside" })
            val missing = reader.read(request.copy(type = CareType.WEIGHT))
            assertEquals(0, missing.totalCount)
            assertTrue(missing.hasAnyRecords)
            assertTrue(reader.read(request.copy(type = CareType.FOOD, firstDay = null, lastDay = null)).hasAnyRecords)
            assertFalse(reader.read(request.copy(petId = "second")).hasAnyRecords)
        } finally {
            db.close()
        }
    }
}
