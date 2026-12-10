package io.github.mchris99.posturenudge.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class JitterTest {
    private val chicago = ZoneId.of("America/Chicago")
    private val workday = Schedule.defaultWorkday().copy(jitterMinutes = 8) // 8:00-16:30, every 30, quiet 12:00-12:30

    /** Runs the app's own loop for a week: each nudge fires, is shown, and the next is planned. */
    private fun simulateWeek(schedule: Schedule): List<ZonedDateTime> {
        val out = mutableListOf<ZonedDateTime>()
        var now = ZonedDateTime.of(LocalDateTime.of(2027, 1, 4, 0, 0), chicago) // Monday
        var lastShown: java.time.Instant? = null
        while (true) {
            val next = NudgePlanner.next(listOf(schedule), now, lastShownAt = lastShown) ?: break
            val at = next.at.atZone(chicago)
            if (at.toLocalDate().isAfter(java.time.LocalDate.of(2027, 1, 8))) break // past Friday
            out += at
            now = at
            lastShown = next.at
        }
        return out
    }

    @Test
    fun everySlotFiresOnceWithinTheOffsetAndOutsideQuietTime() {
        val week = simulateWeek(workday)
        // 17 slots a day (8:00..16:00) minus the 12:00 quiet slot = 16, Mon-Fri.
        assertEquals(80, week.size)
        var moved = 0
        for (t in week) {
            val time = t.toLocalTime()
            val minute = time.toSecondOfDay() / 60
            val nearestSlot = ((minute - 480 + 15) / 30) * 30 + 480
            val off = minute - nearestSlot
            assertTrue("$t is more than 8 min from its slot", off in -8..8)
            if (off != 0) moved++
            assertTrue("$t is outside the window", !time.isBefore(LocalTime.of(8, 0)) && time.isBefore(LocalTime.of(16, 30)))
            assertTrue("$t is in quiet time", time !in workday.quietBlocks[0])
        }
        assertTrue("offsets should actually vary times (moved $moved of 80)", moved > 40)
    }

    @Test
    fun nudgesStayInOrderAndNeverCloserThanIntervalMinusTwoOffsets() {
        val week = simulateWeek(workday)
        week.zipWithNext().forEach { (a, b) ->
            assertTrue("$a then $b", Duration.between(a, b) >= Duration.ofMinutes(30 - 2 * 8L))
        }
    }

    @Test
    fun sameSlotGivesSameTimeWhenPlannedAgain() {
        val from = ZonedDateTime.of(LocalDateTime.of(2027, 1, 5, 9, 40), chicago)
        val a = NudgePlanner.next(listOf(workday), from)
        val b = NudgePlanner.next(listOf(workday), from.plusMinutes(3))
        assertEquals(a, b)
    }

    @Test
    fun aSlotAlreadyPastCanStillBeAheadOnceShifted() {
        // Find a slot shifted late, then plan from between the slot and its shifted time.
        val date = java.time.LocalDate.of(2027, 1, 4)
        val slot = (0 until 16).map { LocalTime.of(8, 0).plusMinutes(30L * it) }
            .first { NudgePlanner.shifted(workday, date, it).isAfter(it.plusMinutes(1)) }
        val shifted = NudgePlanner.shifted(workday, date, slot)
        val now = ZonedDateTime.of(date, slot.plusMinutes(1), chicago)
        assertEquals(shifted, NudgePlanner.next(listOf(workday), now)!!.at.atZone(chicago).toLocalTime())
    }

    @Test
    fun offsetIsLimitedToAThirdOfTheInterval() {
        assertEquals(10, Schedule.maxJitter(30))
        assertTrue(runCatching { workday.copy(jitterMinutes = 11) }.isFailure)
        assertTrue(runCatching { workday.copy(jitterMinutes = 10) }.isSuccess)
    }

    @Test
    fun codecKeepsOffsetAndOldSavesDefaultToNone() {
        assertEquals(listOf(workday), ScheduleCodec.decode(ScheduleCodec.encode(listOf(workday))))
        val old = """[{"id":"ok","name":"OK","days":[1],"start":"08:00","end":"09:00","interval":30}]"""
        assertEquals(0, ScheduleCodec.decode(old).single().jitterMinutes)
        val tooBig = """[{"id":"ok","name":"OK","days":[1],"start":"08:00","end":"09:00","interval":15,"jitter":9}]"""
        assertEquals(5, ScheduleCodec.decode(tooBig).single().jitterMinutes)
    }
}
