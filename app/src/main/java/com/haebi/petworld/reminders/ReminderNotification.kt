package com.haebi.petworld.reminders

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.haebi.petworld.MainActivity
import java.time.LocalDateTime

internal const val REMINDER_CHANNEL = "care_reminders"
private const val OPEN = "com.haebi.petworld.OPEN_CARE_REMINDER"
private const val PET = "petId"
private const val ROUTINE = "routineId"
private const val AT = "scheduledAt"

internal val Context.notifications: NotificationManager
    get() = requireNotNull(getSystemService(NotificationManager::class.java))

private fun Context.needsPermission() = Build.VERSION.SDK_INT >= 33 &&
    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

internal fun Context.remindersAllowed(): Boolean =
    !needsPermission() && notifications.areNotificationsEnabled() &&
        notifications.getNotificationChannel(REMINDER_CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

internal fun Context.ensureReminderChannel() {
    notifications.createNotificationChannel(
        NotificationChannel(REMINDER_CHANNEL, "선택한 돌봄 일정", NotificationManager.IMPORTANCE_DEFAULT)
            .apply { description = "알림을 켠 일정만 알려드려요." },
    )
}

/** Caller invokes this only when the user explicitly asks for notifications for a schedule. */
@Composable
fun rememberReminderPermission(onResult: (Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current
    val result by rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        result(granted && context.remindersAllowed())
    }
    return {
        if (Build.VERSION.SDK_INT >= 33 && context.needsPermission()) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            result(context.remindersAllowed())
        }
    }
}

internal fun Context.openReminderSettings(): Boolean {
    val channelBlocked = notifications.getNotificationChannel(REMINDER_CHANNEL)?.importance ==
        NotificationManager.IMPORTANCE_NONE
    val settings = if (!needsPermission() && notifications.areNotificationsEnabled() && channelBlocked) {
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_CHANNEL_ID, REMINDER_CHANNEL)
    } else {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
    }
    return runCatching {
        settings.putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        startActivity(settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.recoverCatching {
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        startActivity(details.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
}

private val ReminderTarget.uri get() = Uri.fromParts("petworld-care", tag, null)

internal fun ReminderTarget.intent(context: Context): Intent = Intent(context, MainActivity::class.java)
    .setAction(OPEN)
    .setData(uri) // Extras alone do not distinguish two PendingIntents.
    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    .putExtra(PET, petId)
    .putExtra(ROUTINE, routineId)
    .putExtra(AT, scheduledAt)

// The exported Activity must still match this navigation hint against a live, pending occurrence.
internal fun reminderTarget(intent: Intent?): ReminderTarget? {
    if (intent?.action != OPEN) return null
    return runCatching {
        val pet = requireNotNull(intent.getStringExtra(PET)).also { require(it.isNotBlank()) }
        val routine = requireNotNull(intent.getStringExtra(ROUTINE)).also { require(it.isNotBlank()) }
        val time = requireNotNull(intent.getStringExtra(AT))
        require(time.length == 16 && LocalDateTime.parse(time).toString() == time)
        ReminderTarget(pet, routine, time).takeIf { it.uri == intent.data }
    }.getOrNull()
}

internal fun ReminderTarget.notification(context: Context, petName: String, dueAt: Long): Notification {
    val tap = PendingIntent.getActivity(
        context, 0, intent(context), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    return Notification.Builder(context, REMINDER_CHANNEL)
        .setSmallIcon(android.R.drawable.ic_popup_reminder)
        .setContentTitle("$petName · 돌봄 알림")
        .setContentText("앱에서 예정된 일을 확인해 주세요.")
        .setCategory(Notification.CATEGORY_REMINDER)
        .setVisibility(Notification.VISIBILITY_SECRET)
        .setWhen(dueAt)
        .setContentIntent(tap)
        .setOnlyAlertOnce(true)
        .setTimeoutAfter(24 * 60 * 60 * 1000L)
        .setAutoCancel(true)
        .build()
}
