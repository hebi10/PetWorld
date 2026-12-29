package com.haebi.petworld.data

import com.haebi.petworld.data.room.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MedicationTest {
    private val start = "2026-02-01"
    private val info = Prescription("병원에서 받은 방법", "2026-02-03", listOf("08:00", "20:00"), "보호자", "")
    private val plan = info.row("a", "약 A", start)
    private val pet = PetProfile(id = "a", name = "나비", species = PetSpecies.CAT, createdAt = 1, updatedAt = 1)

    @Test fun threeDaysTwiceADayPreserveUnconfirmedAndActualTimes() {
        val slots = plan.slots()
        assertEquals(6, slots.size)
        assertEquals("2026-02-03T20:00", slots.last())
        val recorded = slots.take(4).map { doseRow(plan, it, "실시", it, "가족", "") } +
            doseRow(plan, slots[4], "건너뜀", "", "보호자", "")
        val history = doseHistory(plan, recorded, LocalDateTime.parse("2026-02-04T10:00"))
        assertEquals(4, history.count { it.state == "실시" })
        assertEquals(1, history.count { it.state == "건너뜀" })
        assertEquals(1, history.count { it.state == "미확인" })
        assertEquals("가족", recorded.first().dose().owner)
        assertEquals(recorded.first().id, doseRow(plan, slots.first(), "건너뜀", "", "", "").id)
        assertTrue(runCatching { doseRow(plan, "2026-02-04T08:00", "실시", slots.first(), "", "") }.isFailure)
    }

    @Test fun aDamagedCorrectionHistoryMustNotBeSilentlyDropped() {
        val entry = doseRow(plan, plan.slots().first(), "건너뜀", "", "보호자", "")
        val damaged = entry.copy(detail = org.json.JSONObject(entry.detail)
            .put("corrections", org.json.JSONArray().put(org.json.JSONObject())).toString())
        assertTrue(runCatching { validateDoses(listOf(plan, damaged)) }.isFailure)
    }

    @Test fun noAlertsOutsideRangeOrAfterStop() {
        val rows = healthSchedules(plan, true)
        val zone = ZoneId.of("Asia/Seoul")
        val now = LocalDate.parse(start).atStartOfDay(zone).toInstant()
        assertEquals(6, upcomingCare(listOf(pet), rows, emptyList(), now, zone).size)
        assertTrue(upcomingCare(listOf(pet), rows, emptyList(), now.plusSeconds(4 * 86400L), zone).isEmpty())
        val stop = info.copy(stopped = "2026-02-02T09:00").row("a", plan.title, start, plan)
        assertEquals(3, stop.slots().size)
        assertTrue(healthSchedules(stop, true).isEmpty())
        assertTrue(runCatching { info.copy(times = listOf("08:00", "08:00")) }.isFailure)
        val past = doseRow(plan, plan.slots().first(), "실시", "2026-02-01T08:10", "", "")
        assertTrue(runCatching { validateDoses(listOf(plan.copy(petId = "b"), past)) }.isFailure)
    }
}
