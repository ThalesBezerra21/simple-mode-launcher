package com.modosimples.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.widget.Toast
import java.util.concurrent.Future

/**
 * An app from the drawer, from any profile (personal or work).
 * [key] identifies the app in the preferences: the package in the personal profile and
 * "package@serial" in the other profiles (the same app can exist in both).
 */
data class AppEntry(
    val pkg: String,
    val label: String,
    val user: UserHandle,
    val key: String,
    val isWork: Boolean,
    val info: LauncherActivityInfo,
) {
    /**
     * Icon from the chosen icon pack (if it has one for this app) or the system one,
     * with the briefcase on work apps.
     */
    fun icon(ctx: Context): Drawable = IconPacks.iconFor(ctx, this) ?: info.getBadgedIcon(0)
}

object Apps {

    /** Alphabetical order of the device language, ignoring accents and case ("Câmera" next to "C"). */
    private fun labelCollator() = java.text.Collator.getInstance(java.util.Locale.getDefault()).apply {
        strength = java.text.Collator.PRIMARY
    }

    /** Text without accents and in lower case, for search ("camera" finds "Câmera"). */
    fun normalize(s: String): String =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
            .replace(MARKS, "")
            .lowercase(java.util.Locale.getDefault())

    /** Package of a saved key ("package" or "package@serial"). */
    fun packageOf(key: String) = key.substringBefore('@')

    /** true if the key belongs to an app of the personal profile. */
    fun isPersonalKey(key: String) = '@' !in key

    /** Reused accent-free text: compiling the regex on every typed letter is costly. */
    private val MARKS = Regex("\\p{Mn}+")

    // ---------- App list cache ----------
    // Reading the apps of every profile is expensive (system calls + sorting), and the home
    // screen does it every time it goes back home. The list is kept and only rebuilt when
    // the system says some app changed (installed, removed, updated...) or the language changed.

    private val lock = Any()
    @Volatile private var cached: List<AppEntry>? = null
    @Volatile private var cachedLocale: java.util.Locale? = null
    @Volatile private var version = 0
    private var watching = false

    /** Forgets the kept list; the next read asks the system again. */
    fun invalidate() {
        synchronized(lock) { cached = null; entries.clear(); version++ }
    }

    /** Apps already read one by one (simple mode), by key; null = no longer exists. */
    private val entries = HashMap<String, AppEntry?>()
    private var entriesLocale: java.util.Locale? = null

    /** Number that changes on every system notice of an app installed, removed or updated. */
    val changeCount: Int get() = version

    /** Early read of the simple screen apps, started with the process ([prefetchSimple]). */
    @Volatile private var simplePrefetch: Future<*>? = null

    /**
     * When the process is created: reads the chosen apps in the background and starts reading their
     * icons, while the home screen is still being created.
     */
    fun prefetchSimple(ctx: Context) {
        val app = ctx.applicationContext
        val task = java.util.concurrent.FutureTask<Unit> {
            val prefs = Prefs(app)
            if (prefs.restricted) Icons.prefetch(app, allowed(app, prefs.activeApps))
        }
        simplePrefetch = task
        Thread(task, "apps-prefetch").apply { isDaemon = true }.start()
    }

