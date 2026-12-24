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
import java.util.concurrent.Future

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
            .replace(MARKS, "")
            .lowercase(java.util.Locale.getDefault())

    /** Pacote de uma chave salva ("pacote" ou "pacote@serial"). */
    fun packageOf(key: String) = key.substringBefore('@')

    /** true se a chave é de um app do perfil pessoal. */
    fun isPersonalKey(key: String) = '@' !in key

    /** Texto sem acentos reaproveitado: compilar a regex a cada letra digitada pesa. */
    private val MARKS = Regex("\\p{Mn}+")

    // ---------- Cache da lista de apps ----------
    // Ler os apps de todos os perfis é caro (chamadas ao sistema + ordenação), e a tela
    // inicial faz isso a cada volta ao início. A lista fica guardada e só é refeita quando
    // o sistema avisa que algum app mudou (instalado, removido, atualizado...) ou o idioma mudou.

    private val lock = Any()
    @Volatile private var cached: List<AppEntry>? = null
    @Volatile private var cachedLocale: java.util.Locale? = null
    @Volatile private var version = 0
    private var watching = false

    /** Esquece a lista guardada; a próxima leitura busca de novo no sistema. */
    fun invalidate() {
        synchronized(lock) { cached = null; entries.clear(); version++ }
    }

    /** Apps já lidos um a um (modo simples), por chave; null = não existe mais. */
    private val entries = HashMap<String, AppEntry?>()
    private var entriesLocale: java.util.Locale? = null

    /** Número que muda a cada aviso do sistema de app instalado, removido ou atualizado. */
    val changeCount: Int get() = version

    /** Leitura antecipada dos apps da tela simples, iniciada com o processo ([prefetchSimple]). */
    @Volatile private var simplePrefetch: Future<*>? = null

    /**
     * Na criação do processo: lê em segundo plano os apps escolhidos e começa a ler os ícones
     * deles, enquanto a tela inicial ainda está sendo criada.
     */
    fun prefetchSimple(ctx: Context) {
        val app = ctx.applicationContext
        val task = java.util.concurrent.FutureTask<Unit> {
            val prefs = Prefs(app)
            if (!prefs.unlocked) Icons.prefetch(app, allowed(app, prefs.allowedApps))
        }
        simplePrefetch = task
        Thread(task, "apps-prefetch").apply { isDaemon = true }.start()
    }

    /** Para não pedir a lista completa duas vezes ao mesmo tempo em segundo plano. */
    private val prewarming = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Lê a lista completa em segundo plano, se ainda não estiver guardada (para o modo normal
     * e a busca abrirem rápido depois). Seguro chamar a cada volta ao início.
     */
    fun prewarm(ctx: Context) {
        if (cached != null && cachedLocale == java.util.Locale.getDefault()) return
        if (!prewarming.compareAndSet(false, true)) return
        val app = ctx.applicationContext
        kotlin.concurrent.thread(name = "apps-prewarm", isDaemon = true) {
            // Prioridade baixa: é só para depois, não pode disputar com a tela.
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            try { launchable(app) } catch (_: Exception) { } finally { prewarming.set(false) }
        }
    }

    private fun watch(ctx: Context) {
        if (watching) return
        watching = true
        val app = ctx.applicationContext
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        app.getSystemService(LauncherApps::class.java).registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) = invalidate()
            override fun onPackageAdded(packageName: String, user: UserHandle) = invalidate()
            override fun onPackageChanged(packageName: String, user: UserHandle) = invalidate()
            override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = invalidate()
            override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = invalidate()
        }, main)
        // Perfil de trabalho criado/removido/pausado: a lista de perfis muda.
        val filter = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_MANAGED_PROFILE_ADDED)
            addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED)
            addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
        }
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = invalidate()
        }
        // Avisos do sistema chegam mesmo com NOT_EXPORTED (que o Android 14+ exige informar).
        if (android.os.Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else app.registerReceiver(receiver, filter)
    }

    /** Todos os apps com ícone na gaveta, de todos os perfis, exceto este (lista guardada). */
    fun launchable(ctx: Context): List<AppEntry> {
        val locale = java.util.Locale.getDefault()
        cached?.takeIf { cachedLocale == locale }?.let { return it }
        val v: Int
        synchronized(lock) {
            // Em qualquer thread: sem os avisos do sistema, a lista guardada nunca seria refeita.
            watch(ctx)
            v = version
        }
        val list = Perf.section("Apps.launchable") { loadLaunchable(ctx) }
        synchronized(lock) {
            // Só guarda se nada mudou enquanto lia (senão a lista já estaria velha).
            if (version == v) { cached = list; cachedLocale = locale }
        }
        return list
    }

    private fun loadLaunchable(ctx: Context): List<AppEntry> {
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

    /**
     * Apps permitidos, na ordem escolhida, ignorando os que foram desinstalados.
     * Lê só esses apps (poucos), e não a lista completa: ler o nome de todos os apps do
     * aparelho levava quase 0,7 s na primeira abertura num celular com perfil de trabalho.
     */
    fun allowed(ctx: Context, keys: List<String>): List<AppEntry> {
        // A leitura antecipada já está fazendo isto (em paralelo): espera por ela em vez de repetir.
        simplePrefetch?.let { f ->
            if (Thread.currentThread().name != "apps-prefetch") {
                runCatching { f.get() }
                simplePrefetch = null
            }
        }
        val locale = java.util.Locale.getDefault()
        val v: Int
        val known: Map<String, AppEntry?>
        synchronized(lock) {
            watch(ctx)
            if (entriesLocale != locale) { entries.clear(); entriesLocale = locale }
            v = version
            known = HashMap(entries)
        }
        // As mesmas entradas de antes sempre que possível: a grade só é remontada se elas mudarem.
        val missing = keys.filter { it !in known }
        if (missing.isEmpty()) return keys.mapNotNull { known[it] }
        val all = cached?.takeIf { cachedLocale == locale }?.associateBy { it.key }
        val loaded = if (all != null) missing.associateWith { all[it] }
            else Perf.section("Apps.allowed") {
                // Em paralelo: cada app é uma ida ao sistema para ler o nome.
                val app = ctx.applicationContext
                missing.map { k -> Icons.pool.submit<AppEntry?> { loadOne(app, k) } }
                    .mapIndexed { i, f -> missing[i] to (try { f.get() } catch (_: Exception) { null }) }
                    .toMap()
            }
        synchronized(lock) {
            if (version == v && entriesLocale == locale) entries.putAll(loaded)
        }
        return keys.mapNotNull { known[it] ?: loaded[it] }
    }

    /** Um app pela chave salva ("pacote" ou "pacote@serial"), ou null se não existe mais. */
    private fun loadOne(ctx: Context, key: String): AppEntry? {
        val la = ctx.getSystemService(LauncherApps::class.java)
        val pkg = packageOf(key)
        val personal = isPersonalKey(key)
        if (personal && pkg == ctx.packageName) return null
        val user = if (personal) Process.myUserHandle() else {
            val serial = key.substringAfter('@').toLongOrNull() ?: return null
            ctx.getSystemService(UserManager::class.java).getUserForSerialNumber(serial) ?: return null
        }
        if (user !in la.profiles) return null
        val info = try { la.getActivityList(pkg, user).firstOrNull() } catch (_: Exception) { null } ?: return null
        // O nome pede os recursos do app (lento); o salvo em disco vale enquanto o APK for o mesmo.
        val component = info.componentName.flattenToString()
        val stamp = AppCache.stampOf(info.applicationInfo.sourceDir)
        val label = AppCache.label(ctx, key, component, stamp)
            ?: info.label.toString().also { AppCache.saveLabel(ctx, key, component, stamp, it) }
        return AppEntry(pkg = pkg, label = label, user = user, key = key, isWork = !personal, info = info)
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
