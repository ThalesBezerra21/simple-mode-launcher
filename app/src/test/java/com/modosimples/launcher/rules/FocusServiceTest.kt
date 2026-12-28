package com.modosimples.launcher.rules

import android.app.Notification
import android.content.Intent
import com.modosimples.launcher.AppTest
import com.modosimples.launcher.Clock
import com.modosimples.launcher.Focus
import com.modosimples.launcher.HomeActivity
import com.modosimples.launcher.NormalModeService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Notification and timer of focus mode and normal mode ([NormalModeService]). */
@Config(sdk = [35])
class FocusServiceTest : AppTest() {

    private val normalNotification: Notification? get() = shadowOf(notifications).getNotification(1)
    private val focusNotification: Notification? get() = shadowOf(notifications).getNotification(3)

    private fun startService() = Robolectric.buildService(NormalModeService::class.java).create().startCommand(0, 1)
    private fun turnScreenOff() {
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        idle()
    }

    @Test fun focusNotificationIsPermanentAndCanEndIt() {
        Focus.start(app, prefs, saveList("a"), null)
        startService()
        val notification = focusNotification!!
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertNotNull("comes back if swiped away", notification.deleteIntent)
        val end = shadowOf(notification.actions.single().actionIntent).savedIntent
        assertTrue(end.getBooleanExtra(HomeActivity.EXTRA_END_FOCUS, false))
        assertFalse(shadowOf(notification.contentIntent).savedIntent.hasExtra(HomeActivity.EXTRA_END_FOCUS))
    }

    @Test fun endInNormalModeDoesNotInterrupt() {
        Focus.start(app, prefs, saveList("a"), Clock.now() + MINUTE)
        startService()
        passTime(MINUTE - 1000)
        assertNotNull(focusNotification)
        passTime(1000)
        assertNull(running)
        assertNull(focusNotification)
        assertNotNull(normalNotification)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun endInSimpleModeOpensTheHomeScreen() {
        prefs.unlocked = false
        Focus.start(app, prefs, saveList("a"), Clock.now() + MINUTE)
        val service = startService()
        passTime(MINUTE)
        assertTrue(shadowOf(app).nextStartedActivity.opens(HomeActivity::class.java))
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
    }

    @Test fun scheduledFocusStartsWithTheServiceRunning() {
        saveList("a", schedule(9, 10, 3))
        startService()
        assertNotNull(normalNotification)
        passTime(HOUR)
        assertEquals("a", running)
        assertNotNull(focusNotification)
    }

    @Test fun screenOffGoesBackToSimpleMode() {
        startService()
        turnScreenOff()
        assertFalse(prefs.unlocked)
        assertTrue(shadowOf(app).nextStartedActivity.opens(HomeActivity::class.java))
    }

    @Test fun screenOffDuringFocusOnlyChangesTheModeUnderneath() {
        Focus.start(app, prefs, saveList("a"), null)
        startService()
        turnScreenOff()
        assertFalse(prefs.unlocked)
        assertEquals("a", running)
        assertNotNull(focusNotification)
        assertNull(shadowOf(app).nextStartedActivity)
    }
}
