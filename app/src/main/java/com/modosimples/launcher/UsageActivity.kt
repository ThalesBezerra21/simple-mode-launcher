package com.modosimples.launcher

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.text.format.DateFormat
import android.text.format.DateUtils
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
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Usage time by day, by hour and by app, opened by the summary at the top of the settings.
 *
 * From top to bottom: seven days with one column each (arrows go to other weeks), the chosen day
 * with one column per hour, and its apps. Tapping a day shows it below; tapping an hour shows only
 * its apps; tapping an app shows only that app in both charts.
 */
class UsageActivity : ThemedActivity() {

    /** An app of the chosen day ([pkg] null = [R.string.usage_other]) and its usage time in each hour. */
    private class Row(val pkg: String?, val label: String, val icon: Drawable?, val hours: LongArray) {
        val total = hours.sum()
    }

    private class AppName(val label: String, val icon: Drawable)

    private lateinit var content: LinearLayout

    /** Days with data, today included; null = still reading. */
    private var days: Map<LocalDate, DayUsage>? = null
    private var today: LocalDate = LocalDate.now()
    private var day: LocalDate = today
    /** Name and icon of the packages already looked up (null = no longer installed). */
    private val names = HashMap<String, AppName?>()

    /** Only one of them is chosen at a time. */
    private var hour: Int? = null
    private var app: String? = null
    private var otherChosen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.padForSystemBars(dp(20), dp(20), dp(20), dp(32))
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            addView(content)
        })
        content.addView(title())
        content.addView(Ui.text(this, "…", 18f, Ui.MUTED).apply { setPadding(0, dp(20), 0, 0) })
    }

    override fun onResume() {
        super.onResume()
        val ctx = applicationContext
        val now = LocalDate.now()
        // Midnight passed with today on the screen: goes on to the new day.
        val target = if (day == today) now else day
        thread {
            val loaded = try {
                UsageHistory.sync(ctx)
                UsageHistory.load(ctx)
            } catch (_: Exception) { emptyMap() }
            val current = try { Stats.todayByApp(ctx) } catch (_: Exception) { emptyMap() }
            val all = loaded + (now to current)
            val found = lookUp(ctx, packages(all, now, target))
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                names += found
                days = all
                today = now
                if (target != day) hour = null
                day = target
                build()
            }
        }
    }

    // ---------- Choices ----------

    private fun chooseDay(newDay: LocalDate) {
        val all = days ?: return
        val show = {
            day = newDay
            hour = null
            build()
        }
        val missing = packages(all, today, newDay).filter { it !in names }
        if (missing.isEmpty()) { show(); return }
        val ctx = applicationContext
        thread {
            val found = lookUp(ctx, missing)
            runOnUiThread { if (!isDestroyed) { names += found; show() } }
        }
    }

    /** Tapping the chosen one again shows everything. */
    private fun chooseHour(h: Int) {
        hour = h.takeIf { it != hour }
        app = null
        otherChosen = false
        build()
    }

    private fun chooseApp(r: Row) {
        val again = isChosen(r)
        app = r.pkg.takeUnless { again }
        otherChosen = r.pkg == null && !again
        hour = null
        build()
    }

    private fun isChosen(r: Row) = if (r.pkg == null) otherChosen else r.pkg == app

    // ---------- Data ----------

    /** The apps of [usage] by total time, with the chosen one always there; the rest is added up at the end. */
    private fun rows(usage: DayUsage): List<Row> {
        val named = usage.mapNotNull { (pkg, hours) ->
            val name = names[pkg ?: return@mapNotNull null]
            if (name == null || hours.sum() < MINUTE && pkg != app) null else Row(pkg, name.label, name.icon, hours)
        }.sortedByDescending { it.total }.toMutableList()
        app?.let { a -> if (named.none { it.pkg == a }) names[a]?.let { named += Row(a, it.label, it.icon, LongArray(24)) } }
        val known = named.map { it.pkg }.toSet()
        val rest = usage.filterKeys { it == null || it !in known }.values
        val other = LongArray(24) { h -> rest.sumOf { it[h] } }
        if (other.sum() > 0) named += Row(null, getString(R.string.usage_other), null, other)
        return named
    }

    /** Colors of the three apps used the most in the seven days, so a color is the same app in all of them. */
    private fun colors(week: List<LocalDate>): Map<String, Int> {
        val total = HashMap<String, Long>()
        for (d in week) for ((pkg, hours) in days?.get(d).orEmpty())
            if (pkg != null && names[pkg] != null) total[pkg] = (total[pkg] ?: 0) + hours.sum()
        val colors = total.keys.sortedByDescending { total[it] }.zip(if (palette.light) LIGHT_SERIES else DARK_SERIES).toMap()
        // An app without its own color gets one while it's chosen.
        return app?.takeIf { it !in colors }?.let { colors + (it to if (palette.light) LIGHT_CHOSEN else DARK_CHOSEN) } ?: colors
    }

    // ---------- Screen ----------

    private fun title() = Ui.text(this, getString(R.string.usage_title), 30f, bold = true)

    private fun build() {
        val all = days ?: return
        content.removeAllViews()
        content.addView(title())
        val week = weekOf(today, day)
        val colors = colors(week)
        content.addView(weekCard(all, week, colors))
        val rows = rows(all[day].orEmpty())
        content.addView(dayCard(rows, colors))
        val h = hour
        fun time(r: Row) = if (h == null) r.total else r.hours[h]
        val shown = if (h == null) rows else rows.filter { it.hours[h] > 0 }.sortedWith(compareBy({ it.pkg == null }, { -it.hours[h] }))
        val max = shown.maxOfOrNull { time(it) } ?: return
        for (r in shown) content.addView(appRow(r, colors[r.pkg] ?: otherColor, time(r), max.coerceAtLeast(1)))
    }

    private fun card(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Ui.rounded(context, Ui.TILE, 20)
        setPadding(dp(20), dp(16), dp(20), dp(16))
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) }
        views.forEach { addView(it) }
    }

    /** Seven days; the chosen one is highlighted and the arrows go to the weeks before and after. */
    private fun weekCard(all: Map<LocalDate, DayUsage>, week: List<LocalDate>, colors: Map<String, Int>): View {
        val chosen = app
        fun total(d: LocalDate) = all[d]?.let { u -> if (chosen != null) u[chosen]?.sum() ?: 0 else u.values.sumOf { it.sum() } }

        // Today isn't over yet: it would pull the average down.
        val finished = week.filter { it != today }.mapNotNull { total(it) }
        val range = DateUtils.formatDateRange(this, noon(week.first()), noon(week.last()),
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR)
        // The newest day with data of the next seven, or the first one after them.
        val newer = all.keys.filter { it > week.last() }
        val newerDay = newer.filter { it <= week.last().plusDays(7) }.maxOrNull() ?: newer.minOrNull()
        val olderDay = all.keys.filter { it < week.first() }.maxOrNull()
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(arrow("‹", R.string.usage_previous_week, olderDay))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(oneLine(range, 16f, Ui.TEXT).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH, WRAP))
                if (finished.isNotEmpty()) addView(oneLine(
                    getString(R.string.usage_average, duration(finished.sum() / finished.size)), 13f, Ui.MUTED,
                ).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH, WRAP))
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(arrow("›", R.string.usage_next_week, newerDay))
        }

        val scale = scaleFor(week.maxOf { total(it) ?: 0 })
        val color = colors[chosen] ?: palette.accent
        val columns = week.map { d ->
            val t = total(d)
            val c = if (d == day) color else otherColor
            ChartColumn(this, if (t == null || t == 0L) emptyList() else listOf(c to t), scale * MINUTE, dimmed = false).apply {
                contentDescription = dayName(d) + ", " + (t?.let { duration(it) } ?: getString(R.string.usage_no_data)) +
                    if (d == day) ", " + getString(R.string.selected) else ""
                if (t != null) setOnClickListener { chooseDay(d) }
            }
        }
        val labels = LinearLayout(this).apply {
            setPadding(0, 0, dp(AXIS_DP), 0)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            val format = SimpleDateFormat("EEE", Locale.getDefault())
            for (d in week) addView(Ui.text(context, format.format(Date(noon(d))), 12f, if (d == day) Ui.TEXT else Ui.MUTED, bold = d == day).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(0, dp(6), 0, dp(6))
                // A larger place to tap on days with a short column.
                if (all[d] != null) setOnClickListener { chooseDay(d) } else alpha = 0.4f
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        return card(header, plot(columns, scale, WEEK_DP), labels)
    }

    private fun arrow(symbol: String, description: Int, target: LocalDate?) = Ui.text(this, symbol, 28f, Ui.ACCENT, bold = true).apply {
        gravity = Gravity.CENTER
        includeFontPadding = false
        contentDescription = getString(description)
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        if (target == null) visibility = View.INVISIBLE
        else {
            background = Ui.rounded(context, Color.TRANSPARENT, 24)
            setOnClickListener { chooseDay(target) }
        }
    }

    /** The chosen day, hour by hour. */
    private fun dayCard(rows: List<Row>, colors: Map<String, Int>): View {
        val chosen = rows.find { isChosen(it) }
        val h = hour
        val byHour = LongArray(24) { i -> rows.sumOf { it.hours[i] } }
        val what = chosen?.label ?: h?.let { hourRange(it) }
        val card = card(
            oneLine(dayName(day) + if (what != null) " · $what" else "", 14f, Ui.MUTED),
            Ui.text(this, duration(chosen?.total ?: h?.let { byHour[it] } ?: byHour.sum()), 30f, bold = true),
        )
        if (byHour.sum() == 0L) {
            card.addView(Ui.text(this, getString(R.string.usage_empty), 15f, Ui.MUTED))
            return card
        }

        // The scale is always the one of the whole day, so an app can be compared with it.
        val scale = scaleFor(byHour.max()).coerceAtMost(60)
        val columns = (0 until 24).map { i ->
            // Always in the same order, with the apps without their own color at the top.
            val time = (if (chosen != null) listOf(chosen) else rows).groupBy({ colors[it.pkg] ?: otherColor }, { it.hours[i] })
            val parts = (colors.values + otherColor).mapNotNull { c -> time[c]?.sum()?.takeIf { it > 0 }?.let { c to it } }
            ChartColumn(this, parts, scale * MINUTE, dimmed = h != null && h != i).apply {
                contentDescription = "${hourRange(i)}, ${duration(parts.sumOf { it.second })}"
                isSelected = h == i
                if (byHour[i] > 0) setOnClickListener { chooseHour(i) }
                else importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        }
        card.addView(plot(columns, scale, HOURS_DP))
        // One label every 6 hours, starting at its column.
        card.addView(LinearLayout(this).apply {
            setPadding(0, dp(4), dp(AXIS_DP), 0)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            for (i in 0 until 24 step 6) addView(Ui.text(context, hourLabel(i), 11f, Ui.MUTED).apply { maxLines = 1 },
                LinearLayout.LayoutParams(0, WRAP, 1f))
        })
        if (chosen == null) card.addView(legend(rows, colors))
        card.addView(Ui.text(this, getString(R.string.usage_hint), 13f, Ui.MUTED).apply { setPadding(0, dp(12), 0, 0) })
        return card
    }

    /** [columns] side by side over the lines of the scale (in minutes), with its values on the right. */
    private fun plot(columns: List<View>, scale: Int, heightDp: Int): View = FrameLayout(this).apply {
        val room = ChartColumn.ROOM_DP
        for (i in 0..1) {
            // Lines at the top and at the middle of the scale.
            val top = dp(room) + dp(heightDp) * i / 2
            addView(View(context).apply { setBackgroundColor(Palette.withAlpha(palette.muted, 60)) },
                FrameLayout.LayoutParams(MATCH, 1).apply { topMargin = top; marginEnd = dp(AXIS_DP) })
            val value = scale / (i + 1)
            addView(Ui.text(context, if (value % 60 == 0) "${value / 60} h" else "$value min", 11f, Ui.MUTED).apply { gravity = Gravity.END; maxLines = 1 },
                FrameLayout.LayoutParams(dp(AXIS_DP), WRAP, Gravity.END).apply { topMargin = top - dp(7) })
        }
        addView(View(context).apply { setBackgroundColor(palette.muted) },
            FrameLayout.LayoutParams(MATCH, 1).apply { topMargin = dp(room + heightDp); marginEnd = dp(AXIS_DP) })
        addView(LinearLayout(context).apply {
            for (c in columns) addView(c, LinearLayout.LayoutParams(0, MATCH, 1f))
        }, FrameLayout.LayoutParams(MATCH, dp(room + heightDp)).apply { marginEnd = dp(AXIS_DP) })
        layoutParams = LinearLayout.LayoutParams(MATCH, dp(room + heightDp + 1))
    }

    /** What each color of the day's chart means. */
    private fun legend(rows: List<Row>, colors: Map<String, Int>): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(12), 0, 0)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS // the list below says it all
        val items = rows.mapNotNull { r -> colors[r.pkg]?.let { it to r.label } } +
            listOfNotNull((otherColor to getString(R.string.usage_other_apps)).takeIf { rows.any { colors[it.pkg] == null } })
        for (pair in items.chunked(2)) addView(LinearLayout(context).apply {
            for ((c, name) in pair) addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(dot(c), LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(8) })
                addView(oneLine(name, 13f, Ui.MUTED))
            }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { topMargin = dp(4); marginEnd = dp(8) })
            if (pair.size == 1) addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        })
    }

    private fun appRow(r: Row, color: Int, ms: Long, max: Long): View = LinearLayout(this).apply {
        val selected = isChosen(r)
        gravity = Gravity.CENTER_VERTICAL
        background = Ui.rounded(context, if (selected) palette.accentSoft else Ui.TILE, 16)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        contentDescription = "${r.label}, ${duration(ms)}" + if (selected) ", " + getString(R.string.selected) else ""
        setOnClickListener { chooseApp(r) }
        addView(ImageView(context).apply { setImageDrawable(r.icon ?: dot(otherColor).background) }, LinearLayout.LayoutParams(dp(36), dp(36)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(context).apply {
                addView(oneLine(r.label, 17f, Ui.TEXT), LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(Ui.text(context, duration(ms), 15f, Ui.TEXT, bold = true).apply { setPadding(dp(8), 0, 0, 0) })
            })
            // Bar compared with the app used the most.
            addView(LinearLayout(context).apply {
                addView(dot(color), LinearLayout.LayoutParams(0, MATCH, ms.toFloat() / max))
                addView(View(context), LinearLayout.LayoutParams(0, MATCH, 1f - ms.toFloat() / max))
            }, LinearLayout.LayoutParams(MATCH, dp(6)).apply { topMargin = dp(8) })
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(14) })
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) }
    }

    /** Color of the apps without their own color, and of the days that aren't chosen. */
    private val otherColor get() = Palette.blend(palette.surface, palette.muted, 0.6f)

    private fun oneLine(s: String, sp: Float, color: Int): TextView = Ui.text(this, s, sp, color).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun dot(color: Int) = View(this).apply {
        background = GradientDrawable().apply { setColor(color); cornerRadius = dp(5).toFloat() }
    }

    // ---------- Texts ----------

    private fun duration(ms: Long) = if (ms in 1 until MINUTE) "< 1 min" else Stats.formatDuration(ms)

    /** Midday, so a clock change never lands on another day. */
    private fun noon(d: LocalDate): Long = Stats.startOf(d) + 12 * 60 * MINUTE

    /** "Today", "Yesterday" (from the system) or the weekday and the date. */
    private fun dayName(d: LocalDate): String {
        val s = if (d >= today.minusDays(1)) DateUtils.getRelativeTimeSpanString(noon(d), noon(today), DateUtils.DAY_IN_MILLIS).toString()
            else DateUtils.formatDateTime(this, noon(d), DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_YEAR)
        return s.replaceFirstChar { it.titlecase(Locale.getDefault()) }
    }

    private fun at(h: Int) = java.util.Calendar.getInstance().apply { set(2000, 0, 1, h, 0, 0) }.time

    private fun hourRange(h: Int): String {
        val f = DateFormat.getTimeFormat(this)
        return f.format(at(h)) + " – " + f.format(at((h + 1) % 24))
    }

    private fun hourLabel(h: Int): String =
        if (DateFormat.is24HourFormat(this)) "$h" else SimpleDateFormat("h a", Locale.getDefault()).format(at(h))

    companion object {
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val MINUTE = 60_000L
        private const val WEEK_DP = 76
        private const val HOURS_DP = 120
        private const val AXIS_DP = 44
        /** Possible heights of a chart, in minutes; half of each one is a round number too. */
        private val SCALES = intArrayOf(10, 20, 30, 60, 120, 240, 360, 480, 720, 1440)

        // Three colors that stay apart for color-blind people in any combination; the rest is gray.
        private val LIGHT_SERIES = listOf(Color.rgb(37, 125, 224), Color.rgb(244, 114, 48), Color.rgb(0, 184, 148))
        private val DARK_SERIES = listOf(Color.rgb(51, 140, 237), Color.rgb(231, 102, 36), Color.rgb(0, 168, 136))
        private val LIGHT_CHOSEN = Color.rgb(106, 76, 226)
        private val DARK_CHOSEN = Color.rgb(152, 135, 239)

        private fun scaleFor(ms: Long) = SCALES.firstOrNull { it * MINUTE >= ms } ?: SCALES.last()

        /** The seven days shown together with [day]: the last ones end [today], the others come right before. */
        private fun weekOf(today: LocalDate, day: LocalDate): List<LocalDate> {
            val last = today.minusDays((today.toEpochDay() - day.toEpochDay()) / 7 * 7)
            return (6L downTo 0L).map { last.minusDays(it) }
        }

        /** Packages to look up for the seven days of [day]; the ones used for less than a minute aren't shown. */
        private fun packages(days: Map<LocalDate, DayUsage>, today: LocalDate, day: LocalDate): List<String> =
            weekOf(today, day).flatMap { d -> days[d].orEmpty().filter { it.value.sum() >= MINUTE }.keys }.filterNotNull().distinct()

        /** Name and icon of each package, or null if it's not installed anymore. */
        @BackgroundThread
        private fun lookUp(ctx: Context, pkgs: List<String>): Map<String, AppName?> {
            val entries = Apps.allowed(ctx, pkgs.filter { it != ctx.packageName })
            val icons = Icons.get(ctx, entries)
            val known = entries.indices.associate { entries[it].pkg to AppName(entries[it].label, icons[it]) }
            val pm = ctx.packageManager
            return pkgs.associateWith { pkg ->
                // Without an icon in the drawer (e.g. the launcher): asks the system.
                known[pkg] ?: runCatching {
                    pm.getApplicationInfo(pkg, 0).let { AppName(it.loadLabel(pm).toString(), it.loadIcon(pm)) }
                }.getOrNull()
            }
        }
    }
}
