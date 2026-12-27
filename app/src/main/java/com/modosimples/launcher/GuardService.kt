package com.modosimples.launcher

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/**
 * Simple mode protection without full lock (accessibility service).
 *
 * The recent apps screen is drawn by the system launcher (Pixel Launcher,
 * One UI…), not by this app, so it shows the recent apps and the system
 * wallpaper. With simple mode on, as soon as a screen of an app that isn't
 * allowed shows up (recents, an app opened from recents or from a notification,
 * the settings…), this service goes back to the simple screen.
 *
 * With full lock (Device Owner) on it does nothing: Android already blocks it.
 */
class GuardService : AccessibilityService() {

    private var lastHome = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val prefs = Prefs(this)
        if (!prefs.restricted || !prefs.hasPin() || Kiosk.isActive(this)) return
        if (Guard.isAllowed(this, pkg, prefs, event.className?.toString())) return

        val now = SystemClock.elapsedRealtime()
        if (now - lastHome < 300) return
        lastHome = now
        performGlobalAction(GLOBAL_ACTION_HOME)
        // Ensures the simple screen even if the Home button leads to another launcher.
        try {
            startActivity(Intent(this, HomeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .putExtra(HomeActivity.EXTRA_BLOCKED, pkg))
        } catch (_: Exception) { }
    }

    override fun onInterrupt() {}

    companion object {
        fun isEnabled(ctx: Context): Boolean {
            val me = ComponentName(ctx, GuardService::class.java)
            val list = Settings.Secure.getString(ctx.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return list.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}
