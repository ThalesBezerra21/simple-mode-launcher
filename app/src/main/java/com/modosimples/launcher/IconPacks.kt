package com.modosimples.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * Pacotes de ícones no formato padrão dos launchers (ADW, Nova, Apex, GO...): o pacote
 * traz um appfilter.xml (em res/xml ou em assets) que liga "ComponentInfo{pacote/classe}"
 * ao nome de um drawable.
 *
 * O appfilter pode ter milhares de itens, então ele é lido numa thread separada e guardado
 * em memória. Enquanto não fica pronto, os apps usam o ícone normal; quando fica, quem pediu
 * é avisado para redesenhar.
 */
object IconPacks {

    /** [downloaded] = baixado pela tela de Aparência (não instalado; ver [IconPackDownloads]). */
    class Info(val pkg: String, val label: String, val icon: Drawable?, val downloaded: Boolean = false)

    /** Intents usadas pelos pacotes de ícones para serem encontrados pelos launchers. */
    private val ACTIONS = listOf(
        "org.adw.launcher.THEMES",
        "com.novalauncher.THEME",
        "com.teslacoilsw.launcher.THEME",
        "com.gau.go.launcherex.theme",
        "com.dlto.atom.launcher.THEME",
    )
    private val CATEGORIES = listOf(
        "com.anddoes.launcher.THEME",
        "com.fede.launcher.THEME_ICONPACK",
    )

    /** Pacotes de ícones instalados e baixados, em ordem alfabética. */
    fun available(ctx: Context): List<Info> {
        // Guardada até algum app ser instalado/removido/atualizado ou um pacote ser baixado/apagado:
        // a Aparência pede esta lista toda vez que aparece, e montá-la lê o APK dos baixados.
        val key = Apps.changeCount.toString() + "|" +
            IconPackDownloads.CATALOG.joinToString(",") { IconPackDownloads.file(ctx, it.pkg).lastModified().toString() }
        availableCache?.let { (k, list) -> if (k == key) return list }
        return loadAvailable(ctx).also { availableCache = key to it }
    }

    @Volatile private var availableCache: Pair<String, List<Info>>? = null

    private fun loadAvailable(ctx: Context): List<Info> {
        val pm = ctx.packageManager
        val found = LinkedHashMap<String, Info>()
        val intents = ACTIONS.map { Intent(it) } +
            CATEGORIES.map { Intent(Intent.ACTION_MAIN).addCategory(it) }
        for (intent in intents) {
            for (ri in pm.queryIntentActivities(intent, 0)) {
                val pkg = ri.activityInfo.packageName
                if (pkg in found) continue
                val app = ri.activityInfo.applicationInfo
                found[pkg] = Info(pkg, app.loadLabel(pm).toString(), runCatching { app.loadIcon(pm) }.getOrNull())
            }
        }
        // Baixados: se o mesmo pacote também estiver instalado, vale o instalado.
        for (d in IconPackDownloads.CATALOG) {
            if (d.pkg in found) continue
            val file = IconPackDownloads.file(ctx, d.pkg)
            if (!file.isFile) continue
            val app = IconPackDownloads.archiveInfo(ctx, file) ?: continue
            found[d.pkg] = Info(d.pkg, d.name, runCatching { app.loadIcon(pm) }.getOrNull(), downloaded = true)
        }
        val collator = java.text.Collator.getInstance().apply { strength = java.text.Collator.PRIMARY }
        return found.values.sortedWith(compareBy(collator) { it.label })
    }

    /** Pacote lido: componente → nome do drawable, e por pacote (quando a classe mudou). */
    private class Pack(
        val pkg: String,
        val stamp: Long,
        val res: Resources,
        val byComponent: Map<String, String>,
        val byPackage: Map<String, String>,
    ) {
        /** Ícones já carregados (sem a maleta de trabalho). Vazio = não existe no pacote. */
        val drawables = ConcurrentHashMap<String, java.util.Optional<Drawable>>()
    }

    @Volatile private var pack: Pack? = null
    private var loadingPkg: String? = null
    /** Último pacote que não deu para ler (não tenta de novo até ele ser atualizado). */
    private var failed: Pair<String, Long>? = null
    private val waiting = mutableListOf<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    /** Aumenta a cada troca de pacote: quem guarda ícones ou cores em cache sabe que precisa refazer. */
    @Volatile var generation = 0
        private set

