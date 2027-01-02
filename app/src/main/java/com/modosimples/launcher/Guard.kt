package com.modosimples.launcher

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager

/** Which screens may stay open in simple mode and in focus mode (used by [UsageGuardService]). */
object Guard {

    /** Status bar, system dialogs, calls and the apps' permission requests. */
    private val ALWAYS = setOf(
        "android",
        "com.android.systemui",
        "com.android.server.telecom",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
    )

    /**
     * The Play Store and the Google app, which allowed apps open for purchases, updates, reviews, voice
     * or image search... Android doesn't tell who opened an app, so they may open from anywhere, also
     * with full lock (see [Kiosk]).
     */
    val GOOGLE_APPS = setOf("com.android.vending", "com.google.android.googlequicksearchbox")

    private val PICKERS = setOf(
        "com.android.documentsui",
        "com.google.android.documentsui",
        "com.android.providers.media",
        "com.android.providers.media.module",
        "com.google.android.providers.media.module",
    )

    /** Screen where any screen saver runs (from any package). */
    private const val DREAM_ACTIVITY = "android.service.dreams.DreamActivity"

    /** [cls] = class of the open screen, when known. */
    fun isAllowed(ctx: Context, pkg: String, prefs: Prefs, cls: String? = null): Boolean {
        // Screen saver (while charging): without this the simple screen would interrupt it.
        if (cls == DREAM_ACTIVITY) return true
        if (pkg == ctx.packageName || pkg in ALWAYS || pkg in GOOGLE_APPS) return true
        if (prefs.activeApps.any { Apps.packageOf(it) == pkg }) return true
        if (pkg in Kiosk.externalPackages) return true
        // Photo/file picker: on Android 13+ it may come from another package.
        if (Kiosk.externalPackages.isNotEmpty() && pkg in PICKERS) return true
        // Installing an update: Android's confirmation and whoever checks the app.
        if (Updates.mayOpen(pkg)) return true
        // Default dialer: incoming calls.
        if (pkg == ctx.getSystemService(TelecomManager::class.java)?.defaultDialerPackage) return true
        // Share, choose app/photo/file, print...
        if (isSystemFunction(ctx, pkg)) return true
        // Keyboards.
        return ctx.getSystemService(InputMethodManager::class.java)
            ?.enabledInputMethodList?.any { it.packageName == pkg } == true
    }

    /** Result of [isSystemFunction] per package: only changes with a system update. */
    private val systemFunctions = HashMap<String, Boolean>()

    /**
     * System functions that the allowed apps call: the share sheet, the app picker,
     * the photo and file pickers, Quick Share, printing, the recents screen...
     * Each Android version and each manufacturer uses different packages, so instead of a
     * list the rule is: a system app with no icon in the app list (it can't be opened on its own).
     *
     * The recents screen (system launcher) is included on purpose: an outside app
     * chosen there is closed as soon as it shows up, with the simple screen notice.
     * Settings, Camera, Gallery etc. have an icon and stay blocked ([GOOGLE_APPS] are the exception).
     * A package this app can't see (Android 11+ visibility) counts as blocked.
     */
    private fun isSystemFunction(ctx: Context, pkg: String): Boolean = synchronized(systemFunctions) {
        systemFunctions.getOrPut(pkg) {
            val pm = ctx.packageManager
            val info = try {
                pm.getApplicationInfo(pkg, 0)
            } catch (_: PackageManager.NameNotFoundException) {
                return@getOrPut false
            }
            val system = info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            system && pm.getLaunchIntentForPackage(pkg) == null
        }
    }
}
