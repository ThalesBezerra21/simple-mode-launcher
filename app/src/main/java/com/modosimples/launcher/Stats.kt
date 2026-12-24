package com.modosimples.launcher

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.os.Build
import android.os.Process
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Estatísticas do dia: quantas vezes o modo simples foi desativado e o tempo de USO
 * em cada modo. "Uso" = tela ligada e desbloqueada, lido dos eventos do sistema
 * (os mesmos do Bem-estar digital), o que exige o acesso aos dados de uso.
 */
object Stats {

    /** [hasAccess] = false quando falta a permissão; os tempos então ficam zerados. */
    data class Day(
        val simpleMs: Long, val normalMs: Long, val exits: Int, val hasAccess: Boolean,
        /** true = tempos ainda sendo calculados ([quick]); só as saídas valem. */
        val loading: Boolean = false,
    )

    /**
     * Versão instantânea de [today]: saídas e permissão, sem os tempos (que leem os eventos
     * do sistema e levam ~0,1 s). Para mostrar a tela já, enquanto [today] roda em segundo plano.
     */
    fun quick(ctx: Context): Day {
        val exits = sp(ctx).getInt(dayKey(System.currentTimeMillis()) + ":exits", 0)
        val access = hasUsageAccess(ctx)
        return Day(0, 0, exits, hasAccess = access, loading = access)
    }

    private const val KEEP_DAYS = 30
    private const val KEY_LOG = "mode_log"
    private const val DAY_MS = 24L * 3600_000L

    // UsageEvents.Event.DEVICE_SHUTDOWN / DEVICE_STARTUP (constantes públicas só no Android 10+).
    private const val DEVICE_SHUTDOWN = 26
    private const val DEVICE_STARTUP = 27
    private const val BOOT_WINDOW_MS = 5_000L

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("stats", Context.MODE_PRIVATE)

    private fun dayKey(t: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(t))

