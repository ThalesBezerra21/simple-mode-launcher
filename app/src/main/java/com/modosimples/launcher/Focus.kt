package com.modosimples.launcher

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.MediaStore
import android.text.format.DateFormat
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneId
import java.util.Date
import java.util.UUID

/**
 * A named set of apps (same keys as [Prefs.allowedApps]) that focus mode allows.
 * [look] = what it changes in the look of the simple screen while it's on (see [FocusLook]).
 * [dnd] = turns on Do Not Disturb meanwhile (see [Dnd]).
 * [schedules] = when it starts and ends by itself.
 */
data class FocusList(
    val id: String, val name: String, val apps: List<String>,
    val look: Map<LookPart, String> = emptyMap(), val dnd: Boolean = true,
    val schedules: List<FocusSchedule> = emptyList(),
)

/** Focus mode running now. [until] = end time, or null = until the user turns it off. */
data class FocusSession(val list: FocusList, val until: Long?)

/**
 * Focus mode: for some time (or until it's turned off) only the apps of one list open.
 *
 * It starts by hand ([start]) or by itself at the times of a list ([FocusSchedule]). A session started
 * by hand comes first: the scheduled ones wait for it to end. Ending a scheduled session early skips the
 * times running at that moment, until their next start.
 *
 * It sits on top of the current mode and doesn't change it: when it ends, the phone goes back to
 * normal mode or to simple mode, whichever it was in. That's why ending a session started by hand never
 * needs the PIN, while starting it or editing the lists from simple mode does (a list may have other
 * apps). Getting out of a scheduled session always needs it (see [scheduled]).
 */
object Focus {

    // Reading the lists is frequent (the protection asks several times a second): parsed once per change.
    private var parsedFrom: String? = null
    private var parsed: List<FocusList> = emptyList()

    @Synchronized
    fun lists(prefs: Prefs): List<FocusList> {
        val json = prefs.focusListsJson
        if (json != parsedFrom) {
            parsed = parse(json)
            parsedFrom = json
        }
        return parsed
    }

    private fun parse(json: String): List<FocusList> = try {
        val array = JSONArray(json)
        List(array.length()) { fromJson(array.getJSONObject(it)) }
    } catch (_: org.json.JSONException) {
        emptyList()
    }

    private fun fromJson(o: JSONObject): FocusList {
        val apps = o.getJSONArray("apps")
        return FocusList(o.getString("id"), o.getString("name"), List(apps.length()) { apps.getString(it) },
            LookPart.values().filter { o.has(it.key) }.associateWith { o.getString(it.key) },
            o.optBoolean("dnd", true), // lists saved before this option have it on
            o.optJSONArray("schedules")?.let { a -> List(a.length()) { FocusSchedule.fromJson(a.getJSONObject(it)) } }.orEmpty())
    }

    private fun toJson(list: FocusList) = JSONObject()
        .put("id", list.id).put("name", list.name).put("apps", JSONArray(list.apps)).put("dnd", list.dnd)
        .put("schedules", JSONArray(list.schedules.map { it.toJson() }))
        .apply { list.look.forEach { (part, value) -> put(part.key, value) } }

    /** A list as text, to hand it from one screen to another before it's saved. */
    fun pack(list: FocusList): String = toJson(list).toString()
    fun unpack(text: String): FocusList = fromJson(JSONObject(text))

    private fun write(prefs: Prefs, lists: List<FocusList>) {
        prefs.focusListsJson = JSONArray(lists.map { toJson(it) }).toString()
    }

    fun find(prefs: Prefs, id: String?): FocusList? = lists(prefs).firstOrNull { it.id == id }

    fun newId(): String = UUID.randomUUID().toString()

    /** Creates the list, or replaces the one with the same id. */
    fun save(ctx: Context, prefs: Prefs, list: FocusList) {
        val all = lists(prefs)
        write(prefs, if (all.any { it.id == list.id }) all.map { if (it.id == list.id) list else it } else all + list)
        apply(ctx, prefs) // it may be the one in use, or one that should start now
    }

    /** Deletes the list; if it's the one in use, focus mode ends. */
    fun delete(ctx: Context, prefs: Prefs, id: String) {
        if (prefs.focusListId == id) prefs.setFocus(null, 0)
        write(prefs, lists(prefs).filter { it.id != id })
        apply(ctx, prefs)
        FocusHistory.forget(ctx, id)
    }

    /**
     * Whether using [apps] in a focus list needs the PIN. In simple mode, only when one of them is
     * outside it, since focus mode would open it; during a scheduled session, always.
     */
    fun needsPin(prefs: Prefs, apps: Collection<String>) =
        scheduled(prefs) || !prefs.unlocked && !prefs.allowedApps.containsAll(apps)

