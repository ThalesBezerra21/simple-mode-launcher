package com.modosimples.launcher.screens

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.modosimples.launcher.AppTest
import com.modosimples.launcher.AppearanceActivity
import com.modosimples.launcher.Focus
import com.modosimples.launcher.FocusActivity
import com.modosimples.launcher.Fonts
import com.modosimples.launcher.HomeActivity
import com.modosimples.launcher.IconPacks
import com.modosimples.launcher.Look
import com.modosimples.launcher.LookPart
import com.modosimples.launcher.Palette
import com.modosimples.launcher.R
import com.modosimples.launcher.SimpleScreenView
import com.modosimples.launcher.Theme
import com.modosimples.launcher.ThemedActivity
import com.modosimples.launcher.WallpaperSwatch
import com.modosimples.launcher.photo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowActivity
import java.io.File

/** Appearance screen, for the default look and for the look of one focus list. */
class AppearanceTest : AppTest() {

    private val photos: List<String> get() = File(app.filesDir, "focus_wallpapers").list().orEmpty().toList()
    private val small get() = string(R.string.size_small)
    private val peach get() = string(R.string.wp_peach)
    private val useDefault get() = string(R.string.look_use_default)

    @Before fun createList() { saveList("a") }

    /** Appearance screen opened by the list [editor], as the user does. */
    private inner class ListLook(val editor: Activity) {
        private val request: ShadowActivity.IntentForResult
        val controller: ActivityController<AppearanceActivity>
        val screen: Activity get() = controller.get()

        init {
            editor.openedScreens()
            editor.root.tap(R.string.appearance)
            request = generateSequence { shadowOf(editor).nextStartedActivityForResult }.last()
            controller = launch(request.intent)
        }

        fun backToTheEditor() {
            screen.finish()
            val result = shadowOf(screen).resultIntent
            controller.pause().stop().destroy()
            editor.answer(request, Activity.RESULT_OK, result)
        }
    }

    private val Activity.palette: Palette
        get() = ThemedActivity::class.java.getDeclaredField("palette").apply { isAccessible = true }.get(this) as Palette

    private val Activity.shownWallpaper: String?
        get() = SimpleScreenView::class.java.getDeclaredField("wallpaperKey").apply { isAccessible = true }
            .get(root.all<SimpleScreenView>().single()) as String?

    @Test fun listCanChangeAndUndoEachPart() {
        fun default() = listOf(prefs.wallpaper, prefs.iconSize, prefs.tileStyle, prefs.showLabels, prefs.allowedApps)
        prefs.tileStyle = 0
        val before = default()
        val editor = launchListEditor("a").get()
        val look = ListLook(editor)
        val content = look.screen.root
        for (option in listOf(peach, small, string(R.string.style_glass), string(R.string.hide))) content.tapDescribed(option)
        assertEquals(4, content.texts().count { it == useDefault })
        content.tap(useDefault) // the first one is the background
        assertEquals(3, content.texts().count { it == useDefault })

        look.backToTheEditor()
        assertTrue(editor.root.texts().contains(string(R.string.look_custom)))
        editor.root.tap(R.string.save)
        assertEquals(mapOf(LookPart.ICON_SIZE to "0", LookPart.TILE_STYLE to "1", LookPart.SHOW_LABELS to "false"), find("a")!!.look)
        assertEquals("the default look doesn't change", before, default())
    }

    @Test fun leavingTheListWithoutSavingChangesNothing() {
        val editor = launchListEditor("a").get()
        ListLook(editor).run {
            screen.root.tapDescribed(small)
            backToTheEditor()
        }
        editor.finish()
        assertTrue(find("a")!!.look.isEmpty())
    }

    @Test fun rotationKeepsWhatWasNotSaved() {
        val editor = launchListEditor("a")
        ListLook(editor.get()).run {
            screen.root.tapDescribed(small)
            controller.recreate()
            assertTrue(useDefault in screen.root.texts())
            backToTheEditor()
        }
        editor.recreate()
        editor.get().root.tap(R.string.save)
        assertEquals("0", find("a")!!.look[LookPart.ICON_SIZE])
    }

