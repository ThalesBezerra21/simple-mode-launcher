package com.modosimples.launcher

import android.content.Context
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager

/** Quais telas podem ficar abertas no modo simples (usado pelas duas proteções). */
object Guard {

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

    /** Tela onde roda qualquer protetor de tela (de qualquer pacote). */
    private const val DREAM_ACTIVITY = "android.service.dreams.DreamActivity"

    /** [cls] = classe da tela aberta, quando conhecida. */
    fun isAllowed(ctx: Context, pkg: String, prefs: Prefs, cls: String? = null): Boolean {
        // Protetor de tela (carregando): sem isso a tela simples o interromperia.
        if (cls == DREAM_ACTIVITY) return true
        if (pkg == ctx.packageName || pkg in ALWAYS) return true
        if (prefs.allowedApps.any { Apps.packageOf(it) == pkg }) return true
        if (pkg in Kiosk.externalPackages) return true
        // Seletor de fotos/arquivos: no Android 13+ ele pode vir de outro pacote.
        if (Kiosk.externalPackages.isNotEmpty() && pkg in PICKERS) return true
        // Discador padrão: chamadas recebidas.
        if (pkg == ctx.getSystemService(TelecomManager::class.java)?.defaultDialerPackage) return true
        // Teclados.
        return ctx.getSystemService(InputMethodManager::class.java)
            ?.enabledInputMethodList?.any { it.packageName == pkg } == true
    }
}
