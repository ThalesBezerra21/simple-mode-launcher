package com.modosimples.launcher

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.UserManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telecom.TelecomManager

/**
 * Holds back the notifications of apps that aren't allowed now: always in focus mode and, with
 * [Prefs.hideNotifications], in simple mode. They aren't deleted: Android snoozes them, and they
 * come back as soon as the app is allowed again (the mode ended, the app was added...).
 *
 * Needs "notification access", granted by the user in the system settings.
 */
class NotificationHider : NotificationListenerService() {

    private lateinit var prefs: Prefs
    private lateinit var held: SharedPreferences
    private lateinit var worker: HandlerThread
    private lateinit var handler: Handler

    private val syncTask = Runnable { sync() }
    /** Mode, lists or setting changed. Kept in a field: SharedPreferences only holds a weak reference. */
    private val onPrefsChange = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> scheduleSync(0) }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        held = getSharedPreferences("held_notifications", Context.MODE_PRIVATE)
        worker = HandlerThread("notification-hider").apply { start() }
        handler = Handler(worker.looper)
    }

    override fun onListenerConnected() {
        prefs.addListener(onPrefsChange)
        scheduleSync(0)
    }

    override fun onListenerDisconnected() = prefs.removeListener(onPrefsChange)

    override fun onDestroy() {
        prefs.removeListener(onPrefsChange)
        worker.quitSafely()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        handler.post { guarded { if (shouldHide(sbn)) hold(sbn) } }
    }

    private fun scheduleSync(delay: Long) {
        handler.removeCallbacks(syncTask)
        handler.postDelayed(syncTask, delay)
    }

    /** Applies the current mode: holds what is showing and shouldn't, and releases what may show again. */
    private fun sync() = guarded {
        val allowed = allowedNow(prefs)
        for ((key, app) in held.all) {
            if (allowed != null && app !in allowed) continue
            held.edit().remove(key).apply()
            // Android has no "unsnooze" for apps: snoozing again, for an instant, replaces the time.
            snoozeNotification(key, RELEASE_MS)
        }
        if (allowed == null) return@guarded
        activeNotifications?.forEach { if (shouldHide(it)) hold(it) }
        // Focus mode also ends by itself, when its time is up.
        prefs.focus?.until?.let { scheduleSync((it - System.currentTimeMillis()).coerceAtLeast(0) + 500) }
    }

    private fun hold(sbn: StatusBarNotification) {
        // Saved first: a held notification must be released even if this process dies.
        held.edit().putString(sbn.key, appKey(sbn)).apply()
        snoozeNotification(sbn.key, holdTime())
    }

    /**
     * How long to hold. Whatever is still not allowed when the time is up is held again.
     * Before Android 11 a held notification can't be released early, so the time is short there.
     */
    private fun holdTime(): Long {
        val max = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) MAX_HOLD_MS else MAX_HOLD_OLD_MS
        val left = prefs.focus?.until?.let { it - System.currentTimeMillis() } ?: return max
        return left.coerceIn(RELEASE_MS, max)
    }

    private fun shouldHide(sbn: StatusBarNotification): Boolean {
        val allowed = allowedNow(prefs) ?: return false
        // Music, navigation, downloads, ongoing calls: Android doesn't let them be put aside.
        if (!sbn.isClearable || sbn.notification.category == Notification.CATEGORY_ALARM) return false
        if (sbn.packageName == packageName) return false
        if (sbn.packageName == getSystemService(TelecomManager::class.java)?.defaultDialerPackage) return false
        val key = appKey(sbn)
        // Only apps with an icon: system parts (emergency alerts, low battery...) always show.
        return key !in allowed && Apps.launchable(this).any { it.key == key }
    }

    /** Same key as [AppEntry.key]. */
    private fun appKey(sbn: StatusBarNotification): String =
        if (sbn.user == Process.myUserHandle()) sbn.packageName
        else "${sbn.packageName}@${getSystemService(UserManager::class.java).getSerialNumberForUser(sbn.user)}"

    /** The system refuses these calls if the access is taken away meanwhile: nothing to do then. */
    private inline fun guarded(action: () -> Unit) {
        try { action() } catch (_: SecurityException) { }
    }

    companion object {
        private const val RELEASE_MS = 1L
        private const val MAX_HOLD_MS = 24 * 60 * 60_000L
        private const val MAX_HOLD_OLD_MS = 30 * 60_000L

        /** Apps whose notifications may show now, or null when nothing is hidden. */
        fun allowedNow(prefs: Prefs): Collection<String>? {
            prefs.focus?.let { return it.list.apps }
            // Without a PIN the app isn't set up yet.
            return if (!prefs.unlocked && prefs.hideNotifications && prefs.hasPin()) prefs.allowedApps else null
        }

        private fun component(ctx: Context) = ComponentName(ctx, NotificationHider::class.java)

        fun hasAccess(ctx: Context): Boolean =
            Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners").orEmpty()
                .split(':').any { ComponentName.unflattenFromString(it) == component(ctx) }

        /** System screen where the access is granted (straight on the app's page, if possible). */
        fun accessIntent(ctx: Context): Intent {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val direct = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(ctx).flattenToString())
                if (ctx.packageManager.resolveActivity(direct, 0) != null) return direct
            }
            return Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        }
    }
}
