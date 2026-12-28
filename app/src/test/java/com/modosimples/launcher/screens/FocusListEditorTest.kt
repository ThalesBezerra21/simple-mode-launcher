package com.modosimples.launcher.screens

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.ListView
import com.modosimples.launcher.AppPickerActivity
import com.modosimples.launcher.AppTest
import com.modosimples.launcher.Apps
import com.modosimples.launcher.Icons
import com.modosimples.launcher.OrderActivity
import com.modosimples.launcher.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.CountDownLatch

/** Creating and editing a focus list, and the screens that choose and sort its apps. */
class FocusListEditorTest : AppTest() {

    private fun Activity.save() = root.tap(R.string.save)

    /** Goes to the app picker and comes back with [apps]. */
    private fun Activity.chooseApps(vararg apps: String) {
        openedScreens()
        root.tap(R.string.apps)
        val request = generateSequence { shadowOf(this).nextStartedActivityForResult }.toList()
            .single { it.intent.opens(AppPickerActivity::class.java) }
        answer(request, Activity.RESULT_OK, Intent().putStringArrayListExtra(AppPickerActivity.EXTRA_APPS, arrayListOf(*apps)))
    }

    @Test fun createsAListOnlyWithApps() {
        val editor = launchListEditor("new").get()
        editor.save()
        assertFalse("no app chosen yet", editor.isFinishing)
        editor.chooseApps(ALLOWED)
        editor.root.all<EditText>().single().setText(" Work ")
        editor.save()
        assertTrue(editor.isFinishing)
        assertEquals("Work" to listOf(ALLOWED), find("new")!!.let { it.name to it.apps })
        assertEquals("simple mode doesn't change", listOf(ALLOWED), prefs.allowedApps)
    }

    @Test fun savingAsksForThePinOnlyWithAppsOutsideSimpleMode() {
        prefs.unlocked = false
        launchListEditor("in").get().let {
            it.chooseApps(ALLOWED)
            it.save()
            assertNull(it.pinRequest())
            assertNotNull(find("in"))
        }
        launchListEditor("out").get().let {
            it.chooseApps(OUTSIDE)
            it.save()
            it.answer(it.pinRequest()!!, Activity.RESULT_CANCELED)
            assertFalse(it.isFinishing)
            assertNull(find("out"))
            it.save()
            it.answer(it.pinRequest()!!, Activity.RESULT_OK)
            assertTrue(it.isFinishing)
            assertNotNull(find("out"))
        }
    }

    @Test fun leavingWithoutThePinDiscardsTheChange() {
        prefs.unlocked = false
        val editor = launchListEditor("new").get()
        editor.chooseApps(OUTSIDE)
        editor.onBackPressed()
        editor.answer(editor.pinRequest()!!, Activity.RESULT_CANCELED)
        assertTrue(editor.isFinishing)
        assertNull(find("new"))
    }

    @Test fun leavingAnUnchangedListDoesNotAskForThePin() {
        prefs.unlocked = false
        saveList("out", apps = listOf(OUTSIDE))
        val editor = launchListEditor("out").get()
        editor.onBackPressed()
        assertNull(editor.pinRequest())
        assertTrue(editor.isFinishing)
    }

    @Test fun rotationKeepsWhatWasNotSaved() {
        saveList("a", name = "Before")
        val editor = launchListEditor("a")
        editor.get().root.all<EditText>().single().setText("After")
        editor.recreate()
        editor.get().save()
        assertEquals("After", find("a")!!.name)
    }

    // ---------- App picker and order ----------

    private fun picker(vararg chosen: String) =
        launch<AppPickerActivity>(Intent().putStringArrayListExtra(AppPickerActivity.EXTRA_APPS, arrayListOf(*chosen)))

    @Test fun pickerReturnsTheAppsWithoutChangingSimpleMode() {
        val picker = picker(OUTSIDE)
        picker.recreate()
        picker.get().root.tap(R.string.done)
        assertEquals(listOf(OUTSIDE), shadowOf(picker.get()).resultIntent.getStringArrayListExtra(AppPickerActivity.EXTRA_APPS))
        assertEquals(listOf(ALLOWED), prefs.allowedApps)
    }

    @Test fun recycledPickerRowGetsTheIconOfItsLastApp() {
        repeat(40) { install("app$it", "App %02d".format(it)) }
        val list = picker("app1").get().root.all<ListView>().single()
        fun icon(row: View) = row.all<ImageView>().first()

        val iconsHeld = CountDownLatch(1)
        repeat(2) { Icons.pool.execute { iconsHeld.await() } }
        val row = list.adapter.getView(30, null, list)
        assertNull("the row doesn't wait for the icon", icon(row).drawable)
        list.adapter.getView(35, row, list)
        iconsHeld.countDown()
        waitUntil("both icons read") {
            listOf(30, 35).all { icon(list.adapter.getView(it, null, list)).drawable != null } && icon(row).drawable != null
        }
        val expected = icon(list.adapter.getView(35, null, list)).drawable as ColorDrawable
        assertEquals(expected.color, (icon(row).drawable as ColorDrawable).color)
    }

    @Test fun installedAppsAreReadAheadForThePicker() {
        install("some.app", "App")
        saveList("a")
        launchListEditor("a")
        val cached = Apps::class.java.getDeclaredField("cached").apply { isAccessible = true }
        waitUntil("apps read") { cached.get(Apps) != null }
    }

    @Test fun sortingKeepsAppsThatAreNoLongerInstalled() {
        val apps = arrayListOf("gone.app", ALLOWED)
        val order = launch<OrderActivity>(Intent().putStringArrayListExtra(OrderActivity.EXTRA_APPS, apps)).get()
        order.finish()
        assertEquals(apps, shadowOf(order).resultIntent.getStringArrayListExtra(OrderActivity.EXTRA_APPS))
    }
}
