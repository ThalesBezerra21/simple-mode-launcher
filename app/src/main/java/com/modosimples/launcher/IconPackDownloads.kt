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
 * Pacotes de ícones open source que dá para baixar pela tela de Aparência, sem instalar nada:
 * o APK fica na pasta privada do app e os ícones são lidos direto dele (ver [IconPacks]).
 * Assim funciona também no modo simples e no bloqueio total, onde a loja não abre.
 *
 * Cada arquivo vem da página oficial de lançamentos do projeto e só é aceito se o SHA-256
 * bater com o gravado aqui. Para atualizar um pacote: troque url, sha256 e bytes juntos.
 */
object IconPackDownloads {

    class Pack(
        /** Nome do pacote Android dentro do APK (também é o valor salvo em [Prefs.iconPack]). */
        val pkg: String,
        val name: String,
        /** Autor e licença dos ícones, mostrados na lista (as licenças CC pedem o crédito). */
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

    /** Situação de um download em andamento: [done] bytes de [Pack.bytes]. */
    class Progress(val done: Long)

    enum class Failure { NETWORK, CHECKSUM, STORAGE }

    private val main = Handler(Looper.getMainLooper())
    private val running = HashMap<String, Progress>()
    private val cancelled = HashSet<String>()
    private val listeners = LinkedHashSet<() -> Unit>()

    private fun dir(ctx: Context) = File(ctx.applicationContext.filesDir, "iconpacks")

    /** Arquivo do pacote baixado (pode não existir). */
    fun file(ctx: Context, pkg: String) = File(dir(ctx), "$pkg.apk")

    fun isDownloaded(ctx: Context, pkg: String) = file(ctx, pkg).isFile

    fun progress(pkg: String): Progress? = running[pkg]

    /** Avisa (na thread principal) a cada mudança de progresso, término ou erro. */
    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }
    private fun notifyListeners() = listeners.toList().forEach { it() }

    /**
     * Baixa [pack] em segundo plano. [onDone] recebe null quando deu certo, ou o motivo da falha
     * (cancelar não chama [onDone]). Chame na thread principal.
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

    private fun download(ctx: Context, pack: Pack): Failure? {
        val dir = dir(ctx)
        if (!dir.isDirectory && !dir.mkdirs()) return Failure.STORAGE
        val part = File(dir, "${pack.pkg}.part")
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            var conn = URL(pack.url).openConnection() as HttpURLConnection
            // O GitHub redireciona para outro domínio; segue no máximo alguns saltos, só em https.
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
                        if (done > pack.bytes + 1_000_000) return Failure.CHECKSUM // maior que o esperado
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
            // Confere também que é mesmo o pacote esperado, e que dá para ler os recursos dele.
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
     * Dados do APK baixado, com o caminho já preenchido: com isso o PackageManager carrega
     * nome, ícone e recursos dele como se estivesse instalado.
     */
    fun archiveInfo(ctx: Context, file: File): ApplicationInfo? {
        val pm = ctx.packageManager
        val info = runCatching { pm.getPackageArchiveInfo(file.path, 0) }.getOrNull() ?: return null
        val ai = info.applicationInfo ?: return null
        ai.sourceDir = file.path
        ai.publicSourceDir = file.path
        return ai
    }

    /** Recursos do pacote baixado [pkg], ou null se não estiver baixado. */
    fun resources(ctx: Context, pkg: String): android.content.res.Resources? {
        val f = file(ctx, pkg)
        if (!f.isFile) return null
        val ai = archiveInfo(ctx, f) ?: return null
        return try { ctx.packageManager.getResourcesForApplication(ai) } catch (e: PackageManager.NameNotFoundException) { null }
    }
}
