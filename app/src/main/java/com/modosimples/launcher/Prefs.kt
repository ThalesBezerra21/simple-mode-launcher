package com.modosimples.launcher

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class Prefs(ctx: Context) : ScreenLook {
    private val app = ctx.applicationContext
    private val sp = ctx.applicationContext.getSharedPreferences("modo_simples", Context.MODE_PRIVATE)

    /** Packages shown in simple mode, in the order they appear. */
    var allowedApps: List<String>
        get() = sp.getString(KEY_APPS, "")!!.split(',').filter { it.isNotBlank() }
        set(v) = sp.edit().putString(KEY_APPS, v.joinToString(",")).apply()

    /**
     * true = normal mode unlocked; false = simple mode, also when the time chosen in [unlock] is up.
     * Setting it takes that time away: normal mode then stays until it's turned off.
     */
    var unlocked: Boolean
        get() = sp.getBoolean(KEY_UNLOCKED, false) && !normalIsOver()
        set(v) = setMode(normal = v, until = null)

    /** End of the normal mode in use, or null = until it's turned off (or simple mode is on). */
    val normalUntil: Long? get() = sp.getLong(KEY_NORMAL_UNTIL, 0).takeIf { it != 0L }

    private fun normalIsOver() = normalUntil?.let { Clock.now() >= it } == true

    /** Turns normal mode on. [until] null = until it's turned off; if it passed while the PIN was typed, does nothing. */
    fun unlock(until: Long?) {
        if (until == null || until > Clock.now()) setMode(normal = true, until)
    }

    /** Records the return to simple mode, at the planned time, if the one of normal mode is up. */
    fun endNormalIfOver(): Boolean {
        if (!normalIsOver()) return false
        saveMode(normal = false, until = null, at = normalUntil!!)
        return true
    }

    private fun setMode(normal: Boolean, until: Long?) {
        endNormalIfOver()
        if (unlocked != normal || normalUntil != until) saveMode(normal, until, Clock.now())
    }

    /** Saved with commit() on purpose: the mode change can't be lost if the process dies right after. */
    @android.annotation.SuppressLint("ApplySharedPref")
    private fun saveMode(normal: Boolean, until: Long?, at: Long) {
        val edit = sp.edit().putLong(KEY_NORMAL_UNTIL, until ?: 0)
        if (sp.getBoolean(KEY_UNLOCKED, false) != normal) {
            Stats.logModeChange(app, normal, at)
            edit.putBoolean(KEY_UNLOCKED, normal).putLong(KEY_MODE_SINCE, at)
        }
        edit.commit()
    }

    // ---------- Focus mode (see [Focus]) ----------

    /** Focus mode running now, or null. */
    val focus: FocusSession? get() = Focus.session(this)

    /** Only some apps may open now: simple mode or focus mode. */
    val restricted: Boolean get() = !unlocked || focus != null

    /** Settings and changes need the PIN now: simple mode or a scheduled focus session. */
    val pinLocked: Boolean get() = !unlocked || Focus.scheduled(this)

    /** Apps that may open while [restricted]: the focus list, or the simple mode apps. */
    val activeApps: List<String> get() = focus?.list?.apps ?: allowedApps

    /** Look of the app now: the one of the focus list in use, or the default one. */
    val activeLook: ScreenLook get() = focus?.let { FocusLook(this, it.list.look) } ?: this

    /** Focus lists, as JSON (read and written by [Focus]). */
    var focusListsJson: String
        get() = sp.getString(KEY_FOCUS_LISTS, "[]")!!
        set(v) = sp.edit().putString(KEY_FOCUS_LISTS, v).apply()

    /** List of the session started by hand, even if its time is already up; null = none. */
    val focusListId: String? get() = sp.getString(KEY_FOCUS_LIST, null)

    /** End of the session started by hand (0 = until it's turned off). */
    val focusUntil: Long get() = sp.getLong(KEY_FOCUS_UNTIL, 0)

    /** When the user last ended focus mode: the scheduled times running then don't come back. */
    var focusSkippedAt: Long
        get() = sp.getLong(KEY_FOCUS_SKIPPED, 0)
        set(v) = sp.edit().putLong(KEY_FOCUS_SKIPPED, v).apply()

    /**
     * List of the last session the app reacted to (see [Focus.sync]), or null. Before schedules
     * existed it wasn't saved: a session running during the update was started by hand.
     */
    var focusApplied: String?
        get() = sp.getString(KEY_FOCUS_APPLIED, focusListId.orEmpty())!!.ifEmpty { null }
        set(v) = sp.edit().putString(KEY_FOCUS_APPLIED, v.orEmpty()).apply()

    /** Focus mode turned Do Not Disturb on, and must turn it off (see [Dnd]). */
    var dndOn: Boolean
        get() = sp.getBoolean(KEY_DND_ON, false)
        set(v) = sp.edit().putBoolean(KEY_DND_ON, v).apply()

    /** The popup that explains focus mode was already shown. */
    var focusHelpSeen: Boolean
        get() = sp.getBoolean(KEY_FOCUS_HELP, false)
        set(v) = sp.edit().putBoolean(KEY_FOCUS_HELP, v).apply()

    /** The ready-made lists were already created (once: deleted ones don't come back). */
    var focusSamplesAdded: Boolean
        get() = sp.getBoolean(KEY_FOCUS_SAMPLES, false)
        set(v) = sp.edit().putBoolean(KEY_FOCUS_SAMPLES, v).apply()

    fun setFocus(listId: String?, until: Long) =
        sp.edit().putString(KEY_FOCUS_LIST, listId).putLong(KEY_FOCUS_UNTIL, until).apply()

    /** Since when the current mode has been on. */
    val modeSince: Long
        get() {
            if (!sp.contains(KEY_MODE_SINCE)) sp.edit().putLong(KEY_MODE_SINCE, Clock.now()).apply()
            return sp.getLong(KEY_MODE_SINCE, 0)
        }

    /** Component (package/class) of the launcher used in normal mode, or null for our own list. */
    var normalLauncher: String?
        get() = sp.getString(KEY_NORMAL_LAUNCHER, null)
        set(v) = sp.edit().putString(KEY_NORMAL_LAUNCHER, v).apply()

    var autoLockOnScreenOff: Boolean
        get() = sp.getBoolean(KEY_AUTOLOCK, true)
        set(v) = sp.edit().putBoolean(KEY_AUTOLOCK, v).apply()

    /** "Not now" on the usage access request: doesn't ask again before this time. */
    var usagePromptSnoozedUntil: Long
        get() = sp.getLong(KEY_USAGE_PROMPT_SNOOZE, 0)
        set(v) = sp.edit().putLong(KEY_USAGE_PROMPT_SNOOZE, v).apply()

    // ---------- Appearance ----------

    /** "preset:N" (built-in background) or "image" (chosen photo). */
    override var wallpaper: String
        get() = sp.getString(KEY_WALLPAPER, "preset:1")!!
        set(v) = sp.edit().putString(KEY_WALLPAPER, v).apply()

    /** Theme of the app's screens: [Theme.MODE_DARK], _LIGHT, _SYSTEM or _WALLPAPER (background colors, the default). */
    override var themeMode: Int
        get() = sp.getInt(KEY_THEME, Theme.MODE_WALLPAPER)
        set(v) = sp.edit().putInt(KEY_THEME, v).apply()

    /** Also use the chosen background on the device's lock screen. */
    var lockScreenWallpaper: Boolean
        get() = sp.getBoolean(KEY_LOCK_WALLPAPER, false)
        set(v) = sp.edit().putBoolean(KEY_LOCK_WALLPAPER, v).apply()

    /** 0 = small (3 per row), 1 = medium (2 per row), 2 = large (list). */
    override var iconSize: Int
        get() = sp.getInt(KEY_ICON_SIZE, 1)
        set(v) = sp.edit().putInt(KEY_ICON_SIZE, v).apply()

    /** 0 = app colors, 1 = glass, 2 = dark, 3 = no background (icon only). */
    override var tileStyle: Int
        get() = sp.getInt(KEY_TILE_STYLE, 0)
        set(v) = sp.edit().putInt(KEY_TILE_STYLE, v).apply()

    /** Show the name below (or next to) each app on the simple screen. */
    override var showLabels: Boolean
        get() = sp.getBoolean(KEY_SHOW_LABELS, true)
        set(v) = sp.edit().putBoolean(KEY_SHOW_LABELS, v).apply()

    /** Chosen icon pack (package name), or null for the system icons. */
    override var iconPack: String?
        get() = sp.getString(KEY_ICON_PACK, null)
        set(v) = sp.edit().putString(KEY_ICON_PACK, v).apply()

    /** Font of the app's screens (id from [Fonts.ALL]). */
    var appFont: String
        get() = sp.getString(KEY_APP_FONT, Fonts.DEFAULT)!!
        set(v) = sp.edit().putString(KEY_APP_FONT, v).apply()

    /** Font of the app names and the clock on the simple screen (id from [Fonts.ALL]). */
    override var labelFont: String
        get() = sp.getString(KEY_LABEL_FONT, Fonts.DEFAULT)!!
        set(v) = sp.edit().putString(KEY_LABEL_FONT, v).apply()

    /** Surprise of the day: background, fonts and icon pack drawn once a day (see [DailyShuffle]). */
    var dailyShuffle: Boolean
        get() = sp.getBoolean(KEY_DAILY_SHUFFLE, false)
        set(v) = sp.edit().putBoolean(KEY_DAILY_SHUFFLE, v).apply()

    /** Day (epoch, in the local time zone) of the last surprise of the day draw. */
    var dailyShuffleDay: Long
        get() = sp.getLong(KEY_DAILY_SHUFFLE_DAY, -1)
        set(v) = sp.edit().putLong(KEY_DAILY_SHUFFLE_DAY, v).apply()

    /** Copy of all preferences: comparing two copies tells whether anything changed. */
    fun snapshot(): Map<String, *> = sp.all

    // ---------- PIN ----------

    fun hasPin() = sp.contains(KEY_PIN_HASH)

    /** commit() on purpose: a new PIN can't be lost if the process dies right after. */
    @android.annotation.SuppressLint("ApplySharedPref")
    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        sp.edit()
            .putString(KEY_PIN_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_PIN_HASH, hash(pin, salt))
            .commit()
    }

    fun checkPin(pin: String): Boolean {
        val salt = Base64.decode(sp.getString(KEY_PIN_SALT, null) ?: return false, Base64.NO_WRAP)
        val expected = sp.getString(KEY_PIN_HASH, null) ?: return false
        return MessageDigest.isEqual(hash(pin, salt).toByteArray(), expected.toByteArray())
    }

    private fun hash(pin: String, salt: ByteArray): String {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 20_000, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return Base64.encodeToString(key, Base64.NO_WRAP)
    }

    // ---------- Protection against repeated attempts ----------

    /** Milliseconds left of lockout after too many wrong attempts (0 = unlocked). */
    fun lockoutRemainingMs(): Long =
        (sp.getLong(KEY_LOCKOUT_UNTIL, 0) - Clock.now()).coerceAtLeast(0)

    fun registerFailure() {
        val n = sp.getInt(KEY_FAILS, 0) + 1
        val edit = sp.edit().putInt(KEY_FAILS, n)
        if (n >= MAX_FREE_ATTEMPTS) {
            val wait = (30_000L shl (n - MAX_FREE_ATTEMPTS).coerceAtMost(5)).coerceAtMost(15 * 60_000L)
            edit.putLong(KEY_LOCKOUT_UNTIL, Clock.now() + wait)
        }
        edit.apply()
    }

    fun resetFailures() = sp.edit().putInt(KEY_FAILS, 0).putLong(KEY_LOCKOUT_UNTIL, 0).apply()

    companion object {
        private const val KEY_APPS = "allowed_apps"
        private const val KEY_UNLOCKED = "unlocked"
        private const val KEY_NORMAL_UNTIL = "normal_until"
        private const val KEY_MODE_SINCE = "mode_since"
        private const val KEY_NORMAL_LAUNCHER = "normal_launcher"
        private const val KEY_FOCUS_LISTS = "focus_lists"
        private const val KEY_FOCUS_LIST = "focus_list"
        private const val KEY_FOCUS_HELP = "focus_help_seen"
        private const val KEY_FOCUS_SAMPLES = "focus_samples_added"
        private const val KEY_DND_ON = "focus_dnd_on"
        private const val KEY_FOCUS_UNTIL = "focus_until"
        private const val KEY_FOCUS_SKIPPED = "focus_skipped_at"
        private const val KEY_FOCUS_APPLIED = "focus_applied"
        private const val KEY_WALLPAPER = "wallpaper"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_LOCK_WALLPAPER = "lock_screen_wallpaper"
        private const val KEY_ICON_SIZE = "icon_size"
        private const val KEY_TILE_STYLE = "tile_style"
        private const val KEY_SHOW_LABELS = "show_labels"
        private const val KEY_ICON_PACK = "icon_pack"
        private const val KEY_APP_FONT = "app_font"
        private const val KEY_LABEL_FONT = "label_font"
        private const val KEY_DAILY_SHUFFLE = "daily_shuffle"
        private const val KEY_DAILY_SHUFFLE_DAY = "daily_shuffle_day"
        private const val KEY_AUTOLOCK = "autolock_screen_off"
        private const val KEY_USAGE_PROMPT_SNOOZE = "usage_prompt_snooze"
        private const val KEY_PIN_HASH = "pin_hash"
        private const val KEY_PIN_SALT = "pin_salt"
        private const val KEY_FAILS = "failed_attempts"
        private const val KEY_LOCKOUT_UNTIL = "lockout_until"
        private const val MAX_FREE_ATTEMPTS = 5
    }
}