    /**
     * A scheduled session is running: until it ends, the PIN is needed to end it and for whatever
     * would get around it (another list, changes to the lists, settings...).
     */
    fun scheduled(prefs: Prefs) = manual(prefs) == null && plan(prefs).current != null && prefs.hasPin()

    // ---------- Ready-made lists ----------

    /**
     * Saves the ready-made lists made by [sampleLists]. Only once (on the main thread, so it can't
     * race with the user's own changes); they are regular lists, which can be edited and deleted.
     */
    fun addSamples(prefs: Prefs, samples: List<FocusList>) {
        if (prefs.focusSamplesAdded) return
        prefs.focusSamplesAdded = true
        if (samples.isNotEmpty()) write(prefs, lists(prefs) + samples)
    }

    /**
     * Two lists to start with, from the apps this phone has: "Work and study" and "Essentials".
     * Many system calls (the full app list and one query per kind of app): call it off the main thread.
     */
    @BackgroundThread
    fun sampleLists(ctx: Context): List<FocusList> {
        val samples = mutableListOf<FocusList>()
        val personal = Apps.launchable(ctx).filterNot { it.isWork }
        val installed = personal.map { it.key }.toSet()

        fun category(c: String) = Intent(Intent.ACTION_MAIN).addCategory(c)
        /** App that opens [intent]: the default one or, without a default, the first installed. */
        fun appFor(intent: Intent): String? {
            val pm = ctx.packageManager
            return (listOfNotNull(pm.resolveActivity(intent, 0)) + pm.queryIntentActivities(intent, 0))
                .map { it.activityInfo.packageName }.firstOrNull { it in installed }
        }
        fun add(name: Int, apps: List<String?>) {
            val found = apps.filterNotNull().filter { it in installed }.distinct().take(MAX_SAMPLE_APPS)
            if (found.isNotEmpty()) samples += FocusList(newId(), ctx.getString(name), found)
        }

        val productivity = personal
            .filter { it.info.applicationInfo.category == ApplicationInfo.CATEGORY_PRODUCTIVITY }.map { it.key }
        add(R.string.focus_sample_work, listOf(
            appFor(category(Intent.CATEGORY_APP_EMAIL)),
            appFor(category(Intent.CATEGORY_APP_CALENDAR)),
            appFor(category(Intent.CATEGORY_APP_BROWSER)),
            appFor(category(Intent.CATEGORY_APP_CALCULATOR)),
        ) + productivity)
        add(R.string.focus_sample_essentials, listOf(
            appFor(Intent(Intent.ACTION_DIAL, Uri.parse("tel:"))),
            appFor(category(Intent.CATEGORY_APP_MESSAGING)),
            WHATSAPP, // the main messaging app in many countries, and no intent category finds it
            appFor(category(Intent.CATEGORY_APP_CONTACTS)),
            appFor(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)),
            appFor(category(Intent.CATEGORY_APP_MAPS)),
            appFor(Intent(AlarmClock.ACTION_SHOW_ALARMS)),
        ))
        return samples
    }

    private const val WHATSAPP = "com.whatsapp"
    private const val MAX_SAMPLE_APPS = 8

    // ---------- Session ----------

    /** The session running now, or null (none, or its time is up). */
    fun session(prefs: Prefs): FocusSession? = manual(prefs) ?: plan(prefs).current

    /** The session started by hand, or null. */
    private fun manual(prefs: Prefs): FocusSession? {
        val list = find(prefs, prefs.focusListId ?: return null) ?: return null
        val until = prefs.focusUntil
        if (until == 0L) return FocusSession(list, null)
        return if (Clock.now() < until) FocusSession(list, until) else null
    }

    /** [until] null = until it's turned off. The home screen applies it: open it right after. */
    fun start(ctx: Context, prefs: Prefs, list: FocusList, until: Long?) {
        prefs.setFocus(list.id, until ?: 0)
        prefs.focusApplied = list.id
        FocusHistory.track(ctx, session(prefs))
        Dnd.sync(ctx, prefs)
        setAlarm(ctx, prefs)
    }

    /**
     * Ends the current session (ask for the PIN first if [scheduled]). After one started by hand, a list
     * scheduled for this time takes over, unless [all]: it would be a way around the PIN.
     */
    fun stop(ctx: Context, prefs: Prefs, all: Boolean = false) {
        if (all || manual(prefs) == null) prefs.focusSkippedAt = Clock.now()
        prefs.setFocus(null, 0)
        prefs.focusApplied = null
        sync(ctx, prefs)
    }

    /**
     * Notices that a session started or ended by itself, or that the time chosen for normal mode is
     * up: Do Not Disturb follows, the user is told and
     * the next alarm is set. Returns true when that happened: the home screen must show the new mode.
     */
    fun sync(ctx: Context, prefs: Prefs): Boolean {
        val applied = prefs.focusApplied
        val normalEnded = prefs.endNormalIfOver()
        if (prefs.focusListId != null && manual(prefs) == null) prefs.setFocus(null, 0)
        val now = Clock.now()
        val lists = lists(prefs)
        if (lists.any { l -> l.schedules.any { it.isOver(now) } })
            write(prefs, lists.map { l -> l.copy(schedules = l.schedules.filterNot { it.isOver(now) }) })
        val session = session(prefs)
        val list = session?.list
        FocusHistory.track(ctx, session)
        Dnd.sync(ctx, prefs)
        setAlarm(ctx, prefs)
        if (list?.id == applied) {
            // During focus mode nothing changes on the screen: simple mode shows up when it ends.
            if (!normalEnded || list != null) return false
            Toast.makeText(ctx, ctx.getString(R.string.simple_mode_active), Toast.LENGTH_LONG).show()
            return true
        }
        prefs.focusApplied = list?.id
        val text = if (list != null) ctx.getString(R.string.focus_active, list.name) else ctx.getString(R.string.focus_ended)
        Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()
        return true
    }

    /** [sync], and opens the home screen if the app in use may not be allowed anymore. */
    fun apply(ctx: Context, prefs: Prefs) {
        // Without restrictions left, whoever is using an app isn't interrupted; the full lock, though,
        // can only be ended by the home screen.
        if (sync(ctx, prefs) && (prefs.restricted || Kiosk.isActive(ctx))) NormalModeService.goHome(ctx)
    }

    // ---------- Schedules ----------

    /** The scheduled session of the moment and when the schedules have to be looked at again. */
    private class Plan(val current: FocusSession?, val next: Long?, val key: List<Any?>, val validFrom: Long) {
        fun isValid(key: List<Any?>, now: Long) =
            key == this.key && now >= validFrom && now < (next ?: Long.MAX_VALUE) && now - validFrom < 24 * 3600_000L
    }

    private class Window(val list: FocusList, val schedule: FocusSchedule, val time: LongRange)

    // Kept until the next start or end: the protection asks several times a second.
    private var lastPlan: Plan? = null

    @Synchronized
    private fun plan(prefs: Prefs): Plan {
        val now = Clock.now()
        val zone = ZoneId.systemDefault()
        // Later than now: the phone's clock was wrong.
        val skipped = prefs.focusSkippedAt.takeIf { it <= now } ?: 0
        val lists = lists(prefs)
        val key = listOf(prefs.focusListsJson, zone, skipped)
        lastPlan?.takeIf { it.isValid(key, now) }?.let { return it }

        val windows = lists.flatMap { l -> l.schedules.flatMap { s -> s.upcoming(now, zone).map { Window(l, s, it) } } }
            // A schedule created after focus mode was ended still starts.
            .filterNot { it.time.first <= skipped && it.schedule.createdAt <= skipped }
        fun at(t: Long) = windows.filter { t in it.time }.maxByOrNull { it.schedule.createdAt }?.list
        val changes = windows.flatMap { listOf(it.time.first, it.time.last + 1) }.filter { it > now }.distinct().sorted()
        val list = at(now)
        val current = list?.let { l -> FocusSession(l, changes.firstOrNull { at(it)?.id != l.id }) }
        return Plan(current, changes.firstOrNull(), key, now).also { lastPlan = it }
    }

    /** When focus mode may start, change or end by itself next, or normal mode may end, or null. */
    fun nextChange(prefs: Prefs): Long? =
        listOfNotNull(manual(prefs)?.until, plan(prefs).next, prefs.normalUntil).minOrNull()

    /** Schedules of other lists at the same time as [schedule], from the list [listId]. */
    fun overlaps(prefs: Prefs, listId: String, schedule: FocusSchedule): List<Pair<FocusList, FocusSchedule>> =
        lists(prefs).filter { it.id != listId }.flatMap { l -> l.schedules.filter { it.overlaps(schedule) }.map { l to it } }

    /** Time of the alarm already set by this process (-1 = not known: Android forgets it on a restart). */
    private var alarmAt: Long? = -1

    private fun setAlarm(ctx: Context, prefs: Prefs) {
        val at = nextChange(prefs)
        if (at == alarmAt) return
        val alarms = ctx.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(ctx, 0, Intent(ctx, FocusReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        when {
            at == null -> alarms.cancel(intent)
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms() ->
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
            else -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent) // may be a few minutes late
        }
        alarmAt = at
    }

    /** "Until 3:30 PM" or "Until I turn it off". */
    fun untilText(ctx: Context, until: Long?): String =
        if (until == null) ctx.getString(R.string.focus_until_off)
        else ctx.getString(R.string.focus_until, DateFormat.getTimeFormat(ctx).format(Date(until)))
}
