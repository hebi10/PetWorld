package com.haebi.petworld.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.room.withTransaction
import com.haebi.petworld.data.backup.PetWorldMutationGate
import com.haebi.petworld.data.backup.PetWorldRecoveryJournal
import com.haebi.petworld.data.identity
import com.haebi.petworld.data.room.OccurrenceEntity
import com.haebi.petworld.data.room.PetWorldDatabase
import com.haebi.petworld.data.room.toDomain
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

private const val FIRE = "com.haebi.petworld.FIRE_CARE_REMINDERS"
private const val NOTICE_ID = 1106
private const val ARMED = "armed"

class CareReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        CareReminders.refresh(context, intent.action == FIRE, goAsync())
    }
}

object CareReminders {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lastFailure = MutableStateFlow(false)
    val failed = lastFailure.asStateFlow()

    fun allowed(context: Context): Boolean = context.remindersAllowed()

    fun openSettings(context: Context): Boolean = context.openReminderSettings()

    fun target(intent: Intent?): ReminderTarget? = reminderTarget(intent)

    fun reconcile(context: Context) = refresh(context, alarm = false, pending = null)

    internal fun refresh(context: Context, alarm: Boolean, pending: BroadcastReceiver.PendingResult?) {
        val app = context.applicationContext
        scope.launch {
            try {
                // A boot or clock change on a device that never opted in needs no DB access.
                if (pending != null && app.notifications.getNotificationChannel(REMINDER_CHANNEL) == null) {
                    return@launch
                }
                val complete = withTimeoutOrNull(8_000L) {
                    PetWorldMutationGate.mutex.withLock {
                        if (!PetWorldRecoveryJournal(app).hasPending()) {
                            synchronizeReminders(app, PetWorldDatabase.get(app), alarm, Instant.now(), ZoneId.systemDefault())
                        }
                    }
                    true
                }
                lastFailure.value = complete == null
                // A long backup can occupy the mutation gate for the receiver's entire time budget.
                if (complete == null && pending != null) setAlarm(app, System.currentTimeMillis() + 60_000L)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                lastFailure.value = true
            } finally {
                pending?.finish()
            }
        }
    }
}

/** One OS alarm drives every pet. The database, not an Intent, determines what may be shown. */
private fun setAlarm(context: Context, at: Long?) {
    val manager = requireNotNull(context.getSystemService(AlarmManager::class.java))
    val flags = if (at == null) PendingIntent.FLAG_NO_CREATE else PendingIntent.FLAG_UPDATE_CURRENT
    val pending = PendingIntent.getBroadcast(
        context, 0, Intent(context, CareReminderReceiver::class.java).setAction(FIRE),
        PendingIntent.FLAG_IMMUTABLE or flags,
    )
    if (at == null) {
        if (pending != null) manager.cancel(pending)
    } else {
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, requireNotNull(pending))
    }
}

// The process-wide mutation gate excludes concurrent archive, snooze, completion and restore.
internal suspend fun synchronizeReminders(
    context: Context,
    database: PetWorldDatabase,
    alarm: Boolean,
    now: Instant,
    zone: ZoneId,
) {
    val dao = database.routineDao()
    val schedules = dao.routines()
    val optedIn = schedules.any { it.notify && it.confirmed && !it.paused }
    if (optedIn) context.ensureReminderChannel()
    val permitted = optedIn && context.remindersAllowed()
    val pets = if (permitted) database.petDao().list().filterNot { it.isArchived }.map { it.toDomain() }
        else emptyList()
    val occurrences = if (permitted) dao.occurrences() else emptyList()
    val prefs = context.getSharedPreferences("care_reminder_deadlines", Context.MODE_PRIVATE)
    val previous = prefs.getStringSet(ARMED, emptySet()).orEmpty()
    val plan = reminderPlan(pets, schedules, occurrences, now, zone, permitted, previous, alarm)

    val manager = context.notifications
    for (notice in manager.activeNotifications) {
        if (notice.id == NOTICE_ID && notice.notification.channelId == REMINDER_CHANNEL && notice.tag !in plan.visible) {
            manager.cancel(notice.tag, notice.id)
        }
    }

    // Persist only opaque, device-local deadline keys. They are never imported from a backup.
    if (previous != plan.arm) check(prefs.edit().putStringSet(ARMED, plan.arm).commit())
    setAlarm(context, plan.nextAt)
    for (item in plan.deliver) {
        if (!context.remindersAllowed()) break
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) break
        val target = item.target
        val pet = pets.firstOrNull { it.id == target.petId } ?: continue
        val event = item.occurrence ?: OccurrenceEntity(
            pet.id, target.routineId, target.scheduledAt, "PENDING", item.routine.title,
        )
        val card = target.notification(context, pet.identity(pets), item.dueAt)
        database.withTransaction {
            dao.putOccurrence(event.copy(notifiedAt = now.toEpochMilli()))
            manager.notify(target.tag, NOTICE_ID, card)
        }
    }
}
