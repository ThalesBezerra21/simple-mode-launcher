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
 * Performance observability, without sending anything off the device.
 *
 * - [section]: marks a span in the system trace (shows up in Perfetto). Also active in the
 *   release build: it costs almost nothing when nobody is recording a trace.
 * - Only in the debug APK ([install]): StrictMode, slow onResume warning, time to the
 *   first screen and slow frames. Everything goes to Logcat with the tag [TAG].
 *
 * To see it: `adb logcat -s Perf StrictMode`.
 */
object Perf {
    const val TAG = "Perf"

    /** One frame at 60 Hz. An onResume above this already delays the screen. */
    private const val SLOW_RESUME_MS = 16L
    /** Two dropped frames: the user notices the jank (goes into the screen summary). */
    private const val SLOW_FRAME_MS = 32L
    /** App thread stalled this long in one frame: a visible freeze, warned right away. */
    private const val STALL_MS = 50L
    /** Marked spans above this are also warned in Logcat (debug only). */
    private const val SLOW_SECTION_MS = 8L

    @Volatile private var debug = false

    /** Marks [name] in the system trace; in debug, warns if it's slow and if it ran on the main thread. */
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
            Log.w(TAG, "$name took $ms ms ($where)")
        }
    }

    /** Turns on the debug checks. Does nothing in the release APK. */
    fun install(app: Application) {
        if (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        debug = true

        // Disk and network on the main thread, slow calls marked: Logcat warning.
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectDiskReads()
                .detectDiskWrites()
                .detectNetwork()
                .detectCustomSlowCalls()
                .penaltyLog()
                .build()
        )
        // Leaks: screens, files/cursors not closed, forgotten receivers.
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
            /** When the screen started showing up (created, or back from the background). */
            private val created = java.util.concurrent.ConcurrentHashMap<Activity, Long>()
            private val watched = HashSet<Activity>()
            /** Slow frames per screen since it showed up: [count, worst in ms]. */
            private val jank = java.util.concurrent.ConcurrentHashMap<Activity, LongArray>()

            override fun onActivityPreCreated(a: Activity, b: Bundle?) {
                created[a] = SystemClock.elapsedRealtime()
            }

            override fun onActivityPostCreated(a: Activity, b: Bundle?) {
                val start = created[a] ?: return
                val ms = SystemClock.elapsedRealtime() - start
                if (ms >= SLOW_RESUME_MS) Log.w(TAG, "${a.javaClass.simpleName}.onCreate took $ms ms")
            }

            override fun onActivityCreated(a: Activity, b: Bundle?) {
                created.putIfAbsent(a, SystemClock.elapsedRealtime()) // Android < 10 doesn't have the "Pre" callbacks
            }

            // In onStart, not onCreate: asking for the window before setContentView would create the
            // decor too early (and requestWindowFeature would start failing).
            override fun onActivityStarted(a: Activity) {
                created.putIfAbsent(a, SystemClock.elapsedRealtime()) // coming back from the background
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
                if (ms >= SLOW_RESUME_MS) Log.w(TAG, "${a.javaClass.simpleName}.onResume took $ms ms")
            }

            override fun onActivityDestroyed(a: Activity) {
                created.remove(a); resumeStart.remove(a); watched.remove(a); jank.remove(a)
            }

            private fun watchFrames(a: Activity, window: Window, handler: Handler) {
                val name = a.javaClass.simpleName
                window.addOnFrameMetricsAvailableListener({ _, m, _ ->
                    val total = m.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000
                    if (m.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) {
                        // From creating the screen to the end of the first drawn frame.
                        val since = created[a] ?: return@addOnFrameMetricsAvailableListener
                        val open = SystemClock.elapsedRealtime() - since
                        Log.i(TAG, "$name opened in $open ms (first frame: $total ms)")
                    } else if (total >= SLOW_FRAME_MS) {
                        fun ms(id: Int) = m.getMetric(id) / 1_000_000
                        // Only what runs on the app thread (what our code controls). A slow GPU
                        // (common on the emulator) isn't a warning: it's the device, not the app.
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
                            Log.w(TAG, "$name: froze $total ms (thread busy before $busy ms, " +
                                "input/animation $code ms, measure $measure ms, draw $draw ms, GPU $gpu ms)")
                        }
                    }
                }, handler)
            }

            override fun onActivityResumed(a: Activity) {}
            // On leaving the screen: a single summary, instead of one line per frame.
            override fun onActivityPaused(a: Activity) {
                val j = jank.remove(a) ?: return
                synchronized(j) {
                    if (j[0] > 0) Log.w(TAG, "${a.javaClass.simpleName}: ${j[0]} slow frames while open (worst: ${j[1]} ms)")
                }
            }
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
        })
        if (Build.VERSION.SDK_INT < 29) Log.i(TAG, "Android < 10: onResume time isn't measured")
    }
}

/** Process entry point: only turns on the debug performance checks. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Perf.install(this)
        // Simple screen apps and icons start being read before the home screen exists.
        Apps.prefetchSimple(this)
    }
}
