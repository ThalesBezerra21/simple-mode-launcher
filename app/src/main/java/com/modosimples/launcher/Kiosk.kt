package com.modosimples.launcher

import android.app.Activity
import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.TelecomManager
import android.widget.Toast

/**
 * "Full lock": when the app is Device Owner, simple mode uses Android's Lock Task Mode.
 * That way the notification shade, the recents screen and switching launchers
 * are blocked, and only the allowed apps can be opened.
 *
 * Without Device Owner the launcher works normally, but a persistent user can still
 * get out through the notification shade / recents.
 */
object Kiosk {

    private fun dpm(ctx: Context) = ctx.getSystemService(DevicePolicyManager::class.java)

    fun isOwner(ctx: Context) = dpm(ctx).isDeviceOwnerApp(ctx.packageName)

    /** Makes sure this app stays the default launcher (only as Device Owner). */
    fun pinAsHome(ctx: Context) {
        if (!isOwner(ctx)) return
        val home = IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addCategory(Intent.CATEGORY_DEFAULT)
        }
        val admin = AdminReceiver.component(ctx)
        // Clears first: if the same rule is already registered, Android ignores it,
        // even when an app update wiped the launcher choice.
        dpm(ctx).clearPackagePersistentPreferredActivities(admin, ctx.packageName)
        dpm(ctx).addPersistentPreferredActivity(admin, home, ComponentName(ctx, HomeActivity::class.java))
    }

    /** System screens allowed for a moment (photo picker, uninstall, info). */
    private val extraPackages = linkedSetOf<String>()

    /** Packages allowed for a moment (also used by [Guard]). */
    val externalPackages: Set<String> get() = extraPackages

    private fun applyPackages(ctx: Context, prefs: Prefs) {
        val packages = linkedSetOf(ctx.packageName)
        // Only apps of the personal profile: the work profile has its own admin.
        packages += prefs.activeApps.filter { Apps.isPersonalKey(it) }
        // Default dialer: needed for incoming calls to show up.
        ctx.getSystemService(TelecomManager::class.java)?.defaultDialerPackage?.let { packages += it }
        packages += Guard.GOOGLE_APPS
        packages += extraPackages
        // The home screen calls this every time it goes back home: only talks to the system if something changed.
        if (packages == appliedPackages) return
        dpm(ctx).setLockTaskPackages(AdminReceiver.component(ctx), packages.toTypedArray())
        appliedPackages = packages
    }

    /** Last values passed to the system in this process (avoids repeated, expensive calls). */
    private var appliedPackages: Set<String>? = null
    private var configured = false
    private var appliedFeatures = -1

    /**
     * Allows, while full lock is on, the system app that handles [intent]
     * (e.g. the image picker or the uninstaller). Undone by [clearExternal].
     */
    fun allowExternal(ctx: Context, prefs: Prefs, intent: Intent) {
        val pm = ctx.packageManager
        val found = pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.activityInfo.packageName }
        if (found.isEmpty()) pm.resolveActivity(intent, 0)?.activityInfo?.packageName?.let { extraPackages += it }
        extraPackages += found
        if (isOwner(ctx)) applyPackages(ctx, prefs)
    }

    /** Opens a screen of another app from [a], allowed until coming back; with full lock on it doesn't open. */
    fun openOutside(a: Activity, prefs: Prefs, intent: Intent) {
        if (isActive(a)) {
            Toast.makeText(a, a.getString(R.string.available_in_normal_mode), Toast.LENGTH_LONG).show()
            return
        }
        if (prefs.restricted) allowExternal(a, prefs, intent)
        try {
            a.startActivity(intent)
        } catch (_: Exception) {
            clearExternal(a, prefs)
            Toast.makeText(a, a.getString(R.string.could_not_open), Toast.LENGTH_SHORT).show()
        }
    }

    /** Goes back to allowing only the chosen apps. */
    fun clearExternal(ctx: Context, prefs: Prefs) {
        if (extraPackages.isEmpty()) return
        extraPackages.clear()
        if (isOwner(ctx)) applyPackages(ctx, prefs)
    }

    fun enter(a: Activity, prefs: Prefs) {
        if (!isOwner(a)) return
        val dpm = dpm(a)
        val admin = AdminReceiver.component(a)
        applyPackages(a, prefs)

        // Features and default launcher: only when they change (an app update restarts the process).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            var features = DevicePolicyManager.LOCK_TASK_FEATURE_HOME or
                DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS or // power menu
                DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO or    // time/battery in the status bar
                DevicePolicyManager.LOCK_TASK_FEATURE_KEYGUARD          // regular lock screen
            // Focus mode is ended from its notification, so the shade must be reachable.
            if (prefs.focus != null) features = features or DevicePolicyManager.LOCK_TASK_FEATURE_NOTIFICATIONS
            if (features != appliedFeatures) {
                dpm.setLockTaskFeatures(admin, features)
                appliedFeatures = features
            }
        }

        if (!configured) pinAsHome(a)
        configured = true

        val am = a.getSystemService(ActivityManager::class.java)
        if (am.lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE) {
            try { a.startLockTask() } catch (_: Exception) { }
        }
    }

    /** true when full lock is holding the screen (only allowed apps open). */
    fun isActive(ctx: Context) =
        ctx.getSystemService(ActivityManager::class.java).lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE

    fun exit(a: Activity) {
        val am = a.getSystemService(ActivityManager::class.java)
        if (am.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE) {
            try { a.stopLockTask() } catch (_: Exception) { }
        }
    }

    /** Removes Device Owner so the app can be uninstalled. */
    fun removeOwner(ctx: Context) {
        if (!isOwner(ctx)) return
        val dpm = dpm(ctx)
        val admin = AdminReceiver.component(ctx)
        dpm.clearPackagePersistentPreferredActivities(admin, ctx.packageName)
        dpm.setLockTaskPackages(admin, emptyArray())
        appliedPackages = null
        configured = false
        appliedFeatures = -1
        @Suppress("DEPRECATION")
        dpm.clearDeviceOwnerApp(ctx.packageName)
    }
}
