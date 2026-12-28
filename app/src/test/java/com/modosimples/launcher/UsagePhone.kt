package com.modosimples.launcher

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import org.junit.Before
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowUsageStatsManager.EventBuilder
import java.io.File
import java.time.LocalDate

/** Base of the usage time tests: writes what Android records. Times are minutes since midnight of today, which is 21:00. */
abstract class UsagePhone : AppTest() {

    @Before fun setUpUsage() {
        setTime(WEDNESDAY, 21)
        allowUsageAccess(true)
    }

    protected fun event(type: Int, minute: Int, pkg: String = "android", screen: String? = null, plusMs: Long = 0) {
        val event = EventBuilder.buildEvent().setTimeStamp(millis(WEDNESDAY, 0) + minute * MINUTE + plusMs).setEventType(type).setPackage(pkg)
        screen?.let { event.setClass(it) }
        shadowOf(app.getSystemService(UsageStatsManager::class.java)).addEvent(event.build())
    }

    protected fun screenOn(minute: Int) {
        event(UsageEvents.Event.SCREEN_INTERACTIVE, minute)
        event(UsageEvents.Event.KEYGUARD_HIDDEN, minute, plusMs = 1)
    }

    protected fun screenOff(minute: Int) = event(UsageEvents.Event.SCREEN_NON_INTERACTIVE, minute)
    protected fun open(pkg: String, minute: Int, screen: String = "$pkg.Main", plusMs: Long = 2) =
        event(UsageEvents.Event.ACTIVITY_RESUMED, minute, pkg, screen, plusMs)
    protected fun leave(pkg: String, minute: Int, screen: String = "$pkg.Main", plusMs: Long = 0) =
        event(UsageEvents.Event.ACTIVITY_PAUSED, minute, pkg, screen, plusMs)

    /** Turns the screen on at [start], uses each app for so many minutes, in a row, and turns it off. */
    protected fun use(start: Int, vararg apps: Pair<String, Int>) {
        screenOn(start)
        var minute = start
        for ((pkg, minutes) in apps) {
            open(pkg, minute, plusMs = 0)
            minute += minutes
            leave(pkg, minute)
        }
        screenOff(minute)
    }

    protected fun installNamed(pkg: String, label: String) {
        shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = pkg
            applicationInfo = ApplicationInfo().apply { packageName = pkg; name = label; nonLocalizedLabel = label; flags = ApplicationInfo.FLAG_INSTALLED }
        })
        shadowOf(app.packageManager).setApplicationIcon(pkg, ColorDrawable(Color.RED))
    }

    // ---------- Saved days ----------

    protected fun daysAgo(days: Int): LocalDate = WEDNESDAY.minusDays(days.toLong())
    protected val historyFolder: File get() = File(app.filesDir, "usage").apply { mkdirs() }

    /** Marks the finished days as already saved up to [day]. */
    protected fun historyReadUntil(day: LocalDate) {
        app.getSharedPreferences("usage_history", 0).edit().putLong("until", day.toEpochDay()).commit()
    }

    /** Saves a finished day in which each app was used for so many minutes at 9:00. */
    protected fun saveDay(daysAgo: Int, vararg apps: Pair<String, Int>) =
        File(historyFolder, daysAgo(daysAgo).toString()).writeText(apps.joinToString("\n") { (pkg, minutes) ->
            "$pkg\t" + List(24) { if (it == 9) minutes * MINUTE else 0 }.joinToString(",")
        })
}
