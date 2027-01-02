package com.modosimples.launcher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/**
 * Foreground service that runs in normal mode and in focus mode.
 *
 * - Normal mode: shows a "Back to simple mode" notification and, if the option is on, goes back to
 *   simple mode as soon as the screen turns off. (A regular receiver isn't enough: Android freezes
 *   the launcher process while another launcher is in use.) With a time chosen for normal mode, it
 *   goes back when that time is up instead.
 * - Focus mode: shows the permanent notification that ends it, and ends it when the time is up.
 *
 * It's a single service because Android doesn't let an app start another foreground service from
 * the background: when focus mode ends by itself, this one just switches to the other notification.
 */
class NormalModeService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val refreshLater = Runnable { refresh() }
    private lateinit var prefs: Prefs

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // A time chosen for normal mode comes before the option: it stays on until then.
            if (intent.action == Intent.ACTION_SCREEN_OFF && prefs.autoLockOnScreenOff && prefs.unlocked &&
                prefs.normalUntil == null) {
                prefs.unlocked = false
                // In focus mode the screen stays as it is; simple mode comes when it ends.
                if (prefs.focus == null) goHome(this@NormalModeService)
            }
            // The timer stops while the phone sleeps: checks the time again on every wake-up.
            refresh()
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        registerReceiver(screen, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // The notification was swiped away: it must be posted again even if nothing changed.
        if (intent?.getBooleanExtra(EXTRA_REPOST, false) == true) shown = null
        refresh()
        return if (prefs.unlocked || prefs.focus != null) START_STICKY else START_NOT_STICKY
    }

    /** Shows the notification of the current mode, or stops when there is nothing to show. */
    private fun refresh() {
        handler.removeCallbacks(refreshLater)
        Focus.apply(this, prefs)
        // A scheduled start or end counts too, and also from normal mode.
        if (prefs.unlocked || prefs.focus != null) Focus.nextChange(prefs)?.let {
            handler.postDelayed(refreshLater, (it - Clock.now()).coerceAtLeast(0) + 50)
        }

        val focus = prefs.focus
        when {
            focus != null -> show(FOCUS_ID, focus) { focusNotification(focus) }
            prefs.unlocked -> show(NORMAL_ID, prefs.normalUntil) { normalNotification(prefs.normalUntil) }
            else -> stopSelf()
        }
    }

    /**
     * What the notification on screen shows. The home screen starts this service every time it
     * opens and the screen turns on and off all the time: posting the same notification again
     * costs several system calls on the main thread (channel, intents, foreground), so it's skipped.
     */
    private var shown: Any? = null

    /** Posts the notification [id], built by [build], unless the one on screen already shows [state]. */
    private fun show(id: Int, state: Any?, build: () -> Notification) {
        val key = listOf(id, state, resources.configuration.locales)
        if (key == shown) return
        val notification = build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(id, notification)
        }
        // Only one of the two at a time.
        getSystemService(NotificationManager::class.java).cancel(if (id == FOCUS_ID) NORMAL_ID else FOCUS_ID)
        shown = key
    }

    private fun builder(channel: String, name: String): Notification.Builder {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel, name, NotificationManager.IMPORTANCE_LOW)
        )
        return Notification.Builder(this, channel).setOngoing(true)
    }

    private fun openHome(requestCode: Int, extra: String? = null) = PendingIntent.getActivity(
        this, requestCode, homeIntent(this).apply { if (extra != null) putExtra(extra, true) },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun normalNotification(until: Long?) = builder(NORMAL_CHANNEL, getString(R.string.normal_mode))
        .setSmallIcon(R.drawable.ic_launcher_foreground)
        .setContentTitle(getString(R.string.normal_mode_active))
        .setContentText(listOfNotNull(until?.let { Focus.untilText(this, it) }, getString(R.string.tap_to_return)).joinToString("  ·  "))
        .setContentIntent(openHome(0, HomeActivity.EXTRA_LOCK))
        .addAction(Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_lock), getString(R.string.activate_now),
            openHome(0, HomeActivity.EXTRA_LOCK)).build())
        .permanent(until)
        .build()

    /** What the notifications of both modes have in common: they stay, at once, until the mode ends. */
    private fun Notification.Builder.permanent(until: Long?): Notification.Builder {
        setVisibility(Notification.VISIBILITY_PUBLIC)
        setCategory(Notification.CATEGORY_STATUS)
        setOnlyAlertOnce(true)
        // Android 14+ lets the user swipe away even ongoing notifications: puts it back.
        setDeleteIntent(PendingIntent.getService(this@NormalModeService, 0,
            Intent(this@NormalModeService, NormalModeService::class.java).putExtra(EXTRA_REPOST, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        // Otherwise Android 12+ may wait 10 seconds before showing it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return countDown(until)
    }

    /** Shows the time left, if there's an end. */
    private fun Notification.Builder.countDown(until: Long?) =
        if (until == null) setShowWhen(false)
        else setWhen(until).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)

    /** Stays while focus mode is on: tap opens the home screen, the button ends it. */
    private fun focusNotification(focus: FocusSession): Notification =
        builder(FOCUS_CHANNEL, getString(R.string.focus_mode))
            .setSmallIcon(R.drawable.ic_focus)
            .setContentTitle(getString(R.string.focus_active, focus.list.name))
            .setContentText(Focus.untilText(this, focus.until))
            .setContentIntent(openHome(1))
            .addAction(Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_close), getString(R.string.focus_end),
                openHome(2, HomeActivity.EXTRA_END_FOCUS)).build())
            .permanent(focus.until)
            .build()

    override fun onDestroy() {
        handler.removeCallbacks(refreshLater)
        unregisterReceiver(screen)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val NORMAL_CHANNEL = "normal_mode"
        private const val FOCUS_CHANNEL = "focus_mode"
        private const val NORMAL_ID = 1 // 2 = UsageGuardService
        private const val FOCUS_ID = 3
        private const val EXTRA_REPOST = "repost"

        private fun homeIntent(ctx: Context) = Intent(ctx, HomeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun goHome(ctx: Context) {
            try {
                ctx.startActivity(homeIntent(ctx))
            } catch (_: Exception) {
                // If the system blocks it, the right mode shows up on the next Home tap.
            }
        }

        /** Call only in normal mode or focus mode (the service must show a notification). */
        fun start(ctx: Context) {
            try {
                ctx.startForegroundService(Intent(ctx, NormalModeService::class.java))
            } catch (_: Exception) { }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, NormalModeService::class.java))
        }
    }
}
