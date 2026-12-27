package com.modosimples.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import com.modosimples.launcher.Ui.dp

/** One column (a day or an hour) of the charts in [UsageActivity]: [parts] (color and time) stacked from the bottom; [max] fills the height. */
@SuppressLint("ViewConstructor") // only created in code
class ChartColumn(ctx: Context, private val parts: List<Pair<Int, Long>>, private val max: Long, dimmed: Boolean) : View(ctx) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Path()

    init { if (dimmed) alpha = 0.35f }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val side = maxOf(w * 0.12f, (w - context.dp(24)) / 2f)
        val top = h - plotHeight() * parts.sumOf { it.second } / max
        val r = minOf(context.dp(3).toFloat(), h - top)
        shape.reset()
        // Rounded only at the top: the bottom sits on the line.
        shape.addRoundRect(side, top, w - side, h.toFloat(), floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f), Path.Direction.CW)
    }

    /** The room above the scale isn't part of the chart, but can be touched. */
    private fun plotHeight() = (height - context.dp(ROOM_DP)).toFloat()

    override fun onDraw(canvas: Canvas) {
        if (parts.isEmpty()) return
        canvas.clipPath(shape)
        val gap = context.dp(1).toFloat()
        var bottom = height.toFloat()
        parts.forEachIndexed { i, (color, time) ->
            val top = bottom - plotHeight() * time / max
            paint.color = color
            // A thin gap between two colors, unless it would hide the part.
            val cut = if (i < parts.lastIndex && bottom - top > gap * 2) gap else 0f
            canvas.drawRect(0f, top + cut, width.toFloat(), bottom, paint)
            bottom = top
        }
    }

    companion object {
        /** Room above the scale, for the text of its top line. */
        const val ROOM_DP = 12
    }
}
