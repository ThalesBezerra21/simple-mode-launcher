package com.modosimples.launcher

import android.content.Context
import android.text.format.DateFormat
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date
import java.util.UUID

/** A named set of apps (same keys as [Prefs.allowedApps]) that focus mode allows. */
data class FocusList(val id: String, val name: String, val apps: List<String>)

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
        List(array.length()) { i ->
            val o = array.getJSONObject(i)
            val apps = o.getJSONArray("apps")
            FocusList(o.getString("id"), o.getString("name"), List(apps.length()) { apps.getString(it) })
        }
    } catch (_: org.json.JSONException) {
        emptyList()
    }

    private fun write(prefs: Prefs, lists: List<FocusList>) {
        prefs.focusListsJson = JSONArray(lists.map {
            JSONObject().put("id", it.id).put("name", it.name).put("apps", JSONArray(it.apps))
        }).toString()
    }

    fun find(prefs: Prefs, id: String?): FocusList? = lists(prefs).firstOrNull { it.id == id }

    fun newId(): String = UUID.randomUUID().toString()

    /** Creates the list, or replaces the one with the same id. */
    fun save(prefs: Prefs, list: FocusList) {
        val all = lists(prefs)
        write(prefs, if (all.any { it.id == list.id }) all.map { if (it.id == list.id) list else it } else all + list)
    }

    /** Deletes the list; if it's the one in use, focus mode ends. */
    fun delete(prefs: Prefs, id: String) {
        if (prefs.focusListId == id) stop(prefs)
        write(prefs, lists(prefs).filter { it.id != id })
    }

    /** The session running now, or null (none, or its time is up). */
    fun session(prefs: Prefs): FocusSession? {
        val list = find(prefs, prefs.focusListId ?: return null) ?: return null
        val until = prefs.focusUntil
        if (until == 0L) return FocusSession(list, null)
        return if (System.currentTimeMillis() < until) FocusSession(list, until) else null
    }

    /** [until] null = until it's turned off. The home screen applies it: open it right after. */
    fun start(prefs: Prefs, list: FocusList, until: Long?) = prefs.setFocus(list.id, until ?: 0)

    fun stop(prefs: Prefs) = prefs.setFocus(null, 0)

    /** If the time of a session is up, clears it and tells the user. Returns true when that happened. */
    fun expire(ctx: Context, prefs: Prefs): Boolean {
        if (prefs.focusListId == null || session(prefs) != null) return false
        stop(prefs)
        Toast.makeText(ctx, ctx.getString(R.string.focus_ended), Toast.LENGTH_LONG).show()
        return true
    }

    /** "Until 3:30 PM" or "Until I turn it off". */
    fun untilText(ctx: Context, session: FocusSession): String =
        if (session.until == null) ctx.getString(R.string.focus_until_off)
        else ctx.getString(R.string.focus_until, DateFormat.getTimeFormat(ctx).format(Date(session.until)))
}
