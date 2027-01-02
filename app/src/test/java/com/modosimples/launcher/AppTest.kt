package com.modosimples.launcher

import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.AppOpsManager
import android.app.Application
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.os.Process
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.After
import org.junit.Assert.fail
import org.junit.Before
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowActivity
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowDialog
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone

/**
 * Base of the tests that need Android: a phone already set up, in normal mode, with the PIN 1234
 * and one app in simple mode ([ALLOWED]). It's [WEDNESDAY], 08:00, until [setTime] changes it.
 */
@RunWith(RobolectricTestRunner::class)
abstract class AppTest {

    protected val app: Application get() = RuntimeEnvironment.getApplication()
    protected val prefs: Prefs get() = Prefs(app)
    protected val notifications: NotificationManager get() = app.getSystemService(NotificationManager::class.java)

    @Before
    fun setUpPhone() {
        TimeZone.setDefault(TimeZone.getTimeZone(ZONE))
        setTime(WEDNESDAY, 8)
        forgetProcessState()
        prefs.setPin("1234")
        prefs.unlocked = true
        prefs.allowedApps = listOf(ALLOWED)
        prefs.focusSamplesAdded = true
        prefs.focusHelpSeen = true
        allowDnd(true)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        // Never looks for updates by itself: the real answer from GitHub would replace the version a test saved.
        app.getSharedPreferences("updates", 0).edit().putLong("last_check", Long.MAX_VALUE).commit()
    }

    @After
    fun resetClock() {
        Clock.source = System::currentTimeMillis
        TimeZone.setDefault(null)
    }

    /** The app's objects outlive a test, unlike the simulated phone. */
    private fun forgetProcessState() {
        Focus::class.java.getDeclaredField("alarmAt").apply { isAccessible = true }.set(Focus, -1L)
        Apps.invalidate()
    }

    // ---------- Phone ----------

    protected fun millis(day: LocalDate, hour: Int, minute: Int = 0): Long =
        day.atTime(hour, minute).atZone(ZoneId.of(ZONE)).toInstant().toEpochMilli()

    protected fun setTime(millis: Long) { Clock.source = { millis } }
    protected fun setTime(day: LocalDate, hour: Int, minute: Int = 0) = setTime(millis(day, hour, minute))

