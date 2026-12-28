package com.modosimples.launcher

import android.content.Context
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicInteger

/**
 * App icons loaded in parallel and kept in the process.
 *
 * Reading an icon asks the system for the app's resources (~10 ms each on a regular phone); the
 * simple screen needs all of them at once. Here they're read on several threads at the same time
 * and start being read when the process is created ([prefetch]), before the screen exists.
 */
object Icons {

    /** Threads for system reads that can run side by side (icons, apps). */
    val pool: java.util.concurrent.ExecutorService = AtomicInteger().let { n ->
        // Two: more than that competed for the processor with the main thread (measured on the phone).
        Executors.newFixedThreadPool(2) { r -> Thread(r, "icons-${n.incrementAndGet()}").apply { isDaemon = true } }
    }

    /** Icon being read or already read, from which entry and which icon pack. */
    private class Slot(val entry: AppEntry, val generation: Int, val task: Future<Drawable>)

    private val slots = ConcurrentHashMap<String, Slot>()

    private fun request(ctx: Context, app: AppEntry, wanted: String): Future<Drawable> {
        val gen = IconPacks.generation
        return slots.compute(app.key) { _, old ->
            // Same app (identical entry) and same icon pack: reuses it.
            if (old != null && old.entry === app && old.generation == gen) old
            else Slot(app, gen, FutureTask { load(ctx, app, wanted) }.also { pool.execute(it) })
        }!!.task
    }

    /** From disk, if there's one saved for the chosen icon pack; otherwise reads it from the app and saves it. */
    private fun load(ctx: Context, app: AppEntry, wanted: String): Drawable {
        AppCache.icon(ctx, app, wanted)?.let { return it }
        // Only saves if the icon pack didn't change while reading (otherwise the icon would be from another one).
        val before = IconPacks.loadedVariant()
        val d = app.icon(ctx)
        if (IconPacks.loadedVariant() == before) AppCache.saveIcon(ctx, app, before, d)
        return d
    }

    private fun wanted(ctx: Context) = IconPacks.wantedVariant(ctx, IconPacks.selected(ctx))

    /** Starts reading the icons in the background (doesn't wait). */
    fun prefetch(ctx: Context, apps: List<AppEntry>) {
        val app = ctx.applicationContext
        val w = wanted(app)
        for (a in apps) request(app, a, w)
    }

    /**
     * Icons of [apps], in the same order: the missing ones are read in parallel and this call
     * waits for all of them. Each returned icon is its own copy (the same icon may be on the home
     * screen and in the Appearance preview at the same time, each with its own size).
     */
    fun get(ctx: Context, apps: List<AppEntry>): List<Drawable> {
        val app = ctx.applicationContext
        val w = wanted(app)
        return apps.map { request(app, it, w) }.mapIndexed { i, f ->
            result(f, apps[i])
        }
    }

    private fun result(f: Future<Drawable>, app: AppEntry): Drawable {
        val d = try { f.get() } catch (_: Exception) { app.info.getBadgedIcon(0) }
        return d.constantState?.newDrawable() ?: d
    }

    private val main = Handler(Looper.getMainLooper())

    /**
     * Icon of [app] if it's already read; otherwise null, and [onReady] gets it later on the main
     * thread. For long lists: scrolling never waits for an icon.
     */
    fun getOrLater(ctx: Context, app: AppEntry, onReady: (Drawable) -> Unit): Drawable? {
        val c = ctx.applicationContext
        val f = request(c, app, wanted(c))
        if (f.isDone) return result(f, app)
        // The pool runs in order, so by then the icon is read, or about to be on the other thread.
        pool.execute { result(f, app).let { d -> main.post { onReady(d) } } }
        return null
    }
}
