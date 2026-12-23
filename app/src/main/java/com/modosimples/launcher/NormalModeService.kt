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
import android.os.Build
import android.os.IBinder

/**
 * Serviço em primeiro plano ativo apenas no modo normal. Mostra uma notificação
 * "Voltar ao modo simples" e, se a opção estiver ligada, volta ao modo simples
 * assim que a tela desliga. (Um receiver comum não basta: o Android congela o
 * processo do launcher enquanto outro launcher está em uso.)
 */
class NormalModeService : Service() {

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val prefs = Prefs(context)
            if (!prefs.autoLockOnScreenOff) return
            prefs.unlocked = false
            try {
                startActivity(homeIntent(context))
            } catch (_: Exception) {
                // Se o sistema bloquear, o modo simples aparece no próximo toque em Home.
            }
            stopSelf()
        }
    }

    override fun onCreate() {
        super.onCreate()
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Prefs(this).unlocked) {
            stopSelf()
            return START_NOT_STICKY
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.normal_mode), NotificationManager.IMPORTANCE_LOW)
        )
        val tap = PendingIntent.getActivity(
            this, 0, homeIntent(this).putExtra(HomeActivity.EXTRA_LOCK, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.normal_mode_active))
            .setContentText(getString(R.string.tap_to_return))
            .setContentIntent(tap)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        unregisterReceiver(screenOff)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "normal_mode"
        private const val NOTIFICATION_ID = 1

        private fun homeIntent(ctx: Context) = Intent(ctx, HomeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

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
