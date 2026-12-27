package com.modosimples.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.LinearInterpolator
import com.modosimples.launcher.Ui.dp

/**
 * Teaching animation for focus mode, on a thumbnail of the home screen: a finger taps the focus
 * button, the apps outside the list fade and get a lock, the time bar runs down (a tap on a locked
 * app does nothing) and, when it ends, all the apps come back. Repeats.
 *
 * With system animations off (accessibility), shows a still frame with focus mode on.
 */
class FocusDemoView(context: Context) : View(context) {

    private val palette = Theme.current
    private val target = context.getDrawable(R.drawable.ic_focus)!!.mutate()
    private val lock = context.getDrawable(R.drawable.ic_lock_small)!!.mutate()

    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Palette.blend(palette.bg, palette.text, if (palette.light) 0.07f else 0.10f)
    }
    private val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val buttonPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fingerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(3).toFloat()
    }

    private val card = RectF()
    private val button = RectF()
    private val track = RectF()
    private val fill = RectF()
    private val tiles = Array(COLORS.size) { RectF() }

    /** Position in the animation, from 0 to 1. */
    private var t = 0f

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = LOOP_MS
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
    }

    init {
        contentDescription = context.getString(R.string.focus_help_anim)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), context.dp(212))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val pad = context.dp(16).toFloat()
        val gap = context.dp(10).toFloat()
        card.set(0f, 0f, w.toFloat(), h.toFloat())
        val size = context.dp(38).toFloat()
        button.set(w - pad - size, pad, w - pad, pad + size)
        val barH = context.dp(10).toFloat()
        track.set(pad, button.centerY() - barH / 2, button.left - context.dp(18), button.centerY() + barH / 2)
        val top = button.bottom + context.dp(14)
        val tileW = (w - 2 * pad - (COLUMNS - 1) * gap) / COLUMNS
        val tileH = (h - pad - top - gap) / 2
        tiles.forEachIndexed { i, r ->
            val x = pad + (i % COLUMNS) * (tileW + gap)
            val y = top + (i / COLUMNS) * (tileH + gap)
            r.set(x, y, x + tileW, y + tileH)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (ValueAnimator.areAnimatorsEnabled()) animator.start() else { t = STILL; invalidate() }
    }

    /** Hidden (screen off, another app in front): stops drawing frames nobody sees. */
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (!animator.isStarted) return
        if (visibility == VISIBLE) animator.resume() else animator.pause()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val corner = context.dp(18).toFloat()
        canvas.drawRoundRect(card, corner, corner, cardPaint)

        // 0 = all apps, 1 = focus mode on.
        val on = ramp(START, START + 0.07f) * (1f - ramp(END, END + 0.07f))

        // Time left.
        val barR = track.height() / 2
        barPaint.color = Palette.withAlpha(palette.text, (45 * on).toInt())
        canvas.drawRoundRect(track, barR, barR, barPaint)
        val left = 1f - ((t - START) / (END - START)).coerceIn(0f, 1f)
        fill.set(track.left, track.top, track.left + track.width() * left, track.bottom)
        barPaint.color = Palette.withAlpha(palette.accent, (255 * on).toInt())
        canvas.drawRoundRect(fill, barR, barR, barPaint)

        // Focus button.
        buttonPaint.color = Palette.blend(palette.surface, palette.accent, on)
        canvas.drawCircle(button.centerX(), button.centerY(), button.width() / 2, buttonPaint)
        target.setTint(Palette.blend(palette.text, palette.onAccent, on))
        drawIcon(canvas, target, button.centerX(), button.centerY(), context.dp(11))

        // Apps: the ones outside the list fade and show a lock.
        val shake = if (t in TRY..TRY + 0.09f)
            kotlin.math.sin((t - TRY) / 0.09f * 6 * Math.PI).toFloat() * context.dp(4) else 0f
        val tileR = context.dp(14).toFloat()
        tiles.forEachIndexed { i, r ->
            val blocked = i in BLOCKED
            val dx = if (i == TRIED) shake else 0f
            canvas.save()
            canvas.translate(dx, 0f)
            tilePaint.color = if (blocked) Palette.blend(COLORS[i], cardPaint.color, 0.82f * on) else COLORS[i]
            canvas.drawRoundRect(r, tileR, tileR, tilePaint)
            if (blocked && on > 0f) {
                lock.setTint(palette.text)
                lock.alpha = (170 * on).toInt()
                drawIcon(canvas, lock, r.centerX(), r.centerY(), context.dp(11))
            }
            canvas.restore()
        }

        drawFinger(canvas)
    }

    /** Comes in from below, taps the focus button, then tries a locked app and leaves. */
    private fun drawFinger(canvas: Canvas) {
        val fade = ramp(0f, 0.04f) * (1f - ramp(TRY + 0.09f, TRY + 0.15f))
        if (fade <= 0f) return
        val tried = tiles[TRIED]
        val a = ramp(0f, START)
        val b = ramp(START + 0.12f, TRY)
        val startX = card.centerX()
        val startY = card.bottom
        var x = startX + (button.centerX() - startX) * a
        var y = startY + (button.centerY() - startY) * a
        x += (tried.centerX() - x) * b
        y += (tried.centerY() - y) * b
        val pressing = t in START - 0.02f..START + 0.03f || t in TRY - 0.02f..TRY + 0.03f
        fingerPaint.color = Palette.withAlpha(palette.text, (110 * fade).toInt())
        canvas.drawCircle(x, y, context.dp(20) * (if (pressing) 0.8f else 1f), fingerPaint)

        val k = (t - START) / 0.12f
        if (k in 0f..1f) {
            ringPaint.color = Palette.withAlpha(palette.accent, (200 * (1f - k)).toInt())
            canvas.drawCircle(button.centerX(), button.centerY(), context.dp(20) + context.dp(22) * k, ringPaint)
        }
    }

    private fun drawIcon(canvas: Canvas, icon: android.graphics.drawable.Drawable, cx: Float, cy: Float, half: Int) {
        icon.setBounds(cx.toInt() - half, cy.toInt() - half, cx.toInt() + half, cy.toInt() + half)
        icon.draw(canvas)
    }

    /** 0 before [from], 1 after [to], smooth in between. */
    private fun ramp(from: Float, to: Float): Float {
        val x = ((t - from) / (to - from)).coerceIn(0f, 1f)
        return x * x * (3 - 2 * x)
    }

    private companion object {
        const val LOOP_MS = 6500L
        const val COLUMNS = 3
        /** The finger taps the focus button. */
        const val START = 0.16f
        /** The finger tries an app outside the list. */
        const val TRY = 0.44f
        /** The time is up. */
        const val END = 0.82f
        const val STILL = 0.62f
        val BLOCKED = setOf(1, 3, 5)
        const val TRIED = 3
        val COLORS = intArrayOf(
            Color.rgb(52, 168, 83), Color.rgb(233, 72, 98), Color.rgb(66, 133, 244),
            Color.rgb(156, 95, 214), Color.rgb(242, 153, 44), Color.rgb(38, 166, 178),
        )
    }
}
