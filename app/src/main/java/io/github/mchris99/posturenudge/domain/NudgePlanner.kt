package io.github.mchris99.posturenudge.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Random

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
     * @param lastShownAt when the last nudge was shown. Scheduled nudges closer to it than half the
     *   shortest normal gap are skipped, so a snooze doesn't cause two nudges a few minutes apart.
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
        // With offsets, neighbouring nudges can be as close as interval - 2 x offset.
        val minGapSeconds = (schedule.intervalMinutes - 2 * schedule.jitterMinutes) * 60L / 2
        val earliest = lastShownAt?.plusSeconds(minGapSeconds)
        val startMinute = schedule.start.toSecondOfDay() / 60
        val endMinute = schedule.end.toSecondOfDay() / 60
        var date = after.toLocalDate()

        // Every slot of the day is checked, not just later ones: an offset can push a slot that is
        // already past to a time that is still ahead. Offsets never leave the window, so nothing
        // crosses midnight.
        repeat(SEARCH_DAYS.toInt()) {
            if (date.dayOfWeek in schedule.days) {
                var minute = startMinute
                while (minute < endMinute) {
                    val localTime = schedule.start.plusMinutes((minute - startMinute).toLong())
                    if (schedule.quietBlocks.none { localTime in it }) {
                        val shifted = shifted(schedule, date, localTime)
                        // ZonedDateTime.of moves times inside a spring-forward gap to after the gap,
                        // and picks the earlier offset in a fall-back overlap.
                        val at = ZonedDateTime.of(date, shifted, after.zone).toInstant()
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
     * The slot moved by its random offset. The offset is seeded by the schedule and the slot, so
     * working out the plan again (after a reboot, an edit, a snooze) gives the same time instead of
     * a new roll. If the move would leave the schedule's hours or land in quiet time, the slot
     * keeps its normal time.
     */
    internal fun shifted(schedule: Schedule, date: LocalDate, slot: LocalTime): LocalTime {
        val j = schedule.jitterMinutes
        if (j == 0) return slot
        val slotKey = date.toEpochDay() * 1440 + slot.toSecondOfDay() / 60
        val seed = schedule.id.hashCode().toLong() * 1_000_003L xor slotKey
        val offset = Random(seed).nextInt(2 * j + 1) - j
        val slotMinute = slot.toSecondOfDay() / 60
        val movedMinute = slotMinute + offset
        val startMinute = schedule.start.toSecondOfDay() / 60
        val endMinute = schedule.end.toSecondOfDay() / 60
        if (movedMinute < startMinute || movedMinute >= endMinute) return slot
        val moved = LocalTime.ofSecondOfDay(movedMinute * 60L)
        return if (schedule.quietBlocks.any { moved in it }) slot else moved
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
