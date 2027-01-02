package com.modosimples.launcher.screens

import android.app.Activity
import android.widget.LinearLayout
import com.modosimples.launcher.AdminActivity
import com.modosimples.launcher.ChartColumn
import com.modosimples.launcher.Focus
import com.modosimples.launcher.R
import com.modosimples.launcher.UsageActivity
import com.modosimples.launcher.UsagePhone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Summary at the top of the settings during focus mode. It's Wednesday, 21:00. */
class FocusSummaryTest : UsagePhone() {

    /** "Work" was on for 1 h yesterday and has been on for 2 h today, with 25 min of use. */
    @Before fun useList() {
        val work = saveList("work", name = "Work")
        saveList("rest", name = "Rest")
        setTime(daysAgo(1), 9)
        Focus.start(app, prefs, work, millis(daysAgo(1), 10))
        use(18 * 60, "chat" to 40)
        use(20 * 60, "chat" to 25)
        setTime(WEDNESDAY, 19)
        Focus.start(app, prefs, work, null)
        setTime(WEDNESDAY, 21)
    }

    private fun settings(): Activity = launch<AdminActivity>().get().also { screen ->
        waitUntil("usage read") { "…" !in screen.root.texts() }
    }

    private fun Activity.isAboutFocus() = string(R.string.focus_active_today) in root.texts()
    /** The text that comes after [label]. */
    private fun Activity.valueOf(label: Int) = root.texts().let { it[it.indexOf(string(label)) + 1] }

    @Test fun showsTheTimesOfTheListInUse() {
        val screen = settings()
        val texts = screen.root.texts()
        assertTrue("says which list", texts.any { it.startsWith(string(R.string.focus_active, "Work")) })
        assertEquals("2 h 00 min", screen.valueOf(R.string.focus_active_today))
        assertEquals("3 h 00 min", screen.valueOf(R.string.last_7_days))
        assertEquals("25 min", screen.valueOf(R.string.focus_use_today))
        assertEquals("one column per day", 7, screen.root.all<ChartColumn>().size)
        assertFalse("not the summary of the day", string(R.string.usage_header) in texts)
        screen.openedScreens()
        screen.root.tap(string(R.string.usage_by_app) + "  ›")
        assertTrue(screen.openedScreens().single().opens(UsageActivity::class.java))
    }

    @Test fun anotherListShowsItsOwnTimes() {
        Focus.start(app, prefs, find("rest")!!, null)
        setTime(WEDNESDAY, 21, 10)
        assertEquals("10 min", settings().valueOf(R.string.last_7_days))
    }

    @Test fun withoutUsageAccessOnlyThePhoneUseIsMissing() {
        allowUsageAccess(false)
        val screen = settings()
        assertEquals("3 h 00 min", screen.valueOf(R.string.last_7_days))
        assertFalse(string(R.string.focus_use_today) in screen.root.texts())
        assertTrue("it can be allowed here", string(R.string.allow_usage_access) in screen.root.texts())
    }

    @Test fun summaryOfTheDayComesBackWhenFocusEnds() {
        val screen = settings()
        assertTrue(screen.isAboutFocus())
        Focus.stop(app, prefs)
        passTime(31_000) // the open screen updates the numbers by itself
        waitUntil("summary of the day") { string(R.string.usage_header) in screen.root.texts() }
        assertFalse(screen.isAboutFocus())
    }

    private fun Activity.timeOf(name: String) = root.texts().let { it[it.indexOf(name) + 1] }
    /** Widths of the colored parts of the bar of the modes. */
    private fun Activity.bar() = root.all<LinearLayout>().first { it.clipToOutline && it.height == (8 * resources.displayMetrics.density).toInt() }
        .let { bar -> (0 until bar.childCount).map { bar.getChildAt(it).width.toDouble() / bar.width } }

    /** 65 min of use: 40 in normal mode and 25 with "Work" on. */
    @Test fun summaryOfTheDaySplitsTheTotalBetweenTheModes() {
        Focus.start(app, prefs, find("rest")!!, null)
        setTime(WEDNESDAY, 21, 10)
        Focus.stop(app, prefs)
        val screen = settings()
        assertEquals("the total", "1 h 05 min", screen.timeOf(string(R.string.usage_header)))
        assertEquals("0 min", screen.timeOf(string(R.string.simple_mode)))
        assertEquals("40 min", screen.timeOf(string(R.string.normal_mode)))
        assertEquals("25 min", screen.timeOf(string(R.string.focus_mode)))
        assertEquals("25 min", screen.timeOf("Work"))
        assertEquals("on, but the phone wasn't used", "0 min", screen.timeOf("Rest"))
        val (normal, focus) = screen.bar().also { assertEquals(2, it.size) }
        assertEquals(40 / 65.0, normal, 0.01)
        assertEquals(25 / 65.0, focus, 0.01)
        val description = screen.root.all<LinearLayout>().mapNotNull { it.contentDescription?.toString() }.first { "Work" in it }
        assertTrue(description, "${string(R.string.usage_title)}: 1 h 05 min." in description)
        assertTrue(description, "${string(R.string.focus_mode)}: 25 min. Work, 25 min; Rest, 0 min." in description)
    }

    @Test fun withoutUsageAccessTheDayHasNoTimes() {
        Focus.stop(app, prefs)
        allowUsageAccess(false)
        val texts = settings().root.texts()
        assertTrue(string(R.string.allow_usage_access) in texts)
        assertFalse("Work" in texts)
    }

    @Test fun dayWithoutFocusHasOnlyTheOtherModes() {
        Focus.stop(app, prefs)
        assertFalse("wasn't on today", "Rest" in settings().root.texts())
        Focus.delete(app, prefs, "work")
        val texts = settings().root.texts()
        assertTrue(string(R.string.normal_mode) in texts)
        assertFalse(string(R.string.focus_mode) in texts)
    }
}
