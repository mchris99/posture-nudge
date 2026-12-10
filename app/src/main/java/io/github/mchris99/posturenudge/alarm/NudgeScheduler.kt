package io.github.mchris99.posturenudge.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import io.github.mchris99.posturenudge.data.NudgeRepository
import io.github.mchris99.posturenudge.domain.NudgePlanner
import io.github.mchris99.posturenudge.domain.PlannedNudge
import kotlinx.coroutines.flow.first
import java.time.ZonedDateTime

/**
 * Keeps exactly ONE alarm set: the next nudge. Every change (save, boot, pause, snooze, a fired
 * alarm) calls [reschedule], which recomputes from scratch. Because there is only ever one
 * PendingIntent with a fixed request code, duplicate or runaway alarms can't build up.
 */
object NudgeScheduler {

    private const val REQUEST_CODE = 42

    fun canUseExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    }

    suspend fun reschedule(context: Context): PlannedNudge? {
        val repo = NudgeRepository.get(context)
        val schedules = repo.schedules.first()
        val settings = repo.settings.first()
        val state = repo.state.first()

        val next = NudgePlanner.next(
            schedules = schedules,
            now = ZonedDateTime.now(),
            pausedUntil = state.pausedUntil,
            snoozeAt = state.snoozeAt,
            lastShownAt = state.lastShownAt,
        )

        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val pending = alarmIntent(context)
        alarmManager.cancel(pending)

        var usedExact = false
        if (next != null) {
            val at = next.at.toEpochMilli()
            val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
            if (settings.exactTiming && exactAllowed) {
                try {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
                    usedExact = true
                } catch (_: SecurityException) {
                    // Permission revoked between the check and the call: fall back below.
                }
            }
            if (!usedExact) {
                // Inexact but still allowed to fire in Doze. No special permission or battery
                // exemption needed. Android may deliver it a few minutes late while the phone
                // is idle; NudgePlanner.shouldDeliver drops it if it is very late.
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            }
        }
        repo.setPlanned(next)
        DebugLog.log(context, "planned ${next?.at ?: "none"} exact=$usedExact")
        return next
    }

    private fun alarmIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, NudgeReceiver::class.java).setAction(NudgeReceiver.ACTION_FIRE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}
