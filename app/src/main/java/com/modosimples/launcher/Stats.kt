package com.modosimples.launcher

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.os.Build
import android.os.Process
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Usage time of a day in each mode. The use during focus mode is only in [focusMs], by the id of
 * each list that was on, and not in the mode it was on in.
 */
class ModeTimes(val simpleMs: Long, val normalMs: Long, val focusMs: Map<String, Long>) {
    val totalMs get() = simpleMs + normalMs + focusMs.values.sum()

    companion object {
        val NONE = ModeTimes(0, 0, emptyMap())
    }
}

/**
 * Statistics of the day: how many times simple mode was turned off and the USAGE time
 * in each mode. "Usage" = screen on and unlocked, read from the system events
 * (the same as Digital Wellbeing), which requires usage data access.
 */
object Stats {

    /** [hasAccess] = false when the permission is missing; the times then stay at zero. */
    data class Day(
        val modes: ModeTimes, val exits: Int, val hasAccess: Boolean,
        /** true = times still being computed ([quick]); only the exits are valid. */
        val loading: Boolean = false,
    )

    /**
     * Instant version of [today]: exits and permission, without the times (which read the system
     * events and take ~0.1 s). To show the screen right away, while [today] runs in the background.
     */
    fun quick(ctx: Context): Day {
        val exits = sp(ctx).getInt(dayKey(Clock.now()) + ":exits", 0)
        val access = hasUsageAccess(ctx)
        return Day(ModeTimes.NONE, exits, hasAccess = access, loading = access)
    }

    private const val KEEP_DAYS = 30
    private const val KEY_LOG = "mode_log"
    private const val DAY_MS = 24L * 3600_000L

    // UsageEvents.Event.DEVICE_SHUTDOWN / DEVICE_STARTUP (public constants only on Android 10+).
    private const val DEVICE_SHUTDOWN = 26
    private const val DEVICE_STARTUP = 27
    private const val BOOT_WINDOW_MS = 5_000L
    /** Longest time between leaving a screen and the next one showing up. */
    private const val OPENING_MS = 5_000L

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("stats", Context.MODE_PRIVATE)

    private fun dayKey(t: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(t))

