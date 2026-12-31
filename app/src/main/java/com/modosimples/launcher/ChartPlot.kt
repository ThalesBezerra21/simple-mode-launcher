package com.modosimples.launcher

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.modosimples.launcher.Ui.dp
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale

/** What the usage time charts have in common, around their [ChartColumn]s. */
object ChartPlot {
    /** Room on the right, for the values of the scale. */
    const val AXIS_DP = 44
    private const val MINUTE = 60_000L
    /** Possible heights of a chart, in minutes; half of each one is a round number too. */
    private val SCALES = intArrayOf(10, 20, 30, 60, 120, 240, 360, 480, 720, 1440)

    /** Height of a chart, in minutes, in which [ms] fits. */
    fun scaleFor(ms: Long) = SCALES.firstOrNull { it * MINUTE >= ms } ?: SCALES.last()

    /** [columns] side by side over the lines of the scale (in minutes), with its values on the right. */
    fun plot(ctx: Context, palette: Palette, columns: List<View>, scale: Int, heightDp: Int): View = FrameLayout(ctx).apply {
        val room = ChartColumn.ROOM_DP
        for (i in 0..1) {
            // Lines at the top and at the middle of the scale.
            val top = context.dp(room) + context.dp(heightDp) * i / 2
            addView(View(context).apply { setBackgroundColor(Palette.withAlpha(palette.muted, 60)) },
                FrameLayout.LayoutParams(MATCH_PARENT, 1).apply { topMargin = top; marginEnd = context.dp(AXIS_DP) })
            val value = scale / (i + 1)
            addView(Ui.text(context, if (value % 60 == 0) "${value / 60} h" else "$value min", 11f, Ui.MUTED).apply { gravity = Gravity.END; maxLines = 1 },
                FrameLayout.LayoutParams(context.dp(AXIS_DP), WRAP_CONTENT, Gravity.END).apply { topMargin = top - context.dp(7) })
        }
        addView(View(context).apply { setBackgroundColor(palette.muted) },
            FrameLayout.LayoutParams(MATCH_PARENT, 1).apply { topMargin = context.dp(room + heightDp); marginEnd = context.dp(AXIS_DP) })
        addView(LinearLayout(context).apply {
            for (c in columns) addView(c, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        }, FrameLayout.LayoutParams(MATCH_PARENT, context.dp(room + heightDp)).apply { marginEnd = context.dp(AXIS_DP) })
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, context.dp(room + heightDp + 1))
    }

    /** The weekday below each column of a week, with [chosen] highlighted; [each] = what else a label needs. */
    fun weekdays(ctx: Context, week: List<LocalDate>, chosen: LocalDate, each: View.(LocalDate) -> Unit = {}): View = LinearLayout(ctx).apply {
        setPadding(0, 0, context.dp(AXIS_DP), 0)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        val format = SimpleDateFormat("EEE", Locale.getDefault())
        for (d in week) addView(Ui.text(context, format.format(Date(noon(d))), 12f, if (d == chosen) Ui.TEXT else Ui.MUTED, bold = d == chosen).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(0, context.dp(6), 0, context.dp(6))
            each(d)
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }

    /** Midday, so a clock change never lands on another day. */
    fun noon(d: LocalDate): Long = Stats.startOf(d) + 12 * 60 * MINUTE

    /** Color of what isn't highlighted. */
    fun quietColor(palette: Palette) = Palette.blend(palette.surface, palette.muted, 0.6f)

    fun duration(ms: Long) = if (ms in 1 until MINUTE) "< 1 min" else Stats.formatDuration(ms)
}
