package com.modosimples.launcher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock

/**
 * Simple mode protection WITHOUT an accessibility service.
 *
 * Banking apps refuse to open when an accessibility service they don't know is on
 * (Pix scams use accessibility to control the phone). This protection
 * reads, every [POLL_MS], which app was opened last (usage access, the same
 * permission as the statistics) and, if it isn't allowed, goes back to the simple screen.
 *
 * Opening the simple screen from the background is allowed because this app is the default
 * home screen (Android exempts the default launcher from that restriction).
 *
 * Runs only in simple mode and in focus mode, with the screen on, without full lock and without the
 * accessibility protection (which already does the same, faster).
 */
class UsageGuardService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var lastQuery = 0L
    private var lastHome = 0L
    private var running = false

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> resume()
                Intent.ACTION_SCREEN_OFF -> pause()
            }
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            check()
            handler.postDelayed(this, POLL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        registerReceiver(screen, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!shouldRun(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground()
        if (getSystemService(PowerManager::class.java).isInteractive) resume()
        return START_STICKY
    }

    private fun startForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.guard_label), NotificationManager.IMPORTANCE_MIN)
        )
        val tap = PendingIntent.getActivity(
            this, 0, Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_lock_small)
            .setContentTitle(getString(if (Prefs(this).focus != null) R.string.focus_mode else R.string.simple_mode_active))
            .setContentIntent(tap)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun resume() {
        if (running) return
        running = true
        lastQuery = System.currentTimeMillis() - POLL_MS
        handler.post(tick)
    }

    private fun pause() {
        running = false
        handler.removeCallbacks(tick)
    }

    private fun check() {
        val prefs = Prefs(this)
        if (!shouldRun(this, prefs)) {
            pause()
            stopSelf()
            return
        }
        val now = System.currentTimeMillis()
        val events = getSystemService(UsageStatsManager::class.java).queryEvents(lastQuery, now)
        lastQuery = now
        var top: String? = null
        var topClass: String? = null
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                top = e.packageName
                topClass = e.className
            }
        }
        val pkg = top ?: return
        if (Guard.isAllowed(this, pkg, prefs, topClass)) return

        val t = SystemClock.elapsedRealtime()
        if (t - lastHome < 300) return
        lastHome = t
        try {
            startActivity(Intent(this, HomeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .putExtra(HomeActivity.EXTRA_BLOCKED, pkg))
        } catch (_: Exception) { }
    }

    override fun onDestroy() {
        pause()
        unregisterReceiver(screen)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "usage_guard"
        private const val NOTIFICATION_ID = 2
        private const val POLL_MS = 400L

        fun shouldRun(ctx: Context, prefs: Prefs = Prefs(ctx)): Boolean =
            prefs.restricted && prefs.hasPin() && !Kiosk.isActive(ctx) &&
                !GuardService.isEnabled(ctx) && Stats.hasUsageAccess(ctx)

        fun start(ctx: Context) {
            if (!shouldRun(ctx)) return
            try {
                ctx.startForegroundService(Intent(ctx, UsageGuardService::class.java))
            } catch (_: Exception) { }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, UsageGuardService::class.java))
        }
    }
}
