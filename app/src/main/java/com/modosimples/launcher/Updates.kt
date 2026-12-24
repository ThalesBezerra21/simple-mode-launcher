package com.modosimples.launcher

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Atualizações pelas releases do GitHub: confere a última versão publicada, baixa o APK
 * assinado e instala com o PackageInstaller. Como Device Owner (bloqueio total) a instalação
 * é silenciosa; senão o Android pede confirmação. O resumo mostrado na tela de nova versão
 * vem das notas da release (seção "Resumo no app" do PR; veja .github/scripts/release_notes.py).
 */
object Updates {

    private const val REPO = "ThalesBezerra21/simple-mode-launcher"
    private const val LATEST = "https://api.github.com/repos/$REPO/releases/latest"
    /** Verificação automática no máximo a cada 6 horas (a API do GitHub aceita 60 por hora). */
    private const val CHECK_EVERY_MS = 6 * 60 * 60 * 1000L
    private const val APP_START = "<!-- app-summary:start -->"
    private const val APP_END = "<!-- app-summary:end -->"
    private const val ACTION_INSTALL_STATUS = "com.modosimples.launcher.INSTALL_STATUS"

    /** Versão publicada mais nova que a instalada. */
    class Release(
        val version: String,
        /** Bloco "Resumo no app" da release, com os ### por língua (pode estar vazio). */
        val summary: String,
        val apkUrl: String,
        val apkBytes: Long,
        /** SHA-256 do APK informado pelo GitHub, se houver. */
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

    /** Situação do download / instalação (só muda na thread principal). */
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

    /** Compara versões MAJOR.MINOR.PATCH (partes que faltam contam como 0). */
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

    /** A última versão encontrada, se for mais nova que a instalada. */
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

    /** Verifica em segundo plano se já passou o intervalo desde a última verificação. */
    fun checkIfDue(ctx: Context) {
        if (System.currentTimeMillis() - sp(ctx).getLong(K_LAST_CHECK, 0) < CHECK_EVERY_MS) return
        check(ctx) {}
    }

    /** Consulta a última release agora; [onDone] roda na thread principal. */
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
        val edit = sp(ctx).edit().putLong(K_LAST_CHECK, System.currentTimeMillis())
        if (asset == null || !isNewer(version, installedVersion(ctx))) {
            edit.remove(K_VERSION).apply()
            apkFile(ctx).delete()
            return CheckResult.UP_TO_DATE
        }
        val digest = asset.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
        edit.putString(K_VERSION, version)
            .putString(K_SUMMARY, appSummary(json.optString("body")))
            .putString(K_URL, asset.getString("browser_download_url"))
            .putLong(K_BYTES, asset.optLong("size"))
            .putString(K_SHA, digest)
            .apply()
        return CheckResult.NEW
    }

    /** O bloco do resumo para o app dentro das notas da release (sem o título "## Resumo"). */
    private fun appSummary(body: String): String {
        val start = body.indexOf(APP_START)
        val end = body.indexOf(APP_END)
        if (start < 0 || end < start) return ""
        return body.substring(start + APP_START.length, end).replace("\r\n", "\n")
            .lines().dropWhile { it.isBlank() || it.startsWith("## ") }.joinToString("\n").trim()
    }

    /**
     * Texto do resumo na língua do aparelho: o bloco "### xx" da língua, senão o de inglês,
     * senão o primeiro. Itens de lista viram "•" e marcações simples do Markdown somem.
     */
    fun summaryFor(summary: String, locale: Locale = Locale.getDefault()): String {
        val blocks = LinkedHashMap<String?, StringBuilder>()
        var lang: String? = null
        for (line in summary.lines()) {
            val m = Regex("""^###\s+(.+?)\s*#*\s*$""").find(line)
            if (m != null) { lang = m.groupValues[1].lowercase(); blocks[lang] = StringBuilder(); continue }
            blocks.getOrPut(lang) { StringBuilder() }.append(line).append('\n')
        }
        val texts = blocks.mapValues { it.value.toString().trim() }.filterValues { it.isNotEmpty() }
        val tag = locale.toLanguageTag().lowercase()
        val text = texts[tag] ?: texts[locale.language] ?: texts["en"] ?: texts.values.firstOrNull() ?: return ""
        // Como no Markdown, uma linha que continua a anterior (não é item novo nem linha vazia) é a mesma frase.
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

    // ---------- Download e instalação ----------

    private fun apkFile(ctx: Context) = File(File(ctx.applicationContext.cacheDir, "update"), "update.apk")

    /** Baixa [release] e instala. Chame na thread principal. */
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

    fun cancel() {
        if (state is State.Downloading) cancelled = true
    }

    private fun download(ctx: Context, release: Release): Failure? {
        val target = apkFile(ctx)
        val dir = target.parentFile!!
        if (!dir.isDirectory && !dir.mkdirs()) return Failure.FILE
        val part = File(dir, "update.part")
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            var conn = URL(release.apkUrl).openConnection() as HttpURLConnection
            // O GitHub redireciona para outro domínio; segue no máximo alguns saltos, só em https.
            var hops = 0
            while (true) {
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                conn.instanceFollowRedirects = false
                conn.setRequestProperty("User-Agent", "SimpleModeLauncher")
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
            // Tem de ser este app, numa versão mais nova (a assinatura o Android confere ao instalar).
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

    private fun install(ctx: Context) {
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
                val id = installer.createSession(params)
                installer.openSession(id).use { session ->
                    session.openWrite("base.apk", 0, file.length()).use { out ->
                        file.inputStream().use { it.copyTo(out) }
                        session.fsync(out)
                    }
                    val status = Intent(ctx, InstallReceiver::class.java).setAction(ACTION_INSTALL_STATUS)
                    // MUTABLE: o sistema preenche o resultado nos extras.
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                        (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    session.commit(PendingIntent.getBroadcast(ctx, id, status, flags).intentSender)
                }
                true
            } catch (e: Exception) {
                android.util.Log.w("ModoSimples", "instalação da atualização falhou: ${e.message}")
                false
            }
            if (!ok) main.post { setState(State.Failed(Failure.INSTALL)) }
        }
    }

    /** Resultado da instalação. Em caso de sucesso o processo é encerrado pelo próprio Android. */
    class InstallReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                    try {
                        context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) {
                        main.post { setState(State.Failed(Failure.INSTALL)) }
                    }
                }
                // Sucesso, ou a pessoa tocou em Cancelar na confirmação: o botão volta ao normal.
                PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> main.post { setState(State.Idle) }
                else -> {
                    android.util.Log.w("ModoSimples", "atualização não instalada: " +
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
