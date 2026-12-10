package io.github.mchris99.posturenudge.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalTime

class ScheduleCodecTest {

    @Test
    fun roundTripKeepsEveryField() {
        val schedules = listOf(
            Schedule.defaultWorkday(),
            Schedule("w", "Weekend", enabled = false, days = setOf(DayOfWeek.SUNDAY),
                start = LocalTime.of(9, 15), end = LocalTime.of(11, 45), intervalMinutes = 45),
        )
        assertEquals(schedules, ScheduleCodec.decode(ScheduleCodec.encode(schedules)))
    }

    @Test
    fun badEntriesAreSkippedNotFatal() {
        val text = """[
          {"id":"ok","name":"OK","days":[1],"start":"08:00","end":"09:00","interval":30},
          {"id":"bad","name":"Bad","days":[1],"start":"10:00","end":"09:00","interval":30},
          {"id":"missing"}
        ]"""
        val decoded = ScheduleCodec.decode(text)
        assertEquals(listOf("ok"), decoded.map { it.id })
    }

    @Test
    fun garbageGivesEmptyList() {
        assertTrue(ScheduleCodec.decode("not json").isEmpty())
        assertTrue(ScheduleCodec.decode(null).isEmpty())
    }

    @Test
    fun cuesRotateAndExercisesInterleave() {
        assertEquals(Cues.POSTURE[0], Cues.forNudge(0, 0, null))
        assertEquals(Cues.POSTURE[1], Cues.forNudge(Cues.POSTURE.size + 1L, 0, null))
        assertEquals("Try: Chin tuck", Cues.forNudge(2, 3, "Chin tuck"))
        assertEquals(Cues.POSTURE[3], Cues.forNudge(3, 3, "Chin tuck"))
    }
}