    /** Moves the clock and runs what was scheduled for that time in the main thread. */
    protected fun passTime(ms: Long) {
        setTime(Clock.now() + ms)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms + 100))
    }

    protected fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** Waits for background threads of the app. */
    protected fun waitUntil(what: String, condition: () -> Boolean) {
        repeat(500) {
            idle()
            if (condition()) return
            Thread.sleep(10)
        }
        fail("Timeout: $what")
    }

    protected fun allowDnd(on: Boolean) = shadowOf(notifications).setNotificationPolicyAccessGranted(on)

    protected fun allowUsageAccess(on: Boolean) = shadowOf(app.getSystemService(AppOpsManager::class.java)).setMode(
        AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName,
        if (on) AppOpsManager.MODE_ALLOWED else AppOpsManager.MODE_IGNORED)

    protected val nextAlarm: Long? get() =
        shadowOf(app.getSystemService(AlarmManager::class.java)).peekNextScheduledAlarm()?.triggerAtTime

    /** Installs an app with an icon in the drawer, which also answers to [filters]. */
    protected fun install(pkg: String, label: String, vararg filters: IntentFilter) {
        val component = ComponentName(pkg, "$pkg.Main")
        val appInfo = ApplicationInfo().apply {
            packageName = pkg; nonLocalizedLabel = label; flags = ApplicationInfo.FLAG_INSTALLED
        }
        val packages = shadowOf(app.packageManager)
        packages.addActivityIfNotPresent(component)
        val launcher = IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        (filters.toList() + launcher).forEach { packages.addIntentFilterForActivity(component, it) }
        val info = mock(LauncherActivityInfo::class.java)
        `when`(info.componentName).thenReturn(component)
        `when`(info.applicationInfo).thenReturn(appInfo)
        `when`(info.label).thenReturn(label)
        `when`(info.user).thenReturn(Process.myUserHandle())
        `when`(info.getBadgedIcon(0)).thenReturn(ColorDrawable(iconColor(pkg)))
        shadowOf(app.getSystemService(LauncherApps::class.java)).addActivity(Process.myUserHandle(), info)
        Apps.invalidate()
    }

    protected fun iconColor(pkg: String) = Color.rgb(60, pkg.hashCode() and 255, pkg.hashCode() shr 8 and 255)

    // ---------- Focus lists ----------

    /** Weekly time on [days] (1 = Monday) or, with [date], only once; [start] and [end] in hours. */
    protected fun schedule(start: Int, end: Int, vararg days: Int, date: LocalDate? = null, createdAt: Long = 1) =
        FocusSchedule("$start-$end-${days.toList()}-$date-$createdAt", days.toSet(), date, start * 60, end * 60, createdAt)

    protected fun saveList(
        id: String, vararg schedules: FocusSchedule, name: String = id, apps: List<String> = listOf(ALLOWED),
        dnd: Boolean = false, look: Map<LookPart, String> = emptyMap(),
    ) = FocusList(id, name, apps, look, dnd, schedules.toList()).also { Focus.save(app, prefs, it) }

    protected fun find(id: String): FocusList? = Focus.find(prefs, id)

    /** Id of the list in use, or null. */
    protected val running: String? get() = prefs.focus?.list?.id

    // ---------- Screens ----------

    protected fun string(id: Int, vararg args: Any): String = app.getString(id, *args)

    protected inline fun <reified A : Activity> launch(intent: Intent = Intent()) =
        Robolectric.buildActivity(A::class.java, intent).setup().also { idle() }

    /** Screen that edits the focus list [id], or creates it. */
    protected fun launchListEditor(id: String) =
        launch<FocusListActivity>(Intent().putExtra(FocusListActivity.EXTRA_ID, id))

    protected fun views(root: View): List<View> =
        listOf(root) + if (root is ViewGroup) (0 until root.childCount).flatMap { views(root.getChildAt(it)) } else emptyList()

    protected val Activity.root: View get() = window.decorView
    protected inline fun <reified V : View> View.all(): List<V> = views(this).filterIsInstance<V>()

    private fun isVisible(view: View): Boolean =
        generateSequence(view) { it.parent as? View }.all { it.visibility == View.VISIBLE }

    /** Texts on the screen, without the hidden ones. */
    protected fun View.texts(): List<String> = all<TextView>().filter { isVisible(it) }.map { it.text.toString() }

    /** Taps what has this text, or the row around it. */
    protected fun View.tap(text: String) {
        val view = all<TextView>().firstOrNull { it.text.toString() == text } ?: error("\"$text\" isn't in ${texts()}")
        generateSequence<View>(view) { it.parent as? View }.first { it.isClickable }.performClick()
        idle()
    }

    protected fun View.tap(text: Int) = tap(string(text))

    /** Taps what a screen reader describes with something that starts with [description]. */
    protected fun View.tapDescribed(description: String) {
        val clickable = views(this).filter { it.isClickable && it.contentDescription != null }
        val view = clickable.firstOrNull { it.contentDescription.startsWith(description) }
            ?: error("\"$description\" isn't in ${clickable.map { it.contentDescription }}")
        view.performClick()
        idle()
    }

    /** Content of the last dialog or popup. */
    protected val popup: View get() = ShadowDialog.getLatestDialog().window!!.decorView
    protected val alert: AlertDialog get() = ShadowDialog.getLatestDialog() as AlertDialog

    protected fun AlertDialog.press(button: Int) {
        getButton(button).performClick()
        idle()
    }

    /** Request for the PIN made by this screen since the last call, or null. */
    protected fun Activity.pinRequest(): ShadowActivity.IntentForResult? =
        generateSequence { shadowOf(this).nextStartedActivityForResult }.toList()
            .lastOrNull { it.intent.component?.className == PinActivity::class.java.name }

    protected fun Activity.answer(request: ShadowActivity.IntentForResult, result: Int, data: Intent? = null) {
        shadowOf(this).receiveResult(request.intent, result, data)
        idle()
    }

    /** Screens of the app opened since the last call. */
    protected fun Activity.openedScreens(): List<Intent> =
        generateSequence { shadowOf(this).nextStartedActivity }.toList().filter { it.component != null }

    protected fun Intent?.opens(screen: Class<*>) = this?.component?.className == screen.name

    protected companion object {
        const val ALLOWED = "allowed.app"
        const val OUTSIDE = "outside.app"
        const val ZONE = "America/Sao_Paulo" // no daylight saving time
        val WEDNESDAY: LocalDate = LocalDate.of(2026, 3, 11)
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
    }
}
