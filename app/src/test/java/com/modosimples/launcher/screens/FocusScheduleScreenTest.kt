package com.modosimples.launcher.screens

import android.app.Activity
import android.app.AlertDialog.BUTTON_NEGATIVE
import android.app.AlertDialog.BUTTON_POSITIVE
import android.widget.Switch
import android.widget.TextView
import com.modosimples.launcher.AppTest
import com.modosimples.launcher.Focus
import com.modosimples.launcher.FocusSchedule
import com.modosimples.launcher.FocusScheduleDialog
import com.modosimples.launcher.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.shadows.ShadowToast

/** Adding, changing and removing the scheduled times of a list. It's Wednesday, 08:00. */
class FocusScheduleScreenTest : AppTest() {

    private val addTime get() = "+  " + string(R.string.focus_schedule_add)

    @Test fun suggestsTheNextHourOfToday() {
        saveList("a")
        val editor = launchListEditor("a").get()
        editor.root.tap(addTime)
        assertTrue(popup.texts().containsAll(listOf("09:00", "10:00")))
        popup.tap(R.string.done)
        editor.root.tap(R.string.save)
        val added = find("a")!!.schedules.single()
        assertEquals(listOf(WEDNESDAY, 9 * 60, 10 * 60), listOf(added.date, added.start, added.end))
    }

    @Test fun overlapWarnsAndLetsChangeTheTime() {
        saveList("b", schedule(9, 18, 1, 2, 3, 4, 5), name = "Work")
        saveList("a", name = "Study")
        val editor = launchListEditor("a").get()
        editor.root.tap(addTime)
        popup.tap(R.string.done)
        assertTrue(alert.isShowing)
        alert.press(BUTTON_NEGATIVE)
        assertTrue("back to the time", popup.texts().contains(string(R.string.focus_schedule)))
        popup.tap(R.string.done)
        alert.press(BUTTON_POSITIVE)
        assertTrue(editor.root.texts().contains("Overlaps with “Work”"))
        editor.root.tap(R.string.save)
        assertEquals(1, find("a")!!.schedules.size)
    }

    @Test fun listCanHaveSeveralTimes() {
        saveList("a", schedule(10, 12, 2, 4), schedule(22, 6, date = WEDNESDAY.plusDays(3)))
        val editor = launchListEditor("a")
        editor.get().root.tap(addTime)
        popup.tap(R.string.done)
        editor.recreate()
        editor.get().root.tap(R.string.save)
        assertEquals(3, find("a")!!.schedules.size)

        val again = launchListEditor("a").get()
        again.root.tap("10:00 – 12:00")
        popup.tap(R.string.delete)
        again.root.tap(R.string.save)
        assertEquals(listOf(22 * 60, 9 * 60), find("a")!!.schedules.map { it.start })
    }

    @Test fun repeatingEveryWeekSwapsTheDateForTheDays() {
        saveList("a")
        var result: FocusSchedule? = null
        val dialog = FocusScheduleDialog(launchListEditor("a").get(), schedule(22, 6, date = WEDNESDAY), { result = it }, null)
        dialog.show()
        val content = dialog.window!!.decorView
        val date = string(R.string.focus_schedule_day)
        assertTrue(content.texts().containsAll(listOf(date, string(R.string.focus_schedule_next_day))))
        assertFalse("Wed" in content.texts())

        val before = views(content)
        content.all<Switch>().single().performClick()
        idle()
        assertTrue("Wed" in content.texts())
        assertFalse(date in content.texts())
        content.tap("Fri")
        content.tap("Wed") // it starts with the day of the date
        assertTrue(content.all<TextView>().first { it.text == "Fri" }.contentDescription.contains(string(R.string.selected)))
        assertEquals("the popup updates its views instead of creating them again", before, views(content))
        content.tap(R.string.done)
        assertEquals(setOf(5), result!!.days)
        assertTrue(result!!.weekly)
    }

    @Test fun refusesTimesThatMakeNoSense() {
        saveList("a")
        val editor = launchListEditor("a").get()
        fun assertRefused(schedule: FocusSchedule, message: Int) {
            var result: FocusSchedule? = null
            val dialog = FocusScheduleDialog(editor, schedule, { result = it }, null)
            dialog.show()
            dialog.window!!.decorView.tap(R.string.done)
            assertNull(result)
            assertTrue(dialog.isShowing)
            assertEquals(string(message), ShadowToast.getTextOfLatestToast())
        }
        assertRefused(schedule(9, 9, 3), R.string.focus_schedule_same)
        assertRefused(schedule(6, 7, date = WEDNESDAY), R.string.focus_schedule_past)
    }

    @Test fun schedulingAppsOutsideSimpleModeAsksForThePin() {
        prefs.unlocked = false
        saveList("in")
        saveList("out", apps = listOf(OUTSIDE))
        fun schedule(id: String): Activity = launchListEditor(id).get().apply {
            root.tap(addTime)
            popup.tap(R.string.done)
            root.tap(R.string.save)
        }
        assertNull(schedule("in").pinRequest())
        assertEquals(1, find("in")!!.schedules.size)
        Focus.delete(app, prefs, "in") // the next one would overlap

        val editor = schedule("out")
        val request = editor.pinRequest()!!
        assertTrue(find("out")!!.schedules.isEmpty())
        editor.answer(request, Activity.RESULT_OK)
        assertEquals(1, find("out")!!.schedules.size)
    }
}
