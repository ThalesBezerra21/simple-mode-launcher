package com.modosimples.launcher

import android.content.Context
import android.content.res.Resources
import android.graphics.Typeface

/**
 * Fonts that can be chosen for the app's screens and for the app names on the simple screen.
 *
 * The app's screens get the font from the theme ([style], applied in [ThemedActivity]): every text
 * created after that already has it. The app names and the clock use [typeface].
 */
object Fonts {
    class Font(val id: String, val name: Int, val family: String?, val font: Int?, val style: Int?)

    const val DEFAULT = "default"

    val ALL = listOf(
        Font(DEFAULT, R.string.font_default, null, null, null),
        Font("legible", R.string.font_legible, null, R.font.atkinson, R.style.Font_Legible),
        Font("serif", R.string.font_serif, "serif", null, R.style.Font_Serif),
        Font("condensed", R.string.font_condensed, "sans-serif-condensed", null, R.style.Font_Condensed),
        Font("casual", R.string.font_casual, "casual", null, R.style.Font_Casual),
        Font("cursive", R.string.font_cursive, "cursive", null, R.style.Font_Cursive),
        Font("mono", R.string.font_mono, "monospace", null, R.style.Font_Mono),
    )

    fun get(id: String?) = ALL.firstOrNull { it.id == id } ?: ALL[0]

    /** Puts the chosen font in the theme (before creating the views). */
    fun applyTo(theme: Resources.Theme, id: String?) {
        get(id).style?.let { theme.applyStyle(it, true) }
    }

    private val cache = HashMap<String, Typeface>()

    /** The font [id] in [style] (Typeface.NORMAL, BOLD...); null = system default font. */
    fun typeface(ctx: Context, id: String?, style: Int = Typeface.NORMAL): Typeface? {
        val f = get(id)
        val base = cache.getOrPut(f.id) {
            when {
                f.font != null -> runCatching { ctx.resources.getFont(f.font) }.getOrNull() ?: Typeface.DEFAULT
                f.family != null -> Typeface.create(f.family, Typeface.NORMAL)
                else -> return null
            }
        }
        return Typeface.create(base, style)
    }
}
