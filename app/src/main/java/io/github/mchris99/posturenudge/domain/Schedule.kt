package io.github.mchris99.posturenudge.domain

import java.time.DayOfWeek
import java.time.LocalTime

/** A same-day block of time, start inclusive, end exclusive (12:00 to 12:30 blocks 12:00 but not 12:30). */
data class TimeRange(val start: LocalTime, val end: LocalTime) {
    init {
        require(start.isBefore(end)) { "Range must start before it ends" }
    }

    operator fun contains(time: LocalTime): Boolean = !time.isBefore(start) && time.isBefore(end)
}

/**
 * One named reminder schedule, e.g. "Workday": Mon to Fri, 8:00 to 16:30, every 30 minutes.
 *
 * Nudges land on a fixed grid: start, start + interval, start + 2 x interval ... while before [end].
 * A grid (instead of "interval after the last nudge") means a late or skipped nudge never shifts
 * the rest of the day, which is how the old app's timing drifted.
 *
 * [jitterMinutes] moves each nudge a random amount, up to that many minutes early or late, so they
 * feel less predictable. The grid itself never moves, so the offsets don't add up over the day.
 */
data class Schedule(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val days: Set<DayOfWeek>,
    val start: LocalTime,
    val end: LocalTime,
    val intervalMinutes: Int,
    val quietBlocks: List<TimeRange> = emptyList(),
    val jitterMinutes: Int = 0,
) {
    init {
        require(intervalMinutes in MIN_INTERVAL..MAX_INTERVAL) { "Interval must be $MIN_INTERVAL to $MAX_INTERVAL minutes" }
        require(jitterMinutes in 0..maxJitter(intervalMinutes)) { "Random offset must be 0 to ${maxJitter(intervalMinutes)} minutes" }
        require(start.isBefore(end)) { "Schedule must start before it ends (overnight windows aren't supported)" }
    }

    companion object {
        /** 15 minutes keeps the app under Android's limit of 7 while-idle alarms per hour in Doze. */
        const val MIN_INTERVAL = 15
        const val MAX_INTERVAL = 240

        /**
         * Largest random offset for an interval: a third of it. Two neighbouring nudges then stay
         * at least a third of an interval apart (10 minutes for every 30) and never swap order.
         */
        fun maxJitter(intervalMinutes: Int): Int = intervalMinutes / 3

        val WEEKDAYS: Set<DayOfWeek> = setOf(
            DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY,
        )

        fun defaultWorkday() = Schedule(
            id = "workday",
            name = "Workday",
            days = WEEKDAYS,
            start = LocalTime.of(8, 0),
            end = LocalTime.of(16, 30),
            intervalMinutes = 30,
            quietBlocks = listOf(TimeRange(LocalTime.of(12, 0), LocalTime.of(12, 30))),
        )
    }
}

/** Which notification channel nudges use. Phase 0 testing decides the best default for a Charge 5. */
enum class NudgeChannel { WRIST, WRIST_LOW, SILENT }

/** Everything the app stores besides schedules. Deliberately small. */
data class Settings(
    val channel: NudgeChannel = NudgeChannel.WRIST,
    /** How long a nudge stays on the phone before Android removes it. */
    val timeoutSeconds: Int = 60,
    /** Opt-in: use exact alarms (needs the separate "Alarms & reminders" permission). */
    val exactTiming: Boolean = false,
    /** Every Nth nudge suggests an exercise instead of a posture cue; 0 = never. */
    val exerciseEveryN: Int = 0,
) {
    companion object {
        val TIMEOUT_CHOICES = listOf(15, 30, 60, 120, 300, 600)
    }
}
