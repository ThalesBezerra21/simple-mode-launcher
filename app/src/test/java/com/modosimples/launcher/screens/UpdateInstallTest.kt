package com.modosimples.launcher.screens

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.os.SystemClock
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import com.modosimples.launcher.HomeActivity
import com.modosimples.launcher.R
import com.modosimples.launcher.UpdateActivity
import com.modosimples.launcher.Updates
import com.modosimples.launcher.UsageGuardService
import com.modosimples.launcher.UsagePhone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/**
 * Installing an update in simple mode. After the confirmation, a system app (Play Protect or the
 * manufacturer's) may check the update on a screen of its own.
 */
class UpdateInstallTest : UsagePhone() {

    private val installer get() = app.packageManager.packageInstaller

    @Before fun findUpdate() {
        prefs.unlocked = false
        // The simulated installer answers right away; here only [report] does.
        shadowOf(app).registeredReceivers.map { it.broadcastReceiver }.filterIsInstance<Updates.InstallReceiver>()
            .forEach { app.unregisterReceiver(it) }
        installSystemApp(CHECKER)
        checksInstalls(CHECKER)
        installSystemApp(OTHER_STORE)
        app.getSharedPreferences("updates", 0).edit().putString("version", "99.0.0").putString("apk_url", "https://example.com/a.apk").commit()
        Updates.apkFile(app).apply { parentFile!!.mkdirs(); writeText("apk") }
    }

    @After fun stopInstalling() {
        Updates.cancel(app)
        setState(Updates.State.Idle)
    }

    /** Puts the download at a given point, without the network. */
    private fun setState(state: Updates.State) {
        Updates::class.java.getDeclaredMethod("setState", Updates.State::class.java).apply { isAccessible = true }.invoke(Updates, state)
        idle()
    }

    /** System app with an icon in the drawer: blocked in simple mode unless it's chosen. */
    private fun installSystemApp(pkg: String) {
        val launcher = ComponentName(pkg, "$pkg.Main")
        shadowOf(app.packageManager).run {
            installPackage(PackageInfo().apply {
                packageName = pkg
                applicationInfo = ApplicationInfo().apply { packageName = pkg; flags = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_INSTALLED }
            })
            addActivityIfNotPresent(launcher)
            addIntentFilterForActivity(launcher, IntentFilter(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                addCategory(Intent.CATEGORY_INFO)
            })
        }
    }

    private fun checksInstalls(pkg: String) {
        val receiver = ComponentName(pkg, "$pkg.Check")
        shadowOf(app.packageManager).run {
            addReceiverIfNotPresent(receiver)
            addIntentFilterForReceiver(receiver, IntentFilter(Intent.ACTION_PACKAGE_NEEDS_VERIFICATION).apply {
                addDataType("application/vnd.android.package-archive")
            })
        }
    }

    /** What Android tells the app about the current install. */
    private fun report(
        status: Int,
        session: Int = installer.mySessions.lastOrNull()?.sessionId ?: -1,
        confirmIn: String = "com.android.packageinstaller",
    ) {
        Updates.InstallReceiver().onReceive(app, Intent().putExtra(PackageInstaller.EXTRA_STATUS, status)
            .putExtra(PackageInstaller.EXTRA_SESSION_ID, session)
            .putExtra(Intent.EXTRA_INTENT, Intent("confirm").setPackage(confirmIn)))
        idle()
    }

    /** Installs up to the confirmation of Android. */
    private fun install() {
        val before = installer.mySessions.map { it.sessionId }
        Updates.install(app)
        waitUntil("session created") { installer.mySessions.any { it.sessionId !in before } }
        report(PackageInstaller.STATUS_PENDING_USER_ACTION)
        shadowOf(app).clearNextStartedActivities()
    }

    /** Whether the protection goes back to the simple screen when [pkg] opens. */
    private fun isClosed(pkg: String): Boolean {
        shadowOf(app).clearNextStartedActivities()
        SystemClock.setCurrentTimeMillis(SystemClock.elapsedRealtime() + 1000) // it waits between two returns to the simple screen
        open(pkg, 21 * 60, plusMs = -100)
        val guard = Robolectric.buildService(UsageGuardService::class.java).create().startCommand(0, 1)
        idle()
        guard.destroy()
        return generateSequence { shadowOf(app).nextStartedActivity }.any { it.opens(HomeActivity::class.java) }
    }

