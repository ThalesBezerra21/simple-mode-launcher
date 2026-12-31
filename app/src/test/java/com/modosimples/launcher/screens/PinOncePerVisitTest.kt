package com.modosimples.launcher.screens

import android.app.Activity
import android.content.IntentFilter
import android.provider.Settings
import android.widget.Button
import com.modosimples.launcher.AdminActivity
import com.modosimples.launcher.AppTest
import com.modosimples.launcher.Guard
import com.modosimples.launcher.R
import com.modosimples.launcher.UpdateActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

/** In simple mode the settings and the update screen ask for the PIN once per visit. */
class PinOncePerVisitTest : AppTest() {

    @Before fun simpleModeWithAnUpdate() {
        prefs.unlocked = false
        app.getSharedPreferences("updates", 0).edit()
            .putString("version", "99.0.0").putString("apk_url", "https://example.com/a.apk").commit()
    }

    private fun Activity.tapAutoLock() = root.tap(R.string.autolock)

    @Test fun settingsChangeOnlyAfterThePin() {
        val before = prefs.autoLockOnScreenOff
        val settings = launch<AdminActivity>().get()
        settings.tapAutoLock()
        val request = settings.pinRequest()!!
        assertEquals("waits for the PIN", before, prefs.autoLockOnScreenOff)
        settings.answer(request, Activity.RESULT_OK)
        assertEquals(!before, prefs.autoLockOnScreenOff)

        settings.tapAutoLock()
        assertNull("the PIN was already entered in this visit", settings.pinRequest())
        assertEquals(before, prefs.autoLockOnScreenOff)

        launch<AdminActivity>().get().let {
            it.tapAutoLock()
            assertNotNull("another visit asks again", it.pinRequest())
        }
    }

    @Test fun cancelingThePinChangesNothing() {
        val before = prefs.autoLockOnScreenOff
        val settings = launch<AdminActivity>().get()
        settings.tapAutoLock()
        settings.answer(settings.pinRequest()!!, Activity.RESULT_CANCELED)
        assertEquals(before, prefs.autoLockOnScreenOff)
        settings.tapAutoLock()
        assertNotNull("still asks", settings.pinRequest())
    }

    @Test fun normalModeDoesNotAsk() {
        prefs.unlocked = true
        val before = prefs.autoLockOnScreenOff
        val settings = launch<AdminActivity>().get()
        settings.tapAutoLock()
        assertNull(settings.pinRequest())
        assertEquals(!before, prefs.autoLockOnScreenOff)
    }

    /** Android gives the result of the PIN before onResume, which closes the outside screens again. */
    @Test fun outsideScreenStaysAllowedAfterThePin() {
        install(ANDROID_SETTINGS, "Android settings", IntentFilter(Settings.ACTION_HOME_SETTINGS))
        val settings = launch<AdminActivity>()
        settings.get().root.tap(R.string.default_launcher)
        val request = settings.get().pinRequest()!!
        assertFalse(Guard.isAllowed(app, ANDROID_SETTINGS, prefs))
        settings.pause()
        shadowOf(settings.get()).receiveResult(request.intent, Activity.RESULT_OK, null)
        settings.resume()
        idle()
        assertEquals(Settings.ACTION_HOME_SETTINGS, shadowOf(settings.get()).nextStartedActivity.action)
        assertTrue("the protection would close it", Guard.isAllowed(app, ANDROID_SETTINGS, prefs))

        settings.pause().resume()
        assertFalse("only until coming back", Guard.isAllowed(app, ANDROID_SETTINGS, prefs))
    }

    @Test fun nothingRunsOnAScreenThatIsGone() {
        val before = prefs.autoLockOnScreenOff
        val settings = launch<AdminActivity>()
        settings.get().tapAutoLock()
        val request = settings.get().pinRequest()!!
        settings.pause()
        shadowOf(settings.get()).receiveResult(request.intent, Activity.RESULT_OK, null)
        settings.stop().destroy()
        idle()
        assertEquals(before, prefs.autoLockOnScreenOff)
    }

    private val Activity.download: Button get() = root.all<Button>().first()
    private fun Activity.tapDownload() { download.performClick(); idle() }
    private val Activity.showsLock: Boolean get() = download.compoundDrawablesRelative.any { it != null }
    /** Android doesn't let the app install yet: the update starts by explaining that. */
    private val started: Boolean get() = ShadowDialog.getLatestDialog() != null

    @Test fun updateStartsOnlyAfterThePin() {
        val screen = launch<UpdateActivity>().get()
        assertTrue(screen.showsLock)
        screen.tapDownload()
        screen.answer(screen.pinRequest()!!, Activity.RESULT_CANCELED)
        assertFalse(started)
        assertTrue(screen.showsLock)

        screen.tapDownload()
        val request = screen.pinRequest()!!
        assertFalse(started)
        screen.answer(request, Activity.RESULT_OK)
        assertTrue(started)
        assertFalse("the button isn't marked as locked anymore", screen.showsLock)
    }

    @Test fun updateDoesNotAskAgainForThePinEnteredInTheSettings() {
        val settings = launch<AdminActivity>().get()
        settings.tapAutoLock()
        settings.answer(settings.pinRequest()!!, Activity.RESULT_OK)
        settings.openedScreens()
        settings.root.tap(R.string.update_available)
        val opened = settings.openedScreens().single { it.opens(UpdateActivity::class.java) }

        val screen = launch<UpdateActivity>(opened).get()
        assertFalse(screen.showsLock)
        screen.tapDownload()
        assertNull(screen.pinRequest())
        assertTrue(started)
    }

    private companion object {
        const val ANDROID_SETTINGS = "android.settings.app"
    }
}
