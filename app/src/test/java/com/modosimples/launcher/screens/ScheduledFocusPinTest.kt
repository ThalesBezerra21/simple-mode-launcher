package com.modosimples.launcher.screens

import android.app.Activity
import android.app.AlertDialog.BUTTON_POSITIVE
import android.content.Intent
import android.widget.EditText
import com.modosimples.launcher.AdminActivity
import com.modosimples.launcher.AppTest
import com.modosimples.launcher.Focus
import com.modosimples.launcher.FocusActivity
import com.modosimples.launcher.FocusList
import com.modosimples.launcher.HomeActivity
import com.modosimples.launcher.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** Leaving a scheduled focus mode needs the PIN from every screen, even in normal mode. */
class ScheduledFocusPinTest : AppTest() {

    private lateinit var other: FocusList

    @Before fun startScheduled() {
        saveList("a", schedule(7, 10, 3), name = "Study")
        other = saveList("other", name = "Other")
        assertEquals("a", running)
    }

    /** The PIN was asked for, and canceling it keeps focus mode on. */
    private fun Activity.assertPinKeepsFocus() {
        val request = pinRequest()!!
        assertEquals("a", running)
        answer(request, Activity.RESULT_CANCELED)
        assertEquals("a", running)
    }

    @Test fun homeButton() {
        val home = launch<HomeActivity>().get()
        home.root.tapDescribed(string(R.string.focus_end))
        popup.tap(R.string.focus_end)
        home.assertPinKeepsFocus()
    }

    @Test fun notification() {
        fun end() = Intent().putExtra(HomeActivity.EXTRA_END_FOCUS, true)
        val home = launch<HomeActivity>()
        home.newIntent(end())
        home.get().assertPinKeepsFocus()
        home.newIntent(end())
        home.get().answer(home.get().pinRequest()!!, Activity.RESULT_OK)
        home.pause().resume()
        assertNull(running)

        Focus.start(app, prefs, other, null)
        home.newIntent(end())
        assertNull("not for a session started by hand", home.get().pinRequest())
        assertNull(running)
    }

    @Test fun focusScreen() {
        val screen = launch<FocusActivity>().get()
        screen.root.tap(R.string.focus_end)
        screen.assertPinKeepsFocus()
        screen.root.tap(R.string.focus_end)
        screen.answer(screen.pinRequest()!!, Activity.RESULT_OK)
        assertNull(running)
    }

    @Test fun startingAnotherList() {
        val screen = launch<FocusActivity>().get()
        screen.root.tap("Other")
        shadowOf(alert).clickOnItem(1)
        idle()
        screen.assertPinKeepsFocus()
    }

    @Test fun settings() {
        val settings = launch<AdminActivity>().get()
        settings.root.tap(R.string.change_pin)
        settings.assertPinKeepsFocus()
        settings.root.tap(R.string.focus_end)
        settings.answer(settings.pinRequest()!!, Activity.RESULT_OK)
        assertNull(running)
    }

    @Test fun turningOnSimpleModeKeepsItRunning() {
        launch<AdminActivity>().get().root.tap(R.string.activate_now)
        assertFalse(prefs.unlocked)
        assertEquals("a", running)
    }

    @Test fun editingOrDeletingTheList() {
        launchListEditor("a").get().let {
            it.onBackPressed()
            assertNull("nothing changed", it.pinRequest())
            assertTrue(it.isFinishing)
        }
        launchListEditor("a").get().let {
            it.root.all<EditText>().single().setText("New name")
            it.root.tap(R.string.save)
            assertNotNull(it.pinRequest())
            assertEquals("Study", find("a")!!.name)
        }
        launchListEditor("a").get().let {
            it.root.tap(R.string.delete)
            alert.press(BUTTON_POSITIVE)
            val request = it.pinRequest()!!
            assertEquals("a", running)
            it.answer(request, Activity.RESULT_OK)
            assertNull(running)
            assertNull(find("a"))
        }
    }
}
