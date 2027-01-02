package com.modosimples.launcher.rules

import android.app.usage.UsageEvents
import com.modosimples.launcher.Focus
import com.modosimples.launcher.UsageHistory
import com.modosimples.launcher.UsagePhone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** Finished days saved by the app, since Android only keeps the events for a few days. */
class UsageHistoryTest : UsagePhone() {

    /** In each of the last [days] days, "a" is used for 60 minutes and 10 more for each day back. */
    private fun usePreviousDays(days: Int) {
        for (day in days downTo 1) {
            val midnight = -day * 24 * 60
            event(UsageEvents.Event.USER_INTERACTION, midnight)
            use(midnight + 600, "a" to 60 + day * 10, "b" to 20)
        }
    }

    private fun saved() = UsageHistory.load(app)
    private fun minutes(day: LocalDate, pkg: String) = saved()[day]!![pkg]!!.sum() / MINUTE

    private fun assertMinutes(expected: Long, day: LocalDate, pkg: String) = // the first milliseconds are lost
        assertEquals(expected.toDouble(), saved()[day]!![pkg]!!.sum() / MINUTE.toDouble(), 0.1)

    @Test fun savesTheFinishedDays() {
        usePreviousDays(5)
        UsageHistory.sync(app)
        assertEquals("the oldest one may be incomplete", (1..4).map { daysAgo(it) }.toSet(), saved().keys)
        assertMinutes(70, daysAgo(1), "a")
        assertMinutes(100, daysAgo(4), "a")
        assertMinutes(20, daysAgo(2), "b")
    }

    @Test fun readsEachDayOnlyOnce() {
        usePreviousDays(3)
        UsageHistory.sync(app)
        saveDay(1, "a" to 5)
        UsageHistory.sync(app)
        assertEquals(5, minutes(daysAgo(1), "a"))
    }

    @Test fun deletesOldFutureAndBrokenDays() {
        for (day in listOf(-3, 0, 27, 28, 40)) saveDay(day, "a" to 1)
        File(historyFolder, daysAgo(20).toString()).writeText("rubbish")
        File(historyFolder, "x.tmp").writeText("x")
        UsageHistory.sync(app)
        assertEquals(setOf(daysAgo(27)), saved().keys)
    }

    @Test fun waitsForUsageAccess() {
        usePreviousDays(3)
        allowUsageAccess(false)
        UsageHistory.sync(app)
        assertTrue(saved().isEmpty())
        allowUsageAccess(true)
        UsageHistory.sync(app)
        assertEquals(2, saved().size)
    }

    @Test fun recoversFromAWrongDate() {
        usePreviousDays(3)
        historyReadUntil(daysAgo(-400))
        UsageHistory.sync(app)
        assertEquals(2, saved().size)
    }

    /** Minutes in simple mode, in normal mode and with each focus list on. */
    private fun modes(day: LocalDate) = UsageHistory.loadModes(app)[day]?.let { t ->
        (listOf("simple" to t.simpleMs, "normal" to t.normalMs) + t.focusMs.toList()).associate { (k, ms) -> k to Math.round(ms / MINUTE.toDouble()) }
    }

    /** The set up of the tests changes the mode today, after the days these tests go back to. */
    private fun forgetModeChanges() = app.getSharedPreferences("stats", 0).edit().remove("mode_log").commit()

    @Test fun savesTheTimeInEachModeOfTheFinishedDays() {
        saveList("gym")
        saveList("unused")
        forgetModeChanges()
        setTime(daysAgo(3), 8)
        prefs.unlocked = false
        setTime(daysAgo(2), 12)
        prefs.unlocked = true
        setTime(daysAgo(1), 10)
        Focus.start(app, prefs, find("gym")!!, millis(daysAgo(1), 11))
        setTime(WEDNESDAY, 21)
        for (day in 5 downTo 2) event(UsageEvents.Event.USER_INTERACTION, -day * 24 * 60)
        use(-4 * 24 * 60 + 600, "a" to 5)
        use(-2 * 24 * 60 + 11 * 60 + 30, "a" to 50)
        use(-24 * 60 + 10 * 60 + 45, "a" to 40)
        UsageHistory.sync(app)
        assertEquals(mapOf("simple" to 30L, "normal" to 20L), modes(daysAgo(2)))
        assertEquals(mapOf("simple" to 0L, "normal" to 25L, "gym" to 15L), modes(daysAgo(1)))
        assertEquals("the apps are still saved", 5, minutes(daysAgo(4), "a"))
        assertNull("the mode of that day isn't known", modes(daysAgo(4)))
    }

    @Test fun modeChangesAreKeptUntilTheDaysAreSaved() {
        forgetModeChanges()
        setTime(daysAgo(8), 8)
        prefs.unlocked = false
        setTime(daysAgo(5), 12)
        prefs.unlocked = true
        setTime(daysAgo(1), 12)
        prefs.unlocked = false
        setTime(WEDNESDAY, 21)
        event(UsageEvents.Event.USER_INTERACTION, -6 * 24 * 60)
        use(-5 * 24 * 60 + 11 * 60 + 30, "a" to 50)
        UsageHistory.sync(app)
        assertEquals(mapOf("simple" to 30L, "normal" to 20L), modes(daysAgo(5)))
    }

    @Test fun deletesOldAndBrokenModes() {
        val folder = File(app.filesDir, "usage_modes").apply { mkdirs() }
        for (day in listOf(0, 1, 27, 28)) File(folder, daysAgo(day).toString()).writeText("60000\n0")
        File(folder, daysAgo(20).toString()).writeText("rubbish")
        UsageHistory.sync(app)
        assertEquals(setOf(daysAgo(1), daysAgo(27)), UsageHistory.loadModes(app).keys)
    }

    @Test fun useAcrossMidnightIsSplitBetweenTheDays() {
        event(UsageEvents.Event.USER_INTERACTION, -3 * 24 * 60)
        use(-24 * 60 - 30, "a" to 60)
        UsageHistory.sync(app)
        assertMinutes(30, daysAgo(2), "a")
        assertMinutes(30, daysAgo(1), "a")
    }
}