    @Test fun homeUsesTheListLookOnlyDuringFocus() {
        prefs.unlocked = false
        prefs.wallpaper = "preset:2"
        val list = saveList("a", look = mapOf(LookPart.WALLPAPER to "preset:7", LookPart.ICON_SIZE to "0"))
        val home = launch<HomeActivity>()
        assertEquals("preset:2", home.get().shownWallpaper)
        home.pause()
        Focus.start(app, prefs, list, null)
        home.resume()
        assertEquals("preset:7", home.get().shownWallpaper)
        assertEquals(0, prefs.activeLook.iconSize)
        home.pause()
        Focus.stop(app, prefs)
        home.resume()
        assertEquals("preset:2", home.get().shownWallpaper)
    }

    @Test fun listPhotoIsItsOwnAndDeletedWhenReplacedOrDiscarded() {
        fun choosePhoto(editor: Activity, color: Int) {
            val look = ListLook(editor)
            val before = photos.size
            look.screen.openedScreens()
            look.screen.root.tapDescribed(string(R.string.choose_photo))
            val gallery = generateSequence { shadowOf(look.screen).nextStartedActivityForResult }.last()
            look.screen.answer(gallery, Activity.RESULT_OK, Intent().setData(photo(app, color)))
            waitUntil("photo saved") { photos.size > before && useDefault in look.screen.root.texts() }
            look.backToTheEditor()
        }
        fun edit(id: String, color: Int, save: Boolean) {
            val editor = launchListEditor(id)
            choosePhoto(editor.get(), color)
            if (save) editor.get().root.tap(R.string.save) else editor.get().finish()
            editor.pause().stop().destroy()
        }
        edit("a", Color.RED, save = true)
        assertEquals(listOf(find("a")!!.look[LookPart.WALLPAPER]), photos.map { "photo:$it" })
        assertFalse("not the default photo", File(app.filesDir, "wallpaper.jpg").exists())
        edit("a", Color.BLUE, save = true)
        assertEquals("only the new one", listOf(find("a")!!.look[LookPart.WALLPAPER]), photos.map { "photo:$it" })
        edit("new", Color.GREEN, save = false)
        assertEquals("the discarded one is gone", 1, photos.size)
    }

    @Test fun defaultLookStillWorks() {
        assertTrue(Look.saveWallpaper(app, photo(app, Color.MAGENTA)))
        prefs.wallpaper = "image"
        val screen = launch<AppearanceActivity>().get()
        assertFalse(useDefault in screen.root.texts())
        val swatches = screen.root.all<WallpaperSwatch>()
        assertEquals("the presets, the phone's own and the photo", Look.PRESETS.size + 2, swatches.size)
        swatches.last().performClick()
        assertEquals("preset:${Look.PRESETS.size - 1}", prefs.wallpaper)
        screen.root.tapDescribed(small)
        assertEquals(0, prefs.iconSize)
        screen.finish()
        assertNull(shadowOf(screen).resultIntent)
    }

    // ---------- Fonts ----------

    /** The two font rows: the one of the app names and the one of the whole app. */
    private val Activity.fontRows: List<HorizontalScrollView>
        get() = root.all<HorizontalScrollView>().filter { row -> row.texts().count { it == "Aa" } == Fonts.ALL.size }

    /** The screen that takes the place of this one after [change], as Android opens it. */
    private fun Activity.replacedAfter(change: () -> Unit): Activity {
        openedScreens()
        change()
        assertTrue("the old one closes", isFinishing)
        return launch<AppearanceActivity>(openedScreens().single { it.opens(AppearanceActivity::class.java) }).get()
    }

    private fun top(view: View) = IntArray(2).also { view.getLocationOnScreen(it) }[1]

