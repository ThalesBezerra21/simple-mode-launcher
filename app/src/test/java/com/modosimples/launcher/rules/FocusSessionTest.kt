package com.modosimples.launcher.rules

import com.modosimples.launcher.AppTest
import com.modosimples.launcher.Focus
import com.modosimples.launcher.Guard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Focus mode started by hand: what it allows, how it ends and when it needs the PIN. */
class FocusSessionTest : AppTest() {

    @Test fun onlyTheAppsOfTheListOpenAndTheModeUnderneathStays() {
        val list = saveList("a", apps = listOf("x.one", "x.two@10"))
        for (normalMode in listOf(true, false)) {
            prefs.unlocked = normalMode
            Focus.start(app, prefs, list, null)
            assertTrue(prefs.restricted)
            assertEquals(list.apps, prefs.activeApps)
            assertTrue(Guard.isAllowed(app, "x.one", prefs))
            assertTrue("work profile", Guard.isAllowed(app, "x.two", prefs))
            assertFalse(Guard.isAllowed(app, ALLOWED, prefs))

            Focus.stop(app, prefs)
            assertEquals(normalMode, prefs.unlocked)
            assertEquals(!normalMode, prefs.restricted)
            assertTrue(Guard.isAllowed(app, ALLOWED, prefs))
        }
    }

    @Test fun endsAtTheChosenTime() {
        Focus.start(app, prefs, saveList("a"), minutesLater(30))
        setTime(WEDNESDAY, 8, 29)
        assertEquals("a", running)
        setTime(WEDNESDAY, 8, 30)
        assertNull(running)
        assertTrue("the app notices it once", Focus.sync(app, prefs))
        assertFalse(Focus.sync(app, prefs))
    }

    @Test fun pinIsOnlyForAppsOutsideSimpleMode() {
        assertFalse("normal mode", Focus.needsPin(prefs, listOf(OUTSIDE)))
        prefs.unlocked = false
        assertFalse(Focus.needsPin(prefs, listOf(ALLOWED)))
        assertTrue(Focus.needsPin(prefs, listOf(ALLOWED, OUTSIDE)))
    }

    @Test fun sessionRunningDuringTheUpdateToSchedulesStillEnds() {
        saveList("a")
        prefs.setFocus("a", 0)
        app.getSharedPreferences("modo_simples", 0).edit().remove("focus_applied").apply()
        assertFalse(Focus.sync(app, prefs))
        prefs.setFocus("a", 1)
        assertTrue(Focus.sync(app, prefs))
    }

    /** [minutes] after 08:00. */
    private fun minutesLater(minutes: Int) = millis(WEDNESDAY, 8, minutes)
}
