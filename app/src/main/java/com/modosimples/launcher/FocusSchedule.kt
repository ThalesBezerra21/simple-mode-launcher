package com.modosimples.launcher

import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Calendar
import java.util.Locale

/**
 * When a focus list starts and ends by itself: every week on [days] (1 = Monday ... 7 = Sunday) or,
 * with [date], only once. [start] and [end] are minutes of the day; an end before the start is on
 * the next day. [createdAt] decides which list is used when two of them overlap: the newest one.
 */
data class FocusSchedule(
    val id: String, val days: Set<Int>, val date: LocalDate?, val start: Int, val end: Int, val createdAt: Long,
) {
    val weekly get() = date == null
    val endsNextDay get() = end <= start

    /** The time that starts on [day], or null if there is none. */
    private fun on(day: LocalDate): Pair<LocalDateTime, LocalDateTime>? {
        if (if (date != null) day != date else day.dayOfWeek.value !in days) return null
        return at(day, start) to at(if (endsNextDay) day.plusDays(1) else day, end)
    }

    private fun at(day: LocalDate, minutes: Int) = day.atTime(minutes / 60, minutes % 60)

    /** Start and end (in milliseconds) of the times that end after [now], for the next week. */
    fun upcoming(now: Long, zone: ZoneId): List<LongRange> {
        fun millis(t: LocalDateTime) = t.atZone(zone).toInstant().toEpochMilli()
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        // Since yesterday: a time that goes past midnight may still be running.
        val candidates = if (date != null) listOf(date) else (-1L..8L).map { today.plusDays(it) }
        return candidates.mapNotNull { on(it) }.map { (a, b) -> millis(a) until millis(b) }.filter { it.last >= now && !it.isEmpty() }
    }

    /** It was only once and it's over. */
    fun isOver(now: Long, zone: ZoneId = ZoneId.systemDefault()) = !weekly && upcoming(now, zone).isEmpty()

    fun overlaps(other: FocusSchedule): Boolean {
        val a = if (weekly) other else this
        val b = if (weekly) this else other
        // Two weekly ones: any week will do.
        val days = if (a.date != null) listOf(a.date) else (0L..6L).map { LocalDate.of(2024, 1, 1).plusDays(it) }
        return days.any { day ->
            val (start, end) = a.on(day) ?: return@any false
            (-1L..1L).any { d -> b.on(day.plusDays(d))?.let { (s, e) -> s < end && start < e } ?: false }
        }
    }

    // ---------- Texts ----------

    fun timeText(ctx: Context): String = clock(ctx, start) + " – " + clock(ctx, end)

    /** "Every day", "Every week: Mon – Fri", "Every week: Tue, Thu" or the date. */
    fun dayText(ctx: Context): String {
        if (date != null) return DateUtils.formatDateTime(ctx, Stats.startOf(date) + 12 * 3600_000L,
            DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL)
        if (days.size == 7) return ctx.getString(R.string.focus_schedule_every_day)
        val chosen = week().filter { it.value in days }
        val first = chosen.firstOrNull()
        val inARow = first != null && chosen.indices.all { chosen[it] == first.plus(it.toLong()) }
        val names = if (inARow && chosen.size > 2) shortName(chosen.first()) + " – " + shortName(chosen.last())
            else chosen.joinToString(", ") { shortName(it) }
        return ctx.getString(R.string.focus_schedule_every_week, names)
    }

    fun text(ctx: Context) = dayText(ctx) + ", " + timeText(ctx)

    fun toJson(): JSONObject = JSONObject().put("id", id).put("start", start).put("end", end).put("created", createdAt)
        .apply { if (date != null) put("date", date.toString()) else put("days", days.sorted().joinToString("")) }

    companion object {
        fun fromJson(o: JSONObject) = FocusSchedule(
            o.getString("id"), o.optString("days").map { it.digitToInt() }.toSet(),
            o.optString("date").ifEmpty { null }?.let { LocalDate.parse(it) },
            o.getInt("start"), o.getInt("end"), o.getLong("created"),
        )

        /** The days of the week, starting with the first one of the user's country. */
        fun week(): List<DayOfWeek> =
            WeekFields.of(Locale.getDefault()).firstDayOfWeek.let { first -> (0L..6L).map { first.plus(it) } }

        fun shortName(day: DayOfWeek): String = day.getDisplayName(TextStyle.SHORT, Locale.getDefault())

        /** [minutes] of the day in the phone's 12 or 24 hour format. */
        fun clock(ctx: Context, minutes: Int): String = DateFormat.getTimeFormat(ctx).format(
            Calendar.getInstance().apply { set(2000, 0, 1, minutes / 60, minutes % 60) }.time)
    }
}
