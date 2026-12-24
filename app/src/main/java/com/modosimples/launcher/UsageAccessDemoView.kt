package com.modosimples.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.View
import android.view.animation.LinearInterpolator
import com.modosimples.launcher.Ui.dp

/**
 * Teaching animation for the "Usage access" request: a thumbnail of the system screen
 * with the Simple Mode row; a finger goes to the switch, taps it, and the switch turns on. Repeats.
 *
 * With system animations off (accessibility), shows only the final frame.
 */
class UsageAccessDemoView(context: Context) : View(context) {

    private val palette = Theme.current
    private val screenTitle = context.getString(R.string.usage_access_screen)
    private val appName = context.getString(R.string.app_name)
    private val icon: Drawable? = context.packageManager.getApplicationIcon(context.packageName)

    /** Thumbnail of the system screen: one shade above the popup background, so it stands out. */
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Palette.blend(palette.bg, palette.text, if (palette.light) 0.07f else 0.10f)
    }
    private val rowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.surface }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.muted
        textSize = context.dp(13).toFloat()
    }
    private val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.text
        textSize = context.dp(17).toFloat()
        typeface = Typeface.DEFAULT_BOLD
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fingerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(3).toFloat()
    }

    private val card = RectF()
    private val row = RectF()
    private val track = RectF()
    private var nameX = 0f
    private var nameY = 0f
    private var nameMax = 0f
    private var shownName: CharSequence = appName
    private var titleY = 0f

    /** Position in the animation, from 0 to 1. */
    private var t = 0f

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = LOOP_MS
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
    }

    init {
        contentDescription = context.getString(R.string.usage_prompt_anim_desc, appName)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, context.dp(128))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val pad = context.dp(4).toFloat()
        card.set(pad, pad, w - pad, h - pad)
        titleY = card.top + context.dp(26)
        val rowTop = card.top + context.dp(44)
        row.set(card.left + context.dp(12), rowTop, card.right - context.dp(12), rowTop + context.dp(64))
        val trackW = context.dp(52).toFloat()
        val trackH = context.dp(30).toFloat()
        val cy = row.centerY()
        track.set(row.right - context.dp(16) - trackW, cy - trackH / 2, row.right - context.dp(16), cy + trackH / 2)
        val iconSize = context.dp(36)
        val iconLeft = (row.left + context.dp(14)).toInt()
        icon?.setBounds(iconLeft, (cy - iconSize / 2).toInt(), iconLeft + iconSize, (cy + iconSize / 2).toInt())
        nameX = iconLeft + iconSize + context.dp(12).toFloat()
        nameY = cy - (namePaint.descent() + namePaint.ascent()) / 2
        nameMax = track.left - context.dp(12) - nameX
        shownName = TextUtils.ellipsize(appName, android.text.TextPaint(namePaint), nameMax, TextUtils.TruncateAt.END)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (ValueAnimator.areAnimatorsEnabled()) animator.start() else { t = STILL; invalidate() }
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val r = context.dp(18).toFloat()
        canvas.drawRoundRect(card, r, r, cardPaint)
        canvas.drawText(screenTitle, card.left + context.dp(18), titleY, titlePaint)
        canvas.drawRoundRect(row, context.dp(14).toFloat(), context.dp(14).toFloat(), rowPaint)
        icon?.draw(canvas)
        canvas.drawText(shownName, 0, shownName.length, nameX, nameY, namePaint)

        // Switch: off → on with the tap and back to off at the end of the cycle.
        val on = when {
            t < TAP_AT -> 0f
            t < TAP_AT + 0.08f -> ease((t - TAP_AT) / 0.08f)
            t < RESET_AT -> 1f
            else -> 1f - ease((t - RESET_AT) / (1f - RESET_AT))
        }
        trackPaint.color = Palette.blend(palette.line, palette.accent, on)
        val tr = track.height() / 2
        canvas.drawRoundRect(track, tr, tr, trackPaint)
        val thumbR = tr - context.dp(4)
        val thumbX = track.left + tr + (track.width() - 2 * tr) * on
        thumbPaint.color = Palette.blend(palette.muted, palette.onAccent, on)
        canvas.drawCircle(thumbX, track.centerY(), thumbR, thumbPaint)

        // Finger: comes in from below, taps the switch (shrinks + ripple) and disappears.
        val targetX = track.centerX()
        val targetY = track.centerY()
        val startX = card.centerX()
        val startY = card.bottom + context.dp(30)
        val move = ease((t / TAP_AT).coerceIn(0f, 1f))
        val fx = startX + (targetX - startX) * move
        val fy = startY + (targetY - startY) * move
        val fade = when {
            t < 0.05f -> t / 0.05f
            t > FADE_AT -> (1f - (t - FADE_AT) / (RESET_AT - FADE_AT)).coerceAtLeast(0f)
            else -> 1f
        }
        val press = if (t in TAP_AT - 0.03f..TAP_AT + 0.06f) 0.8f else 1f
        val fingerR = context.dp(22) * press
        fingerPaint.color = Palette.withAlpha(palette.text, (110 * fade).toInt())
        canvas.drawCircle(fx, fy, fingerR, fingerPaint)

        if (t >= TAP_AT && t < TAP_AT + 0.25f) {
            val k = (t - TAP_AT) / 0.25f
            ringPaint.color = Palette.withAlpha(palette.accent, (200 * (1f - k)).toInt())
            canvas.drawCircle(targetX, targetY, context.dp(22) + context.dp(26) * k, ringPaint)
        }
    }

    private fun ease(x: Float) = x * x * (3 - 2 * x)

    private companion object {
        const val LOOP_MS = 3400L
        const val TAP_AT = 0.32f
        const val FADE_AT = 0.6f
        const val RESET_AT = 0.85f
        /** Still frame (animations off): finger over the switch, already on. */
        const val STILL = 0.5f
    }
}
