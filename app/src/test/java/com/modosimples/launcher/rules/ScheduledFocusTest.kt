package com.modosimples.launcher.rules

import android.content.Intent
import com.modosimples.launcher.AppTest
import com.modosimples.launcher.Focus
import com.modosimples.launcher.FocusReceiver
import com.modosimples.launcher.HomeActivity
import com.modosimples.launcher.NormalModeService
import com.modosimples.launcher.UsageGuardService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowToast
import java.util.TimeZone

/** Focus mode that starts and ends by itself: which list runs, the alarm and the PIN. */
class ScheduledFocusTest : AppTest() {

    private val nextWednesday = WEDNESDAY.plusDays(7)

    @Test fun weeklyTimeStartsAndEndsByItself() {
        saveList("a", schedule(9, 10, 3))
        assertNull(running)
        setTime(WEDNESDAY, 9)
        assertEquals("a", running)
        assertEquals(millis(WEDNESDAY, 10), prefs.focus!!.until)
        setTime(WEDNESDAY, 10)
        assertNull(running)
        setTime(WEDNESDAY.plusDays(1), 9)
        assertNull("another day", running)
        setTime(nextWednesday, 9, 30)
        assertEquals("a", running)
    }

    @Test fun timeWithADateIsRemovedAfterItsEnd() {
        saveList("a", schedule(9, 10, date = WEDNESDAY))
        setTime(WEDNESDAY, 9, 30)
        Focus.sync(app, prefs)
        assertEquals("a", running)
        setTime(WEDNESDAY, 10)
        assertTrue(Focus.sync(app, prefs))
        assertTrue(find("a")!!.schedules.isEmpty())
        assertNull(Focus.nextChange(prefs))
        assertNull(nextAlarm)
    }

    @Test fun nightGoesOnToTheNextDay() {
        saveList("a", schedule(22, 6, 3))
        setTime(WEDNESDAY.plusDays(1), 5)
        assertEquals("a", running)
        assertEquals(millis(WEDNESDAY.plusDays(1), 6), prefs.focus!!.until)
        setTime(WEDNESDAY.plusDays(1), 23)
        assertNull(running)
    }

    @Test fun newestScheduleWinsAndTheOtherTakesOverAgain() {
        saveList("long", schedule(9, 12, 3, createdAt = 5))
        saveList("newest", schedule(10, 11, 3, createdAt = 9))
        saveList("oldest", schedule(9, 12, 3, createdAt = 1))
        setTime(WEDNESDAY, 9)
        assertEquals("long", running)
        assertEquals(millis(WEDNESDAY, 10), prefs.focus!!.until)
        setTime(WEDNESDAY, 10)
        assertEquals("newest", running)
        setTime(WEDNESDAY, 11)
        assertEquals("long", running)
        assertEquals(millis(WEDNESDAY, 12), prefs.focus!!.until)
    }

    @Test fun sessionStartedByHandComesFirst() {
        saveList("scheduled", schedule(9, 12, 3))
        Focus.start(app, prefs, saveList("manual"), millis(WEDNESDAY, 10))
        setTime(WEDNESDAY, 9, 30)
        assertEquals("manual", running)
        setTime(WEDNESDAY, 10)
        assertEquals("scheduled", running)
    }

    @Test fun endingEarlySkipsItUntilTheNextTime() {
        val list = saveList("a", schedule(9, 12, 3))
        setTime(WEDNESDAY, 10)
        Focus.stop(app, prefs)
        assertNull(running)
        setTime(WEDNESDAY, 11)
        assertNull(running)
        // A time created after that starts, even if its hour had already come when it was ended.
        Focus.save(app, prefs, list.copy(schedules = list.schedules + schedule(9, 13, date = WEDNESDAY, createdAt = millis(WEDNESDAY, 11))))
        assertEquals("a", running)
        setTime(nextWednesday, 9)
        assertEquals("a", running)
    }

