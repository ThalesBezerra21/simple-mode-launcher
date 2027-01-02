package com.modosimples.launcher.rules

import android.app.admin.DevicePolicyManager
import android.content.Intent
import com.modosimples.launcher.AdminReceiver
import com.modosimples.launcher.AppTest
import com.modosimples.launcher.Focus
import com.modosimples.launcher.Guard
import com.modosimples.launcher.Kiosk
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** The Play Store and the Google app open from the allowed apps, without being on the simple screen. */
class GoogleAppsTest : AppTest() {

    private val googleApps = listOf("com.android.vending", "com.google.android.googlequicksearchbox")

    @Test fun openInSimpleModeAndInFocusMode() {
        prefs.unlocked = false
        googleApps.forEach { assertTrue(it, Guard.isAllowed(app, it, prefs)) }
        Focus.start(app, prefs, saveList("a"), null)
        googleApps.forEach { assertTrue(it, Guard.isAllowed(app, it, prefs)) }
        assertFalse(Guard.isAllowed(app, OUTSIDE, prefs))
    }

    @Test fun openWithFullLock() {
        prefs.unlocked = false
        val policy = app.getSystemService(DevicePolicyManager::class.java)
        shadowOf(policy).setDeviceOwner(AdminReceiver.component(app))
        try {
            Kiosk.allowExternal(app, prefs, Intent("nothing.answers"))
            googleApps.forEach { assertTrue(it, policy.isLockTaskPermitted(it)) }
            assertTrue(policy.isLockTaskPermitted(ALLOWED))
            assertFalse(policy.isLockTaskPermitted(OUTSIDE))
        } finally {
            Kiosk.removeOwner(app)
        }
    }
}
