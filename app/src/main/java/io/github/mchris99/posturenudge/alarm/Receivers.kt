package io.github.mchris99.posturenudge.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.mchris99.posturenudge.data.ExerciseCatalog
import io.github.mchris99.posturenudge.data.NudgeRepository
import io.github.mchris99.posturenudge.domain.Cues
import io.github.mchris99.posturenudge.domain.NudgePlanner
import io.github.mchris99.posturenudge.notify.Nudges
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant

private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

/** Runs [block] off the main thread while keeping the receiver alive until it finishes. */
private fun BroadcastReceiver.goAsync(block: suspend () -> Unit) {
    val pending = goAsync()
    receiverScope.launch {
        try {
            block()
        } finally {
            pending.finish()
        }
    }
}

/** The scheduled alarm went off: show the nudge if it's still on time, then set the next alarm. */
class NudgeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_FIRE) return
        goAsync {
            val repo = NudgeRepository.get(context)
            val state = repo.state.first()
            val settings = repo.settings.first()
            val now = Instant.now()
            val planned = state.planned
            val paused = state.pausedUntil?.isAfter(now) == true

            if (planned != null && !paused && NudgePlanner.shouldDeliver(planned, now)) {
                val index = repo.nextCueIndex()
                val exerciseName = if (settings.exerciseEveryN > 0) {
                    ExerciseCatalog.load(context).exercises.randomOrNull()?.name
                } else null
                val text = Cues.forNudge(index, settings.exerciseEveryN, exerciseName)
                val shown = Nudges.post(context, text, settings.channel, settings.timeoutSeconds)
                if (shown) repo.setLastShownAt(now)
                DebugLog.log(context, "fired planned=${planned.at} late=${java.time.Duration.between(planned.at, now).seconds}s shown=$shown")
            } else {
                DebugLog.log(context, "fired planned=${planned?.at} skipped paused=$paused")
            }

            // A delivered snooze is used up.
            if (state.snoozeAt != null && !state.snoozeAt.isAfter(now)) repo.setSnoozeAt(null)
            NudgeScheduler.reschedule(context)
        }
    }

    companion object {
        const val ACTION_FIRE = "io.github.mchris99.posturenudge.FIRE"
    }
}

/**
 * Done / Snooze buttons. Tapping an action is an interaction with the app's notification, which
 * should keep the app in a good App Standby Bucket (Phase 0 confirms this on a real phone).
 */
class NudgeActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Nudges.cancel(context)
        when (intent.action) {
            ACTION_DONE -> DebugLog.log(context, "done tapped")
            ACTION_SNOOZE -> goAsync {
                val repo = NudgeRepository.get(context)
                repo.setSnoozeAt(Instant.now().plusSeconds(NudgePlanner.SNOOZE_MINUTES * 60L))
                NudgeScheduler.reschedule(context)
            }
        }
    }

    companion object {
        const val ACTION_DONE = "io.github.mchris99.posturenudge.DONE"
        const val ACTION_SNOOZE = "io.github.mchris99.posturenudge.SNOOZE"
    }
}

/** Boot, app update, clock or time zone change, exact-alarm permission change: re-arm the one alarm. */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
            -> goAsync { NudgeScheduler.reschedule(context) }
        }
    }
}
