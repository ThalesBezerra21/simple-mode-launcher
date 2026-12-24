package com.modosimples.launcher

import android.app.Activity
import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.StrictMode
import android.os.SystemClock
import android.os.Trace
import android.util.Log
import android.view.FrameMetrics
import android.view.Window

/**
 * Observabilidade de desempenho, sem mandar nada para fora do aparelho.
 *
 * - [section]: marca um trecho no trace do sistema (aparece no Perfetto). Vale também na
 *   versão final: custa quase nada quando ninguém está gravando um trace.
 * - Só no APK de debug ([install]): StrictMode, aviso de onResume lento, tempo até a
 *   primeira tela e quadros lentos. Tudo vai para o Logcat com a tag [TAG].
 *
 * Para ver: `adb logcat -s Desempenho StrictMode`.
 */
object Perf {
    const val TAG = "Desempenho"

    /** Um quadro a 60 Hz. onResume acima disso já atrasa a tela. */
    private const val SLOW_RESUME_MS = 16L
    /** Dois quadros perdidos: o usuário percebe o tranco (entra no resumo da tela). */
    private const val SLOW_FRAME_MS = 32L
    /** Thread do app parada por tanto tempo num quadro: travada visível, avisada na hora. */
    private const val STALL_MS = 50L
    /** Trechos marcados acima disso também são avisados no Logcat (só no debug). */
    private const val SLOW_SECTION_MS = 8L

    @Volatile private var debug = false

    /** Marca [name] no trace do sistema; no debug, avisa se demorar e se rodou na thread principal. */
    inline fun <T> section(name: String, block: () -> T): T {
        val start = begin(name)
        try {
            return block()
        } finally {
            end(name, start)
        }
    }

    @PublishedApi internal fun begin(name: String): Long {
        Trace.beginSection(name)
        return if (debug) SystemClock.elapsedRealtime() else 0L
    }

    @PublishedApi internal fun end(name: String, start: Long) {
        Trace.endSection()
        if (!debug) return
        val ms = SystemClock.elapsedRealtime() - start
        if (ms >= SLOW_SECTION_MS) {
            val where = if (Looper.myLooper() == Looper.getMainLooper()) "thread principal" else Thread.currentThread().name
            Log.w(TAG, "$name levou $ms ms ($where)")
        }
    }

    /** Liga as checagens de debug. Não faz nada no APK de release. */
    fun install(app: Application) {
        if (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        debug = true

        // Disco e rede na thread principal, chamadas lentas marcadas: aviso no Logcat.
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectDiskReads()
                .detectDiskWrites()
                .detectNetwork()
                .detectCustomSlowCalls()
                .penaltyLog()
                .build()
        )
        // Vazamentos: telas, arquivos/cursores sem fechar, receivers esquecidos.
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectActivityLeaks()
                .detectLeakedClosableObjects()
                .detectLeakedRegistrationObjects()
                .detectLeakedSqlLiteObjects()
                .penaltyLog()
                .build()
        )

        val frames = Handler(HandlerThread("perf-frames").apply { start() }.looper)
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private val resumeStart = HashMap<Activity, Long>()
            /** Quando a tela começou a aparecer (criada, ou voltou do segundo plano). */
            private val created = java.util.concurrent.ConcurrentHashMap<Activity, Long>()
            private val watched = HashSet<Activity>()
            /** Quadros lentos por tela desde que ela apareceu: [quantos, pior em ms]. */
            private val jank = java.util.concurrent.ConcurrentHashMap<Activity, LongArray>()

            override fun onActivityPreCreated(a: Activity, b: Bundle?) {
                created[a] = SystemClock.elapsedRealtime()
            }

            override fun onActivityPostCreated(a: Activity, b: Bundle?) {
                val start = created[a] ?: return
                val ms = SystemClock.elapsedRealtime() - start
                if (ms >= SLOW_RESUME_MS) Log.w(TAG, "${a.javaClass.simpleName}.onCreate levou $ms ms")
            }

