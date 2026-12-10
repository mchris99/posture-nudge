package io.github.mchris99.posturenudge.domain

import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime

/** The single next nudge the app will set an alarm for. */
data class PlannedNudge(
    val at: Instant,
    /** Null for a one-off snooze nudge. */
    val scheduleId: String?,
    /** Used to decide whether a late alarm is too late to show. */
    val intervalMinutes: Int,
)

/**
 * Pure scheduling logic, with no Android code, so it can be unit tested on any JVM.
 * The app only ever has ONE alarm set: the result of [next].
 */
object NudgePlanner {

    private const val SEARCH_DAYS = 8L
    const val SNOOZE_MINUTES = 10

    /**
     * Earliest nudge strictly after [now], across all enabled schedules.
     *
     * @param pausedUntil nothing fires before this instant (the Pause button).
     * @param snoozeAt a one-off nudge (the Snooze button); ignored if it is in the past.
     * @param lastShownAt when the last nudge was shown. Scheduled slots closer to it than half an
     *   interval are skipped, so a snooze doesn't cause two nudges a few minutes apart.
     */
    fun next(
        schedules: List<Schedule>,
        now: ZonedDateTime,
        pausedUntil: Instant? = null,
        snoozeAt: Instant? = null,
        lastShownAt: Instant? = null,
    ): PlannedNudge? {
        val nowInstant = now.toInstant()
        val paused = pausedUntil != null && pausedUntil.isAfter(nowInstant)
        // A pause ending at 10:40 should allow a 10:40 slot, so search from just before it.
        val searchFrom: ZonedDateTime =
            if (paused) pausedUntil!!.minusNanos(1).atZone(now.zone) else now

        var best: PlannedNudge? = null
        for (schedule in schedules) {
            if (!schedule.enabled || schedule.days.isEmpty()) continue
            val candidate = nextForSchedule(schedule, searchFrom, lastShownAt) ?: continue
            if (best == null || candidate.at.isBefore(best.at)) best = candidate
        }

        if (snoozeAt != null && snoozeAt.isAfter(nowInstant) && !paused) {
            if (best == null || !best.at.isBefore(snoozeAt)) {
                best = PlannedNudge(snoozeAt, scheduleId = null, intervalMinutes = SNOOZE_MINUTES * 2)
            }
        }
        return best
    }

    private fun nextForSchedule(schedule: Schedule, after: ZonedDateTime, lastShownAt: Instant?): PlannedNudge? {
        val afterInstant = after.toInstant()
        val earliest = lastShownAt?.plusSeconds(schedule.intervalMinutes * 60L / 2)
        val startMinute = schedule.start.toSecondOfDay() / 60
        val endMinute = schedule.end.toSecondOfDay() / 60
        var date = after.toLocalDate()

        repeat(SEARCH_DAYS.toInt()) {
            if (date.dayOfWeek in schedule.days) {
                var minute = startMinute
                while (minute < endMinute) {
                    val localTime = schedule.start.plusMinutes((minute - startMinute).toLong())
                    if (schedule.quietBlocks.none { localTime in it }) {
                        // ZonedDateTime.of moves times inside a spring-forward gap to after the gap,
                        // and picks the earlier offset in a fall-back overlap.
                        val at = ZonedDateTime.of(date, localTime, after.zone).toInstant()
                        if (at.isAfter(afterInstant) && (earliest == null || !at.isBefore(earliest))) {
                            return PlannedNudge(at, schedule.id, schedule.intervalMinutes)
                        }
                    }
                    minute += schedule.intervalMinutes
                }
            }
            date = date.plusDays(1)
        }
        return null
    }

    /**
     * True if an alarm that fired at [firedAt] for [planned] should still show a nudge.
     * Alarms can arrive late when the phone is asleep; if one is more than half an interval late
     * it is skipped, so the user never gets a burst of stale nudges.
     */
    fun shouldDeliver(planned: PlannedNudge, firedAt: Instant): Boolean {
        val lateBy = Duration.between(planned.at, firedAt)
        if (lateBy.isNegative) return true
        return lateBy <= Duration.ofSeconds(planned.intervalMinutes * 60L / 2)
    }
}
