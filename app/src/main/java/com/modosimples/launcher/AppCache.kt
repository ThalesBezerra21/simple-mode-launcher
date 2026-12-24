package com.modosimples.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import java.io.File

/**
 * Nomes e ícones dos apps guardados em disco, como fazem os launchers.
 *
 * Para mostrar o nome e o ícone de um app, o Android precisa carregar os recursos dele
 * (~10–20 ms por app num celular comum). Quando o launcher é fechado pelo sistema (comum
 * com pouca memória), a tela simples teria de refazer isso para todos os apps. Aqui o
 * resultado fica salvo e é lido de volta em ~1–2 ms por app.
 *
 * Cada arquivo leva no nome o que o torna válido, então nada velho é usado:
 * - nome: chave do app + data do APK (muda ao atualizar) + idioma;
 * - ícone: chave do app + data do APK + pacote de ícones (e a versão dele) + tamanho.
 * Ao salvar uma versão nova, as antigas do mesmo app são apagadas.
 *
 * Fica em cacheDir: o sistema pode apagar quando faltar espaço, e aí tudo é refeito.
 */
object AppCache {

    /** Tamanho do ícone salvo: o maior em que ele aparece (96 dp; os blocos usam até 84 dp). */
    private fun iconPx(ctx: Context) = (96 * ctx.resources.displayMetrics.density).toInt()

    private fun dir(ctx: Context, name: String) = File(ctx.cacheDir, "apps/$name").apply { mkdirs() }

    /** A chave já só tem letras, números, ponto e @ (pacote ou pacote@serial); "_" separa as partes. */
    private val UNSAFE = Regex("[^A-Za-z0-9.@-]")
    private fun safe(s: String) = s.replace(UNSAFE, "-")

    /** Data do APK do app: muda a cada instalação ou atualização. 0 = desconhecida (não guarda). */
    fun stampOf(app: AppEntry): Long = stampOf(app.info.applicationInfo.sourceDir)

    fun stampOf(sourceDir: String?): Long = sourceDir?.let { runCatching { File(it).lastModified() }.getOrNull() } ?: 0L

    // ---------- Nomes ----------

    private fun labelFile(ctx: Context, key: String, stamp: Long, locale: String) =
        File(dir(ctx, "labels"), "${safe(key)}_${stamp}_${safe(locale)}.txt")

    /** Nome salvo do app [key] (componente [component]), ou null se não houver um válido. */
    fun label(ctx: Context, key: String, component: String, stamp: Long): String? {
        if (stamp == 0L) return null
        val f = labelFile(ctx, key, stamp, java.util.Locale.getDefault().toLanguageTag())
        val lines = runCatching { f.readText() }.getOrNull()?.split('\n', limit = 2) ?: return null
        // O app pode ter trocado a tela de entrada: aí o nome pode ser outro.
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

    // ---------- Ícones ----------

    private fun iconFile(ctx: Context, key: String, stamp: Long, variant: String) =
        File(dir(ctx, "icons"), "${safe(key)}_${stamp}_${safe(variant)}_${iconPx(ctx)}.png")

    /** Ícone salvo de [app] para o pacote de ícones [variant] ([IconPacks.wantedVariant]), ou null. */
    fun icon(ctx: Context, app: AppEntry, variant: String): Drawable? {
        val stamp = stampOf(app)
        if (stamp == 0L) return null
        val f = iconFile(ctx, app.key, stamp, variant)
        val bmp = runCatching { BitmapFactory.decodeFile(f.path) }.getOrNull() ?: return null
        return BitmapDrawable(ctx.resources, bmp)
    }

    /** Gravações em disco: uma por vez, com prioridade baixa (ninguém espera por elas). */
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "app-cache").apply { isDaemon = true }
    }

    /** Desenha [icon] numa imagem e salva, em segundo plano (quem pediu o ícone não espera). */
    fun saveIcon(ctx: Context, app: AppEntry, variant: String, icon: Drawable) {
        val stamp = stampOf(app)
        if (stamp == 0L) return
        // Cópia já aqui: o original vai para a tela e pode mudar de tamanho a qualquer momento.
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
            deleteOthers(f)
            write(f) { out -> out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            bmp.recycle()
        }
    }

    /** Apaga as outras versões salvas do mesmo app (APK antigo, outro idioma, outro pacote de ícones). */
    private fun deleteOthers(f: File) {
        val prefix = f.name.substringBefore('_') + "_"
        f.parentFile?.listFiles { other -> other.name.startsWith(prefix) && other.name != f.name }?.forEach { it.delete() }
    }

    /** Grava num arquivo temporário e renomeia: quem lê nunca vê um arquivo pela metade. */
    private fun write(f: File, block: (File) -> Unit) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        block(tmp)
        if (!tmp.renameTo(f)) tmp.delete()
    }
}