    /**
     * Deixa carregado o pacote escolhido ([pkg] null = ícones do sistema). Se precisar ler o
     * pacote, faz isso em segundo plano e chama [onChange] na thread principal ao terminar.
     * Chame na thread principal.
     */
    fun sync(ctx: Context, pkg: String?, onChange: () -> Unit) {
        val app = ctx.applicationContext
        if (pkg == null) {
            if (pack != null) { pack = null; generation++; onChange() }
            loadingPkg = null
            waiting.clear()
            return
        }
        val stamp = stampOf(app, pkg)
        if (stamp == null) { // desinstalado ou apagado: volta para os ícones do sistema
            if (pack != null) { pack = null; generation++; onChange() }
            return
        }
        if (pack?.pkg == pkg && pack?.stamp == stamp) return
        if (failed == pkg to stamp) return
        waiting += onChange
        if (loadingPkg == pkg) return
        loadingPkg = pkg
        thread(name = "icon-pack", isDaemon = true) {
            val loaded = try { load(app, pkg, stamp) } catch (e: Exception) { null }
            // Já carrega os ícones da tela simples, para não pesar na hora de desenhar.
            if (loaded != null) {
                // Só os apps escolhidos (poucos): ler a lista completa disputava o processador
                // com a abertura da tela inicial.
                runCatching {
                    Apps.allowed(app, Prefs(app).allowedApps).forEach { packIcon(loaded, it) }
                }
            }
            main.post {
                if (loadingPkg != pkg) return@post // trocaram de pacote enquanto lia
                loadingPkg = null
                pack = loaded
                failed = if (loaded == null) pkg to stamp else null
                generation++
                val callbacks = waiting.toList()
                waiting.clear()
                callbacks.forEach { it() }
            }
        }
    }

    /**
     * Identifica os ícones que [app.icon] produz agora: "sys" (do sistema) ou o pacote carregado
     * e a versão dele. Usado para salvar ícones em disco ([AppCache]) sem misturar pacotes.
     */
    fun loadedVariant(): String = pack?.let { "pack-${it.pkg}-${it.stamp}" } ?: "sys"

    /**
     * Os ícones que a tela vai mostrar quando o pacote escolhido [pkg] estiver carregado: com o
     * ícone salvo dessa variante, a tela já abre certa, sem esperar o pacote ser lido.
     */
    fun wantedVariant(ctx: Context, pkg: String?): String {
        if (pkg == null) return "sys"
        if (failed?.first == pkg) return "sys" // pacote que não deu para ler: ficam os do sistema
        val stamp = stampOf(ctx.applicationContext, pkg) ?: return "sys"
        return "pack-$pkg-$stamp"
    }

    /** Muda quando o pacote é atualizado (instalado) ou baixado de novo; null = não existe. */
    private fun stampOf(ctx: Context, pkg: String): Long? = try {
        ctx.packageManager.getPackageInfo(pkg, 0).lastUpdateTime
    } catch (e: Exception) {
        IconPackDownloads.file(ctx, pkg).takeIf { it.isFile }?.lastModified()
    }

    /** Ícone do pacote escolhido para o app, ou null (sem pacote, ainda carregando ou sem ícone). */
    fun iconFor(ctx: Context, app: AppEntry): Drawable? {
        val p = pack ?: return null
        val d = packIcon(p, app) ?: return null
        val copy = d.constantState?.newDrawable(p.res)?.mutate() ?: d
        return if (app.isWork) ctx.packageManager.getUserBadgedIcon(copy, app.user) else copy
    }

    private fun packIcon(p: Pack, app: AppEntry): Drawable? {
        val cn = app.info.componentName
        val key = cn.flattenToString()
        return p.drawables.getOrPut(key) {
            val name = p.byComponent[key] ?: p.byPackage[cn.packageName]
            val id = name?.let { p.res.getIdentifier(it, "drawable", p.pkg) } ?: 0
            java.util.Optional.ofNullable(
                if (id != 0) runCatching { p.res.getDrawable(id, null) }.getOrNull() else null
            )
        }.orElse(null)
    }

    private fun load(ctx: Context, pkg: String, stamp: Long): Pack {
        val res = try {
            ctx.packageManager.getResourcesForApplication(pkg)
        } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
            IconPackDownloads.resources(ctx, pkg) ?: throw e
        }
        val byComponent = HashMap<String, String>()
        val byPackage = HashMap<String, String>()

        fun parse(parser: XmlPullParser) {
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name == "item") {
                    val comp = parser.getAttributeValue(null, "component")
                    val drawable = parser.getAttributeValue(null, "drawable")
                    val cn = comp?.let { parseComponent(it) }
                    if (cn != null && !drawable.isNullOrBlank()) {
                        byComponent.putIfAbsent(cn.flattenToString(), drawable)
                        byPackage.putIfAbsent(cn.packageName, drawable)
                    }
                }
                event = parser.next()
            }
        }

        // res/xml/appfilter.xml (compilado) ou assets/appfilter.xml (texto).
        @Suppress("DiscouragedApi")
        val xmlId = res.getIdentifier("appfilter", "xml", pkg)
        if (xmlId != 0) {
            res.getXml(xmlId).use { parse(it) }
        }
        if (byComponent.isEmpty()) {
            runCatching {
                res.assets.open("appfilter.xml").use { input ->
                    val parser = XmlPullParserFactory.newInstance().newPullParser()
                    parser.setInput(input, null)
                    parse(parser)
                }
            }
        }
        return Pack(pkg, stamp, res, byComponent, byPackage)
    }

    /** "ComponentInfo{pacote/classe}" → componente (aceita a classe abreviada ".Classe"). */
    private fun parseComponent(s: String): ComponentName? {
        val inner = s.substringAfter('{', "").substringBefore('}', "")
        if ('/' !in inner) return null
        val pkg = inner.substringBefore('/').trim()
        var cls = inner.substringAfter('/').trim()
        if (pkg.isEmpty() || cls.isEmpty()) return null
        if (cls.startsWith('.')) cls = pkg + cls
        return ComponentName(pkg, cls)
    }
}