    private fun startOfDay(t: Long): Long = Calendar.getInstance().apply {
        timeInMillis = t
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    // ---------- Mode history ----------

    private data class Change(val at: Long, val normal: Boolean)

    private fun readLog(ctx: Context): MutableList<Change> =
        sp(ctx).getString(KEY_LOG, "")!!.split(';').filter { it.isNotBlank() }.mapNotNull {
            val (t, m) = it.split(',').takeIf { p -> p.size == 2 } ?: return@mapNotNull null
            Change(t.toLongOrNull() ?: return@mapNotNull null, m == "1")
        }.toMutableList()

    private fun writeLog(ctx: Context, log: List<Change>) {
        // Keeps the days [UsageHistory] may still have to save + the last change before them (which
        // tells the mode at the start of the period).
        val cutoff = Clock.now() - (UsageHistory.LOOK_BACK_DAYS + 1) * DAY_MS
        val keepFrom = (log.indexOfLast { it.at < cutoff }).coerceAtLeast(0)
        val kept = log.drop(keepFrom)
        sp(ctx).edit().putString(KEY_LOG, kept.joinToString(";") { "${it.at},${if (it.normal) 1 else 0}" }).apply()
    }

    /** Records the mode change (called by Prefs.unlocked). */
    fun logModeChange(ctx: Context, normal: Boolean, at: Long) {
        val log = readLog(ctx)
        log += Change(at, normal)
        writeLog(ctx, log)
    }

    /** One exit from simple mode (PIN entered successfully). */
    fun countExit(ctx: Context) {
        val sp = sp(ctx)
        val key = dayKey(Clock.now()) + ":exits"
        val edit = sp.edit().putInt(key, sp.getInt(key, 0) + 1)
        val limit = dayKey(Clock.now() - KEEP_DAYS * DAY_MS)
        for (k in sp.all.keys) if (k != KEY_LOG && k.substringBefore(':') < limit) edit.remove(k)
        edit.apply()
    }

    // ---------- Usage time ----------

    fun hasUsageAccess(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false // screen events only exist on 9+
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** System screen where usage data access is granted (straight on the app's page, if possible). */
    fun usageAccessIntent(ctx: Context): Intent {
        val direct = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            .setData(android.net.Uri.parse("package:${ctx.packageName}"))
        return if (ctx.packageManager.resolveActivity(direct, 0) != null) direct
        else Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
    }

    /** What was read from the system events: type, time and the activity (package and class) of each one. */
    private class Events(val types: List<Int>, val times: List<Long>, val pkgs: List<String?>, val classes: List<String?>)

    private fun readEvents(ctx: Context, from: Long, to: Long): Events {
        val usm = ctx.getSystemService(UsageStatsManager::class.java)
        // Starts a day earlier to find out the screen state at the start of the period.
        // Reads everything first: we need to know where the device reboots are.
        val raw = usm.queryEvents(from - DAY_MS, to)
        val e = UsageEvents.Event()
        val types = ArrayList<Int>()
        val times = ArrayList<Long>()
        val pkgs = ArrayList<String?>()
        val classes = ArrayList<String?>()
        while (raw.hasNextEvent()) {
            raw.getNextEvent(e)
            types += e.eventType
            times += e.timeStamp
            pkgs += e.packageName
            classes += e.className
        }
        return Events(types, times, pkgs, classes)
    }

    /** Intervals in which the screen was on and unlocked, within [from, to). */
    private fun activeIntervals(events: Events, from: Long, to: Long): List<LongRange> {
        val types = events.types
        val times = events.times
        // Each reboot: the boot records several system events right before and right after
        // "started". Everything that was open before it ends at the last event before the boot.
        val boots = times.indices.filter { types[it] == DEVICE_STARTUP }.map { times[it] }

        var interactive = false
        var keyguard = false
        var activeSince = -1L
        val out = mutableListOf<LongRange>()

        fun update(at: Long) {
            val active = interactive && !keyguard
            if (active && activeSince < 0) activeSince = at
            if (!active && activeSince >= 0) {
                val a = maxOf(activeSince, from); val b = minOf(at, to)
                if (b > a) out += a until b
                activeSince = -1
            }
        }

        var lastSeen = from - DAY_MS
        var interactiveSince = 0L
        var nextBoot = 0
        for (i in types.indices) {
            val at = times[i]
            // Entered a reboot window: closes what was left open before it.
            while (nextBoot < boots.size && at >= boots[nextBoot] - BOOT_WINDOW_MS) {
                if (interactive || keyguard) {
                    interactive = false; keyguard = false
                    update(lastSeen)
                }
                nextBoot++
            }
            when (types[i]) {
                UsageEvents.Event.SCREEN_INTERACTIVE -> {
                    // Repeated "screen on" without a reboot: the "off" got lost.
                    if (interactive) { interactive = false; update(lastSeen) }
                    interactive = true
                    interactiveSince = at
                }
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> interactive = false
                UsageEvents.Event.KEYGUARD_SHOWN -> keyguard = true
                UsageEvents.Event.KEYGUARD_HIDDEN -> keyguard = false
                DEVICE_SHUTDOWN -> {
                    // Ignores the marker recorded during the boot itself.
                    if (interactive && at - interactiveSince > BOOT_WINDOW_MS) interactive = false
                }
                else -> { lastSeen = at; continue }
            }
            update(at)
            lastSeen = at
        }
        // In use now (the case of whoever is looking at the settings).
        if (activeSince >= 0) {
            val a = maxOf(activeSince, from)
            if (to > a) out += a until to
        }
        return out
    }

    /** Today's numbers. Slow (~0.1 s): call off the main thread. */
    @BackgroundThread
    fun today(ctx: Context, prefs: Prefs): Day = Perf.section("Stats.today") { todayNow(ctx, prefs) }

    private fun todayNow(ctx: Context, prefs: Prefs): Day {
        val now = Clock.now()
        val exits = sp(ctx).getInt(dayKey(now) + ":exits", 0)
        if (!hasUsageAccess(ctx)) return Day(ModeTimes.NONE, exits, hasAccess = false)
        val from = startOfDay(now)
        val uses = activeIntervals(readEvents(ctx, from, now), from, now)
        return Day(byMode(ctx, prefs, modeLog(ctx, prefs), uses, Clock.today()), exits, hasAccess = true)
    }

    private fun modeLog(ctx: Context, prefs: Prefs): List<Change> =
        readLog(ctx).ifEmpty { mutableListOf(Change(prefs.modeSince, prefs.unlocked)).also { writeLog(ctx, it) } }

    /** Splits the usage intervals of [day] across the periods of each mode. Focus mode has its own time. */
    private fun byMode(ctx: Context, prefs: Prefs, log: List<Change>, uses: List<LongRange>, day: LocalDate): ModeTimes {
        val focus = Focus.lists(prefs).associate { it.id to FocusHistory.on(ctx, it.id, day) }.filterValues { it.isNotEmpty() }
        val focusTimes = focus.values.flatten()
        var simple = 0L
        var normal = 0L
        for (r in uses) {
            var t = r.first
            while (t <= r.last) {
                val idx = log.indexOfLast { it.at <= t }
                val isNormal = if (idx >= 0) log[idx].normal else !log.first().normal
                val next = log.getOrNull(idx + 1)?.at ?: Long.MAX_VALUE
                val end = minOf(r.last + 1, next)
                val outsideFocus = end - t - overlap(listOf(t until end), focusTimes)
                if (isNormal) normal += outsideFocus else simple += outsideFocus
                t = end
            }
        }
        return ModeTimes(simple, normal, focus.mapValues { (_, times) -> overlap(uses, times) })
    }

    /** How much of [uses] is within [times]. */
    private fun overlap(uses: List<LongRange>, times: List<LongRange>): Long = uses.sumOf { use ->
        times.sumOf { (minOf(use.last, it.last) + 1 - maxOf(use.first, it.first)).coerceAtLeast(0) }
    }

    /** How long the phone was in use today during [times], or null without usage access. Slow, like [today]. */
    @BackgroundThread
    fun usedToday(ctx: Context, times: List<LongRange>): Long? {
        if (!hasUsageAccess(ctx)) return null
        if (times.isEmpty()) return 0
        val now = Clock.now()
        val from = startOfDay(now)
        return overlap(activeIntervals(readEvents(ctx, from, now), from, now), times)
    }

    /** From [at] on, [pkg] is the app on the screen (null = unknown, e.g. an app of the work profile). */
    private class Shown(val at: Long, val pkg: String?)

    private fun shownApps(events: Events): List<Shown> {
        val out = ArrayList<Shown>()
        var cls: String? = null
        for (i in events.types.indices) {
            val at = events.times[i]
            val last = out.lastOrNull()
            when (events.types[i]) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    // Short gap between two screens (the next one was opening): still the app before it.
                    if (last != null && last.pkg == null && cls != null && at - last.at < OPENING_MS) out.removeAt(out.lastIndex)
                    cls = events.classes[i]
                    out += Shown(at, events.pkgs[i])
                }
                UsageEvents.Event.ACTIVITY_PAUSED ->
                    if (last?.pkg != null && last.pkg == events.pkgs[i] && cls == events.classes[i]) out += Shown(at, null)
                DEVICE_SHUTDOWN, DEVICE_STARTUP -> { cls = null; out += Shown(at, null) }
            }
        }
        return out
    }

    /**
     * Today's usage time of each app (by package) in each hour of the day. The time with an
     * unknown app on the screen is under null, so the sum is the same as in [today].
     * Empty without usage access.
     */
    @BackgroundThread
    fun todayByApp(ctx: Context): DayUsage = Perf.section("Stats.todayByApp") {
        if (!hasUsageAccess(ctx)) return@section emptyMap()
        val now = Clock.now()
        val from = startOfDay(now)
        byApp(readEvents(ctx, from, now), from, now)
    }

    /** A day that is over; [modes] null = the mode of that time isn't known anymore. */
    class Finished(val byApp: DayUsage, val modes: ModeTimes?)

    /** The times of a day that is over, or null if Android no longer has the events of the whole day. */
    @BackgroundThread
    fun finishedDay(ctx: Context, prefs: Prefs, day: LocalDate): Finished? {
        val from = startOf(day)
        val to = startOf(day.plusDays(1))
        val events = readEvents(ctx, from, to)
        if ((events.times.firstOrNull() ?: to) >= from) return null
        val log = modeLog(ctx, prefs).takeIf { it.first().at <= from }
        return Finished(byApp(events, from, to), log?.let { byMode(ctx, prefs, it, activeIntervals(events, from, to), day) })
    }

    fun startOf(day: LocalDate): Long = day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun byApp(events: Events, from: Long, to: Long): DayUsage {
        val out = HashMap<String?, LongArray>()
        val shown = shownApps(events)
        val cal = Calendar.getInstance()
        var next = 0 // first change after t
        for (r in activeIntervals(events, from, to)) {
            var t = r.first
            while (t <= r.last) {
                while (next < shown.size && shown[next].at <= t) next++
                cal.timeInMillis = t
                val hourEnd = t + 3600_000L - cal.get(Calendar.MINUTE) * 60_000L - cal.get(Calendar.SECOND) * 1000L - cal.get(Calendar.MILLISECOND)
                val end = minOf(r.last + 1, hourEnd, shown.getOrNull(next)?.at ?: Long.MAX_VALUE)
                out.getOrPut(shown.getOrNull(next - 1)?.pkg) { LongArray(24) }[cal.get(Calendar.HOUR_OF_DAY)] += end - t
                t = end
            }
        }
        return out
    }

    fun formatDuration(ms: Long): String {
        val min = ms / 60_000
        return if (min < 60) "$min min" else "${min / 60} h ${"%02d".format(min % 60)} min"
    }
}
