package com.modosimples.launcher

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Cores e componentes de alto contraste, inspirados no Acesso Assistido.
 * As cores vêm do tema escolhido ([Theme.current]).
 */
object Ui {
    val BG get() = Theme.current.bg
    val TILE get() = Theme.current.surface
    val TEXT get() = Theme.current.text
    val MUTED get() = Theme.current.muted
    val ACCENT get() = Theme.current.accent
    val DANGER get() = Theme.current.danger

    /** Cor de texto legível sobre [bg] (transparente = sobre o fundo da tela). */
    fun onColor(bg: Int): Int {
        val p = Theme.current
        if (Color.alpha(bg) < 128) return p.text
        if (bg == p.accent) return p.onAccent
        val bgLight = Palette.luminance(bg) > 0.55
        return if (bgLight == p.light) p.text else if (bgLight) Color.rgb(18, 18, 20) else Color.WHITE
    }

    /** Aplica padding base + barras do sistema (o Android 15+ desenha atrás delas). */
    fun android.view.View.padForSystemBars(l: Int, t: Int, r: Int, b: Int, ime: Boolean = false) {
        setOnApplyWindowInsetsListener { v, insets ->
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(
                    android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout() or
                        // teclado aberto: o conteúdo fica acima dele (tela com adjustNothing)
                        (if (ime) android.view.WindowInsets.Type.ime() else 0)
                )
                v.setPadding(l + bars.left, t + bars.top, r + bars.right, b + bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(
                    l + insets.systemWindowInsetLeft, t + insets.systemWindowInsetTop,
                    r + insets.systemWindowInsetRight, b + insets.systemWindowInsetBottom
                )
            }
            insets
        }
    }

    fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    fun rounded(ctx: Context, color: Int, radiusDp: Int = 22): RippleDrawable {
        val shape = GradientDrawable().apply {
            setColor(color)
            cornerRadius = with(ctx) { dp(radiusDp).toFloat() }
        }
        return RippleDrawable(ColorStateList.valueOf(Theme.current.ripple), shape, null)
    }

    fun text(ctx: Context, s: CharSequence, sp: Float = 18f, color: Int = TEXT, bold: Boolean = false) =
        TextView(ctx).apply {
            text = s
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            if (bold) setTypeface(typeface, Typeface.BOLD) // mantém a fonte escolhida
        }

    fun button(ctx: Context, s: CharSequence, color: Int = TILE, onClick: () -> Unit) =
        Button(ctx).apply {
            text = s
            isAllCaps = false
            setTextColor(onColor(color))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            background = rounded(ctx, color, 16)
            stateListAnimator = null
            with(ctx) { setPadding(dp(20), dp(16), dp(20), dp(16)) }
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { with(ctx) { topMargin = dp(10) } }
        }

    /** Ícone do cadeado pequeno, na cor discreta (a do texto, meio transparente). */
    fun lockIcon(ctx: Context, sizeDp: Int = 14, color: Int = Theme.current.text): android.graphics.drawable.Drawable =
        ctx.getDrawable(R.drawable.ic_lock_small)!!.mutate().apply {
            setTint(Palette.withAlpha(color, 150))
            val px = with(ctx) { dp(sizeDp) }
            setBounds(0, 0, px, px)
        }

    /** Marca um texto/botão com o cadeado pequeno no fim: a ação pede o PIN. */
    fun markLocked(view: TextView) {
        view.setCompoundDrawablesRelative(null, null, lockIcon(view.context, color = view.currentTextColor), null)
        view.compoundDrawablePadding = with(view.context) { dp(10) }
    }

    /** Cadeado pequeno dentro de um texto (no lugar de [placeholder]). */
    fun withInlineLock(ctx: Context, text: String, placeholder: String = "🔒"): CharSequence {
        val i = text.indexOf(placeholder)
        if (i < 0) return text
        return android.text.SpannableString(text).apply {
            setSpan(android.text.style.ImageSpan(lockIcon(ctx, 13), android.text.style.DynamicDrawableSpan.ALIGN_CENTER),
                i, i + placeholder.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
}
