package com.modosimples.launcher.screens

import android.app.Activity
import android.app.TimePickerDialog
import com.modosimples.launcher.AdminActivity
import com.modosimples.launcher.AppTest
import com.modosimples.launcher.Clock
import com.modosimples.launcher.Focus
import com.modosimples.launcher.HomeActivity
import com.modosimples.launcher.R
import com.modosimples.launcher.SimpleScreenView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

/** Leaving simple mode, from the home screen and from the settings: for how long, and then the PIN. */
class ExitSimpleModeTest : AppTest() {

    @Before fun simpleMode() { prefs.unlocked = false }

    private fun holdLock(home: Activity) {
        home.root.all<SimpleScreenView>().single().actionButton.performLongClick()
        idle()
    }

    private fun choose(option: Int) {
        shadowOf(alert).clickOnItem(option)
        idle()
    }

    @Test fun homeAsksForTheTimeAndThenThePin() {
        val home = launch<HomeActivity>()
        holdLock(home.get())
        assertNull("the time comes first", home.get().pinRequest())
        choose(1)
        val request = home.get().pinRequest()!!
        assertFalse(prefs.unlocked)
        home.get().answer(request, Activity.RESULT_OK)
        assertTrue(prefs.unlocked)
        assertEquals(Clock.now() + 30 * MINUTE, prefs.normalUntil)

        home.pause().resume()
        passTime(30 * MINUTE)
        assertFalse(prefs.unlocked)
        assertEquals(string(R.string.exit_hold_desc), home.get().root.all<SimpleScreenView>().single().actionButton.contentDescription)
    }

    @Test fun cancelingThePinStaysInSimpleMode() {
        val home = launch<HomeActivity>().get()
        holdLock(home)
        choose(1)
        home.answer(home.pinRequest()!!, Activity.RESULT_CANCELED)
        assertFalse(prefs.unlocked)
        assertNull(prefs.normalUntil)
    }

    @Test fun settingsAskTheSame() {
        val settings = launch<AdminActivity>().get()
        settings.root.tap(R.string.exit_simple_mode)
        assertNull(settings.pinRequest())
        choose(0)
        settings.answer(settings.pinRequest()!!, Activity.RESULT_OK)
        assertTrue(prefs.unlocked)
        assertEquals(Clock.now() + 15 * MINUTE, prefs.normalUntil)
        val status = launch<AdminActivity>().get().root.texts()
        assertTrue(status.toString(), status.any { Focus.untilText(app, prefs.normalUntil) in it })
    }

    @Test fun lastOptionHasNoEnd() {
        val settings = launch<AdminActivity>().get()
        settings.root.tap(R.string.exit_simple_mode)
        choose(6)
        settings.answer(settings.pinRequest()!!, Activity.RESULT_OK)
        assertTrue(prefs.unlocked)
        assertNull(prefs.normalUntil)
    }

    @Test fun timeThatAlreadyPassedTodayMeansTomorrow() {
        val settings = launch<AdminActivity>().get()
        settings.root.tap(R.string.exit_simple_mode)
        choose(5)
        val picker = ShadowDialog.getLatestDialog() as TimePickerDialog
        picker.updateTime(7, 0)
        picker.getButton(TimePickerDialog.BUTTON_POSITIVE).performClick()
        idle()
        settings.answer(settings.pinRequest()!!, Activity.RESULT_OK)
        assertEquals(millis(WEDNESDAY.plusDays(1), 7), prefs.normalUntil)
    }
}