            override fun onActivityCreated(a: Activity, b: Bundle?) {
                created.putIfAbsent(a, SystemClock.elapsedRealtime()) // Android < 10 não tem o "Pre"
            }

            // No onStart, e não no onCreate: pedir a janela antes do setContentView criaria a
            // decoração cedo demais (e requestWindowFeature passaria a falhar).
            override fun onActivityStarted(a: Activity) {
                created.putIfAbsent(a, SystemClock.elapsedRealtime()) // voltando do segundo plano
                if (watched.add(a)) watchFrames(a, a.window, frames)
            }

            override fun onActivityStopped(a: Activity) {
                created.remove(a)
            }

            override fun onActivityPreResumed(a: Activity) {
                resumeStart[a] = SystemClock.elapsedRealtime()
            }

            override fun onActivityPostResumed(a: Activity) {
                val start = resumeStart.remove(a) ?: return
                val ms = SystemClock.elapsedRealtime() - start
                if (ms >= SLOW_RESUME_MS) Log.w(TAG, "${a.javaClass.simpleName}.onResume levou $ms ms")
            }

            override fun onActivityDestroyed(a: Activity) {
                created.remove(a); resumeStart.remove(a); watched.remove(a); jank.remove(a)
            }

            private fun watchFrames(a: Activity, window: Window, handler: Handler) {
                val name = a.javaClass.simpleName
                window.addOnFrameMetricsAvailableListener({ _, m, _ ->
                    val total = m.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000
                    if (m.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) {
                        // Da criação da tela até o fim do primeiro quadro desenhado.
                        val since = created[a] ?: return@addOnFrameMetricsAvailableListener
                        val open = SystemClock.elapsedRealtime() - since
                        Log.i(TAG, "$name abriu em $open ms (primeiro quadro: $total ms)")
                    } else if (total >= SLOW_FRAME_MS) {
                        fun ms(id: Int) = m.getMetric(id) / 1_000_000
                        // Só o que roda na thread do app (o que o nosso código controla). GPU lenta
                        // (comum no emulador) não é aviso: é o aparelho, não o app.
                        val busy = ms(FrameMetrics.UNKNOWN_DELAY_DURATION)
                        val code = ms(FrameMetrics.INPUT_HANDLING_DURATION) + ms(FrameMetrics.ANIMATION_DURATION)
                        val measure = ms(FrameMetrics.LAYOUT_MEASURE_DURATION)
                        val draw = ms(FrameMetrics.DRAW_DURATION) + ms(FrameMetrics.SYNC_DURATION)
                        val app = busy + code + measure + draw
                        if (app >= SLOW_RESUME_MS) {
                            val j = jank.getOrPut(a) { LongArray(2) }
                            synchronized(j) { j[0]++; j[1] = maxOf(j[1], total) }
                        }
                        if (app >= STALL_MS) {
                            val gpu = ms(FrameMetrics.COMMAND_ISSUE_DURATION) + ms(FrameMetrics.SWAP_BUFFERS_DURATION)
                            Log.w(TAG, "$name: travou $total ms (thread ocupada antes $busy ms, " +
                                "toques/animação $code ms, medir $measure ms, desenhar $draw ms, GPU $gpu ms)")
                        }
                    }
                }, handler)
            }

            override fun onActivityResumed(a: Activity) {}
            // Ao sair da tela: um resumo só, em vez de uma linha por quadro.
            override fun onActivityPaused(a: Activity) {
                val j = jank.remove(a) ?: return
                synchronized(j) {
                    if (j[0] > 0) Log.w(TAG, "${a.javaClass.simpleName}: ${j[0]} quadros lentos enquanto aberta (pior: ${j[1]} ms)")
                }
            }
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
        })
        if (Build.VERSION.SDK_INT < 29) Log.i(TAG, "Android < 10: tempo de onResume não é medido")
    }
}

/** Ponto de entrada do processo: só liga as checagens de desempenho do debug. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Perf.install(this)
        // Apps e ícones da tela simples começam a ser lidos antes da tela inicial existir.
        Apps.prefetchSimple(this)
    }
}