    /** How each text of the screen is written. */
    private val Activity.writing: List<List<Any?>>
        get() = root.all<TextView>().map { listOf(it.text.toString(), it.typeface, it.paint.isFakeBoldText) }

    private val Activity.surprise: Switch
        get() = root.all<Switch>().first { it.text.toString() == string(R.string.daily_shuffle) }

    private val Activity.chosenFonts: List<String>
        get() = fontRows.map { row ->
            views(row).mapNotNull { it.contentDescription?.toString() }.single { it.endsWith(string(R.string.selected)) }
        }

    @Test fun choosingTheAppFontShowsItInEveryText() {
        var screen: Activity = launch<AppearanceActivity>().get()
        // Back to the default at the end: nothing of the previous font may stay.
        for (font in Fonts.ALL.drop(1) + Fonts.ALL[0]) {
            screen = screen.replacedAfter { screen.fontRows[1].tapDescribed(string(font.name)) }
            assertEquals(font.id, prefs.appFont)
            assertTrue("chosen: ${screen.chosenFonts}", screen.chosenFonts[1].startsWith(string(font.name)))
            assertEquals("${font.id}: same as opening the screen", launch<AppearanceActivity>().get().writing, screen.writing)
        }
    }

    @Test fun choosingTheAppFontKeepsEverythingInPlace() {
        var screen: Activity = launch<AppearanceActivity>().get()
        fun scroll() = screen.root.all<ScrollView>().single()
        fun rows() = screen.root.all<HorizontalScrollView>()
        // At the bottom of the screen, not of the page: there the scroll has no room to follow.
        scroll().scrollTo(0, screen.fontRows[1].bottom - scroll().height)
        rows().forEachIndexed { i, row -> row.scrollTo(20 + i, 0) }
        idle()
        val top = top(screen.fontRows[1])
        val sides = rows().map { it.scrollX }
        for (font in listOf("cursive", "legible", "mono", Fonts.DEFAULT)) {
            screen = screen.replacedAfter { screen.fontRows[1].tapDescribed(string(Fonts.get(font).name)) }
            assertEquals(font, top, top(screen.fontRows[1]))
            assertEquals(font, sides, rows().map { it.scrollX })
        }
    }

    @Test fun secondTapBeforeTheNewScreenDoesNotOpenAnother() {
        val screen = launch<AppearanceActivity>().get()
        screen.replacedAfter {
            for (font in listOf("cursive", "mono")) screen.fontRows[1].tapDescribed(string(Fonts.get(font).name))
        }
        assertEquals("mono", prefs.appFont)
    }

    @Test fun choosingTheFontOfTheNamesKeepsTheScreen() {
        val screen = launch<AppearanceActivity>().get()
        fun options() = screen.root.all<View>() - screen.root.all<SimpleScreenView>().flatMap { views(it) }.toSet()
        val before = options()
        for (font in Fonts.ALL.drop(1) + Fonts.ALL[0]) {
            screen.fontRows[0].tapDescribed(string(font.name))
            assertEquals(font.id, prefs.labelFont)
            assertTrue("${font.id} keeps every view", before == options())
            assertTrue("chosen: ${screen.chosenFonts}", screen.chosenFonts[0].startsWith(string(font.name)))
            assertFalse(screen.isFinishing)
            assertEquals("${font.id}: same as opening the screen again", launch<AppearanceActivity>().get().writing, screen.writing)
        }
    }

    @Test fun listCanChangeAndUndoTheFontOfTheNames() {
        val editor = launchListEditor("a").get()
        ListLook(editor).run {
            screen.root.tapDescribed(string(R.string.font_serif))
            screen.root.tap(useDefault)
            assertFalse(useDefault in screen.root.texts())
            screen.root.tapDescribed(string(R.string.font_mono))
            assertTrue(useDefault in screen.root.texts())
            backToTheEditor()
        }
        editor.root.tap(R.string.save)
        assertEquals(mapOf(LookPart.LABEL_FONT to "mono"), find("a")!!.look)
        assertEquals("the default look doesn't change", Fonts.DEFAULT, prefs.labelFont)
    }