    @Test fun endingWithTheClockWrongDoesNotSkipForever() {
        saveList("a", schedule(9, 12, 3))
        prefs.focusSkippedAt = millis(WEDNESDAY.plusDays(300), 1)
        setTime(WEDNESDAY, 9)
        assertEquals("a", running)
    }

    @Test fun pinIsNeededWhileItRunsButNotForASessionStartedByHand() {
        saveList("a", schedule(7, 10, 3))
        val manual = saveList("manual")
        assertTrue(Focus.scheduled(prefs))
        assertTrue("settings too, even in normal mode", prefs.pinLocked)
        assertTrue("and any other list", Focus.needsPin(prefs, listOf(ALLOWED)))
        Focus.start(app, prefs, manual, null)
        assertFalse(Focus.scheduled(prefs))
    }

    @Test fun startingAnotherListIsNotAWayAroundThePin() {
        saveList("a", schedule(7, 10, 3))
        val manual = saveList("manual")
        Focus.start(app, prefs, manual, null)
        Focus.stop(app, prefs)
        assertEquals("the scheduled one takes over", "a", running)
        Focus.start(app, prefs, manual, null)
        Focus.stop(app, prefs, all = true)
        assertNull(running)
    }

    @Test fun deletingTheListEndsItAndTurnsOffDnd() {
        saveList("a", schedule(7, 10, 3), dnd = true)
        assertTrue(prefs.dndOn)
        Focus.delete(app, prefs, "a")
        assertNull(running)
        assertFalse(prefs.dndOn)
    }

    // ---------- Alarm ----------

    @Test @Config(sdk = [34, 35]) fun alarmIsSetForTheNextChange() {
        saveList("a", schedule(9, 10, 3))
        assertEquals(millis(WEDNESDAY, 9), nextAlarm)
        setTime(WEDNESDAY, 9)
        FocusReceiver().onReceive(app, Intent())
        assertEquals(millis(WEDNESDAY, 10), nextAlarm)
    }

    @Test fun alarmIsSetEvenWithoutExactAlarms() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        saveList("a", schedule(9, 10, 3))
        assertEquals(millis(WEDNESDAY, 9), nextAlarm)
    }

    @Test fun alarmFollowsTheTimeZone() {
        saveList("a", schedule(9, 10, 3))
        TimeZone.setDefault(TimeZone.getTimeZone("GMT-5")) // two hours behind
        FocusReceiver().onReceive(app, Intent(Intent.ACTION_TIMEZONE_CHANGED))
        assertEquals(millis(WEDNESDAY, 11), nextAlarm)
    }

    @Test fun alarmOpensTheHomeScreenAndStartsTheProtection() {
        allowUsageAccess(true)
        saveList("a", schedule(9, 10, 3), dnd = true)
        val phone = shadowOf(app)
        setTime(WEDNESDAY, 9)
        FocusReceiver().onReceive(app, Intent())
        assertTrue(phone.nextStartedActivity.opens(HomeActivity::class.java))
        assertEquals(setOf(NormalModeService::class.java.name, UsageGuardService::class.java.name),
            generateSequence { phone.nextStartedService }.map { it.component!!.className }.toSet())
        assertEquals("Focus: a", ShadowToast.getTextOfLatestToast())
        assertTrue(prefs.dndOn)

        FocusReceiver().onReceive(app, Intent())
        assertNull("nothing changed", phone.nextStartedActivity)
    }

    @Test fun endInterruptsOnlyInSimpleMode() {
        saveList("a", schedule(9, 10, 3))
        val phone = shadowOf(app)
        for (normalMode in listOf(true, false)) {
            prefs.unlocked = normalMode
            val day = if (normalMode) WEDNESDAY else nextWednesday
            setTime(day, 9)
            FocusReceiver().onReceive(app, Intent())
            phone.clearNextStartedActivities()
            setTime(day, 10)
            FocusReceiver().onReceive(app, Intent())
            assertEquals("Focus mode ended", ShadowToast.getTextOfLatestToast())
            assertEquals(!normalMode, phone.nextStartedActivity.opens(HomeActivity::class.java))
        }
    }
}
