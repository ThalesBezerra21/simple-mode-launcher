package com.modosimples.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.modosimples.launcher.Ui.dp

/** Thumbnail of a background with its name below (Appearance and the focus lists). */
@SuppressLint("ViewConstructor")
class WallpaperSwatch(ctx: Context, private val name: String, inner: View) : LinearLayout(ctx) {

    private val palette = Theme.current
    // Outline drawn on the thumbnail itself (same shape and same clipping): it touches
    // the border exactly, with no background left between the outline and the image.
    private val ring = GradientDrawable().apply {
        cornerRadius = dp(14).toFloat()
        setStroke(dp(1), palette.line)
    }
    // Long names ("Cotton candy") shrink to fit instead of being cut off.
    private val label = Ui.text(ctx, name, 13f, Ui.MUTED).apply {
        gravity = Gravity.CENTER
        maxLines = 1
        setAutoSizeTextTypeUniformWithConfiguration(10, 13, 1, TypedValue.COMPLEX_UNIT_SP)
        setPadding(0, dp(6), 0, 0)
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(4), 0, dp(4), 0)
        contentDescription = name
        val clip = FrameLayout(ctx).apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, dp(14).toFloat())
            }
            clipToOutline = true
            foreground = ring
            addView(inner, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        addView(FrameLayout(ctx).apply {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            addView(clip, FrameLayout.LayoutParams(dp(64), dp(Look.THUMB_HEIGHT_DP)))
        })
        addView(label, LayoutParams(dp(76), ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    /** Chosen: accent outline over the thumbnail border; otherwise, the thin light border. */
    fun mark(chosen: Boolean) {
        if (chosen) ring.setStroke(context.dp(3), Ui.ACCENT) else ring.setStroke(context.dp(1), palette.line)
        label.setTextColor(if (chosen) Ui.TEXT else Ui.MUTED)
        contentDescription = name + if (chosen) ", " + context.getString(R.string.selected) else ""
    }

    private fun dp(v: Int) = context.dp(v)

    companion object {
        /** Drawing of the background [choice] (see [Prefs.wallpaper]), to fill a thumbnail. */
        fun thumb(ctx: Context, choice: String): View = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            Look.setBackground(this, choice, thumb = true)
        }

        /** The "+" that picks a new photo. */
        fun plus(ctx: Context): View = TextView(ctx).apply {
            text = "+"
            gravity = Gravity.CENTER
            setTextColor(Ui.TEXT)
            textSize = 30f
            setBackgroundColor(Ui.TILE)
        }
    }
}