    @Test fun surpriseOfTheDayShowsWhatWasDrawn() {
        prefs.themeMode = Theme.MODE_WALLPAPER
        val old = launch<AppearanceActivity>().get()
        old.root.all<ScrollView>().single().scrollTo(0, 30)
        val before = listOf(prefs.wallpaper, prefs.appFont)
        val screen = old.replacedAfter {
            old.surprise.performClick()
            // The simulated time follows the animations: runs step by step up to the new screen.
            val start = SystemClock.uptimeMillis()
            while (!old.isFinishing) shadowOf(Looper.getMainLooper()).runOneTask()
            assertTrue("the switch slides first", SystemClock.uptimeMillis() - start >= 250)
        }

        assertTrue(prefs.dailyShuffle)
        assertTrue("drew something else", before.zip(listOf(prefs.wallpaper, prefs.appFont)).all { (a, b) -> a != b })
        assertEquals("same position", 30, screen.root.all<ScrollView>().single().scrollY)
        assertEquals(prefs.wallpaper, screen.shownWallpaper)
        assertEquals(Theme.refresh(app, prefs), screen.palette)
        for (chosen in screen.chosenFonts) assertTrue(chosen, chosen.startsWith(string(Fonts.get(prefs.appFont).name)))
        assertEquals("same as opening the screen again", launch<AppearanceActivity>().get().writing, screen.writing)
    }

    @Test fun surpriseOfTheDayWaitsForTheIconsButNotForever() {
        fun loading(pkg: String?) = IconPacks::class.java.getDeclaredField("loadingPkg").apply { isAccessible = true }.set(IconPacks, pkg)
        val screen = launch<AppearanceActivity>().get()
        try {
            screen.surprise.performClick()
            loading("slow.pack")
            passTime(1000)
            assertFalse(screen.isFinishing)
            passTime(1000)
            assertTrue(screen.isFinishing)
        } finally {
            loading(null)
        }
    }

    @Test fun surpriseOfTheDayDoesNotOpenAScreenAfterLeaving() {
        val controller = launch<AppearanceActivity>()
        controller.get().surprise.performClick()
        controller.pause()
        passTime(2000)
        assertTrue(controller.get().openedScreens().isEmpty())
    }

    // ---------- Theme ----------

    @Test fun listThemeFollowsItsBackgroundUnlessChosen() {
        prefs.themeMode = Theme.MODE_DARK
        prefs.wallpaper = "preset:2"
        val editor = launchListEditor("a").get()
        assertEquals(Palette.DARK, editor.palette)
        ListLook(editor).run {
            assertEquals(Look.PRESETS[2].theme, screen.palette)
            screen.root.tapDescribed(peach)
            assertEquals(Look.PRESETS[7].theme, screen.palette)
            screen.root.tapDescribed(string(R.string.theme_light))
            assertEquals(Palette.LIGHT, screen.palette)
            controller.recreate()
            assertEquals(Palette.LIGHT, screen.palette)
            backToTheEditor()
        }
        editor.root.tap(R.string.save)
        assertEquals("${Theme.MODE_LIGHT}", find("a")!!.look[LookPart.THEME])
        assertEquals("the app's theme doesn't change", Theme.MODE_DARK, prefs.themeMode)
    }

    @Test fun duringFocusTheScreensUseTheListTheme() {
        prefs.themeMode = Theme.MODE_DARK
        Focus.start(app, prefs, saveList("a", look = mapOf(LookPart.WALLPAPER to "preset:7")), null)
        assertEquals(Look.PRESETS[7].theme, launch<FocusActivity>().get().palette)
        assertEquals("this one edits the default look", Palette.DARK, launch<AppearanceActivity>().get().palette)
    }
}
