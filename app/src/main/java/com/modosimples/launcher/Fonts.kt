package com.modosimples.launcher

import android.content.Context
import android.content.res.Resources
import android.graphics.Typeface

/**
 * Fontes que podem ser escolhidas para as telas do app e para os nomes dos apps na tela simples.
 *
 * As telas do app recebem a fonte pelo tema ([style], aplicado em [ThemedActivity]): todo texto
 * criado depois disso já nasce com ela. Os nomes dos apps e o relógio usam [typeface].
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

    /** Coloca a fonte escolhida no tema (antes de criar as views). */
    fun applyTo(theme: Resources.Theme, id: String?) {
        get(id).style?.let { theme.applyStyle(it, true) }
    }

    private val cache = HashMap<String, Typeface>()

    /** A fonte [id] em [style] (Typeface.NORMAL, BOLD...); null = fonte padrão do sistema. */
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
