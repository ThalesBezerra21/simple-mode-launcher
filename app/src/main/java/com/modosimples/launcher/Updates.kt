package com.modosimples.launcher

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Updates from the GitHub releases: checks the latest published version, downloads the signed
 * APK and installs it with PackageInstaller. As Device Owner (full lock) the install
 * is silent; otherwise Android asks for confirmation. The summary shown on the new version screen is
 * the release's in-app-summary.json asset, generated from release-notes/X.Y.Z.md (see CONTRIBUTING.md).
 */
object Updates {

    private const val REPO = "ThalesBezerra21/simple-mode-launcher"
    private const val LATEST = "https://api.github.com/repos/$REPO/releases/latest"
    /** Automatic check at most every 6 hours (the GitHub API allows 60 per hour). */
    private const val CHECK_EVERY_MS = 6 * 60 * 60 * 1000L
    /**
     * Release asset with the summary in each language: {"en": "...", "pt": "...", ...}. In [VERSIONS] it
     * has those of this and previous versions, for [summaryFor] to choose.
     */
    private const val SUMMARY_ASSET = "in-app-summary.json"
    private const val VERSIONS = "versions"
    private const val ACTION_INSTALL_STATUS = "com.modosimples.launcher.INSTALL_STATUS"

    /** Published version newer than the installed one. */
    class Release(
        val version: String,
        /** Content of the release's in-app-summary.json (empty if there's none). */
        val summary: String,
        val apkUrl: String,
        val apkBytes: Long,
        /** SHA-256 of the APK reported by GitHub, if any. */
        val sha256: String?,
    )

    enum class CheckResult { NEW, UP_TO_DATE, FAILED }
    enum class Failure { NETWORK, FILE, INSTALL }

    sealed class State {
        object Idle : State()
        class Downloading(val done: Long, val total: Long) : State()
        object Installing : State()
        class Failed(val why: Failure) : State()
    }

    private val main = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashSet<() -> Unit>()
    private var checking = false
    private var cancelled = false
    /** Changes with each install and each cancel, so an old one doesn't change the state. */
    @Volatile private var attempt = 0
    /** Android's id of the current install. */
    @Volatile private var session: Int? = null

