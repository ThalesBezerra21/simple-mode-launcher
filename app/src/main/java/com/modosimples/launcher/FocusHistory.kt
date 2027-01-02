package com.modosimples.launcher

import android.content.Context
import java.time.LocalDate

/**
 * When each focus list was on, for [UsageHistory.KEEP_DAYS] days (only on the phone).
 *
 * [track] is told about the session each time it may have changed. The planned end is saved with the
 * running one: if nobody notices the end when it happens (phone turned off, late alarm), it still counts
 * only until then.
 */
object FocusHistory {
    private const val KEY_DONE = "done"
    private const val KEY_RUNNING = "running"

    /** A list on from [start] to [end]; while it's running, [end] is the planned one (or [NO_END]). */
    private data class Time(val listId: String, val start: Long, val end: Long) {
        override fun toString() = "$start,$end,$listId"
    }
    private const val NO_END = Long.MAX_VALUE

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("focus_history", Context.MODE_PRIVATE)

    private fun parse(s: String): Time? {
        val (start, end, id) = s.split(',', limit = 3).takeIf { it.size == 3 } ?: return null
        return Time(id, start.toLongOrNull() ?: return null, end.toLongOrNull() ?: return null)
    }

    private fun done(ctx: Context) = sp(ctx).getString(KEY_DONE, "")!!.split(';').mapNotNull { parse(it) }
    private fun running(ctx: Context) = parse(sp(ctx).getString(KEY_RUNNING, "")!!)

    /** [session] is the one running now, or null. */
    @Synchronized
    fun track(ctx: Context, session: FocusSession?) {
        val now = Clock.now()
        val old = running(ctx)
        val goesOn = old != null && old.listId == session?.list?.id && now in old.start until old.end
        val new = session?.let { Time(it.list.id, if (goesOn) old!!.start else now, it.until ?: NO_END) }
        if (new == old) return
        val edit = sp(ctx).edit().putString(KEY_RUNNING, new?.toString().orEmpty())
        if (old != null && !goesOn) {
            val oldest = Stats.startOf(Clock.today().minusDays(UsageHistory.KEEP_DAYS - 1L))
            // Ends before it starts: the phone's clock was changed.
            val all = (done(ctx) + old.copy(end = minOf(old.end, now))).filter { it.end > maxOf(it.start, oldest) }
            edit.putString(KEY_DONE, all.joinToString(";"))
        }
        edit.apply()
    }

    /** The list was deleted. */
    @Synchronized
    fun forget(ctx: Context, listId: String) =
        sp(ctx).edit().putString(KEY_DONE, done(ctx).filter { it.listId != listId }.joinToString(";")).apply()

    /** The times in which the list was on during [day], until now. */
    @Synchronized
    fun on(ctx: Context, listId: String, day: LocalDate): List<LongRange> {
        val from = Stats.startOf(day)
        val to = minOf(Stats.startOf(day.plusDays(1)), Clock.now())
        return (done(ctx) + listOfNotNull(running(ctx))).filter { it.listId == listId }
            .map { maxOf(it.start, from) until minOf(it.end, to) }.filterNot { it.isEmpty() }
    }

    private fun total(ctx: Context, listId: String, day: LocalDate) = on(ctx, listId, day).sumOf { it.last + 1 - it.first }

    /** How long each of the [lists] was on today, the longest first, without the ones that weren't. */
    fun today(ctx: Context, lists: List<FocusList>): List<Pair<FocusList, Long>> {
        val today = Clock.today()
        return lists.map { it to total(ctx, it.id, today) }.filter { it.second > 0 }.sortedByDescending { it.second }
    }

    /** How long the list was on in each of the last seven days; the last one is today. */
    fun week(ctx: Context, listId: String): Map<LocalDate, Long> {
        val today = Clock.today()
        return (6L downTo 0L).map { today.minusDays(it) }
            .associateWith { total(ctx, listId, it) }
    }
}
