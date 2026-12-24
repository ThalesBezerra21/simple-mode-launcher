package com.modosimples.launcher

import android.content.Context
import java.time.LocalDate
import kotlin.random.Random

/**
 * Surprise of the day: with the option on, once a day the app draws a built-in background,
 * a font (the same for the app's screens and for the names) and an icon pack
 * (among the installed/downloaded ones and the system icons). Always different from yesterday's
 * when there's more than one option.
 *
 * Called when opening the home screen and the app's screens: the draw happens on the first
 * launch of each day.
 */
object DailyShuffle {

    private fun today(): Long = LocalDate.now().toEpochDay()

    /** Draws again if the option is on and there was no draw today yet. Returns true if something changed. */
    fun applyIfDue(ctx: Context, prefs: Prefs = Prefs(ctx)): Boolean {
        if (!prefs.dailyShuffle) return false
        val day = today()
        if (prefs.dailyShuffleDay == day) return false
        shuffle(ctx, prefs)
        prefs.dailyShuffleDay = day
        return true
    }

    /** Draws now (when turning the option on, for example) and marks today as done. */
    fun shuffleNow(ctx: Context, prefs: Prefs = Prefs(ctx)) {
        shuffle(ctx, prefs)
        prefs.dailyShuffleDay = today()
    }

    private fun shuffle(ctx: Context, prefs: Prefs) {
        prefs.wallpaper = pick(Look.PRESETS.indices.map { "preset:$it" }, prefs.wallpaper)

        val font = pick(Fonts.ALL.map { it.id }, prefs.labelFont)
        prefs.labelFont = font
        prefs.appFont = font

        val packs: List<String?> = listOf<String?>(null) + IconPacks.available(ctx).map { it.pkg }
        prefs.iconPack = pick(packs, prefs.iconPack)

        if (prefs.lockScreenWallpaper && Look.lockScreenSupported(ctx)) Look.applyToLockScreen(ctx, prefs) {}
    }

    /** A random item, avoiding [current] when there's another option. */
    private fun <T> pick(options: List<T>, current: T): T {
        val others = options.filter { it != current }
        return (others.ifEmpty { options }).random(Random)
    }
}
