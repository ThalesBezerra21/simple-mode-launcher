package com.modosimples.launcher.rules

import android.content.Intent
import android.content.IntentFilter
import com.modosimples.launcher.AppTest
import com.modosimples.launcher.Focus
import com.modosimples.launcher.FocusList
import com.modosimples.launcher.LookPart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Saving and reading the focus lists, including the ones saved by older versions. */
class FocusStorageTest : AppTest() {

    @Test fun listKeepsEverything() {
        val list = FocusList("a", "Study, \"focus\"", listOf("x.one", "x.two@10"), mapOf(LookPart.WALLPAPER to "preset:1"), false,
            listOf(schedule(9, 10, 1, 3), schedule(22, 6, date = WEDNESDAY)))
        Focus.save(app, prefs, list)
        assertEquals(listOf(list), Focus.lists(prefs))
        assertEquals(list, Focus.unpack(Focus.pack(list)))
    }

    @Test fun savingAgainReplacesTheList() {
        saveList("a", name = "Before")
        saveList("b")
        saveList("a", name = "After")
        assertEquals(listOf("After", "b"), Focus.lists(prefs).map { it.name })
    }

    @Test fun listsOfOlderVersionsStillLoad() {
        prefs.focusListsJson = """[{"id":"o","name":"Old","apps":["x"]},{"id":"w","name":"W","apps":[],"wallpaper":"preset:7"}]"""
        val (old, withWallpaper) = Focus.lists(prefs)
        assertTrue("Do Not Disturb is on by default", old.dnd)
        assertTrue(old.schedules.isEmpty())
        assertTrue(old.look.isEmpty())
        assertEquals(mapOf(LookPart.WALLPAPER to "preset:7"), withWallpaper.look)
    }

    @Test fun deletingTheListInUseEndsFocusMode() {
        Focus.start(app, prefs, saveList("a"), null)
        Focus.delete(app, prefs, "a")
        assertNull(prefs.focus)
        assertTrue(Focus.lists(prefs).isEmpty())
    }

    @Test fun readyMadeListsUseTheInstalledAppsAndAreAddedOnce() {
        fun main(category: String) = IntentFilter(Intent.ACTION_MAIN).apply { addCategory(category) }
        install("some.mail", "Mail", main(Intent.CATEGORY_APP_EMAIL))
        install("some.calendar", "Calendar", main(Intent.CATEGORY_APP_CALENDAR))
        install("some.dialer", "Phone", IntentFilter(Intent.ACTION_DIAL).apply { addDataScheme("tel") })
        install("com.whatsapp", "WhatsApp")
        install("some.game", "Game")
        prefs.focusSamplesAdded = false

        Focus.addSamples(prefs, Focus.sampleLists(app))
        assertEquals(listOf(listOf("some.mail", "some.calendar"), listOf("some.dialer", "com.whatsapp")), Focus.lists(prefs).map { it.apps })

        Focus.delete(app, prefs, Focus.lists(prefs).first().id)
        Focus.addSamples(prefs, Focus.sampleLists(app))
        assertEquals("a deleted one doesn't come back", 1, Focus.lists(prefs).size)
    }
}
