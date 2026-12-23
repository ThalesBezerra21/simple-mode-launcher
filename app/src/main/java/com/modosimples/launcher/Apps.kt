package com.modosimples.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.widget.Toast

/**
 * Um app da gaveta, de qualquer perfil (pessoal ou de trabalho).
 * [key] identifica o app nas preferências: o pacote no perfil pessoal e
 * "pacote@serial" nos outros perfis (o mesmo app pode existir nos dois).
 */
data class AppEntry(
    val pkg: String,
    val label: String,
    val user: UserHandle,
    val key: String,
    val isWork: Boolean,
    val info: LauncherActivityInfo,
) {
    /**
     * Ícone do pacote de ícones escolhido (se ele tiver um para este app) ou o do sistema,
     * com a maleta nos apps de trabalho.
     */
    fun icon(ctx: Context): Drawable = IconPacks.iconFor(ctx, this) ?: info.getBadgedIcon(0)
}

object Apps {

    /** Ordem alfabética do idioma do aparelho, ignorando acentos e maiúsculas ("Câmera" junto do "C"). */
    private fun labelCollator() = java.text.Collator.getInstance(java.util.Locale.getDefault()).apply {
        strength = java.text.Collator.PRIMARY
    }

    /** Texto sem acentos e em minúsculas, para a busca ("camera" encontra "Câmera"). */
    fun normalize(s: String): String =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase(java.util.Locale.getDefault())

    /** Pacote de uma chave salva ("pacote" ou "pacote@serial"). */
    fun packageOf(key: String) = key.substringBefore('@')

    /** true se a chave é de um app do perfil pessoal. */
    fun isPersonalKey(key: String) = '@' !in key

    /** Todos os apps com ícone na gaveta, de todos os perfis, exceto este. */
    fun launchable(ctx: Context): List<AppEntry> {
        val la = ctx.getSystemService(LauncherApps::class.java)
        val um = ctx.getSystemService(UserManager::class.java)
        val me = Process.myUserHandle()
        val collator = labelCollator()
        val list = mutableListOf<AppEntry>()
        for (user in la.profiles) {
            val personal = user == me
            val serial = um.getSerialNumberForUser(user)
            for (info in la.getActivityList(null, user)) {
                val pkg = info.componentName.packageName
                if (personal && pkg == ctx.packageName) continue
                list += AppEntry(
                    pkg = pkg,
                    label = info.label.toString(),
                    user = user,
                    key = if (personal) pkg else "$pkg@$serial",
                    isWork = !personal,
                    info = info,
                )
            }
        }
        return list.distinctBy { it.key }
            .sortedWith(compareBy<AppEntry, String>(collator) { it.label }.thenBy { it.isWork })
    }

    /** Apps permitidos, na ordem escolhida, ignorando os que foram desinstalados. */
    fun allowed(ctx: Context, keys: List<String>): List<AppEntry> {
        val byKey = launchable(ctx).associateBy { it.key }
        return keys.mapNotNull { byKey[it] }
    }

    fun launch(ctx: Context, app: AppEntry) {
        val um = ctx.getSystemService(UserManager::class.java)
        // Perfil de trabalho pausado: pede para reativar (o launcher padrão pode fazer isso).
        if (app.isWork && um.isQuietModeEnabled(app.user)) {
            try {
                // requestQuietModeEnabled só existe a partir do Android 9 (API 28).
                if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.P) error("API < 28")
                um.requestQuietModeEnabled(false, app.user)
            } catch (_: Exception) {
                Toast.makeText(ctx, ctx.getString(R.string.work_paused), Toast.LENGTH_LONG).show()
            }
            return
        }
        try {
            ctx.getSystemService(LauncherApps::class.java)
                .startMainActivity(app.info.componentName, app.user, null, null)
        } catch (e: Exception) {
            Toast.makeText(ctx, ctx.getString(R.string.could_not_open_app), Toast.LENGTH_SHORT).show()
        }
    }

    /** Outros launchers instalados (candidatos a "modo normal"). */
    fun otherLaunchers(ctx: Context): List<ResolveInfo> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return ctx.packageManager.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != ctx.packageName }
            // "Settings FallbackHome" não é um launcher de verdade
            .filter { it.activityInfo.packageName != "com.android.settings" }
    }

    /** Intent para abrir o launcher do modo normal, ou null se não existir mais. */
    fun normalLauncherIntent(ctx: Context, flattened: String?): Intent? {
        val cn = flattened?.let { ComponentName.unflattenFromString(it) } ?: return null
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setComponent(cn)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return if (ctx.packageManager.resolveActivity(intent, 0) != null) intent else null
    }

    fun isDefaultHome(ctx: Context): Boolean {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val ri = ctx.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        return ri?.activityInfo?.packageName == ctx.packageName
    }

    /** false para apps de fábrica, que não podem ser desinstalados. */
    fun canUninstall(app: AppEntry): Boolean {
        val flags = app.info.applicationInfo.flags
        return flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0
    }

    fun uninstallIntent(app: AppEntry): Intent =
        Intent(Intent.ACTION_DELETE, android.net.Uri.fromParts("package", app.pkg, null)).apply {
            if (app.isWork) putExtra(Intent.EXTRA_USER, app.user)
        }

    fun appInfoIntent(app: AppEntry): Intent =
        Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            android.net.Uri.fromParts("package", app.pkg, null))

    /** Tela "Informações do app" do sistema (no perfil certo). */
    fun openAppInfo(ctx: Context, app: AppEntry) {
        try {
            ctx.getSystemService(LauncherApps::class.java)
                .startAppDetailsActivity(app.info.componentName, app.user, null, null)
        } catch (e: Exception) {
            Toast.makeText(ctx, ctx.getString(R.string.could_not_open_app_info), Toast.LENGTH_SHORT).show()
        }
    }
}
