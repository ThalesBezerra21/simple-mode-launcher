package com.modosimples.launcher.rules

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Color
import com.modosimples.launcher.AppTest
import com.modosimples.launcher.Focus
import com.modosimples.launcher.FocusLook
import com.modosimples.launcher.IconPacks
import com.modosimples.launcher.Look
import com.modosimples.launcher.LookPart
import com.modosimples.launcher.Palette
import com.modosimples.launcher.Theme
import com.modosimples.launcher.photo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import java.io.File

/** Look of each focus list over the default one, and the theme colors. */
class FocusLookTest : AppTest() {

    @Test fun followsTheDefaultLookUntilChanged() {
        val look = FocusLook(prefs, emptyMap())
        prefs.iconSize = 2
        prefs.iconPack = "some.pack"
        assertEquals(2, look.iconSize)
        assertEquals("some.pack", look.iconPack)

        look.iconSize = 0
        look.iconPack = null
        assertEquals(setOf(LookPart.ICON_SIZE, LookPart.ICON_PACK), look.changes.keys)
        assertNull(look.iconPack)
        assertEquals("the default one doesn't change", 2, prefs.iconSize)
        assertEquals("some.pack", prefs.iconPack)

        look.reset(LookPart.ICON_PACK)
        assertEquals("some.pack", look.iconPack)
    }

    @Test fun everyPartIsSavedWithTheList() {
        val look = FocusLook(prefs, emptyMap()).apply {
            wallpaper = "preset:1"; themeMode = Theme.MODE_LIGHT; iconSize = 0; iconPack = "p"
            showLabels = false; tileStyle = 3; labelFont = "x"
        }
        assertEquals(LookPart.values().toSet(), look.changes.keys)
        saveList("a", look = look.changes)
        assertEquals(look.changes, find("a")!!.look)
    }

    @Test fun themeComesFromTheListBackgroundOnlyDuringFocus() {
        prefs.themeMode = Theme.MODE_DARK
        val list = saveList("a", look = mapOf(LookPart.WALLPAPER to "preset:7"))
        assertEquals(Palette.DARK, Theme.refresh(app))
        Focus.start(app, prefs, list, null)
        assertEquals(Look.PRESETS[7].theme, Theme.refresh(app))
        Focus.save(app, prefs, list.copy(look = list.look + (LookPart.THEME to "${Theme.MODE_LIGHT}")))
        assertEquals(Palette.LIGHT, Theme.refresh(app))
        Focus.stop(app, prefs)
        assertEquals(Palette.DARK, Theme.refresh(app))
    }

    @Test fun choosingTheBackgroundThemeIsNotAChange() {
        val look = FocusLook(prefs, emptyMap())
        assertEquals(Theme.MODE_WALLPAPER, look.themeMode)
        look.themeMode = Theme.MODE_WALLPAPER
        assertTrue(look.changes.isEmpty())
    }

    @Test fun photoColorsAreReadOncePerPhoto() {
        Look.saveWallpaper(app, photo(app, Color.RED))
        val blue = Look.saveFocusPhoto(app, photo(app, Color.BLUE))!!
        val redPalette = Look.wallpaperPalette(app, "image")
        val bluePalette = Look.wallpaperPalette(app, blue)
        assertNotEquals(redPalette, bluePalette)
        assertSame(redPalette, Look.wallpaperPalette(app, "image"))
        assertSame(bluePalette, Look.wallpaperPalette(app, blue))

        File(app.filesDir, "focus_wallpapers").listFiles()!!.forEach { it.delete() }
        assertEquals("missing photo", Look.PRESETS[1].theme, Look.wallpaperPalette(app, blue))
    }

    @Test fun iconPackIsNotReadAgainWhenGoingBackToIt() {
        fun loaded() = IconPacks::class.java.getDeclaredField("pack").apply { isAccessible = true }.get(IconPacks)
        shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = "other.pack"; applicationInfo = ApplicationInfo().apply { packageName = "other.pack" }
        })
        var ready = 0
        IconPacks.sync(app, app.packageName) { ready++ }
        waitUntil("icon pack read") { ready == 1 }
        val pack = loaded()
        assertNotNull(pack)
        IconPacks.sync(app, null) { ready++ }
        assertEquals(2, ready)
        assertNull(loaded())
        IconPacks.sync(app, app.packageName) { ready++ }
        assertEquals("right away", 3, ready)
        assertSame(pack, loaded())
        IconPacks.sync(app, "not.installed") { ready++ }
        assertNull(loaded())
        IconPacks.sync(app, null) {}
    }
}
