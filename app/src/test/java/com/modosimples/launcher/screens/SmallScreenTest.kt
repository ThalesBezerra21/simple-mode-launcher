package com.modosimples.launcher.screens

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.widget.TextClock
import android.widget.TextView
import com.modosimples.launcher.AdminActivity
import com.modosimples.launcher.AppearanceActivity
import com.modosimples.launcher.Focus
import com.modosimples.launcher.FocusActivity
import com.modosimples.launcher.HomeActivity
import com.modosimples.launcher.Theme
import com.modosimples.launcher.UsageActivity
import com.modosimples.launcher.UsagePhone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

/** Every main screen on a small phone, with large text and a language of long words. */
@Config(qualifiers = "ru-w320dp-h640dp-xhdpi", fontScale = 1.3f)
class SmallScreenTest : UsagePhone() {

    /** Draws the screen (it fails if the drawing code does) and checks that every text has room. */
    private fun assertDraws(screen: Activity) {
        val root = screen.root
        assertTrue(root.width > 0 && root.height > 0)
        root.draw(Canvas(Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)))
        val squeezed = root.all<TextView>().filter { it.isShown && it.text.isNotBlank() && (it.width == 0 || it.height == 0) }
        assertEquals(emptyList<String>(), squeezed.map { it.text.toString() })
    }

    @Test fun screensDrawInBothThemes() {
        installNamed("chat", "A chat app with a really long name")
        use(8 * 60, "chat" to 20, "gone" to 6)
        saveDay(1, "chat" to 50)
        historyReadUntil(WEDNESDAY)
        val list = saveList("a", schedule(22, 23, 1, 3, 5), name = "A list with a really long name")
        for (theme in listOf(Theme.MODE_DARK, Theme.MODE_LIGHT)) {
            prefs.themeMode = theme
            Focus.stop(app, prefs)
            assertDraws(launch<FocusActivity>().get())
            assertDraws(launchListEditor("a").get())
            assertDraws(launch<AppearanceActivity>(Intent()).get())
            assertDraws(launch<AdminActivity>().get())
            assertDraws(launch<UsageActivity>().get().also { waitUntil("usage read") { "…" !in it.root.texts() } })
            Focus.start(app, prefs, list, null)
            assertDraws(launch<HomeActivity>().get())
            assertDraws(launch<AdminActivity>().get()) // the summary is about the focus list
        }
    }

    @Test @Config(qualifiers = "en-rGB-w320dp-h640dp-xxhdpi") fun clockFitsInOneLine() {
        val clock = launch<HomeActivity>().get().root.all<TextClock>().first()
        assertEquals(1, clock.lineCount)
        assertTrue(clock.paint.measureText("20:08") <= clock.width)
    }
}
