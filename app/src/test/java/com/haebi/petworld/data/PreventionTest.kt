package com.haebi.petworld.data

import com.haebi.petworld.data.room.RoutineEntity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PreventionTest {
    private val date = "2026-04-18"
    private val plan = Prevention("접종", "2", "마을병원", "", "예정", "09:30")

    @Test fun independentSeriesAndNoInferredCompletion() {
        val a = plan.row("p", "백신 A", date)
        val b = plan.row("p", "백신 B", date)
        val first = healthSchedules(a, true).single()
        val other = healthSchedules(b, true).single()
        assertNotEquals(first.id, other.id)
        assertEquals("예정", a.prevention().status)
        val moved = a.copy(date = "2026-04-21")
        assertEquals(first.id, healthSchedules(moved, false).single().id)
        assertFalse(healthSchedules(moved, false).single().notify)
        assertEquals(date, other.startDate)
        assertTrue(healthSchedules(plan.copy(status = "취소").row("p", "백신 A", date), true).isEmpty())
    }

    @Test fun linkingLaterPreservesOriginalDateEvidenceAndOtherAppointments() {
        val first = plan.copy(status = "실시").row("a", "A", date).copy(photoFile = "pet-1.jpg")
        val next = plan.row("a", "A", "2026-05-03").copy(photoFile = "pet-2.jpg")
        val other = next.copy(id = "unrelated", petId = "b")
        val linked = next.linkAfter(first)
        assertEquals(next.id, linked.id)
        assertEquals(next.photoFile, linked.photoFile)
        assertEquals(first.id, linked.prevention().previousId)
        assertEquals(date, first.date)
        assertTrue(runCatching { other.linkAfter(first) }.isFailure)
        assertTrue(runCatching { next.copy(date = date).linkAfter(first) }.isFailure)
        assertTrue(runCatching { linked.linkAfter(first) }.isFailure)
        assertTrue(runCatching { next.linkAfter(next) }.isFailure)
        assertTrue(runCatching { checkPreventionLinks(listOf(first, linked, linked.copy(id = "duplicate"))) }.isFailure)
        val cancelled = linked.prevention().copy(status = "취소").row("a", linked.title, linked.date, linked)
        checkPreventionLinks(listOf(first, cancelled, linked.copy(id = "replacement")))
    }

    @Test fun nextDoseStaysLinkedWhenRescheduledAndCannotCrossPets() {
        val first = plan.copy(status = "실시").row("a", "A", date)
        val second = plan.copy(previousId = first.id).row("a", "A", "2026-05-01")
        val moved = second.prevention().row("a", "A", "2026-05-03", second)
        assertEquals(first.id, moved.prevention().previousId)
        checkPreventionLinks(listOf(first, moved))
        assertTrue(runCatching { checkPreventionLinks(listOf(first, moved.copy(petId = "b"))) }.isFailure)
        assertTrue(runCatching { checkPreventionLinks(listOf(moved)) }.isFailure)
        assertTrue(runCatching { checkPreventionLinks(listOf(first, moved.copy(date = date))) }.isFailure)
    }


    @Test fun unknownSchedulesDoNotSupplyOffOrReplaceTheSavedReminderTime() {
        val item = plan.row("p", "백신 A", date)
        val confirmed = healthSchedules(item, true).single()
        val matches: (RoutineEntity) -> Boolean = { it.id == confirmed.id }
        assertNull(RoutineState().healthReminder(matches))
        assertNull(RoutineState(rows = listOf(confirmed), failed = true).healthReminder(matches))
        assertEquals(HealthReminderState(), RoutineState(ready = true).healthReminder(matches))
        assertEquals(HealthReminderState(), RoutineState(
            rows = listOf(confirmed.copy(paused = true)), ready = true).healthReminder(matches))
        assertEquals(HealthReminderState(true, "09:30"),
            RoutineState(rows = listOf(confirmed), ready = true).healthReminder(matches))
        assertEquals(HealthReminderState(false, "09:30", needsConsent = false),
            RoutineState(rows = listOf(confirmed.copy(notify = false, confirmed = false)), ready = true).healthReminder(matches))
        assertEquals(HealthReminderState(false, "09:30", needsConsent = true),
            RoutineState(rows = listOf(confirmed.copy(confirmed = false)), ready = true).healthReminder(matches))
    }

    @Test fun actualDayAndNextAppointmentAreIndependent() {
        val record = plan.copy(status = "실시", scheduled = date).row("p", "백신 A", "2026-04-20")
        val next = plan.copy(dose = "3").row("p", "백신 A", "2026-05-01")
        assertEquals(date, record.prevention().scheduled)
        assertEquals("2026-04-20", record.date)
        assertEquals("2", record.prevention().dose)
        assertTrue(healthSchedules(record, true).isEmpty())
        assertTrue(healthSchedules(next, true).single().confirmed)
        assertTrue(runCatching { plan.copy(category = "진단").row("p", "항목", date) }.isFailure)
    }
}
