package com.modosimples.launcher

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager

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
        if (isAllowed(pkg, prefs)) return

        val now = SystemClock.elapsedRealtime()
        if (now - lastHome < 300) return
        lastHome = now
        performGlobalAction(GLOBAL_ACTION_HOME)
        // Garante a tela simples mesmo se o botão Home levar a outro launcher.
        try {
            startActivity(Intent(this, HomeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        } catch (_: Exception) { }
    }

    private fun isAllowed(pkg: String, prefs: Prefs): Boolean {
        if (pkg == packageName || pkg in ALWAYS) return true
        if (prefs.allowedApps.any { Apps.packageOf(it) == pkg }) return true
        if (pkg in Kiosk.externalPackages) return true
        // Seletor de fotos/arquivos: no Android 13+ ele pode vir de outro pacote.
        if (Kiosk.externalPackages.isNotEmpty() && pkg in PICKERS) return true
        // Discador padrão: chamadas recebidas.
        if (pkg == getSystemService(TelecomManager::class.java)?.defaultDialerPackage) return true
        // Teclados.
        return getSystemService(InputMethodManager::class.java)
            ?.enabledInputMethodList?.any { it.packageName == pkg } == true
    }

    override fun onInterrupt() {}

    companion object {
        /** Barra de status, diálogos do sistema, chamadas e pedidos de permissão dos apps. */
        private val ALWAYS = setOf(
            "android",
            "com.android.systemui",
            "com.android.server.telecom",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
        )
        private val PICKERS = setOf(
            "com.android.documentsui",
            "com.google.android.documentsui",
            "com.android.providers.media",
            "com.android.providers.media.module",
            "com.google.android.providers.media.module",
        )

        fun isEnabled(ctx: Context): Boolean {
            val me = ComponentName(ctx, GuardService::class.java)
            val list = Settings.Secure.getString(ctx.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return list.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}
