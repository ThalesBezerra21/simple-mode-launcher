package com.modosimples.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * Icon packs in the launchers' standard format (ADW, Nova, Apex, GO...): the pack
 * ships an appfilter.xml (in res/xml or in assets) that maps "ComponentInfo{package/class}"
 * to the name of a drawable.
 *
 * The appfilter may have thousands of items, so it's read on a separate thread and kept
 * in memory. Until it's ready, the apps use the regular icon; once it is, whoever asked
 * is told to redraw.
 */
object IconPacks {

    /** [downloaded] = downloaded from the Appearance screen (not installed; see [IconPackDownloads]). */
    class Info(val pkg: String, val label: String, val icon: Drawable?, val downloaded: Boolean = false)

    /** Intents used by icon packs to be found by launchers. */
    private val ACTIONS = listOf(
        "org.adw.launcher.THEMES",
        "com.novalauncher.THEME",
        "com.teslacoilsw.launcher.THEME",
        "com.gau.go.launcherex.theme",
        "com.dlto.atom.launcher.THEME",
    )
    private val CATEGORIES = listOf(
        "com.anddoes.launcher.THEME",
        "com.fede.launcher.THEME_ICONPACK",
    )

    /** Installed and downloaded icon packs, in alphabetical order. */
    fun available(ctx: Context): List<Info> {
        // Kept until some app is installed/removed/updated or a pack is downloaded/deleted:
        // Appearance asks for this list every time it shows up, and building it reads the APK of the downloaded ones.
        val key = Apps.changeCount.toString() + "|" +
            IconPackDownloads.CATALOG.joinToString(",") { IconPackDownloads.file(ctx, it.pkg).lastModified().toString() }
        availableCache?.let { (k, list) -> if (k == key) return list }
        return loadAvailable(ctx).also { availableCache = key to it }
    }

    @Volatile private var availableCache: Pair<String, List<Info>>? = null

    private fun loadAvailable(ctx: Context): List<Info> {
        val pm = ctx.packageManager
        val found = LinkedHashMap<String, Info>()
        val intents = ACTIONS.map { Intent(it) } +
            CATEGORIES.map { Intent(Intent.ACTION_MAIN).addCategory(it) }
        for (intent in intents) {
            for (ri in pm.queryIntentActivities(intent, 0)) {
                val pkg = ri.activityInfo.packageName
                if (pkg in found) continue
                val app = ri.activityInfo.applicationInfo
                found[pkg] = Info(pkg, app.loadLabel(pm).toString(), runCatching { app.loadIcon(pm) }.getOrNull())
            }
        }
        // Downloaded: if the same pack is also installed, the installed one wins.
        for (d in IconPackDownloads.CATALOG) {
            if (d.pkg in found) continue
            val file = IconPackDownloads.file(ctx, d.pkg)
            if (!file.isFile) continue
            val app = IconPackDownloads.archiveInfo(ctx, file) ?: continue
            found[d.pkg] = Info(d.pkg, d.name, runCatching { app.loadIcon(pm) }.getOrNull(), downloaded = true)
        }
        val collator = java.text.Collator.getInstance().apply { strength = java.text.Collator.PRIMARY }
        return found.values.sortedWith(compareBy(collator) { it.label })
    }

    /** Parsed pack: component → drawable name, and by package (when the class changed). */
    private class Pack(
        val pkg: String,
        val stamp: Long,
        val res: Resources,
        val byComponent: Map<String, String>,
        val byPackage: Map<String, String>,
    ) {
        /** Icons already loaded (without the work briefcase). Empty = not in the pack. */
        val drawables = ConcurrentHashMap<String, java.util.Optional<Drawable>>()
    }

    @Volatile private var pack: Pack? = null
    /**
     * Packs read and kept: the ones of the default look and of the focus list in use (so starting
     * and ending focus mode doesn't read them again) and the last one chosen (a list being edited).
     */
    private val recent = HashMap<String, Pack>()
    private class Selection(val pkg: String?)
    @Volatile private var selection: Selection? = null
    private var loadingPkg: String? = null
    /** Last pack that couldn't be read (doesn't try again until it's updated). */
    private var failed: Pair<String, Long>? = null
    private val waiting = mutableListOf<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    /** Goes up on every pack change: whoever caches icons or colors knows they must redo them. */
    @Volatile var generation = 0
        private set

    /** Pack in use: the one of the last [sync] or, before the first one, the one of the current look. */
    fun selected(ctx: Context): String? {
        val s = selection
        return if (s != null) s.pkg else Prefs(ctx).activeLook.iconPack
    }

    private fun keep(ctx: Context, pkg: String, loaded: Pack) {
        val prefs = Prefs(ctx)
        recent.keys.retainAll(setOf(prefs.iconPack, prefs.activeLook.iconPack))
        recent[pkg] = loaded
    }

    /** Nothing is being read anymore, and [p] is the pack in use. */
    private fun use(p: Pack?, onChange: () -> Unit) {
        loadingPkg = null
        waiting.clear()
        if (pack === p) return
        pack = p
        generation++
        onChange()
    }

