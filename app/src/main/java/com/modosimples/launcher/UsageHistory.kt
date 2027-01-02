package com.modosimples.launcher

import android.content.Context
import android.os.Process
import java.io.File
import java.time.LocalDate
import kotlin.concurrent.thread

/** Usage time of each app (by package; null = unknown app) in each hour of a day. */
typealias DayUsage = Map<String?, LongArray>

/**
 * Usage time of the previous days. Android forgets the usage events after a few days, so the
 * totals of each finished day are saved here (only on the phone), for [KEEP_DAYS] days.
 */
object UsageHistory {
    /** Today and the days before it that can be seen: 4 weeks. */
    const val KEEP_DAYS = 28
    /** How far back to look for days that aren't saved yet; Android usually has about 7. */
    const val LOOK_BACK_DAYS = 10L
    private const val KEY_UNTIL = "until"

    private fun dir(ctx: Context) = File(ctx.filesDir, "usage")
    private fun modesDir(ctx: Context) = File(ctx.filesDir, "usage_modes")
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("usage_history", Context.MODE_PRIVATE)

    /** Last day in which [syncInBackground] ran in this process. */
    @Volatile private var synced: LocalDate? = null

    /** Saves the finished days, once a day. Safe to call every time the home screen shows. */
    fun syncInBackground(ctx: Context) {
        val today = Clock.today()
        if (synced == today || !Stats.hasUsageAccess(ctx)) return
        synced = today
        val app = ctx.applicationContext
        thread(name = "usage-history", isDaemon = true) {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            try { sync(app) } catch (_: Exception) { synced = null }
        }
    }

    /** Saves the finished days that aren't saved yet and deletes the oldest ones. */
    @BackgroundThread
    @Synchronized
    fun sync(ctx: Context) {
        if (!Stats.hasUsageAccess(ctx)) return
        val today = Clock.today()
        val until = sp(ctx).getLong(KEY_UNTIL, 0)
        if (until == today.toEpochDay()) return
        val first = today.minusDays(LOOK_BACK_DAYS)
        // Later than today: the phone's clock was wrong.
        var day = if (until in first.toEpochDay() until today.toEpochDay()) LocalDate.ofEpochDay(until) else first
        val dir = dir(ctx).apply { mkdirs() }
        val modesDir = modesDir(ctx).apply { mkdirs() }
        val prefs = Prefs(ctx)
        while (day < today) {
            Stats.finishedDay(ctx, prefs, day)?.let { finished ->
                finished.modes?.let { write(File(modesDir, day.toString()), modeLines(it)) }
                write(File(dir, day.toString()), appLines(finished.byApp))
            }
            day = day.plusDays(1)
        }
        val oldest = today.minusDays(KEEP_DAYS - 1L).toString()
        for (d in listOf(dir, modesDir)) d.listFiles()?.forEach { if (it.name < oldest || it.name >= today.toString()) it.delete() }
        sp(ctx).edit().putLong(KEY_UNTIL, today.toEpochDay()).apply()
    }

    /** The saved days. A day that isn't here has no data (which isn't the same as no usage). */
    @BackgroundThread
    @Synchronized
    fun load(ctx: Context): Map<LocalDate, DayUsage> = readAll(dir(ctx), ::readApps)

    /** The usage time in each mode, of the saved days that have it (older versions didn't save it). */
    @BackgroundThread
    @Synchronized
    fun loadModes(ctx: Context): Map<LocalDate, ModeTimes> = readAll(modesDir(ctx), ::readModes)

    private fun <T> readAll(dir: File, read: (List<String>) -> T): Map<LocalDate, T> = dir.listFiles().orEmpty().mapNotNull { f ->
        runCatching { LocalDate.parse(f.name) to read(f.readLines().filter { it.isNotEmpty() }) }.getOrNull()
    }.toMap()

    private fun write(file: File, lines: List<String>) {
        // Through a second file: a half-written day never replaces a good one.
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(lines.joinToString("\n"))
        tmp.renameTo(file)
    }

    /** One line per app: the package (empty = unknown) and the 24 hours, in milliseconds. */
    private fun appLines(usage: DayUsage) = usage.map { (pkg, hours) -> "${pkg.orEmpty()}\t${hours.joinToString(",")}" }

    private fun readApps(lines: List<String>): DayUsage = lines.associate { line ->
        val (pkg, hours) = line.split('\t')
        pkg.ifEmpty { null } to hours.split(',').map { it.toLong() }.toLongArray().also { require(it.size == 24) }
    }

    /** The milliseconds in simple mode, in normal mode and, one line for each, with the focus lists on (with their id). */
    private fun modeLines(times: ModeTimes) =
        listOf("${times.simpleMs}", "${times.normalMs}") + times.focusMs.map { (id, ms) -> "$ms\t$id" }

    private fun readModes(lines: List<String>) = ModeTimes(lines[0].toLong(), lines[1].toLong(),
        lines.drop(2).associate { line -> line.split('\t', limit = 2).let { (ms, id) -> id to ms.toLong() } })
}
