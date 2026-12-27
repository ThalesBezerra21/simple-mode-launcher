package com.modosimples.launcher

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.modosimples.launcher.Ui.dp
import com.modosimples.launcher.Ui.padForSystemBars
import kotlin.concurrent.thread

/**
 * Today's usage time by app: a chart with one column per hour and the list of apps.
 * Tapping an hour shows only its apps; tapping an app shows only its hours. Opened by the
 * summary at the top of the settings.
 */
class UsageActivity : ThemedActivity() {

    /** An app (or [other]) and its usage time in each hour of the day. */
    class Row(val label: String, val icon: Drawable?, val hours: LongArray, val other: Boolean = false) {
        val total = hours.sum()
    }

    private lateinit var content: LinearLayout
    private var rows: List<Row>? = null
    /** Only one of them is chosen at a time. */
    private var hour: Int? = null
    private var app: Row? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.padForSystemBars(dp(20), dp(20), dp(20), dp(32))
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            addView(content)
        })
        build()
    }

    override fun onResume() {
        super.onResume()
        val ctx = applicationContext
        thread {
            val loaded = try { load(ctx) } catch (_: Exception) { emptyList() }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                rows = loaded
                app = app?.let { old -> loaded.find { it.label == old.label && it.other == old.other } }
                hour = hour?.takeIf { h -> loaded.any { it.hours[h] > 0 } }
                build()
            }
        }
    }

    private fun choose(newHour: Int?, newApp: Row?) {
        // Tapping the chosen one again goes back to the whole day.
        hour = newHour.takeIf { it != hour }
        app = newApp.takeIf { it !== app }
        build()
    }

    private fun build() {
        content.removeAllViews()
        content.addView(Ui.text(this, getString(R.string.usage_today), 30f, bold = true))
        val rows = rows
        if (rows == null || rows.isEmpty()) {
            content.addView(Ui.text(this, if (rows == null) "…" else getString(R.string.usage_empty), 18f, Ui.MUTED)
                .apply { setPadding(0, dp(20), 0, 0) })
            return
        }
        content.addView(chartCard(rows))
        val h = hour
        val shown = if (h == null) rows else rows.filter { it.hours[h] > 0 }.sortedWith(compareBy({ it.other }, { -it.hours[h] }))
        fun time(r: Row) = if (h == null) r.total else r.hours[h]
        val max = shown.maxOf { time(it) }
        for (r in shown) content.addView(appRow(r, color(rows, r), time(r), max))
    }

    /** The apps used the most have their own color; it doesn't change when an hour is chosen. */
    private fun color(rows: List<Row>, r: Row): Int? =
        (if (palette.light) LIGHT_SERIES else DARK_SERIES).getOrNull(rows.indexOf(r)).takeUnless { r.other }

    /** Color of the apps without their own color. */
    private val otherColor get() = Palette.blend(palette.surface, palette.muted, 0.6f)

    private fun chartCard(rows: List<Row>): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(context, Ui.TILE, 20)
            setPadding(dp(20), dp(18), dp(20), dp(18))
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(20); bottomMargin = dp(12) }
        }
        val a = app
        val h = hour
        val byHour = LongArray(24) { i -> rows.sumOf { it.hours[i] } }
        card.addView(Ui.text(this, a?.label ?: h?.let { hourRange(it) } ?: getString(R.string.usage_whole_day), 14f, Ui.MUTED)
            .apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END })
        card.addView(Ui.text(this, duration(a?.total ?: h?.let { byHour[it] } ?: byHour.sum()), 30f, bold = true))

        // The scale is always the one of the whole day, so an app can be compared with it.
        val peak = byHour.max()
        val scale = SCALES.first { it * MINUTE >= peak || it == 60 }
        val plot = FrameLayout(this)
        for (i in 1..2) {
            // Lines at the top and at the middle of the scale.
            val top = dp(CHART_DP) * (2 - i) / 2
            plot.addView(View(this).apply { setBackgroundColor(Palette.withAlpha(palette.muted, 60)) },
                FrameLayout.LayoutParams(MATCH, 1).apply { topMargin = dp(LABEL_DP) + top; marginEnd = dp(AXIS_DP) })
            plot.addView(Ui.text(this, "${scale * i / 2} min", 11f, Ui.MUTED).apply { gravity = Gravity.END; maxLines = 1 },
                FrameLayout.LayoutParams(dp(AXIS_DP), WRAP, Gravity.END).apply { topMargin = dp(LABEL_DP) + top - dp(7) })
        }
        plot.addView(View(this).apply { setBackgroundColor(palette.muted) },
            FrameLayout.LayoutParams(MATCH, 1).apply { topMargin = dp(LABEL_DP + CHART_DP); marginEnd = dp(AXIS_DP) })
        val columns = LinearLayout(this)
        for (i in 0 until 24) {
            val shown = if (a != null) listOf(a) else rows
            val parts = shown.filter { it.hours[i] > 0 }.map { (color(rows, it) ?: if (a != null) palette.accent else otherColor) to it.hours[i] }
            val merged = parts.groupBy({ it.first }, { it.second }).map { (c, t) -> c to t.sum() }
            columns.addView(HourColumn(this, merged, scale * MINUTE, dimmed = h != null && h != i).apply {
                contentDescription = "${hourRange(i)}, ${duration(merged.sumOf { it.second })}"
                isSelected = h == i
                if (byHour[i] > 0) setOnClickListener { choose(i, null) }
                else importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(0, MATCH, 1f))
        }
        plot.addView(columns, FrameLayout.LayoutParams(MATCH, dp(LABEL_DP + CHART_DP)).apply { marginEnd = dp(AXIS_DP) })
        card.addView(plot, LinearLayout.LayoutParams(MATCH, dp(LABEL_DP + CHART_DP + 1)))

        // One label every 6 hours, starting at its column.
        card.addView(LinearLayout(this).apply {
            setPadding(0, dp(4), dp(AXIS_DP), 0)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            for (i in 0 until 24 step 6) addView(Ui.text(context, hourLabel(i), 11f, Ui.MUTED).apply { isSingleLine = true },
                LinearLayout.LayoutParams(0, WRAP, 1f))
        })
        if (a == null) card.addView(legend(rows))
        card.addView(Ui.text(this, getString(R.string.usage_hint), 13f, Ui.MUTED).apply { setPadding(0, dp(12), 0, 0) })
        return card
    }

    /** What each color of the chart means. */
    private fun legend(rows: List<Row>): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(12), 0, 0)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS // the list below says it all
        val items = rows.mapNotNull { r -> color(rows, r)?.let { it to r.label } } +
            listOfNotNull((otherColor to getString(R.string.usage_other_apps)).takeIf { rows.any { color(rows, it) == null } })
        for (pair in items.chunked(2)) addView(LinearLayout(context).apply {
            for ((c, name) in pair) addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(dot(c), LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(8) })
                addView(oneLine(name, 13f, Ui.MUTED))
            }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { topMargin = dp(4); marginEnd = dp(8) })
            if (pair.size == 1) addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        })
    }

    private fun appRow(r: Row, color: Int?, ms: Long, max: Long): View = LinearLayout(this).apply {
        val selected = r === app
        gravity = Gravity.CENTER_VERTICAL
        background = Ui.rounded(context, if (selected) palette.accentSoft else Ui.TILE, 16)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        contentDescription = "${r.label}, ${duration(ms)}" + if (selected) ", " + getString(R.string.selected) else ""
        setOnClickListener { choose(null, r) }
        addView(ImageView(context).apply { setImageDrawable(r.icon ?: dot(otherColor).background) }, LinearLayout.LayoutParams(dp(36), dp(36)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(context).apply {
                addView(oneLine(r.label, 17f, Ui.TEXT), LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(Ui.text(context, duration(ms), 15f, Ui.TEXT, bold = true).apply { setPadding(dp(8), 0, 0, 0) })
            })
            // Bar compared with the app used the most.
            addView(LinearLayout(context).apply {
                addView(dot(color ?: otherColor), LinearLayout.LayoutParams(0, MATCH, ms.toFloat() / max))
                addView(View(context), LinearLayout.LayoutParams(0, MATCH, 1f - ms.toFloat() / max))
            }, LinearLayout.LayoutParams(MATCH, dp(6)).apply { topMargin = dp(8) })
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(14) })
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) }
    }

    private fun oneLine(s: String, sp: Float, color: Int): TextView = Ui.text(this, s, sp, color).apply {
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun dot(color: Int) = View(this).apply {
        background = GradientDrawable().apply { setColor(color); cornerRadius = dp(5).toFloat() }
    }

    private fun duration(ms: Long) = if (ms in 1 until MINUTE) "< 1 min" else Stats.formatDuration(ms)

    private fun at(h: Int) = java.util.Calendar.getInstance().apply { set(2000, 0, 1, h, 0, 0) }.time

    private fun hourRange(h: Int): String {
        val f = android.text.format.DateFormat.getTimeFormat(this)
        return f.format(at(h)) + " – " + f.format(at((h + 1) % 24))
    }

    private fun hourLabel(h: Int): String =
        if (android.text.format.DateFormat.is24HourFormat(this)) "$h"
        else java.text.SimpleDateFormat("h a", java.util.Locale.getDefault()).format(at(h))

    companion object {
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val MINUTE = 60_000L
        private const val CHART_DP = 140
        /** Room above the chart for the text of the top line. */
        private const val LABEL_DP = 12
        private const val AXIS_DP = 44
        /** Possible heights of the chart, in minutes. */
        private val SCALES = intArrayOf(10, 20, 30, 60)

        // Three colors that stay apart for color-blind people in any combination; the rest is gray.
        private val LIGHT_SERIES = listOf(Color.rgb(37, 125, 224), Color.rgb(244, 114, 48), Color.rgb(0, 184, 148))
        private val DARK_SERIES = listOf(Color.rgb(51, 140, 237), Color.rgb(231, 102, 36), Color.rgb(0, 168, 136))

        /** Today's apps, the most used first; the time without a known app (or under a minute) comes last, together. */
        @BackgroundThread
        private fun load(ctx: Context): List<Row> {
            val usage = Stats.todayByApp(ctx)
            val named = usage.filter { (pkg, hours) -> pkg != null && hours.sum() >= MINUTE }.mapKeys { it.key!! }
            val entries = Apps.allowed(ctx, named.keys.filter { it != ctx.packageName })
            val icons = Icons.get(ctx, entries)
            val known = entries.indices.associate { entries[it].pkg to (entries[it].label to icons[it]) }
            val pm = ctx.packageManager
            val rows = named.mapNotNull { (pkg, hours) ->
                // Without an icon in the drawer (e.g. the launcher): asks the system.
                val (label, icon) = known[pkg] ?: runCatching {
                    pm.getApplicationInfo(pkg, 0).let { it.loadLabel(pm).toString() to it.loadIcon(pm) }
                }.getOrNull() ?: return@mapNotNull null
                pkg to Row(label, icon, hours)
            }.toMap()
            val rest = usage.filterKeys { it !in rows }.values
            val other = LongArray(24) { h -> rest.sumOf { it[h] } }
            return rows.values.sortedByDescending { it.total } +
                listOfNotNull(Row(ctx.getString(R.string.usage_other), null, other, other = true).takeIf { it.total > 0 })
        }
    }
}