    /**
     * Keeps the chosen pack loaded ([pkg] null = system icons). If the pack needs to be
     * read, does it in the background and calls [onChange] on the main thread when done.
     * [apps] = apps whose icons are prepared right away (null = the ones of the home screen now).
     * Call on the main thread.
     */
    fun sync(ctx: Context, pkg: String?, apps: List<String>? = null, onChange: () -> Unit) {
        val app = ctx.applicationContext
        selection = Selection(pkg)
        if (pkg == null) return use(null, onChange)
        val stamp = stampOf(app, pkg)
            ?: return use(null, onChange) // uninstalled or deleted: falls back to the system icons
        recent[pkg]?.takeIf { it.stamp == stamp }?.let { return use(it, onChange) }
        if (failed == pkg to stamp) return use(null, onChange)
        waiting += onChange
        if (loadingPkg == pkg) return
        loadingPkg = pkg
        thread(name = "icon-pack", isDaemon = true) {
            val loaded = try { load(app, pkg, stamp) } catch (e: Exception) { null }
            // Loads the simple screen icons right away, so drawing isn't slowed down.
            if (loaded != null) {
                // Only the chosen apps (a few): reading the full list competed for the processor
                // with the home screen launch.
                runCatching {
                    Apps.allowed(app, apps ?: Prefs(app).activeApps).forEach { packIcon(loaded, it) }
                }
            }
            main.post {
                if (loadingPkg != pkg) return@post // the pack changed while reading
                loadingPkg = null
                pack = loaded
                if (loaded != null) keep(app, pkg, loaded) else failed = pkg to stamp
                generation++
                val callbacks = waiting.toList()
                waiting.clear()
                callbacks.forEach { it() }
            }
        }
    }

    /** Whether [sync] is still reading a pack in the background. */
    val loading: Boolean get() = loadingPkg != null

    /**
     * Identifies the icons that [app.icon] produces now: "sys" (system) or the loaded pack
     * and its version. Used to save icons on disk ([AppCache]) without mixing packs.
     */
    fun loadedVariant(): String = pack?.let { "pack-${it.pkg}-${it.stamp}" } ?: "sys"

    /**
     * The icons the screen will show once the chosen pack [pkg] is loaded: with the
     * saved icon of this variant, the screen opens right away, without waiting for the pack to be read.
     */
    fun wantedVariant(ctx: Context, pkg: String?): String {
        if (pkg == null) return "sys"
        if (failed?.first == pkg) return "sys" // pack that couldn't be read: the system ones stay
        val stamp = stampOf(ctx.applicationContext, pkg) ?: return "sys"
        return "pack-$pkg-$stamp"
    }

    /** Changes when the pack is updated (installed) or downloaded again; null = doesn't exist. */
    private fun stampOf(ctx: Context, pkg: String): Long? = try {
        ctx.packageManager.getPackageInfo(pkg, 0).lastUpdateTime
    } catch (e: Exception) {
        IconPackDownloads.file(ctx, pkg).takeIf { it.isFile }?.lastModified()
    }

    /** Icon from the chosen pack for the app, or null (no pack, still loading or no icon). */
    fun iconFor(ctx: Context, app: AppEntry): Drawable? {
        val p = pack ?: return null
        val d = packIcon(p, app) ?: return null
        val copy = d.constantState?.newDrawable(p.res)?.mutate() ?: d
        return if (app.isWork) ctx.packageManager.getUserBadgedIcon(copy, app.user) else copy
    }

    private fun packIcon(p: Pack, app: AppEntry): Drawable? {
        val cn = app.info.componentName
        val key = cn.flattenToString()
        return p.drawables.getOrPut(key) {
            val name = p.byComponent[key] ?: p.byPackage[cn.packageName]
            val id = name?.let { p.res.getIdentifier(it, "drawable", p.pkg) } ?: 0
            java.util.Optional.ofNullable(
                if (id != 0) runCatching { p.res.getDrawable(id, null) }.getOrNull() else null
            )
        }.orElse(null)
    }

    @BackgroundThread
    private fun load(ctx: Context, pkg: String, stamp: Long): Pack {
        val res = try {
            ctx.packageManager.getResourcesForApplication(pkg)
        } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
            IconPackDownloads.resources(ctx, pkg) ?: throw e
        }
        val byComponent = HashMap<String, String>()
        val byPackage = HashMap<String, String>()

        fun parse(parser: XmlPullParser) {
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name == "item") {
                    val comp = parser.getAttributeValue(null, "component")
                    val drawable = parser.getAttributeValue(null, "drawable")
                    val cn = comp?.let { parseComponent(it) }
                    if (cn != null && !drawable.isNullOrBlank()) {
                        byComponent.putIfAbsent(cn.flattenToString(), drawable)
                        byPackage.putIfAbsent(cn.packageName, drawable)
                    }
                }
                event = parser.next()
            }
        }

        // res/xml/appfilter.xml (compiled) or assets/appfilter.xml (text).
        @Suppress("DiscouragedApi")
        val xmlId = res.getIdentifier("appfilter", "xml", pkg)
        if (xmlId != 0) {
            res.getXml(xmlId).use { parse(it) }
        }
        if (byComponent.isEmpty()) {
            runCatching {
                res.assets.open("appfilter.xml").use { input ->
                    val parser = XmlPullParserFactory.newInstance().newPullParser()
                    parser.setInput(input, null)
                    parse(parser)
                }
            }
        }
        return Pack(pkg, stamp, res, byComponent, byPackage)
    }

    /** "ComponentInfo{package/class}" → component (accepts the short class ".Class"). */
    private fun parseComponent(s: String): ComponentName? {
        val inner = s.substringAfter('{', "").substringBefore('}', "")
        if ('/' !in inner) return null
        val pkg = inner.substringBefore('/').trim()
        var cls = inner.substringAfter('/').trim()
        if (pkg.isEmpty() || cls.isEmpty()) return null
        if (cls.startsWith('.')) cls = pkg + cls
        return ComponentName(pkg, cls)
    }
}
