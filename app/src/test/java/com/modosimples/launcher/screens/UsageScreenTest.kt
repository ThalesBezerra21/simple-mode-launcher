package com.modosimples.launcher.screens

import android.app.Activity
import android.view.View
import android.widget.TextView
import com.modosimples.launcher.AdminActivity
import com.modosimples.launcher.ChartColumn
import com.modosimples.launcher.R
import com.modosimples.launcher.UsageActivity
import com.modosimples.launcher.UsagePhone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Usage time screen: by day, hour and app. It's Wednesday, 21:00. */
class UsageScreenTest : UsagePhone() {

    @Before fun installApps() {
        for ((pkg, name) in listOf("chat" to "Chat", "video" to "Video", "maps" to "Maps")) installNamed(pkg, name)
        historyReadUntil(WEDNESDAY)
    }

    /** Video 65 min, Chat 45 min, Maps 20 min and an app that is no longer installed, 6 min. */
    private fun useToday() {
        use(8 * 60, "maps" to 20, "gone" to 6)
        use(12 * 60, "video" to 35, "chat" to 15)
        use(19 * 60, "video" to 30, "chat" to 30)
    }

    private fun open(): Activity = launch<UsageActivity>().get().also { screen ->
        waitUntil("usage read") { "…" !in screen.root.texts() }
    }

    /** What a screen reader says for each app. */
    private fun Activity.apps(): List<String> = views(root)
        .filter { it.isClickable && it !is ChartColumn && it !is TextView }.mapNotNull { it.contentDescription?.toString() }

    /** The same for each of the 7 days, from the oldest one. */
    private fun Activity.week() = root.all<ChartColumn>().take(7).map { it.contentDescription.toString() }
    private fun Activity.hasArrow(id: Int) = views(root).any { it.visibility == View.VISIBLE && it.contentDescription == string(id) }

    @Test fun appsAreSortedByTimeWithTheUnknownOnesLast() {
        useToday()
        assertEquals(listOf("Video, 1 h 05 min", "Chat, 45 min", "Maps, 20 min", "Other, 6 min"), open().apps())
    }

    @Test fun hourShowsOnlyTheAppsUsedInIt() {
        useToday()
        val screen = open()
        screen.root.tapDescribed("12:00")
        assertEquals(listOf("Video, 35 min", "Chat, 15 min"), screen.apps())
        assertTrue("50 min" in screen.root.texts())
    }

    @Test fun appCanBeChosenAndLeft() {
        useToday()
        val screen = open()
        screen.root.tapDescribed("Chat")
        assertTrue("Today · Chat" in screen.root.texts())
        assertTrue("Chat, 45 min, selected" in screen.apps())
        assertEquals("the others stay to be chosen", 4, screen.apps().size)
        screen.root.tapDescribed("Chat")
        assertTrue("Today" in screen.root.texts())
    }

    @Test fun dayWithoutUse() = assertTrue(string(R.string.usage_empty) in open().root.texts())

    @Test fun previousDays() {
        useToday()
        saveDay(1, "chat" to 5)
        val screen = open()
        assertEquals("Today, 2 h 16 min, selected", screen.week()[6])
        assertEquals("Yesterday, 5 min", screen.week()[5])
        assertTrue("no data isn't the same as no use", screen.week()[4].endsWith(string(R.string.usage_no_data)))
        assertFalse(screen.root.all<ChartColumn>()[4].isClickable)
        screen.root.tapDescribed("Yesterday")
        assertEquals(listOf("Chat, 5 min"), screen.apps())
        assertTrue(screen.week()[5].endsWith("selected"))
    }

    @Test fun arrowsSkipWeeksWithoutDataAndStopAtTheEnds() {
        useToday()
        saveDay(16, "chat" to 5)
        val screen = open()
        assertFalse(screen.hasArrow(R.string.usage_next_week))
        screen.root.tapDescribed(string(R.string.usage_previous_week))
        assertTrue(screen.week().toString(), screen.week().any { it.endsWith("5 min, selected") })
        assertFalse(screen.hasArrow(R.string.usage_previous_week))
        screen.root.tapDescribed(string(R.string.usage_next_week))
        assertTrue(screen.week()[6].startsWith("Today"))
    }

    @Test fun chosenAppStaysOnADayWithoutIt() {
        useToday()
        saveDay(1, "chat" to 5)
        val screen = open()
        screen.root.tapDescribed("Video")
        screen.root.tapDescribed("Yesterday")
        assertTrue("Yesterday · Video" in screen.root.texts())
        assertTrue("Video, 0 min, selected" in screen.apps())
        screen.root.tapDescribed("Video")
        assertEquals(listOf("Chat, 5 min"), screen.apps())
    }

    // ---------- Card in the settings ----------

    @Test fun settingsCardOpensIt() {
        useToday()
        val settings = launch<AdminActivity>().get()
        fun card() = views(settings.root).firstOrNull { it.isClickable && it.contentDescription?.startsWith("Today") == true }
        waitUntil("card filled in") { card() != null }
        settings.openedScreens()
        card()!!.performClick()
        assertTrue(settings.openedScreens().single().opens(UsageActivity::class.java))
    }

    @Test fun settingsCardWithoutAccessDoesNotOpenIt() {
        allowUsageAccess(false)
        val settings = launch<AdminActivity>().get()
        waitUntil("card filled in") { string(R.string.usage_needs_access) in settings.root.texts() }
        assertTrue(views(settings.root).none { it.isClickable && it.contentDescription?.startsWith("Today") == true })
    }
}
