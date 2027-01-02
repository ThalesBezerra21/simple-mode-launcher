package com.modosimples.launcher

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewOutlineProvider
import android.widget.LinearLayout
import com.modosimples.launcher.Ui.dp

/** How a day's usage time is split: simple mode, normal mode and each focus list, as a bar with its legend. */
object ModeChart {
    val SIMPLE = Color.rgb(76, 141, 255)
    val NORMAL = Color.rgb(255, 159, 10)
    /** One for each focus list, by its position among the lists, so a list has the same color every day. */
    private val FOCUS = listOf(
        Color.rgb(191, 90, 242), Color.rgb(48, 200, 120), Color.rgb(255, 100, 150),
        Color.rgb(90, 210, 230), Color.rgb(240, 220, 80), Color.rgb(170, 125, 90),
    )

    /** [ms] null = still computing. */
    class Part(val label: String, val ms: Long?, val color: Int) {
        val time get() = ms?.let { ChartPlot.duration(it) } ?: "…"
    }

    /** [times] null = still computing; [lists] = ids of the focus lists to show. */
    fun parts(ctx: Context, palette: Palette, times: ModeTimes?, lists: Collection<String>): List<Part> {
        val all = Focus.lists(Prefs(ctx))
        val known = all.withIndex().filter { it.value.id in lists }
            .map { (i, list) -> Part(list.name, times?.focusMs?.get(list.id), FOCUS[i % FOCUS.size]) }
        val deleted = lists.filter { id -> all.none { it.id == id } }
        return listOf(
            Part(ctx.getString(R.string.simple_mode), times?.simpleMs, SIMPLE),
            Part(ctx.getString(R.string.normal_mode), times?.normalMs, NORMAL),
        ) + known + listOfNotNull(
            // Lists deleted since then have no name anymore.
            Part(ctx.getString(R.string.focus_mode), times?.let { t -> deleted.sumOf { t.focusMs[it] ?: 0 } }, ChartPlot.quietColor(palette))
                .takeIf { deleted.isNotEmpty() })
    }

    /** For screen readers. */
    fun describe(parts: List<Part>) = parts.filter { it.ms != null }.joinToString("; ", postfix = ".") { "${it.label}, ${it.time}" }

    fun view(ctx: Context, palette: Palette, parts: List<Part>): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        addView(LinearLayout(ctx).apply {
            background = GradientDrawable().apply { cornerRadius = ctx.dp(4).toFloat(); setColor(palette.line) }
            clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
            val total = parts.sumOf { it.ms ?: 0 }
            for (p in parts) if (p.ms != null && p.ms > 0) addView(View(ctx).apply { setBackgroundColor(p.color) },
                LinearLayout.LayoutParams(0, MATCH_PARENT, p.ms.toFloat() / total))
        }, LinearLayout.LayoutParams(MATCH_PARENT, ctx.dp(8)).apply { bottomMargin = ctx.dp(6) })
        for (p in parts) addView(valueRow(ctx, p.label, p.time).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(View(ctx).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(p.color) }
            }, 0, LinearLayout.LayoutParams(ctx.dp(8), ctx.dp(8)).apply { marginEnd = ctx.dp(8) })
        })
    }

    fun valueRow(ctx: Context, label: String, value: String) = LinearLayout(ctx).apply {
        setPadding(0, ctx.dp(8), 0, 0)
        addView(Ui.text(ctx, label, 15f, Ui.MUTED), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(Ui.text(ctx, value, 15f, Ui.TEXT, bold = true).apply { setPadding(ctx.dp(12), 0, 0, 0) })
    }
}
