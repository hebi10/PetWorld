package com.haebi.petworld.reminders

import com.haebi.petworld.data.CareDue
import com.haebi.petworld.data.PetProfile
import com.haebi.petworld.data.room.OccurrenceEntity
import com.haebi.petworld.data.room.RoutineEntity
import com.haebi.petworld.data.hasDatesBeyondWindow
import com.haebi.petworld.data.upcomingCare
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.util.Base64

/** Scheduled local time is immutable across a snooze. Only the alarm deadline moves. */
data class ReminderTarget(val petId: String, val routineId: String, val scheduledAt: String) {
    // Keep identifying fields out of notification tags and URIs logged by the system.
    internal val tag: String
        get() {
            val key = "${petId.length}:$petId${routineId.length}:$routineId$scheduledAt"
            val bytes = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }
}

internal val CareDue.target get() = ReminderTarget(routine.petId, routine.id, scheduledAt)
private val CareDue.slot get() = "${target.tag}:$dueAt"

internal data class ReminderPlan(
    val nextAt: Long? = null,
    val arm: Set<String> = emptySet(),
    val deliver: List<CareDue> = emptyList(),
    val visible: Set<String> = emptySet(),
)

// Inexact delivery may combine several deadlines. Do not replay stale work after a long shutdown.
private const val MAX_DELAY = 2 * 60 * 60 * 1000L
private const val DAY = 24 * 60 * 60 * 1000L

internal fun reminderPlan(
    pets: List<PetProfile>,
    routines: List<RoutineEntity>,
    occurrences: List<OccurrenceEntity>,
    now: Instant,
    zone: ZoneId,
    permitted: Boolean,
    armed: Set<String>,
    alarm: Boolean,
): ReminderPlan {
    if (!permitted) return ReminderPlan()
    val time = now.toEpochMilli()
    val eligible = upcomingCare(pets, routines, occurrences, now, zone).filter {
        it.routine.notify && it.routine.confirmed && !it.routine.paused
    }
    val visible = eligible.filter { it.occurrence?.notifiedAt != null && it.dueAt <= time }
        .mapTo(mutableSetOf()) { it.target.tag }
    val pending = eligible.filter { it.occurrence?.notifiedAt == null }
    // Only a deadline armed while still in the future can fire. Opening the app, restoring a
    // backup or granting permission never sends a retrospective notification.
    val late = pending.filter { it.dueAt in (time - MAX_DELAY)..time && it.slot in armed }
    val future = pending.filter { it.dueAt > time }
    val waiting = if (alarm) future else future + late
    // A guardian can finish or skip every occurrence in the rolling calendar ahead of time.
    // Re-open the window before the first unseen week, even when nobody opens the app.
    val covered = future.filter { it.occurrence?.snoozeUntil == null }.mapTo(hashSetOf()) { it.routine.id }
    val exhausted = routines.any { item ->
        item.weekdays != 0 && item.notify && item.confirmed && !item.paused && item.id !in covered &&
            item.hasDatesBeyondWindow(now, zone) && pets.any { it.id == item.petId && !it.isArchived }
    }
    val refreshAt = if (exhausted) time + 6 * DAY else null
    val next = listOfNotNull(waiting.minOfOrNull { it.dueAt }, refreshAt).minOrNull()
    // During device sleep the earliest alarm can become stale while a later one is still timely.
    val toArm = if (next == null) emptySet() else waiting
        .filter { it.dueAt <= next + DAY }
        .mapTo(mutableSetOf()) { it.slot }
    return ReminderPlan(next, toArm, if (alarm) late else emptyList(), visible)
}
