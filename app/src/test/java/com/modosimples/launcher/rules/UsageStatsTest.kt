package com.modosimples.launcher.rules

import android.app.usage.UsageEvents
import com.modosimples.launcher.Stats
import com.modosimples.launcher.UsagePhone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Time of each app in each hour, from the events Android records. 600 = 10:00. */
class UsageStatsTest : UsagePhone() {

    /** Hour to minutes used, rounded. A null [pkg] is the time without a known app. */
    private fun minutes(pkg: String?): Map<Int, Int> =
        Stats.todayByApp(app)[pkg].orEmpty().withIndex().associate { it.index to Math.round(it.value / 60_000.0).toInt() }.filterValues { it > 0 }

    private fun LongArray?.orEmpty() = this?.toList() ?: emptyList()

    /** The screen by app must add up to the total shown in the settings. */
    private fun assertAddsUpToTheTotal() {
        val total = Stats.today(app, prefs).let { it.simpleMs + it.normalMs }
        val byApp = Stats.todayByApp(app).values.sumOf { it.sum() }
        assertEquals(total.toDouble(), byApp.toDouble(), 2000.0)
    }

    @Test fun useIsSplitAcrossTheHours() {
        use(500, "a" to 125)
        assertEquals(mapOf(8 to 40, 9 to 60, 10 to 25), minutes("a"))
        assertAddsUpToTheTotal()
    }

    @Test fun screenOffDoesNotCount() {
        screenOn(600)
        open("a", 600)
        screenOff(610)
        screenOn(640)
        leave("a", 645)
        screenOff(645)
        assertEquals(mapOf(10 to 15), minutes("a"))
        assertAddsUpToTheTotal()
    }

    @Test fun shortGapBetweenAppsIsNotCountedAsOther() {
        screenOn(600)
        open("a", 600)
        leave("a", 610)
        open("b", 610, plusMs = 3000)
        leave("b", 620)
        open("a", 630)
        screenOff(640)
        assertEquals(mapOf(10 to 20), minutes("a"))
        assertEquals(mapOf(10 to 10), minutes("b"))
        val other = Stats.todayByApp(app)[null]!!.sum()
        assertEquals("only the 10 minutes with no app, without the 3 seconds", 10.0 * MINUTE, other.toDouble(), 500.0)
        assertAddsUpToTheTotal()
    }

    @Test fun latePauseOfThePreviousScreenIsIgnored() {
        screenOn(600)
        open("a", 600, "First")
        open("a", 605, "Second")
        leave("a", 605, "First", plusMs = 500)
        screenOff(620)
        assertEquals(mapOf(10 to 20), minutes("a"))
        assertTrue(minutes(null).isEmpty())
    }

    @Test fun appOpenSinceYesterdayCountsFromMidnight() {
        screenOn(-30)
        open("a", -30)
        screenOff(20)
        assertEquals(mapOf(0 to 20), minutes("a"))
        assertAddsUpToTheTotal()
    }

    @Test fun restartForgetsTheOpenApp() {
        screenOn(600)
        open("a", 600)
        event(UsageEvents.Event.DEVICE_SHUTDOWN, 610)
        event(UsageEvents.Event.DEVICE_STARTUP, 612)
        screenOn(613)
        screenOff(623)
        assertEquals(mapOf(10 to 10), minutes("a"))
        assertEquals(mapOf(10 to 10), minutes(null))
        assertAddsUpToTheTotal()
    }

    @Test fun openAppCountsUntilNow() {
        screenOn(20 * 60 + 50)
        open("a", 20 * 60 + 50)
        assertEquals(mapOf(20 to 10), minutes("a"))
        assertAddsUpToTheTotal()
    }

    @Test fun nothingWithoutUsageAccess() {
        use(600, "a" to 10)
        allowUsageAccess(false)
        assertTrue(Stats.todayByApp(app).isEmpty())
    }
}
