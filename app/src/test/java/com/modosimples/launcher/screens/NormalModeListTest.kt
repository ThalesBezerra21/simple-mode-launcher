package com.modosimples.launcher.screens

import android.app.Activity
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.ColorDrawable
import android.widget.ImageView
import com.modosimples.launcher.AppTest
import com.modosimples.launcher.Apps
import com.modosimples.launcher.HomeActivity
import com.modosimples.launcher.Icons
import com.modosimples.launcher.Pager
import com.modosimples.launcher.R
import com.modosimples.launcher.SimpleScreenView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** From simple mode to normal mode without freezing the screen. */
class NormalModeListTest : AppTest() {

    private val Activity.screen get() = root.all<SimpleScreenView>().single()
    private val Activity.pager get() = root.all<Pager>().single()

    private fun installMany() = repeat(APPS) { install("app$it", "App %03d".format(it)) }

    private fun Activity.iconOf(label: String): ColorDrawable? =
        views(pager).first { it.contentDescription == label }.all<ImageView>().single().drawable as ColorDrawable?

    /** No icon is read until the count is down; gives up after a while, so waiting for them fails instead of hanging. */
    private fun holdIcons() = CountDownLatch(1).also { held ->
        repeat(2) { Icons.pool.execute { held.await(5, TimeUnit.SECONDS); held.countDown() } }
    }

    @Test fun listDoesNotWaitForTheIcons() {
        installMany()
        val held = holdIcons()
        val home = launch<HomeActivity>().get()
        assertEquals("the icons are still being read", 1L, held.count)
        held.countDown()
        assertTrue("App 000" in home.root.texts())
    }

    @Test fun iconsReadLaterShowUp() {
        installMany()
        val held = holdIcons()
        val home = launch<HomeActivity>().get()
        held.countDown()
        waitUntil("icon read") { home.iconOf("App 000")?.color == iconColor("app0") }
        waitUntil("last icon read") { home.iconOf("App 149")?.color == iconColor("app149") }
    }

    @Test fun pagesAfterTheFirstAreBuiltLater() {
        installMany()
        val home = launch<HomeActivity>().get()
        home.screen.searchBox.setText("app 0")
        assertEquals(1, home.pager.pageCount)
        idle()
        assertTrue("${home.pager.pageCount} pages", home.pager.pageCount > 2)
        val labels = views(home.pager).mapNotNull { it.contentDescription?.toString() }
        assertEquals((0 until 100).map { "App %03d".format(it) }, labels)
    }

    @Test fun listIsReadWhileTheTimeAndThePinAreChosen() {
        installMany()
        prefs.unlocked = false
        val home = launch<HomeActivity>().get()
        val cached = Apps::class.java.getDeclaredField("cached").apply { isAccessible = true }
        home.screen.actionButton.performLongClick()
        // Without moving the clock: the regular early read only starts 3 seconds after the screen shows up.
        repeat(500) { if (cached.get(Apps) == null) Thread.sleep(10) }
        assertNotNull(cached.get(Apps))
    }

    @Test fun simpleScreenIsHiddenWhileTheOtherLauncherOpens() {
        install("other.launcher", "Other", IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT)
        })
        prefs.normalLauncher = "other.launcher/other.launcher.Main"
        prefs.unlocked = false
        val home = launch<HomeActivity>()
        fun clockShown() = home.get().root.texts().isNotEmpty()
        assertTrue(clockShown())
        home.pause()
        prefs.unlocked = true
        home.resume()
        idle()
        assertEquals("other.launcher", shadowOf(home.get()).nextStartedActivity.component?.packageName)
        assertFalse(clockShown())
        home.pause()
        prefs.unlocked = false
        home.resume()
        idle()
        assertTrue("back in simple mode", clockShown())
        assertEquals(string(R.string.exit_hold_desc), home.get().screen.actionButton.contentDescription)
    }

    private companion object { const val APPS = 150 }
}
