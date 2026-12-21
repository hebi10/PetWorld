package com.haebi.petworld.ui.screens

import com.haebi.petworld.data.CareDraft
import com.haebi.petworld.data.CareType
import com.haebi.petworld.data.summarizeCare
import com.haebi.petworld.data.toEntity
import com.haebi.petworld.data.room.CareEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class CareStatisticsScreenTest {
    private val now = Instant.parse("2026-11-11T12:00:00Z").toEpochMilli()

    private fun record(type: CareType, amount: String, timestamp: Long): CareEntity =
        CareDraft(
            petId = "cat", type = type, amount = amount,
            occurredAt = timestamp, timezoneId = "Asia/Seoul",
        ).toEntity(now = now)

    @Test fun weightSummaryUsesOnlyActualMeasuredWeightAndTimeOrder() {
        val older = record(CareType.WEIGHT, "4.4", now - 2 * 86_400_000L)
        val newer = record(CareType.WEIGHT, "4.5", now - 86_400_000L)
        val water = record(CareType.WATER, "120", now - 1_000L)
        val unmeasured = older.copy(id = "missing", weightGrams = null)
        val summary = weightTrendData(listOf(newer, water, unmeasured, older))

        assertEquals(listOf(older, newer), summary.entries)
        assertEquals(newer, summary.latest)
        assertEquals(4_400L, summary.minimumGrams)
        assertEquals(4_500L, summary.maximumGrams)
    }

    @Test fun emptyAndSingleReadingStayUnknownNotZero() {
        val empty = weightTrendData(emptyList())
        assertTrue(empty.entries.isEmpty())
        assertNull(empty.latest)
        assertNull(empty.minimumGrams)
        assertNull(empty.maximumGrams)

        val single = record(CareType.WEIGHT, "4.25", now - 1_000L)
        val summary = weightTrendData(listOf(single))
        assertEquals(single, summary.latest)
        assertEquals(4_250L, summary.minimumGrams)
        assertEquals(4_250L, summary.maximumGrams)
        assertEquals(1, summary.measuredDays)
        assertEquals(0, empty.measuredDays)
        val dates = LocalDate.of(2026, 11, 5)..LocalDate.of(2026, 11, 11)
        assertTrue(weightChartPoints(summary, dates).isEmpty())
        assertTrue(weightChartPoints(empty, dates).isEmpty())
    }

    @Test fun twoRecentDaysUseTheLastTwoDatesOfTheSelectedPeriod() {
        val today = LocalDate.of(2026, 11, 11)
        val yesterday = record(CareType.WEIGHT, "0.025", now - 86_400_000L)
        val current = record(CareType.WEIGHT, "0.026", now)
        val records = listOf(current, yesterday)
        val month = requireNotNull(CareRange.THIRTY.dates(records, today))
        val week = requireNotNull(CareRange.SEVEN.dates(records, today))
        assertEquals(LocalDate.of(2026, 10, 13)..today, month)
        assertEquals(LocalDate.of(2026, 11, 5)..today, week)
        val trend = weightTrendData(records)
        val points = weightChartPoints(trend, month)
        assertEquals(2, trend.measuredDays)
        assertEquals(listOf(25L, 26L), points.map { it.grams })
        assertEquals(28f / 29f, points.first().fraction, 0.00001f)
        assertEquals(1f, points.last().fraction, 0f)
        assertTrue(points.last().joinsPrevious)
        assertEquals(5f / 6f, weightChartPoints(trend, week).first().fraction, 0.00001f)
    }

    @Test fun repeatedMeasurementsKeepTheirDayAndNeverJoinAcrossMissingDays() {
        val today = LocalDate.of(2026, 11, 11)
        val first = record(CareType.WEIGHT, "4", now - 3 * 86_400_000L)
        val morning = record(CareType.WEIGHT, "4.2", now - 3_600_000L)
        val evening = record(CareType.WEIGHT, "4.3", now)
        val records = listOf(evening, first, morning)
        val trend = weightTrendData(records)
        assertEquals(2, trend.measuredDays)
        assertEquals(3, trend.entries.size)
        val points = weightChartPoints(trend, requireNotNull(CareRange.SEVEN.dates(records, today)))
        assertEquals(listOf(0.5f, 1f, 1f), points.map { it.fraction })
        assertTrue(points.none { it.joinsPrevious })
        val sameDay = weightTrendData(listOf(evening, morning))
        assertEquals(1, sameDay.measuredDays)
        assertEquals(listOf(0.5f, 0.5f), weightChartPoints(sameDay, today..today).map { it.fraction })
    }

    @Test fun entireHistoryUsesObservationDatesAcrossZonesAndIncludesOtherRecords() {
        val today = LocalDate.of(2026, 11, 11)
        val instant = Instant.parse("2026-11-09T23:30:00Z").toEpochMilli()
        val seoul = record(CareType.WEIGHT, "4.5", instant)
        val utc = seoul.copy(id = "utc", timezoneId = "UTC")
        val water = record(CareType.WATER, "0", now)
        val records = listOf(seoul, utc, water)
        val range = requireNotNull(CareRange.ALL.dates(records, today))
        assertEquals(LocalDate.of(2026, 11, 9)..today, range)
        assertNull(CareRange.ALL.dates(emptyList(), today))
        val trend = weightTrendData(records)
        assertEquals(2, trend.measuredDays)
        assertEquals(listOf(0f, 0.5f), weightChartPoints(trend, range).map { it.fraction })
    }

    @Test fun axisDatesUseRecordedTimezone() {
        val instant = Instant.parse("2026-11-09T23:30:00Z").toEpochMilli()
        val record = record(CareType.WEIGHT, "4.5", instant)
        assertEquals("11/10", weightAxisDate(record))
        assertEquals("11/9", weightAxisDate(record.copy(timezoneId = "UTC")))
        val crossesYear = Instant.parse("2025-12-31T23:30:00Z").toEpochMilli()
        val earlier = record.copy(occurredAt = crossesYear)
        assertEquals("2026.1.1", weightAxisDate(earlier, includeYear = true))
        assertEquals("2025.12.31", weightAxisDate(earlier.copy(timezoneId = "UTC"), includeYear = true))
    }

    @Test fun changingPeriodFiltersWeightHistoryWithoutChangingOtherSummaries() {
        val today = LocalDate.of(2026, 11, 11)
        val recent = record(CareType.WEIGHT, "4.5", now - 2 * 86_400_000L)
        val old = record(CareType.WEIGHT, "4.2", now - 20 * 86_400_000L)
        val water = record(CareType.WATER, "120", now - 30_000L)
        val records = listOf(old, recent, water)
        val seven = records.filter { CareRange.SEVEN.accepts(it, today) }
        val thirty = records.filter { CareRange.THIRTY.accepts(it, today) }

        assertEquals(1, weightTrendData(seven).entries.size)
        assertEquals(2, weightTrendData(thirty).entries.size)
        assertEquals("120mL", summarizeCare(CareType.WATER, seven))
        assertEquals("120mL", summarizeCare(CareType.WATER, thirty))
        assertFalse(seven.contains(old))
    }
}
