package io.github.mchris99.posturenudge.notify

import android.Manifest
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
import io.github.mchris99.posturenudge.R
import io.github.mchris99.posturenudge.alarm.NudgeActionReceiver
import io.github.mchris99.posturenudge.domain.NudgeChannel
import io.github.mchris99.posturenudge.ui.MainActivity

/**
 * Self-clearing nudges. Three rules keep the notification panel clean:
 *  1. Every nudge uses the same ID, so a new one replaces the old one instead of stacking.
 *  2. setTimeoutAfter makes Android remove it on its own.
 *  3. The channels have no sound and no phone vibration; the Fitbit does the buzzing.
 */
object Nudges {

    const val NOTIFICATION_ID = 1001

    private const val CH_WRIST = "wrist"
    private const val CH_WRIST_LOW = "wrist_low"
    private const val CH_SILENT = "silent"

    fun channelId(channel: NudgeChannel) = when (channel) {
        NudgeChannel.WRIST -> CH_WRIST
        NudgeChannel.WRIST_LOW -> CH_WRIST_LOW
        NudgeChannel.SILENT -> CH_SILENT
    }

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        fun quiet(id: String, nameRes: Int, descRes: Int, importance: Int) =
            NotificationChannel(id, context.getString(nameRes), importance).apply {
                description = context.getString(descRes)
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
                setShowBadge(false)
            }
        manager.createNotificationChannels(
            listOf(
                quiet(CH_WRIST, R.string.channel_wrist_name, R.string.channel_wrist_desc, NotificationManager.IMPORTANCE_DEFAULT),
                quiet(CH_WRIST_LOW, R.string.channel_wrist_low_name, R.string.channel_wrist_low_desc, NotificationManager.IMPORTANCE_LOW),
                quiet(CH_SILENT, R.string.channel_silent_name, R.string.channel_silent_desc, NotificationManager.IMPORTANCE_MIN),
            ),
        )
    }

    fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** Posts (or replaces) the single nudge. Returns false if notifications are blocked. */
    fun post(
        context: Context,
        text: String,
        channel: NudgeChannel,
        timeoutSeconds: Int,
        withActions: Boolean = true,
    ): Boolean {
        if (!canPost(context)) return false
        val nm = NotificationManagerCompat.from(context)

        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val builder = NotificationCompat.Builder(context, channelId(channel))
            .setSmallIcon(R.drawable.ic_stat_nudge)
            .setContentTitle("Posture check")
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(open)
            .setTimeoutAfter(timeoutSeconds * 1000L)
            .setShowWhen(false)

        if (withActions) {
            builder.addAction(0, context.getString(R.string.action_done), actionIntent(context, NudgeActionReceiver.ACTION_DONE))
            builder.addAction(0, context.getString(R.string.action_snooze), actionIntent(context, NudgeActionReceiver.ACTION_SNOOZE))
        }

        // Cancel first so the replacement counts as a brand-new notification. An in-place update
        // of a still-visible nudge might not be relayed to the Fitbit again.
        nm.cancel(NOTIFICATION_ID)
        try {
            nm.notify(NOTIFICATION_ID, builder.build())
        } catch (_: SecurityException) {
            // Permission revoked after canPost() checked it.
            return false
        }
        return true
    }

    fun cancel(context: Context) = NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)

    private fun actionIntent(context: Context, action: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            action.hashCode(),
            Intent(context, NudgeActionReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}
