package com.pdialer.android.call

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.pdialer.android.R
import com.pdialer.android.core.Numbers
import com.pdialer.android.data.AppPrefs
import com.pdialer.android.incall.InCallActivity

object Notifications {
    private const val CH_INCOMING = "incoming_calls"
    private const val CH_ONGOING = "ongoing_calls"
    private const val CH_BLOCKED = "blocked_calls"
    private const val ID_INCOMING = 1001
    private const val ID_ONGOING = 1002

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_INCOMING, context.getString(R.string.channel_incoming), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_ONGOING, context.getString(R.string.channel_ongoing), NotificationManager.IMPORTANCE_LOW).apply {
                setSound(null, null)
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_BLOCKED, context.getString(R.string.channel_blocked), NotificationManager.IMPORTANCE_LOW).apply {
                setSound(null, null)
            }
        )
    }

    /** Posting requires POST_NOTIFICATIONS on Android 13+; never let a missing grant crash call handling. */
    private fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun post(context: Context, id: Int, notification: android.app.Notification) {
        if (!canNotify(context)) return
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (e: SecurityException) {
            // Permission revoked between the check and the post; nothing to do.
        }
    }

    private fun piFlags(): Int = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    private fun openInCall(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 10,
        Intent(context, InCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
        piFlags(),
    )

    private fun action(context: Context, code: Int, action: String): PendingIntent = PendingIntent.getBroadcast(
        context, code, Intent(context, CallActionReceiver::class.java).setAction(action), piFlags(),
    )

    private fun displayName(s: CallSnapshot, context: Context): Pair<String, String> {
        val number = s.number?.let { Numbers.formatForDisplay(it) } ?: context.getString(R.string.call_private_number)
        return if (s.name.isNullOrBlank()) number to "" else s.name!! to number
    }

    fun showIncoming(context: Context, s: CallSnapshot) {
        if (!canNotify(context)) return
        val (title, text) = displayName(s, context)
        val n = NotificationCompat.Builder(context, CH_INCOMING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(if (AppPrefs(context).incomingPopup) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setAutoCancel(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openInCall(context))
            // A banner keeps the current app in view; otherwise the call screen takes over.
            .apply { if (!AppPrefs(context).incomingPopup) setFullScreenIntent(openInCall(context), true) }
            .addAction(0, context.getString(R.string.incall_answer), action(context, 11, CallActionReceiver.ACTION_ANSWER))
            .addAction(0, context.getString(R.string.incall_decline), action(context, 12, CallActionReceiver.ACTION_DECLINE))
            .build()
        post(context, ID_INCOMING, n)
    }

    fun showOngoing(context: Context, s: CallSnapshot) {
        if (!canNotify(context)) return
        val (title, _) = displayName(s, context)
        val n = NotificationCompat.Builder(context, CH_ONGOING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(context.getString(if (CallRecorder.isRecording) R.string.notif_ongoing_recording else R.string.notif_ongoing))
            .setOngoing(true)
            .setContentIntent(openInCall(context))
            .addAction(0, context.getString(R.string.incall_hangup), action(context, 13, CallActionReceiver.ACTION_HANGUP))
            .build()
        post(context, ID_ONGOING, n)
    }

    fun cancelIncoming(context: Context) = NotificationManagerCompat.from(context).cancel(ID_INCOMING)

    fun cancelOngoing(context: Context) = NotificationManagerCompat.from(context).cancel(ID_ONGOING)

    fun notifyBlocked(context: Context, rawNumber: String?, name: String?, reason: String) {
        if (!AppPrefs(context).notifyBlocked || !canNotify(context)) return
        val who = name?.takeIf { it.isNotBlank() } ?: rawNumber?.let { Numbers.formatForDisplay(it) } ?: context.getString(R.string.call_private_number)
        val id = 2000 + ((rawNumber?.hashCode() ?: 0).mod(100_000))
        val n = NotificationCompat.Builder(context, CH_BLOCKED)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notif_blocked_title))
            .setContentText("$who · $reason")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$who · $reason"))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        post(context, id, n)
    }
}
