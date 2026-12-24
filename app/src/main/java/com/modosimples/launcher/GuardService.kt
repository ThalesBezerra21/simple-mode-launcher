package com.modosimples.launcher

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/**
 * Proteção do modo simples sem o bloqueio total (serviço de acessibilidade).
 *
 * A tela de apps recentes é desenhada pelo launcher do sistema (Pixel Launcher,
 * One UI…), não por este app, então ela mostra os apps recentes e o papel de parede
 * do sistema. Com o modo simples ativo, assim que aparece uma tela de um app não
 * permitido (os recentes, um app aberto pelos recentes ou por uma notificação,
 * as configurações…), este serviço volta para a tela simples.
 *
 * Com o bloqueio total (Device Owner) ativo ele não faz nada: o Android já bloqueia.
 */
class GuardService : AccessibilityService() {

    private var lastHome = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val prefs = Prefs(this)
        if (prefs.unlocked || !prefs.hasPin() || Kiosk.isActive(this)) return
        if (Guard.isAllowed(this, pkg, prefs, event.className?.toString())) return

        val now = SystemClock.elapsedRealtime()
        if (now - lastHome < 300) return
        lastHome = now
        performGlobalAction(GLOBAL_ACTION_HOME)
        // Garante a tela simples mesmo se o botão Home levar a outro launcher.
        try {
            startActivity(Intent(this, HomeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .putExtra(HomeActivity.EXTRA_BLOCKED, pkg))
        } catch (_: Exception) { }
    }

    override fun onInterrupt() {}

    companion object {
        fun isEnabled(ctx: Context): Boolean {
            val me = ComponentName(ctx, GuardService::class.java)
            val list = Settings.Secure.getString(ctx.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return list.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}