    /** Download / install state (only changes on the main thread). */
    var state: State = State.Idle
        private set

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }
    private fun notifyListeners() = listeners.toList().forEach { it() }
    private fun setState(s: State) { state = s; notifyListeners() }

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("updates", Context.MODE_PRIVATE)

    private fun packageInfo(ctx: Context): PackageInfo = ctx.packageManager.getPackageInfo(ctx.packageName, 0)

    fun installedVersion(ctx: Context): String = packageInfo(ctx).versionName ?: "0"

    @Suppress("DEPRECATION")
    private fun PackageInfo.code(): Long = if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()

    /** Compares MAJOR.MINOR.PATCH versions (missing parts count as 0). */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = candidate.split('.').map { it.toIntOrNull() ?: 0 }
        val b = current.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** The latest version found, if it's newer than the installed one. */
    fun available(ctx: Context): Release? {
        val sp = sp(ctx)
        val version = sp.getString(K_VERSION, null) ?: return null
        if (!isNewer(version, installedVersion(ctx))) return null
        return Release(
            version = version,
            summary = sp.getString(K_SUMMARY, "")!!,
            apkUrl = sp.getString(K_URL, null) ?: return null,
            apkBytes = sp.getLong(K_BYTES, 0),
            sha256 = sp.getString(K_SHA, null),
        )
    }

    /** Checks in the background whether the interval since the last check has passed. */
    fun checkIfDue(ctx: Context) {
        if (Clock.now() - sp(ctx).getLong(K_LAST_CHECK, 0) < CHECK_EVERY_MS) return
        check(ctx) {}
    }

    /** Queries the latest release now; [onDone] runs on the main thread. */
    fun check(ctx: Context, onDone: (CheckResult) -> Unit) {
        if (checking) return
        checking = true
        val app = ctx.applicationContext
        thread(name = "update-check", isDaemon = true) {
            val result = try { fetchLatest(app) } catch (_: Exception) { CheckResult.FAILED }
            main.post {
                checking = false
                notifyListeners()
                onDone(result)
            }
        }
    }

    @BackgroundThread
    private fun fetchLatest(ctx: Context): CheckResult {
        val conn = URL(LATEST).openConnection() as HttpURLConnection
        val json = try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "SimpleModeLauncher")
            if (conn.responseCode != 200) return CheckResult.FAILED
            JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
        val version = json.optString("tag_name").removePrefix("v")
        val apkName = "modo-simples-$version.apk"
        val assets = json.optJSONArray("assets")
        val asset = (0 until (assets?.length() ?: 0)).map { assets!!.getJSONObject(it) }
            .firstOrNull { it.optString("name") == apkName }
        val summaryAsset = (0 until (assets?.length() ?: 0)).map { assets!!.getJSONObject(it) }
            .firstOrNull { it.optString("name") == SUMMARY_ASSET }
        val edit = sp(ctx).edit().putLong(K_LAST_CHECK, Clock.now())
        if (asset == null || !isNewer(version, installedVersion(ctx))) {
            edit.remove(K_VERSION).apply()
            apkFile(ctx).delete()
            return CheckResult.UP_TO_DATE
        }
        val digest = asset.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
        edit.putString(K_VERSION, version)
            .putString(K_SUMMARY, summaryAsset?.let { fetchSummary(it.getString("browser_download_url")) } ?: "")
            .putString(K_URL, asset.getString("browser_download_url"))
            .putLong(K_BYTES, asset.optLong("size"))
            .putString(K_SHA, digest)
            .apply()
        return CheckResult.NEW
    }

    /** Downloads in-app-summary.json (small); without it the screen shows "no summary". */
    @BackgroundThread
    private fun fetchSummary(url: String): String = try {
        val conn = open(url)
        if (conn == null) "" else try {
            if (conn.contentLengthLong > 256 * 1024) throw java.io.IOException("summary too large")
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            JSONObject(text) // only keeps it if it's valid JSON
            text
        } finally {
            conn.disconnect()
        }
    } catch (_: Exception) {
        ""
    }

    /**
     * Opens [url] following GitHub's redirects (at most a few, only over https).
     * Returns the connection with a 200 response, or null.
     */
    private fun open(url: String): HttpURLConnection? {
        var conn = URL(url).openConnection() as HttpURLConnection
        var hops = 0
        while (true) {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", "SimpleModeLauncher")
            val code = conn.responseCode
            if (code in 300..399 && hops < 5) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                val next = URL(conn.url, location ?: return null)
                if (next.protocol != "https") return null
                conn = next.openConnection() as HttpURLConnection
                hops++
                continue
            }
            if (code != 200) { conn.disconnect(); return null }
            return conn
        }
    }

    /**
     * What [release] brings to whoever has the version [installed]: the news of each X.Y.0 they don't
     * have yet, newest first. Hotfixes (X.Y.Z) only show to whoever already has the last X.Y.0.
     */
    fun summaryFor(release: Release, installed: String, locale: Locale = Locale.getDefault()): String {
        val json = try { JSONObject(release.summary) } catch (_: Exception) { return "" }
        val versions = json.optJSONObject(VERSIONS) ?: return summaryIn(json, locale)
        val missing = versions.keys().asSequence()
            .filter { isNewer(it, installed) && !isNewer(it, release.version) }
            .sortedWith { a, b -> if (isNewer(a, b)) -1 else 1 }.toList()
        val shown = missing.filter { it.endsWith(".0") }.ifEmpty { missing }
        val texts = shown.associateWith { summaryIn(versions.getJSONObject(it), locale) }.filterValues { it.isNotEmpty() }
        return when (texts.size) {
            0 -> summaryIn(json, locale)
            1 -> texts.values.single()
            else -> texts.entries.joinToString("\n\n") { (version, text) -> "$version\n$text" }
        }
    }

    /**
     * Summary in the device language, from the JSON {"en": "...", "pt": "...", "zh-CN": "..."}:
     * the language with the country, otherwise just the language, otherwise English. List items become "•" and
     * simple Markdown markup goes away.
     */
    private fun summaryIn(json: JSONObject, locale: Locale): String {
        val texts = json.keys().asSequence().associate { it.lowercase() to json.optString(it).trim() }
            .filterValues { it.isNotEmpty() }
        // Android still calls Indonesian "in" in some places; the notes use "id".
        val lang = locale.language.lowercase().let { if (it == "in") "id" else it }
        val country = locale.country.lowercase()
        val text = (if (country.isNotEmpty()) texts["$lang-$country"] else null)
            ?: texts[lang] ?: texts["en"] ?: texts.values.firstOrNull() ?: return ""
        // As in Markdown, a line that continues the previous one (not a new item or an empty line) is the same sentence.
        val merged = mutableListOf<String>()
        for (raw in text.lines()) {
            val line = raw.trim()
            val prev = merged.lastOrNull()
            if (line.isNotEmpty() && !prev.isNullOrEmpty() && !Regex("""^[-*+]\s+""").containsMatchIn(line)) {
                merged[merged.lastIndex] = "$prev $line"
            } else {
                merged += line
            }
        }
        return merged.joinToString("\n") { line ->
            line.replace(Regex("""^\s*[-*+]\s+"""), "• ")
                .replace(Regex("""\*\*(.+?)\*\*|__(.+?)__"""), "$1$2")
                .replace(Regex("""\[(.+?)]\((.+?)\)"""), "$1")
                .replace("`", "")
        }.replace(Regex("\n{3,}"), "\n\n")
    }

    // ---------- Download and install ----------

    internal fun apkFile(ctx: Context) = File(File(ctx.applicationContext.cacheDir, "update"), "update.apk")

    /** Downloads [release] and installs it. Call on the main thread. */
    fun downloadAndInstall(ctx: Context, release: Release) {
        if (state is State.Downloading || state is State.Installing) return
        val app = ctx.applicationContext
        cancelled = false
        setState(State.Downloading(0, release.apkBytes))
        thread(name = "update-download", isDaemon = true) {
            val failure = download(app, release)
            main.post {
                when {
                    cancelled -> setState(State.Idle)
                    failure != null -> setState(State.Failed(failure))
                    else -> install(app)
                }
            }
        }
    }

    /** Gives up on the download or on the install (which may never get an answer from Android). */
    fun cancel(ctx: Context) {
        when (state) {
            is State.Downloading -> cancelled = true
            State.Installing -> {
                attempt++
                session?.let { abandon(ctx, it) }
                session = null
                setState(State.Idle)
            }
            else -> {}
        }
    }

    private fun download(ctx: Context, release: Release): Failure? {
        val target = apkFile(ctx)
        val dir = target.parentFile!!
        if (!dir.isDirectory && !dir.mkdirs()) return Failure.FILE
        val part = File(dir, "update.part")
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            val conn = open(release.apkUrl) ?: return Failure.NETWORK
            var done = 0L
            var lastPost = 0L
            conn.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (cancelled) return null
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        done += n
                        if (release.apkBytes > 0 && done > release.apkBytes) return Failure.FILE
                        if (done - lastPost > 256 * 1024) {
                            lastPost = done
                            val d = done
                            main.post { if (state is State.Downloading) setState(State.Downloading(d, release.apkBytes)) }
                        }
                    }
                }
            }
            conn.disconnect()
            if (release.apkBytes > 0 && done != release.apkBytes) return Failure.NETWORK
            val hex = digest.digest().joinToString("") { "%02x".format(it) }
            if (release.sha256 != null && !hex.equals(release.sha256, ignoreCase = true)) return Failure.FILE
            // It has to be this app, in a newer version (Android checks the signature when installing).
            val info = ctx.packageManager.getPackageArchiveInfo(part.path, 0) ?: return Failure.FILE
            if (info.packageName != ctx.packageName || info.code() <= packageInfo(ctx).code()) return Failure.FILE
            target.delete()
            if (!part.renameTo(target)) return Failure.FILE
            return null
        } catch (e: java.io.IOException) {
            return if (e.message?.contains("ENOSPC") == true) Failure.FILE else Failure.NETWORK
        } catch (e: Exception) {
            return Failure.NETWORK
        } finally {
            part.delete()
        }
    }

    /** Installs the downloaded APK. Call on the main thread. */
    internal fun install(ctx: Context) {
        val mine = ++attempt
        session = null
        screens = installScreens(ctx)
        screensUntil = SystemClock.elapsedRealtime() + SCREENS_MS
        setState(State.Installing)
        val file = apkFile(ctx)
        thread(name = "update-install", isDaemon = true) {
            val ok = try {
                val installer = ctx.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(ctx.packageName)
                    setSize(file.length())
                    if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                // Left behind by an install that never ended.
                installer.mySessions.forEach { abandon(ctx, it.sessionId) }
                val id = installer.createSession(params)
                session = id
                installer.openSession(id).use { open ->
                    open.openWrite("base.apk", 0, file.length()).use { out ->
                        file.inputStream().use { it.copyTo(out) }
                        open.fsync(out)
                    }
                    if (mine != attempt) { // canceled meanwhile
                        open.abandon()
                        return@thread
                    }
                    val status = Intent(ctx, InstallReceiver::class.java).setAction(ACTION_INSTALL_STATUS)
                    // MUTABLE: the system fills the result into the extras.
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                        (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    open.commit(PendingIntent.getBroadcast(ctx, id, status, flags).intentSender)
                }
                true
            } catch (e: Exception) {
                android.util.Log.w("ModoSimples", "update install failed: ${e.message}")
                false
            }
            if (!ok) main.post { if (mine == attempt) setState(State.Failed(Failure.INSTALL)) }
        }
    }

    private fun abandon(ctx: Context, id: Int) {
        try { ctx.packageManager.packageInstaller.abandonSession(id) } catch (_: Exception) { }
    }

    // ---------- Screens that Android opens while installing ----------

    /** Google Play Protect, which checks apps from outside the store, belongs to the Play Store. */
    private const val PLAY_STORE = "com.android.vending"
    private const val SCREENS_MS = 10 * 60_000L

    private var screens: Set<String> = emptySet()
    private var screensUntil = 0L

    /**
     * Whether [pkg] may open now to confirm or check the update: closing its screen leaves the install
     * waiting forever. Only for some minutes, since these apps have other screens too. Main thread.
     */
    fun mayOpen(pkg: String): Boolean =
        state is State.Installing && pkg in screens && SystemClock.elapsedRealtime() < screensUntil

    /** The Play Store and any other system app that checks installs. */
    private fun installScreens(ctx: Context): Set<String> {
        val check = Intent(Intent.ACTION_PACKAGE_NEEDS_VERIFICATION).setType("application/vnd.android.package-archive")
        val system = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
        return ctx.packageManager.queryBroadcastReceivers(check, 0).map { it.activityInfo.applicationInfo }
            .filter { it.flags and system != 0 }.mapTo(mutableSetOf(PLAY_STORE)) { it.packageName }
    }

    /** Install result. On success the process is ended by Android itself. */
    class InstallReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // Late answer of an install that was canceled.
            if (state !is State.Installing || intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != session) return
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                    (confirm.component?.packageName ?: confirm.`package`)?.let { screens = screens + it }
                    try {
                        context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) {
                        main.post { setState(State.Failed(Failure.INSTALL)) }
                    }
                }
                // Success, or the person tapped Cancel on the confirmation: the button goes back to normal.
                PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> main.post { setState(State.Idle) }
                else -> {
                    android.util.Log.w("ModoSimples", "update not installed: " +
                        intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
                    main.post { setState(State.Failed(Failure.INSTALL)) }
                }
            }
        }
    }

    private const val K_LAST_CHECK = "last_check"
    private const val K_VERSION = "version"
    private const val K_SUMMARY = "summary"
    private const val K_URL = "apk_url"
    private const val K_BYTES = "apk_bytes"
    private const val K_SHA = "apk_sha256"
}