    private val Activity.button get() = root.all<Button>().first()

    @Test fun systemAppCanCheckTheUpdate() {
        assertTrue("it isn't in simple mode", isClosed(CHECKER))
        install()
        assertFalse(isClosed(CHECKER))
        assertTrue("only what Android needs to install", isClosed(OTHER_STORE))
    }

    @Test fun theAppThatAsksForTheConfirmationCanOpen() {
        install()
        report(PackageInstaller.STATUS_PENDING_USER_ACTION, confirmIn = OTHER_STORE)
        assertFalse(isClosed(OTHER_STORE))
    }

    @Test fun installCanceledWhileTheFileIsCopiedNeverReachesAndroid() {
        Updates.install(app)
        Updates.cancel(app)
        waitUntil("copy ended") { Thread.getAllStackTraces().keys.none { it.name == "update-install" } }
        idle()
        assertTrue(installer.mySessions.isEmpty())
        assertEquals(Updates.State.Idle, Updates.state)
    }

    @Test fun checkerIsBlockedAgainWhenTheInstallEnds() {
        install()
        report(PackageInstaller.STATUS_FAILURE_ABORTED)
        assertTrue(isClosed(CHECKER))
    }

    @Test fun checkerIsBlockedAgainAfterTenMinutesWithoutAnAnswer() {
        install()
        SystemClock.setCurrentTimeMillis(SystemClock.elapsedRealtime() + 9 * MINUTE)
        assertFalse(isClosed(CHECKER))
        SystemClock.setCurrentTimeMillis(SystemClock.elapsedRealtime() + MINUTE)
        assertTrue(isClosed(CHECKER))
    }

    @Test fun installWithoutAnAnswerCanBeCanceledAndTriedAgain() {
        install()
        val screen = launch<UpdateActivity>().get()
        assertTrue(string(R.string.update_installing) in screen.root.texts())
        assertTrue("the button isn't stuck", screen.button.isEnabled)
        screen.button.performClick()
        idle()
        assertEquals(Updates.State.Idle, Updates.state)
        assertTrue("nothing left waiting in Android", installer.mySessions.isEmpty())
        assertTrue(isClosed(CHECKER))

        install()
        assertEquals(Updates.State.Installing, Updates.state)
    }

    @Test fun lateAnswerOfACanceledInstallIsIgnored() {
        install()
        val old = installer.mySessions.single().sessionId
        Updates.cancel(app)
        install()
        report(PackageInstaller.STATUS_FAILURE, session = old)
        assertEquals(Updates.State.Installing, Updates.state)
        report(PackageInstaller.STATUS_FAILURE)
        assertTrue(Updates.state is Updates.State.Failed)
    }

    @Test fun barFollowsTheDownload() {
        val screen = launch<UpdateActivity>().get()
        val bar = screen.root.all<ProgressBar>().single()
        assertEquals("nothing is downloading yet", View.GONE, bar.visibility)

        setState(Updates.State.Downloading(0, 8_000_000))
        assertEquals(View.VISIBLE, bar.visibility)
        assertFalse(bar.isIndeterminate)
        assertEquals(0, bar.progress)
        setState(Updates.State.Downloading(2_000_000, 8_000_000))
        assertEquals(25, bar.progress * 100 / bar.max)
        assertTrue(string(R.string.update_downloading, 25) in screen.root.texts())

        setState(Updates.State.Installing)
        assertEquals("the download ended", View.GONE, bar.visibility)
        setState(Updates.State.Downloading(0, 8_000_000))
        setState(Updates.State.Failed(Updates.Failure.NETWORK))
        assertEquals("the download failed", View.GONE, bar.visibility)
    }

    @Test fun barOfADownloadOfUnknownSizeShowsNoProgress() {
        val screen = launch<UpdateActivity>().get()
        setState(Updates.State.Downloading(2_000_000, 0))
        assertTrue(screen.root.all<ProgressBar>().single().isIndeterminate)
    }

    private companion object {
        const val CHECKER = "install.checker"
        const val OTHER_STORE = "other.store"
    }
}
