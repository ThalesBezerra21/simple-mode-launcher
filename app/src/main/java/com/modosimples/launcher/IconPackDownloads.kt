package com.modosimples.launcher

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * Open-source icon packs that can be downloaded from the Appearance screen, without installing anything:
 * the APK stays in the app's private folder and the icons are read straight from it (see [IconPacks]).
 * That way it also works in simple mode and under full lock, where the store doesn't open.
 *
 * Each file comes from the project's official releases page and is only accepted if its SHA-256
 * matches the one recorded here. To update a pack: change url, sha256 and bytes together.
 */
object IconPackDownloads {

    class Pack(
        /** Android package name inside the APK (also the value saved in [Prefs.iconPack]). */
        val pkg: String,
        val name: String,
        /** Author and license of the icons, shown in the list (the CC licenses require credit). */
        val credit: String,
        val url: String,
        val sha256: String,
        val bytes: Long,
    )

    val CATALOG = listOf(
        Pack(
            pkg = "app.lawnchair.lawnicons",
            name = "Lawnicons",
            credit = "Lawnchair · Apache 2.0",
            url = "https://github.com/LawnchairLauncher/lawnicons/releases/download/v2.19.0/Lawnicons.2.19.0.apk",
            sha256 = "5ed67a0338c207bd0f8c44392dedbae8d0449fef5c8d773a202451d42bbd8cdd",
            bytes = 18_700_742,
        ),
        Pack(
            pkg = "website.leifs.delta.foss",
            name = "Delta",
            credit = "Delta Icons · CC BY-NC-ND 4.0",
            url = "https://github.com/Delta-Icons/android/releases/download/v2.22.0/delta-foss-v2.22.0.apk",
            sha256 = "597d7682509899a8922dfe89255276463310e4659b4b076eec44e892cbb25405",
            bytes = 62_031_143,
        ),
        Pack(
            pkg = "com.donnnno.arcticons",
            name = "Arcticons",
            credit = "Arcticons Team · CC BY-SA 4.0",
            url = "https://github.com/Arcticons-Team/Arcticons/releases/download/16.0.0/Arcticons-16.0.0-normal-release.apk",
            sha256 = "4227a24f7db4c1b95619bced7ebe6bcbb82675441035e23219212339570ba323",
            bytes = 73_972_034,
        ),
    )

    fun find(pkg: String?): Pack? = CATALOG.firstOrNull { it.pkg == pkg }

    /** State of a download in progress: [done] bytes out of [Pack.bytes]. */
    class Progress(val done: Long)

    enum class Failure { NETWORK, CHECKSUM, STORAGE }

    private val main = Handler(Looper.getMainLooper())
    private val running = HashMap<String, Progress>()
    private val cancelled = HashSet<String>()
    private val listeners = LinkedHashSet<() -> Unit>()

    private fun dir(ctx: Context) = File(ctx.applicationContext.filesDir, "iconpacks")

    /** File of the downloaded pack (may not exist). */
    fun file(ctx: Context, pkg: String) = File(dir(ctx), "$pkg.apk")

    fun isDownloaded(ctx: Context, pkg: String) = file(ctx, pkg).isFile

    fun progress(pkg: String): Progress? = running[pkg]

    /** Notifies (on the main thread) on every progress change, finish or error. */
    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }
    private fun notifyListeners() = listeners.toList().forEach { it() }

    /**
     * Downloads [pack] in the background. [onDone] gets null when it worked, or the reason it failed
     * (cancelling doesn't call [onDone]). Call on the main thread.
     */
    fun start(ctx: Context, pack: Pack, onDone: (Failure?) -> Unit) {
        if (pack.pkg in running) return
        val app = ctx.applicationContext
        running[pack.pkg] = Progress(0)
        cancelled -= pack.pkg
        notifyListeners()
        thread(name = "icon-pack-download", isDaemon = true) {
            val result = download(app, pack)
            main.post {
                running -= pack.pkg
                val wasCancelled = cancelled.remove(pack.pkg)
                notifyListeners()
                if (!wasCancelled) onDone(result)
            }
        }
    }

    fun cancel(pkg: String) {
        if (pkg in running) cancelled += pkg
    }

    fun delete(ctx: Context, pkg: String) {
        file(ctx, pkg).delete()
        notifyListeners()
    }

    @BackgroundThread
    private fun download(ctx: Context, pack: Pack): Failure? {
        val dir = dir(ctx)
        if (!dir.isDirectory && !dir.mkdirs()) return Failure.STORAGE
        val part = File(dir, "${pack.pkg}.part")
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            var conn = URL(pack.url).openConnection() as HttpURLConnection
            // GitHub redirects to another domain; follows at most a few hops, only over https.
            var hops = 0
            while (true) {
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                conn.instanceFollowRedirects = false
                val code = conn.responseCode
                if (code in 300..399 && hops < 5) {
                    val next = URL(conn.url, conn.getHeaderField("Location") ?: return Failure.NETWORK)
                    conn.disconnect()
                    if (next.protocol != "https") return Failure.NETWORK
                    conn = next.openConnection() as HttpURLConnection
                    hops++
                    continue
                }
                if (code != 200) { conn.disconnect(); return Failure.NETWORK }
                break
            }
            var done = 0L
            var lastPost = 0L
            conn.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (pack.pkg in cancelled) return null
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        done += n
                        if (done > pack.bytes + 1_000_000) return Failure.CHECKSUM // larger than expected
                        if (done - lastPost > 512 * 1024) {
                            lastPost = done
                            val d = done
                            main.post { if (pack.pkg in running) { running[pack.pkg] = Progress(d); notifyListeners() } }
                        }
                    }
                }
            }
            conn.disconnect()
            val hex = digest.digest().joinToString("") { "%02x".format(it) }
            if (hex != pack.sha256) return Failure.CHECKSUM
            // Also checks that it really is the expected package, and that its resources can be read.
            if (archiveInfo(ctx, part)?.packageName != pack.pkg) return Failure.CHECKSUM
            val target = file(ctx, pack.pkg)
            if (!part.renameTo(target)) return Failure.STORAGE
            target.setReadOnly()
            return null
        } catch (e: java.io.IOException) {
            return if (e.message?.contains("ENOSPC") == true) Failure.STORAGE else Failure.NETWORK
        } catch (e: Exception) {
            return Failure.NETWORK
        } finally {
            part.delete()
        }
    }

    /**
     * Data of the downloaded APK, with the path already filled in: with that PackageManager loads
     * its name, icon and resources as if it were installed.
     */
    fun archiveInfo(ctx: Context, file: File): ApplicationInfo? {
        val pm = ctx.packageManager
        val info = runCatching { pm.getPackageArchiveInfo(file.path, 0) }.getOrNull() ?: return null
        val ai = info.applicationInfo ?: return null
        ai.sourceDir = file.path
        ai.publicSourceDir = file.path
        return ai
    }

    /** Resources of the downloaded pack [pkg], or null if it isn't downloaded. */
    fun resources(ctx: Context, pkg: String): android.content.res.Resources? {
        val f = file(ctx, pkg)
        if (!f.isFile) return null
        val ai = archiveInfo(ctx, f) ?: return null
        return try { ctx.packageManager.getResourcesForApplication(ai) } catch (e: PackageManager.NameNotFoundException) { null }
    }
}
