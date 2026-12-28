package com.modosimples.launcher.rules

import android.app.NotificationManager.INTERRUPTION_FILTER_ALL
import android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY
import com.modosimples.launcher.AppTest
import com.modosimples.launcher.Focus
import com.modosimples.launcher.FocusList
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.annotation.Config

/** Do Not Disturb follows focus mode. In Android 15 (35) it became a rule of the app, so both are tested. */
@Config(sdk = [34, 35])
class DndTest : AppTest() {

    private lateinit var list: FocusList
    private val dndOn get() = notifications.currentInterruptionFilter == INTERRUPTION_FILTER_PRIORITY

    @Before fun createList() {
        notifications.setInterruptionFilter(INTERRUPTION_FILTER_ALL)
        list = saveList("a", dnd = true)
    }

    @Test fun onDuringFocusAndOffAfter() {
        Focus.start(app, prefs, list, null)
        assertTrue(dndOn)
        Focus.stop(app, prefs)
        assertFalse(dndOn)
    }

    @Test fun offWhenTheTimeIsUp() {
        Focus.start(app, prefs, list, nineOClock())
        assertTrue(dndOn)
        setTime(WEDNESDAY, 9)
        Focus.sync(app, prefs)
        assertFalse(dndOn)
    }

    @Test fun offWhenTheListInUseIsDeleted() {
        Focus.start(app, prefs, list, null)
        Focus.delete(app, prefs, "a")
        assertFalse(dndOn)
    }

    @Test fun listWithoutItDoesNotTurnItOn() {
        Focus.start(app, prefs, saveList("quiet", dnd = false), null)
        assertFalse(dndOn)
    }

    @Test fun changingTheListInUseAppliesRightAway() {
        Focus.start(app, prefs, list, null)
        Focus.save(app, prefs, list.copy(dnd = false))
        assertFalse(dndOn)
        Focus.save(app, prefs, list)
        assertTrue(dndOn)
    }

    @Test @Config(sdk = [34]) fun staysOnIfTheUserHadTurnedItOn() {
        notifications.setInterruptionFilter(INTERRUPTION_FILTER_PRIORITY)
        Focus.start(app, prefs, list, null)
        Focus.stop(app, prefs)
        assertTrue(dndOn)
    }

    @Test fun focusStartsWithoutTheAccess() {
        allowDnd(false)
        Focus.start(app, prefs, list, null)
        assertTrue(prefs.restricted)
        assertFalse(prefs.dndOn)
    }

    private fun nineOClock() = millis(WEDNESDAY, 9)
}
