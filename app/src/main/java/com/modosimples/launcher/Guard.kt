package com.modosimples.launcher

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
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
        // Compartilhar, escolher app/foto/arquivo, imprimir...
        if (isSystemFunction(ctx, pkg)) return true
        // Teclados.
        return ctx.getSystemService(InputMethodManager::class.java)
            ?.enabledInputMethodList?.any { it.packageName == pkg } == true
    }

    /** Resultado de [isSystemFunction] por pacote: muda só com atualização do sistema. */
    private val systemFunctions = HashMap<String, Boolean>()

    /**
     * Funções do sistema que os apps permitidos chamam: a tela de compartilhar, o seletor
     * de apps, de fotos e de arquivos, o Quick Share, a impressão, a tela de recentes...
     * Cada versão do Android e cada fabricante usa pacotes diferentes, então em vez de uma
     * lista a regra é: app do sistema e sem ícone na lista de apps (não dá para abrir sozinho).
     *
     * A tela de recentes (launcher do sistema) entra aqui de propósito: um app de fora
     * escolhido nela é fechado assim que aparece, com o aviso da tela simples.
     * Configurações, Play Store, Câmera, Galeria etc. têm ícone e continuam bloqueados.
     * Pacote que este app não enxerga (visibilidade do Android 11+) conta como bloqueado.
     */
    private fun isSystemFunction(ctx: Context, pkg: String): Boolean = synchronized(systemFunctions) {
        systemFunctions.getOrPut(pkg) {
            val pm = ctx.packageManager
            val info = try {
                pm.getApplicationInfo(pkg, 0)
            } catch (_: PackageManager.NameNotFoundException) {
                return@getOrPut false
            }
            val system = info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            system && pm.getLaunchIntentForPackage(pkg) == null
        }
    }
}
