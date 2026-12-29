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
        val changed = doseRow(plan, plan.slots().first(), "실시", plan.slots().first(), "보호자", "")
        val broken = damaged.copy(detail = org.json.JSONObject(entry.detail).put("corrections", "손상").toString())
        assertTrue(runCatching { changed.correcting(damaged, "변경") }.isFailure)
        assertTrue(runCatching { changed.correcting(broken, "변경") }.isFailure)
    }

    @Test fun correctionsReplaceTheSameSlotAndRetainEarlierValuesAndReasons() {
        val slot = plan.slots().first()
        val skipped = doseRow(plan, slot, "건너뜀", "", "가족", "초기 메모")
        val done = doseRow(plan, slot, "실시", slot, "보호자", "확인")
        val first = done.correcting(skipped, "입력 실수")
        val second = skipped.correcting(first, "실제 기록 대조")
        val changes = second.corrections()
        assertEquals(listOf("건너뜀", "실시"), changes.map { it.before.status })
        assertEquals(listOf("입력 실수", "실제 기록 대조"), changes.map { it.reason })
        assertEquals("초기 메모", changes.first().before.note)
        assertEquals(slot, changes.last().before.actual)
        assertTrue(runCatching { done.correcting(skipped, "   ") }.isFailure)
        assertTrue(runCatching { done.copy(petId = "b").correcting(skipped, "오류") }.isFailure)
        val history = doseHistory(plan, listOf(second), LocalDateTime.parse("2026-02-04T00:00"))
        assertEquals(6, history.size)
        assertEquals("건너뜀", history.first().state)
        assertEquals(5, history.count { it.state == "미확인" })
    }

    @Test fun nextSlotAndFourCountsReconcileEvenAfterCorrection() {
        val slots = plan.slots()
        val first = doseRow(plan, slots.first(), "실시", slots.first(), "", "")
        val skipped = doseRow(plan, slots[1], "건너뜀", "", "", "")
        val at = LocalDateTime.parse("2026-02-02T18:00")
        val progress = doseProgress(doseHistory(plan, listOf(first, skipped), at))
        assertEquals(6, progress.total)
        assertEquals(1, progress.done)
        assertEquals(1, progress.skipped)
        assertEquals(1, progress.missing)
        assertEquals(3, progress.planned)
        assertEquals(slots[2], progress.lastUnconfirmed)
        assertEquals(slots[3], progress.next)
        val second = doseRow(plan, slots[1], "실시", slots[1], "", "").correcting(skipped, "확인")
        val corrected = doseProgress(doseHistory(plan, listOf(first, second), at))
        assertEquals(6, corrected.total)
        assertEquals(2, corrected.done)
        assertEquals(0, corrected.skipped)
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
