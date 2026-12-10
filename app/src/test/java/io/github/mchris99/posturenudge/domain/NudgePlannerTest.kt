package io.github.mchris99.posturenudge.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class NudgePlannerTest {

    private val chicago = ZoneId.of("America/Chicago")

    // 2027-01-04 is a Monday; 2027-01-08 is a Friday.
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        ZonedDateTime.of(LocalDateTime.of(y, mo, d, h, mi), chicago)

    private fun time(result: PlannedNudge?) = result!!.at.atZone(chicago).toLocalDateTime()

    private val workday = Schedule.defaultWorkday() // Mon-Fri 8:00-16:30 every 30, quiet 12:00-12:30

    @Test
    fun beforeWindowGivesFirstSlot() {
        val r = NudgePlanner.next(listOf(workday), at(2027, 1, 4, 6, 15))
        assertEquals(LocalDateTime.of(2027, 1, 4, 8, 0), time(r))
        assertEquals("workday", r!!.scheduleId)
    }

    @Test
    fun midWindowGivesNextGridSlot() {
        assertEquals(LocalDateTime.of(2027, 1, 4, 9, 30), time(NudgePlanner.next(listOf(workday), at(2027, 1, 4, 9, 10))))
    }

    @Test
    fun exactlyOnASlotGivesTheFollowingSlot() {
        assertEquals(LocalDateTime.of(2027, 1, 4, 10, 0), time(NudgePlanner.next(listOf(workday), at(2027, 1, 4, 9, 30))))
    }

    @Test
    fun endIsExclusiveSoLastSlotIsFour() {
        assertEquals(LocalDateTime.of(2027, 1, 4, 16, 0), time(NudgePlanner.next(listOf(workday), at(2027, 1, 4, 15, 45))))
        assertEquals(LocalDateTime.of(2027, 1, 5, 8, 0), time(NudgePlanner.next(listOf(workday), at(2027, 1, 4, 16, 5))))
    }

    @Test
    fun fridayEveningJumpsToMonday() {
        assertEquals(LocalDateTime.of(2027, 1, 11, 8, 0), time(NudgePlanner.next(listOf(workday), at(2027, 1, 8, 17, 0))))
    }

    @Test
    fun quietBlockIsSkippedAndItsEndIsAllowed() {
        assertEquals(LocalDateTime.of(2027, 1, 4, 12, 30), time(NudgePlanner.next(listOf(workday), at(2027, 1, 4, 11, 45))))
    }

    @Test
    fun pauseDelaysToFirstSlotAtOrAfterPauseEnd() {
        val r = NudgePlanner.next(listOf(workday), at(2027, 1, 4, 9, 10), pausedUntil = at(2027, 1, 4, 10, 40).toInstant())
        assertEquals(LocalDateTime.of(2027, 1, 4, 11, 0), time(r))
        val onSlot = NudgePlanner.next(listOf(workday), at(2027, 1, 4, 9, 10), pausedUntil = at(2027, 1, 4, 11, 0).toInstant())
        assertEquals(LocalDateTime.of(2027, 1, 4, 11, 0), time(onSlot))
    }

    @Test
    fun expiredPauseIsIgnored() {
        val r = NudgePlanner.next(listOf(workday), at(2027, 1, 4, 9, 10), pausedUntil = at(2027, 1, 4, 9, 0).toInstant())
        assertEquals(LocalDateTime.of(2027, 1, 4, 9, 30), time(r))
    }

    @Test
    fun disabledOrDaylessSchedulesGiveNothing() {
        assertNull(NudgePlanner.next(listOf(workday.copy(enabled = false)), at(2027, 1, 4, 9, 10)))
        assertNull(NudgePlanner.next(listOf(workday.copy(days = emptySet())), at(2027, 1, 4, 9, 10)))
        assertNull(NudgePlanner.next(emptyList(), at(2027, 1, 4, 9, 10)))
    }

    @Test
    fun earliestOfSeveralSchedulesWins() {
        val weekend = Schedule(
            id = "weekend", name = "Weekend", days = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
            start = LocalTime.of(10, 0), end = LocalTime.of(14, 0), intervalMinutes = 60,
        )
        // Friday 17:00 -> Saturday 10:00 beats Monday 8:00.
        val r = NudgePlanner.next(listOf(workday, weekend), at(2027, 1, 8, 17, 0))
        assertEquals(LocalDateTime.of(2027, 1, 9, 10, 0), time(r))
        assertEquals("weekend", r!!.scheduleId)
    }

    @Test
    fun snoozeWinsWhenEarlierAndIsIgnoredWhenPast() {
        val now = at(2027, 1, 4, 9, 5)
        val snooze = now.plusMinutes(10).toInstant()
        val r = NudgePlanner.next(listOf(workday), now, snoozeAt = snooze)
        assertEquals(LocalDateTime.of(2027, 1, 4, 9, 15), time(r))
        assertNull(r!!.scheduleId)

        val stale = NudgePlanner.next(listOf(workday), now, snoozeAt = now.minusMinutes(1).toInstant())
        assertEquals(LocalDateTime.of(2027, 1, 4, 9, 30), time(stale))
    }

    @Test
    fun snoozeIsIgnoredWhilePaused() {
        val now = at(2027, 1, 4, 9, 5)
        val r = NudgePlanner.next(
            listOf(workday), now,
            pausedUntil = now.plusHours(1).toInstant(),
            snoozeAt = now.plusMinutes(10).toInstant(),
        )
        assertEquals(LocalDateTime.of(2027, 1, 4, 10, 30), time(r))
    }

    @Test
    fun springForwardGapMovesSlotPastTheGap() {
        // 2027-03-14 02:00 does not exist in Chicago; clocks jump to 03:00.
        val night = Schedule("n", "Night", days = DayOfWeek.entries.toSet(),
            start = LocalTime.of(1, 0), end = LocalTime.of(4, 0), intervalMinutes = 30)
        val r = NudgePlanner.next(listOf(night), at(2027, 3, 14, 1, 45))
        val z = r!!.at.atZone(chicago)
        assertEquals(LocalTime.of(3, 0), z.toLocalTime())
        assertEquals(-5 * 3600, z.offset.totalSeconds)
    }

    @Test
    fun fallBackOverlapDoesNotFireTwiceOrStall() {
        // 2027-11-07 01:00-01:59 happens twice in Chicago.
        val night = Schedule("n", "Night", days = DayOfWeek.entries.toSet(),
            start = LocalTime.of(1, 0), end = LocalTime.of(4, 0), intervalMinutes = 30)
        val firstOneThirty = ZonedDateTime.ofLocal(LocalDateTime.of(2027, 11, 7, 1, 30), chicago, null)
        val r = NudgePlanner.next(listOf(night), firstOneThirty)
        val z = r!!.at.atZone(chicago)
        assertEquals(LocalTime.of(2, 0), z.toLocalTime())
        assertTrue(r.at.isAfter(firstOneThirty.toInstant()))
    }

    @Test
    fun lateAlarmPolicy() {
        val planned = PlannedNudge(at(2027, 1, 4, 9, 30).toInstant(), "workday", 30)
        assertTrue(NudgePlanner.shouldDeliver(planned, planned.at))
        assertTrue(NudgePlanner.shouldDeliver(planned, planned.at.plusSeconds(15 * 60)))
        assertFalse(NudgePlanner.shouldDeliver(planned, planned.at.plusSeconds(15 * 60 + 1)))
        assertTrue(NudgePlanner.shouldDeliver(planned, planned.at.minusSeconds(5)))
    }

    @Test
    fun scheduleRejectsBadValues() {
        assertTrue(runCatching { workday.copy(intervalMinutes = 5) }.isFailure)
        assertTrue(runCatching { workday.copy(start = LocalTime.of(17, 0)) }.isFailure)
    }
}

class SnoozeSpacingTest {
    private val chicago = ZoneId.of("America/Chicago")
    private val every15 = Schedule("s", "S", days = DayOfWeek.entries.toSet(),
        start = LocalTime.of(8, 0), end = LocalTime.of(17, 0), intervalMinutes = 15)

    @Test
    fun slotRightAfterASnoozedNudgeIsSkipped() {
        // Snoozed at 9:00, snooze nudge shown at 9:10. The 9:15 slot is only 5 min later: skip it.
        val shownAt = ZonedDateTime.of(LocalDateTime.of(2027, 1, 4, 9, 10), chicago)
        val r = NudgePlanner.next(listOf(every15), shownAt, lastShownAt = shownAt.toInstant())
        assertEquals(LocalTime.of(9, 30), r!!.at.atZone(chicago).toLocalTime())
    }

    @Test
    fun normalSpacingIsUnaffected() {
        val shownAt = ZonedDateTime.of(LocalDateTime.of(2027, 1, 4, 9, 0), chicago)
        val r = NudgePlanner.next(listOf(every15), shownAt, lastShownAt = shownAt.toInstant())
        assertEquals(LocalTime.of(9, 15), r!!.at.atZone(chicago).toLocalTime())
    }
}
