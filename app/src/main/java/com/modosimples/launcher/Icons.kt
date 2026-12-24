package com.modosimples.launcher

import android.content.Context
import android.graphics.drawable.Drawable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicInteger

/**
 * Ícones dos apps carregados em paralelo e guardados no processo.
 *
 * Ler um ícone pede ao sistema os recursos do app (~10 ms cada num celular comum); a tela
 * simples precisa de todos de uma vez. Aqui eles são lidos em várias threads ao mesmo tempo
 * e já começam a ser lidos na criação do processo ([prefetch]), antes da tela existir.
 */
object Icons {

    /** Threads para leituras do sistema que podem rodar lado a lado (ícones, apps). */
    val pool: java.util.concurrent.ExecutorService = AtomicInteger().let { n ->
        // Duas: mais que isso disputava o processador com a thread principal (medido no celular).
        Executors.newFixedThreadPool(2) { r -> Thread(r, "icons-${n.incrementAndGet()}").apply { isDaemon = true } }
    }

    /** Ícone em leitura ou lido, de qual entrada e de qual pacote de ícones. */
    private class Slot(val entry: AppEntry, val generation: Int, val task: Future<Drawable>)

    private val slots = ConcurrentHashMap<String, Slot>()

    private fun request(ctx: Context, app: AppEntry, wanted: String): Future<Drawable> {
        val gen = IconPacks.generation
        return slots.compute(app.key) { _, old ->
            // Mesmo app (entrada idêntica) e mesmo pacote de ícones: reaproveita.
            if (old != null && old.entry === app && old.generation == gen) old
            else Slot(app, gen, FutureTask { load(ctx, app, wanted) }.also { pool.execute(it) })
        }!!.task
    }

    /** Do disco, se houver um salvo para o pacote de ícones escolhido; senão lê do app e salva. */
    private fun load(ctx: Context, app: AppEntry, wanted: String): Drawable {
        AppCache.icon(ctx, app, wanted)?.let { return it }
        // Salva só se o pacote de ícones não mudou enquanto lia (senão o ícone seria de outro).
        val before = IconPacks.loadedVariant()
        val d = app.icon(ctx)
        if (IconPacks.loadedVariant() == before) AppCache.saveIcon(ctx, app, before, d)
        return d
    }

    private fun wanted(ctx: Context) = IconPacks.wantedVariant(ctx, Prefs(ctx).iconPack)

    /** Começa a ler os ícones em segundo plano (não espera). */
    fun prefetch(ctx: Context, apps: List<AppEntry>) {
        val app = ctx.applicationContext
        val w = wanted(app)
        for (a in apps) request(app, a, w)
    }

    /**
     * Ícones de [apps], na mesma ordem: os que faltam são lidos em paralelo e esta chamada
     * espera todos. Cada ícone devolvido é uma cópia própria (o mesmo ícone pode estar na tela
     * inicial e na prévia da Aparência ao mesmo tempo, cada um com seu tamanho).
     */
    fun get(ctx: Context, apps: List<AppEntry>): List<Drawable> {
        val app = ctx.applicationContext
        val w = wanted(app)
        return apps.map { request(app, it, w) }.mapIndexed { i, f ->
            val d = try { f.get() } catch (_: Exception) { apps[i].info.getBadgedIcon(0) }
            d.constantState?.newDrawable() ?: d
        }
    }
}
