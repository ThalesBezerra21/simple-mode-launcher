package com.modosimples.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.text.format.DateFormat
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date
import java.util.UUID

/**
 * A named set of apps (same keys as [Prefs.allowedApps]) that focus mode allows.
 * [look] = what it changes in the look of the simple screen while it's on (see [FocusLook]).
 * [dnd] = turns on Do Not Disturb meanwhile (see [Dnd]).
 */
data class FocusList(
    val id: String, val name: String, val apps: List<String>,
    val look: Map<LookPart, String> = emptyMap(), val dnd: Boolean = true,
)

/** Focus mode running now. [until] = end time, or null = until the user turns it off. */
data class FocusSession(val list: FocusList, val until: Long?)

/**
 * Focus mode: for some time (or until it's turned off) only the apps of one list open.
 *
 * It sits on top of the current mode and doesn't change it: when it ends, the phone goes back to
 * normal mode or to simple mode, whichever it was in. That's why ending it never needs the PIN,
 * while starting it or editing the lists from simple mode does (a list may have other apps).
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
            o.optBoolean("dnd", true)) // lists saved before this option have it on
    }

    private fun toJson(list: FocusList) = JSONObject()
        .put("id", list.id).put("name", list.name).put("apps", JSONArray(list.apps)).put("dnd", list.dnd)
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
        Dnd.sync(ctx, prefs) // it may be the one in use
    }

    /** Deletes the list; if it's the one in use, focus mode ends. */
    fun delete(ctx: Context, prefs: Prefs, id: String) {
        if (prefs.focusListId == id) stop(ctx, prefs)
        write(prefs, lists(prefs).filter { it.id != id })
    }

    /**
     * In simple mode, whether using [apps] in a focus list needs the PIN: only when one of them
     * is outside simple mode, since focus mode would open it.
     */
    fun needsPin(prefs: Prefs, apps: Collection<String>) =
        !prefs.unlocked && !prefs.allowedApps.containsAll(apps)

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
    fun session(prefs: Prefs): FocusSession? {
        val list = find(prefs, prefs.focusListId ?: return null) ?: return null
        val until = prefs.focusUntil
        if (until == 0L) return FocusSession(list, null)
        return if (System.currentTimeMillis() < until) FocusSession(list, until) else null
    }

    /** [until] null = until it's turned off. The home screen applies it: open it right after. */
    fun start(ctx: Context, prefs: Prefs, list: FocusList, until: Long?) {
        prefs.setFocus(list.id, until ?: 0)
        Dnd.sync(ctx, prefs)
    }

    fun stop(ctx: Context, prefs: Prefs) {
        prefs.setFocus(null, 0)
        Dnd.sync(ctx, prefs)
    }

    /** If the time of a session is up, clears it and tells the user. Returns true when that happened. */
    fun expire(ctx: Context, prefs: Prefs): Boolean {
        if (prefs.focusListId == null || session(prefs) != null) return false
        stop(ctx, prefs)
        Toast.makeText(ctx, ctx.getString(R.string.focus_ended), Toast.LENGTH_LONG).show()
        return true
    }

    /** "Until 3:30 PM" or "Until I turn it off". */
    fun untilText(ctx: Context, session: FocusSession): String =
        if (session.until == null) ctx.getString(R.string.focus_until_off)
        else ctx.getString(R.string.focus_until, DateFormat.getTimeFormat(ctx).format(Date(session.until)))
}
