package com.modosimples.launcher.rules

import com.modosimples.launcher.FocusSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Dates and overlaps of one scheduled time. Plain Kotlin: runs without the simulated Android. */
class FocusScheduleTest {

    private val zone = ZoneId.of("Europe/Lisbon")
    private val wednesday = LocalDate.of(2026, 3, 11)
    private val thursday = wednesday.plusDays(1)

    private fun weekly(start: Int, end: Int, vararg days: Int) = FocusSchedule("w", days.toSet(), null, start * 60, end * 60, 1)
    private fun once(date: LocalDate, start: Int, end: Int) = FocusSchedule("o", emptySet(), date, start * 60, end * 60, 1)
    private fun at(day: LocalDate, hour: Int) = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private fun assertOverlap(expected: Boolean, a: FocusSchedule, b: FocusSchedule) {
        assertEquals(expected, a.overlaps(b))
        assertEquals("the order must not matter", expected, b.overlaps(a))
    }

    @Test fun weeklyTimesOverlapOnACommonDay() = assertOverlap(true, weekly(9, 11, 3), weekly(10, 12, 3, 5))

    @Test fun timesInARowDoNotOverlap() = assertOverlap(false, weekly(9, 10, 3), weekly(10, 12, 3))

    @Test fun differentDaysDoNotOverlap() = assertOverlap(false, weekly(9, 11, 3), weekly(9, 11, 4))

    @Test fun sundayNightOverlapsMondayMorning() = assertOverlap(true, weekly(22, 6, 7), weekly(5, 7, 1))

    @Test fun dateOverlapsTheWeeklyTimeOfThatDay() {
        assertOverlap(true, once(wednesday, 9, 10), weekly(9, 10, 3))
        assertOverlap(false, once(wednesday, 9, 10), weekly(9, 10, 4))
    }

    @Test fun datePastMidnightOverlapsTheNextDay() {
        assertOverlap(true, once(wednesday, 22, 6), weekly(5, 7, 4))
        assertOverlap(true, once(wednesday, 22, 2), once(thursday, 1, 3))
    }

    @Test fun sameTimeInAnotherWeekDoesNotOverlap() =
        assertOverlap(false, once(wednesday, 9, 10), once(wednesday.plusDays(7), 9, 10))

    @Test fun weeklyTimeComesBackEveryWeek() {
        val times = weekly(9, 10, 3).upcoming(at(wednesday, 10), zone)
        assertEquals(at(wednesday.plusDays(7), 9), times.first().first)
        assertFalse(weekly(9, 10, 3).isOver(at(wednesday.plusDays(100), 0), zone))
    }

    @Test fun timeThatStartedYesterdayIsStillRunning() {
        val running = weekly(22, 6, 3).upcoming(at(thursday, 5), zone).first()
        assertEquals(at(wednesday, 22) until at(thursday, 6), running)
    }

    @Test fun dateIsOverOnlyAfterItsEnd() {
        val night = once(wednesday, 22, 6)
        assertFalse(night.isOver(at(thursday, 5), zone))
        assertTrue(night.isOver(at(thursday, 6), zone))
    }

    @Test fun clockTimeStaysTheSameWhenDaylightSavingStarts() {
        // In Lisbon the clocks go forward on Sunday, 29 March 2026: the day has 23 hours.
        val sunday = LocalDate.of(2026, 3, 29)
        val night = weekly(22, 9, 6).upcoming(at(sunday, 0), zone).first()
        assertEquals(at(sunday, 9), night.last + 1)
        assertEquals(10 * 3600_000L, night.last + 1 - night.first)
    }
}