    private fun startOfDay(t: Long): Long = Calendar.getInstance().apply {
        timeInMillis = t
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    // ---------- Histórico de modos ----------

    private data class Change(val at: Long, val normal: Boolean)

    private fun readLog(ctx: Context): MutableList<Change> =
        sp(ctx).getString(KEY_LOG, "")!!.split(';').filter { it.isNotBlank() }.mapNotNull {
            val (t, m) = it.split(',').takeIf { p -> p.size == 2 } ?: return@mapNotNull null
            Change(t.toLongOrNull() ?: return@mapNotNull null, m == "1")
        }.toMutableList()

    private fun writeLog(ctx: Context, log: List<Change>) {
        // Mantém 2 dias + a última mudança antes disso (que diz o modo no começo do período).
        val cutoff = System.currentTimeMillis() - 2 * DAY_MS
        val keepFrom = (log.indexOfLast { it.at < cutoff }).coerceAtLeast(0)
        val kept = log.drop(keepFrom)
        sp(ctx).edit().putString(KEY_LOG, kept.joinToString(";") { "${it.at},${if (it.normal) 1 else 0}" }).apply()
    }

    /** Registra a troca de modo (chamado por Prefs.unlocked). */
    fun logModeChange(ctx: Context, normal: Boolean, at: Long) {
        val log = readLog(ctx)
        log += Change(at, normal)
        writeLog(ctx, log)
    }

    /** Uma saída do modo simples (PIN digitado com sucesso). */
    fun countExit(ctx: Context) {
        val sp = sp(ctx)
        val key = dayKey(System.currentTimeMillis()) + ":exits"
        val edit = sp.edit().putInt(key, sp.getInt(key, 0) + 1)
        val limit = dayKey(System.currentTimeMillis() - KEEP_DAYS * DAY_MS)
        for (k in sp.all.keys) if (k != KEY_LOG && k.substringBefore(':') < limit) edit.remove(k)
        edit.apply()
    }

    // ---------- Tempo de uso ----------

    fun hasUsageAccess(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false // eventos de tela só existem no 9+
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Tela do sistema onde se libera o acesso aos dados de uso (direto na página do app, se der). */
    fun usageAccessIntent(ctx: Context): Intent {
        val direct = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            .setData(android.net.Uri.parse("package:${ctx.packageName}"))
        return if (ctx.packageManager.resolveActivity(direct, 0) != null) direct
        else Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
    }

    /** Intervalos em que a tela estava ligada e desbloqueada, dentro de [from, to). */
    private fun activeIntervals(ctx: Context, from: Long, to: Long): List<LongRange> {
        val usm = ctx.getSystemService(UsageStatsManager::class.java)
        // Começa um dia antes para descobrir o estado da tela no início do período.
        // Lê tudo primeiro: precisamos saber onde estão os reinícios do aparelho.
        val raw = usm.queryEvents(from - DAY_MS, to)
        val e = UsageEvents.Event()
        val types = ArrayList<Int>()
        val times = ArrayList<Long>()
        while (raw.hasNextEvent()) {
            raw.getNextEvent(e)
            types += e.eventType
            times += e.timeStamp
        }
        // Cada reinício: o boot grava vários eventos de sistema logo antes e logo depois do
        // "iniciado". Tudo o que estava aberto antes dele termina no último evento anterior ao boot.
        val boots = times.indices.filter { types[it] == DEVICE_STARTUP }.map { times[it] }

        var interactive = false
        var keyguard = false
        var activeSince = -1L
        val out = mutableListOf<LongRange>()

        fun update(at: Long) {
            val active = interactive && !keyguard
            if (active && activeSince < 0) activeSince = at
            if (!active && activeSince >= 0) {
                val a = maxOf(activeSince, from); val b = minOf(at, to)
                if (b > a) out += a until b
                activeSince = -1
            }
        }

        var lastSeen = from - DAY_MS
        var interactiveSince = 0L
        var nextBoot = 0
        for (i in types.indices) {
            val at = times[i]
            // Entrou na janela de um reinício: fecha o que ficou aberto antes dele.
            while (nextBoot < boots.size && at >= boots[nextBoot] - BOOT_WINDOW_MS) {
                if (interactive || keyguard) {
                    interactive = false; keyguard = false
                    update(lastSeen)
                }
                nextBoot++
            }
            when (types[i]) {
                UsageEvents.Event.SCREEN_INTERACTIVE -> {
                    // "Tela ligada" repetido sem reinício: o "desligada" se perdeu.
                    if (interactive) { interactive = false; update(lastSeen) }
                    interactive = true
                    interactiveSince = at
                }
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> interactive = false
                UsageEvents.Event.KEYGUARD_SHOWN -> keyguard = true
                UsageEvents.Event.KEYGUARD_HIDDEN -> keyguard = false
                DEVICE_SHUTDOWN -> {
                    // Ignora o marcador gravado durante o próprio boot.
                    if (interactive && at - interactiveSince > BOOT_WINDOW_MS) interactive = false
                }
                else -> { lastSeen = at; continue }
            }
            update(at)
            lastSeen = at
        }
        // Em uso agora (é o caso de quem está olhando as configurações).
        if (activeSince >= 0) {
            val a = maxOf(activeSince, from)
            if (to > a) out += a until to
        }
        return out
    }

    /** Números de hoje. Lento (~0,1 s): chame fora da thread principal. */
    fun today(ctx: Context, prefs: Prefs): Day = Perf.section("Stats.today") { todayNow(ctx, prefs) }

    private fun todayNow(ctx: Context, prefs: Prefs): Day {
        val now = System.currentTimeMillis()
        val exits = sp(ctx).getInt(dayKey(now) + ":exits", 0)
        if (!hasUsageAccess(ctx)) return Day(0, 0, exits, hasAccess = false)

        var log = readLog(ctx)
        if (log.isEmpty()) {
            log = mutableListOf(Change(prefs.modeSince, prefs.unlocked))
            writeLog(ctx, log)
        }
        val dayStart = startOfDay(now)
        var simple = 0L
        var normal = 0L
        for (r in activeIntervals(ctx, dayStart, now)) {
            // Divide o intervalo de uso pelos períodos de cada modo.
            var t = r.first
            while (t <= r.last) {
                val idx = log.indexOfLast { it.at <= t }
                val isNormal = if (idx >= 0) log[idx].normal else !log.first().normal
                val next = log.getOrNull(idx + 1)?.at ?: Long.MAX_VALUE
                val end = minOf(r.last + 1, next)
                if (isNormal) normal += end - t else simple += end - t
                t = end
            }
        }
        return Day(simple, normal, exits, hasAccess = true)
    }

    fun formatDuration(ms: Long): String {
        val min = ms / 60_000
        return if (min < 60) "$min min" else "${min / 60} h ${"%02d".format(min % 60)} min"
    }
}