    /** So the full list isn't requested twice at the same time in the background. */
    private val prewarming = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Reads the full list in the background, if it isn't kept yet (so normal mode
     * and search open fast later). Safe to call every time it goes back home.
     */
    fun prewarm(ctx: Context) {
        if (cached != null && cachedLocale == java.util.Locale.getDefault()) return
        if (!prewarming.compareAndSet(false, true)) return
        val app = ctx.applicationContext
        kotlin.concurrent.thread(name = "apps-prewarm", isDaemon = true) {
            // Low priority: it's only for later, it must not compete with the screen.
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            try { launchable(app) } catch (_: Exception) { } finally { prewarming.set(false) }
        }
    }

    /**
     * Simple mode is about to be left: while the time and the PIN are chosen, reads the full list and
     * its icons, if normal mode shows them (no other launcher chosen).
     */
    fun prepareNormalMode(ctx: Context) {
        val app = ctx.applicationContext
        kotlin.concurrent.thread(name = "apps-normal", isDaemon = true) {
            try {
                if (normalLauncherIntent(app, Prefs(app).normalLauncher) == null) Icons.prefetch(app, launchable(app))
            } catch (_: Exception) { } // read again when the list opens
        }
    }

    private fun watch(ctx: Context) {
        if (watching) return
        watching = true
        val app = ctx.applicationContext
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        app.getSystemService(LauncherApps::class.java).registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) = invalidate()
            override fun onPackageAdded(packageName: String, user: UserHandle) = invalidate()
            override fun onPackageChanged(packageName: String, user: UserHandle) = invalidate()
            override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = invalidate()
            override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = invalidate()
        }, main)
        // Work profile created/removed/paused: the list of profiles changes.
        val filter = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_MANAGED_PROFILE_ADDED)
            addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED)
            addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
        }
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = invalidate()
        }
        // System notices arrive even with NOT_EXPORTED (which Android 14+ requires to be stated).
        if (android.os.Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else app.registerReceiver(receiver, filter)
    }

    /** All apps with an icon in the drawer, from every profile, except this one (kept list). */
    fun launchable(ctx: Context): List<AppEntry> {
        val locale = java.util.Locale.getDefault()
        cached?.takeIf { cachedLocale == locale }?.let { return it }
        val v: Int
        synchronized(lock) {
            // On any thread: without the system notices, the kept list would never be rebuilt.
            watch(ctx)
            v = version
        }
        val list = Perf.section("Apps.launchable") { loadLaunchable(ctx) }
        synchronized(lock) {
            // Only keeps it if nothing changed while reading (otherwise the list would already be stale).
            if (version == v) { cached = list; cachedLocale = locale }
        }
        return list
    }

    private fun loadLaunchable(ctx: Context): List<AppEntry> {
        val la = ctx.getSystemService(LauncherApps::class.java)
        val um = ctx.getSystemService(UserManager::class.java)
        val me = Process.myUserHandle()
        val collator = labelCollator()
        val list = mutableListOf<AppEntry>()
        for (user in la.profiles) {
            val personal = user == me
            val serial = um.getSerialNumberForUser(user)
            for (info in la.getActivityList(null, user)) {
                val pkg = info.componentName.packageName
                if (personal && pkg == ctx.packageName) continue
                list += AppEntry(
                    pkg = pkg,
                    label = info.label.toString(),
                    user = user,
                    key = if (personal) pkg else "$pkg@$serial",
                    isWork = !personal,
                    info = info,
                )
            }
        }
        return list.distinctBy { it.key }
            .sortedWith(compareBy<AppEntry, String>(collator) { it.label }.thenBy { it.isWork })
    }

    /**
     * Allowed apps, in the chosen order, skipping the ones that were uninstalled.
     * Reads only these apps (a few), not the full list: reading the name of every app on the
     * device took almost 0.7 s on the first launch on a phone with a work profile.
     */
    fun allowed(ctx: Context, keys: List<String>): List<AppEntry> {
        // The early read is already doing this (in parallel): waits for it instead of repeating it.
        simplePrefetch?.let { f ->
            if (Thread.currentThread().name != "apps-prefetch") {
                runCatching { f.get() }
                simplePrefetch = null
            }
        }
        val locale = java.util.Locale.getDefault()
        val v: Int
        val known: Map<String, AppEntry?>
        synchronized(lock) {
            watch(ctx)
            if (entriesLocale != locale) { entries.clear(); entriesLocale = locale }
            v = version
            known = HashMap(entries)
        }
        // The same entries as before whenever possible: the grid is only rebuilt if they change.
        val missing = keys.filter { it !in known }
        if (missing.isEmpty()) return keys.mapNotNull { known[it] }
        val all = cached?.takeIf { cachedLocale == locale }?.associateBy { it.key }
        val loaded = if (all != null) missing.associateWith { all[it] }
            else Perf.section("Apps.allowed") {
                // In parallel: each app is a trip to the system to read the name.
                val app = ctx.applicationContext
                missing.map { k -> Icons.pool.submit<AppEntry?> { loadOne(app, k) } }
                    .mapIndexed { i, f -> missing[i] to (try { f.get() } catch (_: Exception) { null }) }
                    .toMap()
            }
        synchronized(lock) {
            if (version == v && entriesLocale == locale) entries.putAll(loaded)
        }
        return keys.mapNotNull { known[it] ?: loaded[it] }
    }

    /** An app by its saved key ("package" or "package@serial"), or null if it no longer exists. */
    private fun loadOne(ctx: Context, key: String): AppEntry? {
        val la = ctx.getSystemService(LauncherApps::class.java)
        val pkg = packageOf(key)
        val personal = isPersonalKey(key)
        if (personal && pkg == ctx.packageName) return null
        val user = if (personal) Process.myUserHandle() else {
            val serial = key.substringAfter('@').toLongOrNull() ?: return null
            ctx.getSystemService(UserManager::class.java).getUserForSerialNumber(serial) ?: return null
        }
        if (user !in la.profiles) return null
        val info = try { la.getActivityList(pkg, user).firstOrNull() } catch (_: Exception) { null } ?: return null
        // The name needs the app's resources (slow); the one saved on disk is valid while the APK is the same.
        val component = info.componentName.flattenToString()
        val stamp = AppCache.stampOf(info.applicationInfo.sourceDir)
        val label = AppCache.label(ctx, key, component, stamp)
            ?: info.label.toString().also { AppCache.saveLabel(ctx, key, component, stamp, it) }
        return AppEntry(pkg = pkg, label = label, user = user, key = key, isWork = !personal, info = info)
    }

    fun launch(ctx: Context, app: AppEntry) {
        val um = ctx.getSystemService(UserManager::class.java)
        // Work profile paused: asks to turn it back on (the default launcher can do that).
        if (app.isWork && um.isQuietModeEnabled(app.user)) {
            try {
                // requestQuietModeEnabled only exists from Android 9 (API 28) on.
                if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.P) error("API < 28")
                um.requestQuietModeEnabled(false, app.user)
            } catch (_: Exception) {
                Toast.makeText(ctx, ctx.getString(R.string.work_paused), Toast.LENGTH_LONG).show()
            }
            return
        }
        try {
            ctx.getSystemService(LauncherApps::class.java)
                .startMainActivity(app.info.componentName, app.user, null, null)
        } catch (e: Exception) {
            Toast.makeText(ctx, ctx.getString(R.string.could_not_open_app), Toast.LENGTH_SHORT).show()
        }
    }

    /** Other installed launchers (candidates for "normal mode"). */
    fun otherLaunchers(ctx: Context): List<ResolveInfo> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return ctx.packageManager.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != ctx.packageName }
            // "Settings FallbackHome" isn't a real launcher
            .filter { it.activityInfo.packageName != "com.android.settings" }
    }

    /** Intent to open the normal mode launcher, or null if it no longer exists. */
    fun normalLauncherIntent(ctx: Context, flattened: String?): Intent? {
        val cn = flattened?.let { ComponentName.unflattenFromString(it) } ?: return null
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setComponent(cn)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return if (ctx.packageManager.resolveActivity(intent, 0) != null) intent else null
    }

    fun isDefaultHome(ctx: Context): Boolean {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val ri = ctx.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        return ri?.activityInfo?.packageName == ctx.packageName
    }

    /** false for preinstalled apps, which can't be uninstalled. */
    fun canUninstall(app: AppEntry): Boolean {
        val flags = app.info.applicationInfo.flags
        return flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0
    }

    fun uninstallIntent(app: AppEntry): Intent =
        Intent(Intent.ACTION_DELETE, android.net.Uri.fromParts("package", app.pkg, null)).apply {
            if (app.isWork) putExtra(Intent.EXTRA_USER, app.user)
        }

    fun appInfoIntent(app: AppEntry): Intent =
        Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            android.net.Uri.fromParts("package", app.pkg, null))

    /** System "App info" screen (in the right profile). */
    fun openAppInfo(ctx: Context, app: AppEntry) {
        try {
            ctx.getSystemService(LauncherApps::class.java)
                .startAppDetailsActivity(app.info.componentName, app.user, null, null)
        } catch (e: Exception) {
            Toast.makeText(ctx, ctx.getString(R.string.could_not_open_app_info), Toast.LENGTH_SHORT).show()
        }
    }
}
