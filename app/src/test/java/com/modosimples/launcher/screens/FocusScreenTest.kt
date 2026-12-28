package com.modosimples.launcher.screens

import android.app.Activity
import android.content.Intent
import android.view.View
import android.widget.Button
import android.widget.ImageView
import com.modosimples.launcher.AppTest
import com.modosimples.launcher.Clock
import com.modosimples.launcher.Focus
import com.modosimples.launcher.FocusActivity
import com.modosimples.launcher.FocusListActivity
import com.modosimples.launcher.HomeActivity
import com.modosimples.launcher.R
import com.modosimples.launcher.SimpleScreenView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

/** Screen with the focus lists, and focus mode on the home screen. */
class FocusScreenTest : AppTest() {

    private fun open(): Activity = launch<FocusActivity>().get()

    /** Taps the list and the option "30 min". */
    private fun Activity.startFor30Minutes(list: String) {
        root.tap(list)
        shadowOf(alert).clickOnItem(1)
        idle()
    }

    @Test fun startsForTheChosenTime() {
        saveList("a", name = "Study")
        open().startFor30Minutes("Study")
        assertEquals("a", running)
        assertEquals(Clock.now() + 30 * MINUTE, prefs.focusUntil)
    }

    @Test fun startingAsksForThePinOnlyWithAppsOutsideSimpleMode() {
        prefs.unlocked = false
        saveList("in", name = "Inside")
        saveList("out", name = "Outside", apps = listOf(ALLOWED, OUTSIDE))
        val screen = open()
        assertEquals("only one list has the lock", 1, views(screen.root).count { it.contentDescription == string(R.string.lock_legend) })
        screen.startFor30Minutes("Inside")
        assertNull(screen.pinRequest())
        assertEquals("in", running)
        Focus.stop(app, prefs)

        val again = open()
        again.startFor30Minutes("Outside")
        again.answer(again.pinRequest()!!, Activity.RESULT_CANCELED)
        assertNull(running)
        assertFalse(again.isFinishing)
        again.startFor30Minutes("Outside")
        again.answer(again.pinRequest()!!, Activity.RESULT_OK)
        assertEquals("out", running)
    }

    @Test fun simpleModeComingBackWithTheDialogOpenStillAsksForThePin() {
        saveList("out", name = "Outside", apps = listOf(OUTSIDE))
        val screen = open()
        prefs.unlocked = false
        screen.startFor30Minutes("Outside")
        assertNotNull(screen.pinRequest())
        assertNull(running)
    }

    @Test fun helpOpensByItselfOnlyTheFirstTime() {
        prefs.focusHelpSeen = false
        open()
        val help = ShadowDialog.getLatestDialog()
        assertTrue(help.isShowing)
        help.window!!.decorView.all<Button>().single().performClick()
        assertFalse(help.isShowing)

        ShadowDialog.reset()
        val screen = open()
        assertNull(ShadowDialog.getLatestDialog())
        screen.root.tapDescribed(string(R.string.focus_help))
        assertTrue(ShadowDialog.getLatestDialog().isShowing)
    }

    @Test fun editIsAnIconThatOpensTheList() {
        saveList("a", name = "Study")
        val screen = open()
        screen.openedScreens()
        val edit = views(screen.root).single { it.contentDescription == "Edit Study" }
        assertTrue(edit is ImageView)
        edit.performClick()
        val opened = screen.openedScreens().single()
        assertTrue(opened.opens(FocusListActivity::class.java))
        assertEquals("a", opened.getStringExtra(FocusListActivity.EXTRA_ID))
    }

    @Test fun homeOpensFocusModeWithoutThePin() {
        prefs.unlocked = false
        val home = launch<HomeActivity>().get()
        home.openedScreens()
        home.root.tapDescribed(string(R.string.focus_mode))
        assertTrue(home.openedScreens().single().opens(FocusActivity::class.java))
    }

    @Test fun homeShowsTheListUntilTheTimeIsUp() {
        prefs.unlocked = false
        Focus.start(app, prefs, saveList("a", name = "Study"), Clock.now() + MINUTE)
        val home = launch<HomeActivity>().get()
        fun title() = home.root.texts().any { it.startsWith("Focus: Study") }
        assertTrue(home.root.texts().toString(), title())
        passTime(MINUTE)
        assertNull(prefs.focusListId)
        assertFalse(title())
    }

    @Test fun notificationEndsFocusMode() {
        prefs.unlocked = false
        Focus.start(app, prefs, saveList("a"), null)
        launch<HomeActivity>().pause().newIntent(Intent().putExtra(HomeActivity.EXTRA_END_FOCUS, true)).resume()
        assertNull(running)
        assertFalse("still in simple mode", prefs.unlocked)
    }

    @Test fun homeButtonsHaveTheSameSize() {
        prefs.unlocked = false
        val screen = launch<HomeActivity>().get().root.all<SimpleScreenView>().single()
        val sizes = listOf<View>(screen.settingsButton, screen.actionButton, screen.focusButton).map { it.width to it.height }
        assertEquals(sizes.toString(), 1, sizes.toSet().size)
        assertTrue(sizes[0].first > 0)
    }
}
