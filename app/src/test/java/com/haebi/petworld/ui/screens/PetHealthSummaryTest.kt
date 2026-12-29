package com.haebi.petworld.ui.screens

import com.haebi.petworld.data.CareDraft
import com.haebi.petworld.data.CareDue
import com.haebi.petworld.data.WeightUnit
import com.haebi.petworld.data.room.RoutineEntity
import com.haebi.petworld.data.CareType
import com.haebi.petworld.data.room.CareEntity
import com.haebi.petworld.data.toEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class PetHealthSummaryTest {
    private val now = Instant.parse("2026-11-11T12:00:00Z").toEpochMilli()

    private fun record(
        id: String,
        type: CareType,
        amount: String,
        occurredAt: Long,
    ): CareEntity = CareDraft(
        id = id,
        petId = "cat",
        type = type,
        amount = amount,
        occurredAt = occurredAt,
        timezoneId = "Asia/Seoul",
    ).toEntity(now = now)

    @Test fun noMeasurementDoesNotInventZeroWeightOrDifference() {
        val water = record("water", CareType.WATER, "120", now - 1_000L)
        val summary = recentWeightSummary(listOf(water))
        assertNull(summary.latest)
        assertNull(summary.previous)
        assertNull(summary.differenceGrams)
    }

    @Test fun singleMeasurementDoesNotInventPreviousValue() {
        val only = record("only", CareType.WEIGHT, "4.5", now - 1_000L)
        val summary = recentWeightSummary(listOf(only))
        assertEquals(only, summary.latest)
        assertNull(summary.previous)
        assertNull(summary.differenceGrams)
    }

    @Test fun recentWeightsFollowObservationTimeAndIgnoreUnmeasuredRows() {
        val older = record("older", CareType.WEIGHT, "4.4", now - 3_000L)
        val latest = record("latest", CareType.WEIGHT, "4.5", now - 1_000L)
        val unrelated = record("water", CareType.WATER, "120", now - 500L)
        val missing = latest.copy(id = "unmeasured", occurredAt = now, weightGrams = null)
        val summary = recentWeightSummary(listOf(latest, missing, unrelated, older))

        assertEquals(latest, summary.latest)
        assertEquals(older, summary.previous)
        assertEquals(100L, summary.differenceGrams)
        assertEquals("+0.1kg", formatWeightDifference(summary.differenceGrams!!))
    }

    @Test fun negativeAndUnchangedWeightsAreFormattedWithoutDiagnosis() {
        val heavier = record("heavy", CareType.WEIGHT, "4.75", now - 3_000L)
        val lighter = record("light", CareType.WEIGHT, "4.5", now - 2_000L)
        val unchanged = record("same", CareType.WEIGHT, "4.5", now - 1_000L)

        val loss = recentWeightSummary(listOf(lighter, heavier))
        assertEquals(-250L, loss.differenceGrams)
        assertEquals("-0.25kg", formatWeightDifference(loss.differenceGrams!!))

        val stable = recentWeightSummary(listOf(unchanged, lighter))
        assertEquals(0L, stable.differenceGrams)
        assertEquals("0kg", formatWeightDifference(stable.differenceGrams!!))
    }

    @Test fun equalOccurrenceTimesUseCreationTimeAndStableId() {
        val first = record("a", CareType.WEIGHT, "4.4", now - 1_000L)
            .copy(createdAt = now - 50_000L)
        val second = record("b", CareType.WEIGHT, "4.5", now - 1_000L)
            .copy(createdAt = now - 40_000L)
        val summary = recentWeightSummary(listOf(second, first))

        assertEquals(second, summary.latest)
        assertEquals(first, summary.previous)
        assertEquals(100L, summary.differenceGrams)
    }

    @Test fun healthAndStatisticsCompareDifferentStartingReadingsInTheLatestUnit() {
        val first = record("first", CareType.WEIGHT, "4.4", now - 86_400_000L)
        val before = record("before", CareType.WEIGHT, "4.6", now - 3_600_000L)
        val last = record("last", CareType.WEIGHT, "4.5", now)
            .copy(weightInputUnit = WeightUnit.G.name)
        val records = listOf(before, last, first)
        val health = recentWeightSummary(records)
        val statistics = weightTrendData(records)

        assertEquals("-100g", formatWeightDifference(health.differenceGrams!!, WeightUnit.G))
        assertEquals("+100g", formatWeightDifference(statistics.changeGrams!!, WeightUnit.G))
        assertEquals(2, statistics.measuredDays)
        assertEquals(3, statistics.entries.size)
        assertNull(weightTrendData(emptyList()).changeGrams)
        assertNull(weightTrendData(listOf(first)).changeGrams)
    }

    @Test fun mixedKilogramsAndGramsUseGramsForTheChange() {
        val grams = record("first", CareType.WEIGHT, "0.9", now - 172_800_000L)
            .copy(weightInputUnit = WeightUnit.G.name)
        val kg = record("last", CareType.WEIGHT, "1.1", now)
        assertEquals("+200g", trendChangeText(weightTrendData(listOf(grams, kg))))
        val dates = CareRange.ALL.dates(listOf(grams, kg), LocalDate.now())!!
        assertEquals(listOf(false, false),
            weightChartPoints(weightTrendData(listOf(grams, kg)), dates).map { it.joinsPrevious })
    }

    @Test fun healthBookOneOffsAreAppointmentsButMedicationIsSeparate() {
        val today = LocalDate.of(2026, 12, 21)
        val at = today.atTime(10, 0)
        fun item(id: String, mask: Int) = CareDue(
            RoutineEntity("health:$id:0", "cat", id, today.toString(), "10:00", weekdays = mask,
                source = if (mask == 0) "health" else "health@2026-12-30"),
            at.toString(), at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), null)
        val expected = listOf(item("a", 0), item("b", 0))
        assertEquals(expected, healthAppointments(expected + item("rx", 127), "cat", today))
    }

    @Test fun onlyTheNextThreeHealthEventsAreShownForTheSelectedPet() {
        val today = LocalDate.of(2026, 12, 21)
        val zone = ZoneId.systemDefault()
        fun event(id: String, offset: Long, petId: String = "cat", source: String? = null): CareDue {
            val at = today.plusDays(offset).atTime(10, 0)
            val routine = RoutineEntity(
                id, petId, id, at.toLocalDate().toString(), "10:00",
                zoneId = if (source == null) zone.id else null,
                source = source,
            )
            return CareDue(routine, at.toString(), at.atZone(zone).toInstant().toEpochMilli(), null)
        }
        val visits = listOf(
            event("last", 3), event("dog", 0, petId = "dog"), event("past", -1),
            event("other", 0, source = "walk"), event("second", 1, source = "vaccine"),
            event("first", 0), event("third", 2),
        )

        assertEquals(listOf("first", "second", "third"),
            healthAppointments(visits, "cat", today).map { it.routine.id })
        assertEquals(listOf("dog"), healthAppointments(visits, "dog", today).map { it.routine.id })
    }
}
