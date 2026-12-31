package com.haebi.petworld.reminders

import com.haebi.petworld.data.PetProfile
import com.haebi.petworld.data.PetSpecies
import com.haebi.petworld.data.room.OccurrenceEntity
import com.haebi.petworld.data.room.RoutineEntity
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class ReminderPlanTest {
    private val pet = PetProfile("p", "나비", PetSpecies.CAT, createdAt = 1, updatedAt = 1)
    private val task = RoutineEntity(
        id = "task", petId = pet.id, title = "돌봄", startDate = "2026-12-21", time = "09:00",
        notify = true, confirmed = true,
    )
    private val zone = ZoneId.of("Asia/Seoul")
    private val due = Instant.parse("2026-12-21T00:00:00Z")
    private val existing = OccurrenceEntity(pet.id, task.id, "2026-12-21T09:00", "PENDING", task.title)

    private fun plan(
        now: Instant = due.minusSeconds(600),
        schedules: List<RoutineEntity> = listOf(task),
        pets: List<PetProfile> = listOf(pet),
        marks: List<OccurrenceEntity> = emptyList(),
        armed: Set<String> = emptySet(),
        alarm: Boolean = false,
        permitted: Boolean = true,
        deviceZone: ZoneId = zone,
    ) = reminderPlan(pets, schedules, marks, now, deviceZone, permitted, armed, alarm)

    @Test fun noOptInNoActivePetOrBlockedDeviceLeavesNoAlarm() {
        for (empty in listOf(
            plan(schedules = emptyList()),
            plan(schedules = listOf(task.copy(notify = false))),
            plan(schedules = listOf(task.copy(confirmed = false))),
            plan(schedules = listOf(task.copy(paused = true))),
            plan(pets = listOf(pet.copy(isArchived = true))),
            plan(permitted = false),
        )) {
            assertNull(empty.nextAt)
            assertTrue(empty.arm.isEmpty())
            assertTrue(empty.deliver.isEmpty())
        }
    }

    @Test fun restorePermissionAndRebootCannotArmAnotherPetOrRepeatDelivery() {
        val other = pet.copy(id = "other")
        val pets = listOf(pet, other)
        val blocked = task.copy(id = "second", petId = other.id, confirmed = false)
        val disabled = listOf(task.copy(confirmed = false), blocked)
        assertTrue(plan(schedules = disabled, pets = pets).arm.isEmpty())
        val chosen = listOf(task, blocked)
        assertTrue(plan(schedules = chosen, pets = pets, permitted = false).arm.isEmpty())
        val enabled = plan(schedules = chosen, pets = pets)
        val reboot = plan(schedules = chosen, pets = pets, armed = enabled.arm)
        assertEquals(1, reboot.arm.size)
        val first = plan(due, chosen, pets, armed = reboot.arm, alarm = true)
        assertEquals(task.id, first.deliver.single().routine.id)
        val sent = existing.copy(notifiedAt = due.toEpochMilli())
        assertTrue(plan(due, chosen, pets, listOf(sent), reboot.arm, alarm = true).deliver.isEmpty())
    }

    @Test fun onlyArmedAlarmsDeliverAndResumingCannotSwallowAnInexactAlarm() {
        val first = plan()
        assertEquals(due.toEpochMilli(), first.nextAt)
        assertTrue(first.deliver.isEmpty())
        val late = due.plusSeconds(1200)
        assertTrue(plan(late, alarm = true).deliver.isEmpty())
        val resumed = plan(late, armed = first.arm)
        assertTrue(resumed.deliver.isEmpty())
        assertEquals(first.arm, resumed.arm)
        assertEquals(task, plan(late, armed = resumed.arm, alarm = true).deliver.single().routine)
        assertTrue(plan(due.plusSeconds(86400), armed = first.arm, alarm = true).deliver.isEmpty())
    }

    @Test fun receiverRechecksCompletionPermissionArchiveAndLocalConfirmation() {
        val prior = plan().arm
        for (cancelled in listOf(
            plan(due, armed = prior, alarm = true, permitted = false),
            plan(due, listOf(task.copy(paused = true)), armed = prior, alarm = true),
            plan(due, listOf(task.copy(confirmed = false)), armed = prior, alarm = true),
            plan(due, listOf(task.copy(notify = false)), armed = prior, alarm = true),
            plan(due, pets = listOf(pet.copy(isArchived = true)), armed = prior, alarm = true),
            plan(due, marks = listOf(existing.copy(status = "DONE")), armed = prior, alarm = true),
            plan(due, marks = listOf(existing.copy(status = "SKIPPED")), armed = prior, alarm = true),
        )) {
            assertTrue(cancelled.deliver.isEmpty())
            assertTrue(cancelled.visible.isEmpty())
            assertNull(cancelled.nextAt)
        }
    }

    @Test fun repeatedBroadcastCannotRedeliverAfterRebootButSnoozeHasANewDeadline() {
        val prior = plan().arm
        val sent = existing.copy(notifiedAt = due.toEpochMilli())
        val replay = plan(due, marks = listOf(sent), armed = prior, alarm = true)
        assertTrue(replay.deliver.isEmpty())
        assertNull(replay.nextAt)
        assertEquals(1, replay.visible.size)
        val later = due.plusSeconds(600)
        val snoozed = existing.copy(snoozeUntil = later.toEpochMilli())
        val waiting = plan(due, marks = listOf(snoozed), armed = prior, alarm = true)
        assertEquals(later.toEpochMilli(), waiting.nextAt)
        assertTrue(waiting.visible.isEmpty())
        assertNotEquals(prior, waiting.arm)
        val arrived = plan(later, marks = listOf(snoozed), armed = waiting.arm, alarm = true)
        assertEquals(existing.scheduledAt, arrived.deliver.single().scheduledAt)
    }

    @Test fun equalNamesAndSimultaneousRemindersHaveDifferentRoutes() {
        val pets = listOf(pet, pet.copy(id = "q"))
        val schedules = listOf(task, task.copy(id = "other", petId = "q"))
        val first = plan(schedules = schedules, pets = pets)
        val result = plan(due, schedules, pets, armed = first.arm, alarm = true)
        assertEquals(2, result.deliver.size)
        assertEquals(2, result.deliver.map { it.target.tag }.distinct().size)
        assertEquals(setOf("p", "q"), result.deliver.map { it.target.petId }.toSet())
    }

    @Test fun longSleepDiscardsOnlyStaleWorkNotARecentSecondDeadline() {
        val later = task.copy(id = "second", time = "12:00")
        val schedules = listOf(task, later)
        val prior = plan(schedules = schedules).arm
        val result = plan(due.plusSeconds(3 * 3600 + 600), schedules, armed = prior, alarm = true)
        assertEquals(later, result.deliver.single().routine)
    }

    @Test fun timezoneChangesMoveDailyCareButKeepAppointmentsFixed() {
        val daily = task.copy(weekdays = 127)
        val appointment = task.copy(id = "clinic", zoneId = zone.id)
        val schedules = listOf(appointment, daily)
        val before = plan(schedules = schedules)
        val moved = plan(due, schedules, armed = before.arm, alarm = true, deviceZone = ZoneId.of("UTC"))
        assertEquals(appointment, moved.deliver.single().routine)
        assertEquals(due.plusSeconds(9 * 3600).toEpochMilli(), moved.nextAt)
    }

    @Test fun delayedBroadcastAfterMidnightStillIdentifiesTheOriginalDay() {
        val schedules = listOf(task.copy(time = "23:58", weekdays = 127))
        val first = plan(schedules = schedules)
        val late = plan(
            Instant.parse("2026-12-21T15:10:00Z"), schedules, armed = first.arm, alarm = true,
        )
        assertEquals("2026-12-21T23:58", late.deliver.single().scheduledAt)
        assertEquals(Instant.parse("2026-12-22T14:58:00Z").toEpochMilli(), late.nextAt)
    }

    @Test fun distantOneTimeRemindersAreReachedWithoutAnAppLaunch() {
        val future = task.copy(startDate = "2027-05-01")
        val dueAt = Instant.parse("2027-05-01T00:00:00Z")
        var current = plan(schedules = listOf(future))
        repeat(3) {
            if (current.nextAt != dueAt.toEpochMilli()) {
                current = plan(Instant.ofEpochMilli(requireNotNull(current.nextAt)), listOf(future),
                    armed = current.arm, alarm = true)
            }
        }
        assertEquals(dueAt.toEpochMilli(), current.nextAt)
        assertEquals(1, plan(dueAt, listOf(future), armed = current.arm, alarm = true).deliver.size)
    }

    @Test fun completedPrescriptionDoesNotScheduleCalendarRefresh() {
        val prescription = task.copy(id = "health:medicine:09:00", weekdays = 127, source = "health@2026-12-21")
        val done = existing.copy(routineId = prescription.id, status = "DONE")
        assertNull(plan(due, listOf(prescription), marks = listOf(done)).nextAt)
        val afterEnd = plan(due.plusSeconds(86400), listOf(prescription), marks = listOf(done), alarm = true)
        assertNull(afterEnd.nextAt)
        assertTrue(afterEnd.arm.isEmpty())
    }

    @Test fun delayedFinalDoseMayArriveAfterMidnightWithoutSchedulingAnotherAlarm() {
        val prescription = task.copy(id = "health:medicine:23:58", time = "23:58",
            weekdays = 127, source = "health@2026-12-21")
        val before = plan(schedules = listOf(prescription))
        val after = plan(Instant.parse("2026-12-21T15:10:00Z"), listOf(prescription),
            armed = before.arm, alarm = true)
        assertEquals("2026-12-21T23:58", after.deliver.single().scheduledAt)
        assertNull(after.nextAt)
    }

    @Test fun skippingVisibleWeeksCannotDisableFutureWeeklyNotifications() {
        val weekly = task.copy(weekdays = 1)
        val skipped = listOf(
            existing.copy(status = "DONE"),
            existing.copy(status = "SKIPPED", scheduledAt = "2026-12-28T09:00"),
        )
        val exhausted = plan(due, listOf(weekly), marks = skipped)
        val refresh = Instant.ofEpochMilli(requireNotNull(exhausted.nextAt))
        val nextVisit = Instant.parse("2027-01-04T00:00:00Z")
        assertTrue(refresh < nextVisit)
        val reconsidered = plan(refresh, listOf(weekly), marks = skipped, alarm = true)
        assertTrue(reconsidered.deliver.isEmpty())
        assertEquals(nextVisit.toEpochMilli(), reconsidered.nextAt)
    }
}
