package com.haebi.petworld.reminders

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReminderIntentTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val target = ReminderTarget("a", "task", "2026-12-21T09:00")

    @Test fun routeIsExplicitUniquePerOccurrenceAndCannotBeReusedWithOtherIds() {
        val first = target.intent(context)
        val next = target.copy(scheduledAt = "2026-12-22T09:00").intent(context)
        assertEquals(target, CareReminders.target(first))
        assertEquals(context.packageName, first.component?.packageName)
        assertFalse(first.filterEquals(next))
        assertFalse(first.dataString.orEmpty().contains("task"))
        assertNull(CareReminders.target(first.setData(next.data)))
        assertNull(CareReminders.target(Intent(Intent.ACTION_MAIN)))
        assertNull(CareReminders.target(target.copy(scheduledAt = "invalid").intent(context)))
    }

    @Test fun lockScreenIsPrivateAndOnlyTapCanOpenTheReminder() {
        val card = target.notification(context, "나비", 1L)
        assertEquals(Notification.VISIBILITY_SECRET, card.visibility)
        assertTrue(requireNotNull(card.contentIntent).isImmutable)
        assertNull(card.fullScreenIntent)
        assertTrue(card.actions.isNullOrEmpty())
        assertFalse(requireNotNull(card.extras).getCharSequence(Notification.EXTRA_TEXT).toString().contains(target.routineId))
    }

    @Test @Config(sdk = [29])
    fun blockedReminderChannelPreventsSchedulingOnPrePermissionAndroidToo() {
        val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
        manager.createNotificationChannel(
            NotificationChannel(REMINDER_CHANNEL, "돌봄", NotificationManager.IMPORTANCE_NONE)
        )
        assertFalse(CareReminders.allowed(context))
    }
}
