package com.modosimples.launcher.rules

import android.app.Notification
import android.content.Intent
import com.modosimples.launcher.AppTest
import com.modosimples.launcher.Clock
import com.modosimples.launcher.Focus
import com.modosimples.launcher.HomeActivity
import com.modosimples.launcher.NormalModeService
import com.modosimples.launcher.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Normal mode for a chosen time: simple mode comes back by itself. */
@Config(sdk = [35])
class NormalModeTimeTest : AppTest() {

    private val normalNotification: Notification? get() = shadowOf(notifications).getNotification(1)

    @Before fun simpleMode() { prefs.unlocked = false }

    private fun startService() = Robolectric.buildService(NormalModeService::class.java).create().startCommand(0, 1)
    private fun homeOpened() = shadowOf(app).nextStartedActivity.opens(HomeActivity::class.java)

    @Test fun endsAtTheChosenTime() {
        prefs.unlock(Clock.now() + HOUR)
        val service = startService()
        passTime(HOUR - 1000)
        assertTrue(prefs.unlocked)
        assertNull(shadowOf(app).nextStartedActivity)
        passTime(1000)
        assertFalse(prefs.unlocked)
        assertTrue(homeOpened())
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
    }

    @Test fun isOverEvenIfNothingNoticedTheEnd() {
        prefs.unlock(Clock.now() + HOUR)
        setTime(WEDNESDAY, 11)
        assertFalse(prefs.unlocked)
        assertTrue("asks for the PIN again", prefs.pinLocked)
        Focus.sync(app, prefs)
        assertEquals("counts only until the planned end", millis(WEDNESDAY, 9), prefs.modeSince)
    }

    @Test fun screenOffDoesNotEndItBeforeTheChosenTime() {
        assertTrue(prefs.autoLockOnScreenOff)
        prefs.unlock(Clock.now() + HOUR)
        startService()
        passTime(HOUR / 2)
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        idle()
        assertTrue(prefs.unlocked)
        assertNull(shadowOf(app).nextStartedActivity)
        passTime(HOUR / 2)
        assertFalse(prefs.unlocked)
        assertTrue(homeOpened())
    }

    @Test fun withoutATimeStaysOn() {
        prefs.unlock(null)
        startService()
        passTime(12 * HOUR)
        assertTrue(prefs.unlocked)
    }

    @Test fun alarmIsSetForTheEnd() {
        prefs.unlock(Clock.now() + HOUR)
        Focus.sync(app, prefs)
        assertEquals(millis(WEDNESDAY, 9), nextAlarm)
    }

    @Test fun goingBackEarlierForgetsTheTime() {
        prefs.unlock(Clock.now() + HOUR)
        prefs.unlocked = false
        prefs.unlock(null)
        passTime(2 * HOUR)
        assertTrue(prefs.unlocked)
    }

    @Test fun timeAlreadyPastDoesNotUnlock() {
        prefs.unlock(Clock.now())
        assertFalse(prefs.unlocked)
        assertNull(prefs.normalUntil)
    }

    @Test fun endDuringFocusOnlyChangesTheModeUnderneath() {
        prefs.unlock(Clock.now() + HOUR)
        Focus.start(app, prefs, saveList("a"), Clock.now() + 2 * HOUR)
        startService()
        passTime(HOUR)
        assertFalse(prefs.unlocked)
        assertEquals("a", running)
        assertNull(shadowOf(app).nextStartedActivity)
        passTime(HOUR)
        assertNull(running)
        assertTrue(homeOpened())
    }

    @Test fun notificationIsPermanentAndHasAButtonBackToSimpleMode() {
        prefs.unlock(null)
        startService()
        val notification = normalNotification!!
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertNotNull("comes back if swiped away", notification.deleteIntent)
        val button = notification.actions.single()
        assertEquals(string(R.string.activate_now), button.title)
        launch<HomeActivity>(shadowOf(button.actionIntent).savedIntent)
        assertFalse(prefs.unlocked)
    }

    @Test fun notificationShowsTheTimeLeft() {
        prefs.unlock(Clock.now() + HOUR)
        startService()
        val notification = normalNotification
        assertNotNull(notification)
        assertEquals(millis(WEDNESDAY, 9), notification!!.`when`)
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        val text = notification.extras.getString(Notification.EXTRA_TEXT)!!
        assertTrue(text, Focus.untilText(app, millis(WEDNESDAY, 9)) in text && string(R.string.tap_to_return) in text)
    }
}
