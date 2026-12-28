package com.modosimples.launcher.screens

import android.app.Activity
import android.app.AlertDialog.BUTTON_NEGATIVE
import android.app.AlertDialog.BUTTON_POSITIVE
import android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS
import android.widget.Switch
import com.modosimples.launcher.AppTest
import com.modosimples.launcher.FocusActivity
import com.modosimples.launcher.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

/** Asking for the Do Not Disturb access when a list needs it, and the option of each list. */
class DndAccessTest : AppTest() {

    @Before fun withoutAccess() {
        allowDnd(false)
        saveList("a", name = "Study", dnd = true)
    }

    /** Taps the list for 30 minutes: focus mode waits for the answer about the access. */
    private fun start(): ActivityController<FocusActivity> = launch<FocusActivity>().also {
        it.get().root.tap("Study")
        shadowOf(alert).clickOnItem(1)
        idle()
        assertNull(running)
        it.get().actions()
    }

    /** Actions of the screens opened since the last call. */
    private fun Activity.actions() = generateSequence { shadowOf(this).nextStartedActivity }.mapNotNull { it.action }.toList()

    private fun ActivityController<*>.comeBack() {
        pause().resume()
        idle()
    }

    @Test fun startsAfterTheAccessIsGiven() {
        val screen = start()
        alert.press(BUTTON_POSITIVE)
        assertEquals(listOf(ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS), screen.get().actions())
        screen.comeBack()
        assertNull("came back without giving it", running)
        alert.press(BUTTON_POSITIVE)
        allowDnd(true)
        screen.comeBack()
        assertEquals("a", running)
        assertTrue(prefs.dndOn)
    }

    @Test fun startingWithoutItTurnsTheOptionOff() {
        start()
        alert.press(BUTTON_NEGATIVE)
        assertEquals("a", running)
        assertFalse(prefs.dndOn)
        assertFalse(find("a")!!.dnd)
    }

    @Test fun androidSettingsNeedThePinInSimpleMode() {
        prefs.unlocked = false
        val screen = start()
        alert.press(BUTTON_POSITIVE)
        val request = screen.get().pinRequest()!!
        assertFalse(ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS in screen.get().actions())
        screen.pause()
        shadowOf(screen.get()).receiveResult(request.intent, Activity.RESULT_OK, null) // Android delivers it before onResume
        screen.resume()
        idle()
        assertTrue(ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS in screen.get().actions())
        allowDnd(true)
        screen.comeBack()
        assertEquals("a", running)
    }

    @Test fun savingAScheduleAsksForItToo() {
        val editor = launchListEditor("a").get()
        editor.root.tap("+  " + string(R.string.focus_schedule_add))
        popup.tap(R.string.done)
        editor.root.tap(R.string.save)
        assertFalse(editor.isFinishing)
        alert.press(BUTTON_NEGATIVE)
        assertTrue(editor.isFinishing)
        assertFalse(find("a")!!.dnd)
        assertEquals(1, find("a")!!.schedules.size)
    }

    @Test fun optionIsOnInNewListsAndSurvivesRotation() {
        fun Activity.option() = root.all<Switch>().single()
        assertTrue(launchListEditor("new").get().option().isChecked)
        val editor = launchListEditor("a")
        editor.get().option().performClick()
        editor.recreate()
        assertFalse(editor.get().option().isChecked)
        editor.get().root.tap(R.string.save)
        assertFalse(find("a")!!.dnd)
    }
}
