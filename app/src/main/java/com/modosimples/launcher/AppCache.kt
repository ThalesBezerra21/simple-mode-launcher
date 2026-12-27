package com.modosimples.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import java.io.File

/**
 * App names and icons stored on disk, like launchers do.
 *
 * To show an app's name and icon, Android has to load its resources
 * (~10–20 ms per app on a regular phone). When the system closes the launcher (common
 * with little memory), the simple screen would have to redo that for every app. Here the
 * result is saved and read back in ~1–2 ms per app.
 *
 * Each file carries in its name what makes it valid, so nothing stale is used:
 * - name: app key + APK date (changes on update) + language;
 * - icon: app key + APK date + icon pack (and its version) + size.
 * When a new version is saved, the old ones of the same app are deleted (except icons of a few other packs).
 *
 * Lives in cacheDir: the system may delete it when space runs low, and then everything is redone.
 */
object AppCache {

    /** Size of the saved icon: the largest it's shown at (96 dp; the tiles use up to 84 dp). */
    private fun iconPx(ctx: Context) = (96 * ctx.resources.displayMetrics.density).toInt()

    private fun dir(ctx: Context, name: String) = File(ctx.cacheDir, "apps/$name").apply { mkdirs() }

    /** The key only has letters, digits, dots and @ (package or package@serial); "_" separates the parts. */
    private val UNSAFE = Regex("[^A-Za-z0-9.@-]")
    private fun safe(s: String) = s.replace(UNSAFE, "-")

    /** APK date of the app: changes on every install or update. 0 = unknown (not cached). */
    fun stampOf(app: AppEntry): Long = stampOf(app.info.applicationInfo.sourceDir)

    fun stampOf(sourceDir: String?): Long = sourceDir?.let { runCatching { File(it).lastModified() }.getOrNull() } ?: 0L

    // ---------- Names ----------

    private fun labelFile(ctx: Context, key: String, stamp: Long, locale: String) =
        File(dir(ctx, "labels"), "${safe(key)}_${stamp}_${safe(locale)}.txt")

    /** Saved name of the app [key] (component [component]), or null if there's no valid one. */
    fun label(ctx: Context, key: String, component: String, stamp: Long): String? {
        if (stamp == 0L) return null
        val f = labelFile(ctx, key, stamp, java.util.Locale.getDefault().toLanguageTag())
        val lines = runCatching { f.readText() }.getOrNull()?.split('\n', limit = 2) ?: return null
        // The app may have changed its entry screen: then the name may be different.
        return if (lines.size == 2 && lines[0] == component) lines[1] else null
    }

    fun saveLabel(ctx: Context, key: String, component: String, stamp: Long, label: String) {
        if (stamp == 0L) return
        val f = labelFile(ctx, key, stamp, java.util.Locale.getDefault().toLanguageTag())
        writer.execute {
            runCatching {
                if (!f.exists()) {
                    deleteOthers(f)
                    write(f) { it.writeText(component + "\n" + label) }
                }
            }
        }
    }

    // ---------- Icons ----------

    /** Icon packs kept for each app, besides the last one used. */
    private const val OTHER_PACKS = 3

    private fun iconFile(ctx: Context, key: String, stamp: Long, variant: String) =
        File(dir(ctx, "icons"), "${safe(key)}_${stamp}_${safe(variant)}_${iconPx(ctx)}.png")

    /** Saved icon of [app] for the icon pack [variant] ([IconPacks.wantedVariant]), or null. */
    fun icon(ctx: Context, app: AppEntry, variant: String): Drawable? {
        val stamp = stampOf(app)
        if (stamp == 0L) return null
        val f = iconFile(ctx, app.key, stamp, variant)
        val bmp = runCatching { BitmapFactory.decodeFile(f.path) }.getOrNull() ?: return null
        return BitmapDrawable(ctx.resources, bmp)
    }

    /** Disk writes: one at a time, at low priority (nobody waits for them). */
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "app-cache").apply { isDaemon = true }
    }

    /** Draws [icon] into an image and saves it in the background (whoever asked for the icon doesn't wait). */
    fun saveIcon(ctx: Context, app: AppEntry, variant: String, icon: Drawable) {
        val stamp = stampOf(app)
        if (stamp == 0L) return
        // Copy right here: the original goes to the screen and may change size at any moment.
        val copy = icon.constantState?.newDrawable()?.mutate() ?: return
        writer.execute { writeIcon(ctx, app.key, stamp, variant, copy) }
    }

    private fun writeIcon(ctx: Context, key: String, stamp: Long, variant: String, d: Drawable) {
        runCatching {
            val f = iconFile(ctx, key, stamp, variant)
            if (f.exists()) return
            val px = iconPx(ctx)
            val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, px, px)
            d.draw(Canvas(bmp))
            deleteOthers(f, keep = OTHER_PACKS)
            write(f) { out -> out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            bmp.recycle()
        }
    }

    /**
     * Deletes the other saved versions of the same app (old APK, another language). The [keep] newest
     * ones of the same APK stay: icons of other packs, which the focus lists may use.
     */
    private fun deleteOthers(f: File, keep: Int = 0) {
        val key = f.name.substringBefore('_') + "_"
        val sameApk = key + f.name.removePrefix(key).substringBefore('_') + "_"
        val others = f.parentFile?.listFiles { other -> other.name.startsWith(key) && other.name != f.name } ?: return
        val kept = others.filter { it.name.startsWith(sameApk) }.sortedByDescending { it.lastModified() }.take(keep)
        (others.toList() - kept.toSet()).forEach { it.delete() }
    }

    /** Writes to a temporary file and renames it: readers never see a half-written file. */
    private fun write(f: File, block: (File) -> Unit) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        block(tmp)
        if (!tmp.renameTo(f)) tmp.delete()
    }
}
