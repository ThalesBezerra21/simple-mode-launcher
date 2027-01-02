package com.modosimples.launcher.rules

import com.modosimples.launcher.Focus
import com.modosimples.launcher.FocusHistory
import com.modosimples.launcher.Stats
import com.modosimples.launcher.UsagePhone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** How long each focus list was on. */
class FocusHistoryTest : UsagePhone() {

    /** Minutes in which the list was on in each of the last seven days; the last one is today. */
    private fun week(id: String) = FocusHistory.week(app, id).values.map { (it / MINUTE).toInt() }
    private fun today(id: String) = week(id).last()

    private fun startAt(hour: Int, id: String, until: Long? = null, day: LocalDate = WEDNESDAY) {
        setTime(day, hour)
        Focus.start(app, prefs, find(id)!!, until)
    }

    private fun stopAt(hour: Int, minute: Int = 0, day: LocalDate = WEDNESDAY) {
        setTime(day, hour, minute)
        Focus.stop(app, prefs)
    }

    @Test fun sessionsOfTheDayAreAddedUpWithTheRunningOne() {
        saveList("a")
        startAt(9, "a")
        stopAt(10, 30)
        startAt(14, "a")
        setTime(WEDNESDAY, 14, 20)
        assertEquals(110, today("a"))
        assertEquals(listOf(0, 0, 0, 0, 0, 0, 110), week("a"))
    }

    @Test fun eachListHasItsOwnTime() {
        saveList("a")
        saveList("b")
        startAt(9, "a")
        startAt(10, "b")
        stopAt(10, 15)
        assertEquals(60, today("a"))
        assertEquals(15, today("b"))
    }

    @Test fun nightIsSplitBetweenTheTwoDays() {
        saveList("a", schedule(22, 6, 2))
        setTime(WEDNESDAY.minusDays(1), 22)
        Focus.sync(app, prefs)
        setTime(WEDNESDAY, 6)
        Focus.sync(app, prefs)
        assertEquals(listOf(0, 0, 0, 0, 0, 120, 360), week("a"))
    }

    @Test fun endNoticedLateCountsOnlyUntilThePlannedOne() {
        saveList("a")
        startAt(9, "a", until = millis(WEDNESDAY, 10))
        setTime(WEDNESDAY, 13)
        assertEquals("before anyone notices", 60, today("a"))
        Focus.sync(app, prefs)
        assertEquals(60, today("a"))
    }

    @Test fun timeBetweenTwoSessionsOfTheSameListDoesNotCount() {
        saveList("a", schedule(9, 10, 3), schedule(14, 16, 3))
        setTime(WEDNESDAY, 9)
        Focus.sync(app, prefs)
        setTime(WEDNESDAY, 14, 30) // the phone was off meanwhile
        Focus.sync(app, prefs)
        setTime(WEDNESDAY, 15)
        assertEquals(90, today("a"))
    }

    @Test fun newEndOfTheRunningSessionCounts() {
        saveList("a")
        startAt(9, "a", until = millis(WEDNESDAY, 10))
        setTime(WEDNESDAY, 9, 30)
        Focus.start(app, prefs, find("a")!!, millis(WEDNESDAY, 12))
        setTime(WEDNESDAY, 13)
        assertEquals(180, today("a"))
    }

    @Test fun clockSetBackDoesNotBreakTheTimes() {
        saveList("a")
        startAt(12, "a")
        stopAt(9)
        assertEquals(0, today("a"))
        startAt(10, "a")
        stopAt(11)
        setTime(WEDNESDAY, 13)
        assertEquals(60, today("a"))
    }

    @Test fun deletedListIsForgotten() {
        saveList("a")
        saveList("b")
        startAt(9, "b")
        startAt(10, "a")
        setTime(WEDNESDAY, 11)
        Focus.delete(app, prefs, "a")
        assertEquals(0, today("a"))
        assertEquals(60, today("b"))
    }

    @Test fun onlyFourWeeksAreKept() {
        saveList("a")
        startAt(9, "a", day = daysAgo(28))
        stopAt(10, day = daysAgo(28))
        startAt(9, "a", day = daysAgo(27))
        stopAt(10, day = daysAgo(27))
        startAt(9, "a")
        stopAt(10)
        assertEquals(0, FocusHistory.on(app, "a", daysAgo(28)).size)
        assertEquals(1, FocusHistory.on(app, "a", daysAgo(27)).size)
    }

    @Test fun phoneUseCountsOnlyWhileTheListWasOn() {
        saveList("a")
        use(9 * 60 + 50, "chat" to 20)
        use(10 * 60 + 30, "chat" to 5)
        use(10 * 60 + 55, "chat" to 30)
        startAt(10, "a")
        stopAt(11)
        setTime(WEDNESDAY, 21)
        val times = FocusHistory.on(app, "a", WEDNESDAY)
        assertEquals((10 + 5 + 5) * MINUTE, Stats.usedToday(app, times)!! / MINUTE * MINUTE)
        assertEquals(0L, Stats.usedToday(app, emptyList()))
        allowUsageAccess(false)
        assertNull(Stats.usedToday(app, times))
    }

    @Test fun numbersOfTheDayHaveThePhoneUseDuringEachList() {
        listOf("a", "b", "unused", "yesterday").forEach { saveList(it) }
        use(9 * 60 + 50, "chat" to 20)
        use(11 * 60 + 50, "chat" to 30)
        startAt(9, "yesterday", day = daysAgo(1))
        stopAt(10, day = daysAgo(1))
        startAt(10, "a")
        startAt(12, "b")
        stopAt(13)
        startAt(14, "a")
        stopAt(15)
        setTime(WEDNESDAY, 21)
        val day = Stats.today(app, prefs).modes
        assertEquals(mapOf("a" to 20L, "b" to 20L), day.focusMs.mapValues { Math.round(it.value / MINUTE.toDouble()) })
        assertEquals("the use outside focus mode", 10L, Math.round((day.simpleMs + day.normalMs) / MINUTE.toDouble()))
        assertEquals(50L, Math.round(day.totalMs / MINUTE.toDouble()))
    }

    @Test fun focusTimeIsTakenFromTheModeItWasOnIn() {
        saveList("a")
        prefs.unlocked = true
        setTime(WEDNESDAY, 12)
        prefs.unlocked = false
        use(9 * 60, "chat" to 30)
        use(13 * 60, "chat" to 30)
        startAt(13, "a")
        stopAt(13, 10)
        setTime(WEDNESDAY, 21)
        val day = Stats.today(app, prefs).modes
        assertEquals(listOf(30L, 20L, 10L), listOf(day.normalMs, day.simpleMs, day.focusMs.values.sum()).map { Math.round(it / MINUTE.toDouble()) })
    }
}
