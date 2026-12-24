package com.modosimples.launcher

import android.view.ContextThemeWrapper
import android.content.Context
import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import com.modosimples.launcher.Ui.dp

/**
 * Tela inicial. No modo simples mostra só os apps escolhidos, em blocos grandes.
 * Para sair: tocar e segurar o cadeado e digitar o PIN.
 * No modo normal, encaminha para o launcher escolhido (ou mostra todos os apps).
 */
class HomeActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var screen: SimpleScreenView

    /** Ação do menu do app esperando o PIN. */
    private var pendingAction: (() -> Unit)? = null
    /** true logo após abrir uma tela do sistema liberada no bloqueio total. */
    private var openingExternal = false
    private var menu: Dialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        screen = SimpleScreenView(this)
        setContentView(screen)
        setupSearch()
        handleLockExtra(intent)
        handleBlockedExtra(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Botão "início" com a tela inicial já aberta: volta para a primeira página.
        if (hasWindowFocus()) screen.firstPage()
        clearSearch()
        handleLockExtra(intent)
        handleBlockedExtra(intent)
    }

    /** Toque na notificação "Voltar ao modo simples". */
    private fun handleLockExtra(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_LOCK, false) == true) {
            prefs.unlocked = false
            intent.removeExtra(EXTRA_LOCK)
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true

        // Primeira execução: criar PIN.
        if (!prefs.hasPin()) {
            @Suppress("DEPRECATION")
            startActivityForResult(PinActivity.create(this), REQ_SETUP)
            return
        }

        // Voltando de uma tela do sistema (desinstalar, informações): bloqueia de novo.
        if (openingExternal) openingExternal = false else Kiosk.clearExternal(this, prefs)

        // Surpresa do dia: primeira abertura do dia sorteia fundo, fontes e ícones.
        if (DailyShuffle.applyIfDue(this, prefs)) Theme.refresh(this, prefs)
        Perf.section("Home.applyWallpaper") { screen.applyWallpaper(prefs) }
        // Pacote de ícones: lido em segundo plano; os ícones trocam sozinhos quando fica pronto.
        IconPacks.sync(this, prefs.iconPack) { if (!isDestroyed) screen.refreshIcons() }
        if (prefs.unlocked) showNormalMode() else showSimpleMode()
    }

    private fun showSimpleMode() = Perf.section("Home.showSimpleMode") { showSimpleModeNow() }

    private fun showSimpleModeNow() {
        NormalModeService.stop(this)
        Perf.section("Kiosk.enter") { Kiosk.enter(this, prefs) }
        UsageGuardService.start(this)
        val apps = Apps.allowed(this, prefs.allowedApps)

        screen.actionButton.apply {
            setImageResource(R.drawable.ic_lock)
            alpha = 0.75f
            contentDescription = getString(R.string.exit_hold_desc)
            setOnClickListener {
                Toast.makeText(this@HomeActivity, getString(R.string.exit_hold_toast), Toast.LENGTH_SHORT).show()
            }
            setOnLongClickListener {
                @Suppress("DEPRECATION")
                startActivityForResult(PinActivity.verify(this@HomeActivity), REQ_UNLOCK)
                true
            }
        }

        clearSearch()
        screen.searchBox.visibility = View.GONE
        screen.settingsButton.visibility = View.VISIBLE
        screen.settingsButton.setOnClickListener { startActivity(Intent(this, AdminActivity::class.java)) }

        screen.emptyText.visibility = if (apps.isEmpty()) View.VISIBLE else View.GONE
        screen.emptyText.text = getString(R.string.home_empty)
        screen.showApps(apps, prefs.iconSize, prefs.tileStyle, prefs.showLabels, onLongClick = { showAppMenu(it) }) {
            Apps.launch(this, it)
        }
        // Depois que a tela já apareceu: lista completa em segundo plano (modo normal e busca).
        screen.postDelayed({ if (!isDestroyed) Apps.prewarm(this) }, 3000)
        if (blockedPackage != null) showBlockedPopup() else checkUsageAccess()
    }

    // ---------- Pedido do acesso ao uso (proteção do modo simples) ----------

    private var usagePrompt: Dialog? = null
    /** true depois de tocar em "Ativar": ao voltar, confirma ou pergunta de novo. */
    private var awaitingUsageAccess = false
    private var resumed = false

    /**
     * Sem o acesso ao uso a proteção ([UsageGuardService]) não roda, e os recentes e outros
     * apps abrem fora da tela simples. Mostra o pedido (com a animação) até ser liberado.
     */
    private fun checkUsageAccess() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return // sem os eventos necessários
        if (Kiosk.isOwner(this) || Stats.hasUsageAccess(this)) {
            if (awaitingUsageAccess) {
                awaitingUsageAccess = false
                Toast.makeText(this, getString(R.string.protection_enabled), Toast.LENGTH_LONG).show()
            }
            return
        }
        val retry = awaitingUsageAccess
        awaitingUsageAccess = false
        if (!retry && System.currentTimeMillis() < prefs.usagePromptSnoozedUntil) return
        if (usagePrompt?.isShowing == true) return
        // Um instante depois: a tela simples aparece primeiro.
        screen.postDelayed({
            if (resumed && !prefs.unlocked && usagePrompt?.isShowing != true && blockedPopup?.isShowing != true &&
                !Stats.hasUsageAccess(this)) {
                showUsagePrompt()
            }
        }, 500)
    }

    private fun showUsagePrompt() {
        menu?.dismiss()
        val dialog = Dialog(this)
        val ui = popupContext()
        val box = popupBox()
        box.addView(Ui.text(ui, getString(R.string.usage_prompt_title), 23f, bold = true).apply {
            setPadding(dp(4), 0, dp(4), dp(14))
        })
        box.addView(UsageAccessDemoView(ui))
        box.addView(Ui.text(ui, getString(R.string.usage_prompt_body, getString(R.string.app_name)), 17f, Ui.MUTED).apply {
            setPadding(dp(4), dp(14), dp(4), dp(6))
        })
        box.addView(Ui.button(ui, getString(R.string.usage_prompt_enable), Ui.ACCENT) {
            dialog.dismiss()
            awaitingUsageAccess = true
            val intent = Stats.usageAccessIntent(this)
            openExternal(intent) { startActivity(intent) }
        }.apply { gravity = Gravity.CENTER })
        fun later() {
            prefs.usagePromptSnoozedUntil = System.currentTimeMillis() + SNOOZE_MS
        }
        box.addView(Ui.button(ui, getString(R.string.usage_prompt_later), Color.TRANSPARENT) {
            later()
            dialog.dismiss()
        }.apply { gravity = Gravity.CENTER })

        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnCancelListener { later() } // botão voltar = "Agora não"
        dialog.setOnDismissListener { if (usagePrompt === dialog) usagePrompt = null }
        usagePrompt = dialog
        showPopup(dialog, box)
    }

    // ---------- Aviso de app bloqueado ----------

    /** Pacote que a proteção acabou de fechar (aviso pendente). */
    private var blockedPackage: String? = null
    private var blockedPopup: Dialog? = null

    /** A proteção fechou um app de fora e voltou para cá: guarda qual, para avisar. */
    private fun handleBlockedExtra(intent: Intent?) {
        val pkg = intent?.getStringExtra(EXTRA_BLOCKED) ?: return
        intent.removeExtra(EXTRA_BLOCKED)
        if (pkg != packageName) blockedPackage = pkg
    }

    /** Avisa que o app não está na tela simples (só o "Entendi"). */
    private fun showBlockedPopup() {
        val pkg = blockedPackage ?: return
        blockedPackage = null
        if (prefs.unlocked) return
        menu?.dismiss()
        usagePrompt?.dismiss()
        blockedPopup?.dismiss()

        // Nome e ícone como na tela simples (pacote de ícones); senão, os do sistema.
        val app = Apps.allowed(this, listOf(pkg)).firstOrNull()
        val label = app?.label ?: try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Exception) { null }
        val icon = try { app?.icon(this) ?: packageManager.getApplicationIcon(pkg) } catch (_: Exception) { null }

        val dialog = Dialog(this)
        val ui = popupContext()
        val box = popupBox()
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), dp(12))
        }
        if (icon != null) {
            header.addView(ImageView(this).apply {
                setImageDrawable(icon)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(52), dp(52)).apply { marginEnd = dp(16) })
        }
        header.addView(Ui.text(ui,
            if (label != null) getString(R.string.blocked_title, label) else getString(R.string.blocked_title_generic),
            21f, bold = true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(header)
        box.addView(Ui.text(ui, getString(R.string.blocked_body), 17f, Ui.MUTED).apply {
            setPadding(dp(4), 0, dp(4), dp(6))
        })
        box.addView(Ui.button(ui, getString(R.string.blocked_ok), Ui.ACCENT) { dialog.dismiss() }
            .apply { gravity = Gravity.CENTER })
        dialog.setOnDismissListener { if (blockedPopup === dialog) blockedPopup = null }
        blockedPopup = dialog
        showPopup(dialog, box)
    }

    // ---------- Popups no estilo da tela simples ----------

    /** Contexto com a fonte escolhida para o app (e as cores do tema atualizadas). */
    private fun popupContext(): Context {
        Theme.refresh(this, prefs)
        return Fonts.get(prefs.appFont).style?.let { ContextThemeWrapper(this, it) } ?: this
    }

    /** Cartão arredondado com o fundo do tema (o mesmo do menu do app). */
    private fun popupBox() = LinearLayout(this).apply {
        val p = Theme.current
        orientation = LinearLayout.VERTICAL
        background = Ui.rounded(this@HomeActivity, if (p.light) p.bg else Palette.blend(p.bg, p.surface, 0.75f), 28)
        setPadding(dp(20), dp(22), dp(20), dp(16))
    }

    private fun showPopup(dialog: Dialog, box: View) {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(box)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(resources.displayMetrics.widthPixels - dp(40), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }

    private fun showNormalMode() = Perf.section("Home.showNormalMode") { showNormalModeNow() }

    private fun showNormalModeNow() {
        Kiosk.exit(this)
        UsageGuardService.stop(this)
        NormalModeService.start(this)

        val launcher = Apps.normalLauncherIntent(this, prefs.normalLauncher)
        if (launcher != null) {
            startActivity(launcher)
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
            return
        }

        // Sem launcher alternativo: lista de todos os apps.
        screen.settingsButton.visibility = View.GONE
        screen.actionButton.apply {
            setImageResource(R.drawable.ic_settings)
            alpha = 1f
            contentDescription = getString(R.string.settings_desc)
            setOnLongClickListener(null)
            setOnClickListener { startActivity(Intent(this@HomeActivity, AdminActivity::class.java)) }
        }
        val apps = Apps.launchable(this)
        if (apps !== allApps) {
            allApps = apps
            // Texto de busca de cada app preparado uma vez, e não a cada letra digitada.
            val work = getString(R.string.work)
            searchKeys = apps.map { Apps.normalize(if (it.isWork) it.label + " " + work else it.label) }
        }
        screen.searchBox.visibility = View.VISIBLE
        showFiltered()
    }

    // ---------- Pesquisa (lista de todos os apps) ----------

    private var allApps: List<AppEntry> = emptyList()
    private var searchKeys: List<String> = emptyList()
    private var filtered: List<AppEntry> = emptyList()

    private fun setupSearch() {
        screen.searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (prefs.unlocked) { showFiltered(); screen.firstPage() }
            }
        })
        // "Ir" no teclado abre o primeiro resultado.
        screen.searchBox.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO && filtered.isNotEmpty()) {
                launchFromSearch(filtered.first()); true
            } else false
        }
    }

    private fun showFiltered() {
        val q = Apps.normalize(screen.searchBox.text.toString().trim())
        filtered = if (q.isEmpty()) allApps
        else allApps.filterIndexed { i, _ -> searchKeys[i].contains(q) }
        screen.emptyText.text = getString(R.string.no_app_found)
        screen.emptyText.visibility = if (filtered.isEmpty() && q.isNotEmpty()) View.VISIBLE else View.GONE
        screen.showApps(filtered, Look.SIZE_MINI, prefs.tileStyle, onLongClick = { showAppMenu(it) }) {
            launchFromSearch(it)
        }
    }

    private fun launchFromSearch(app: AppEntry) {
        Apps.launch(this, app)
        clearSearch()
    }

    /** Limpa a pesquisa e esconde o teclado. */
    private fun clearSearch() {
        val box = screen.searchBox
        if (box.text.isNotEmpty()) box.setText("")
        box.clearFocus()
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(box.windowToken, 0)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            REQ_SETUP -> {
                prefs.unlocked = true
                startActivity(Intent(this, AdminActivity::class.java))
            }
            REQ_UNLOCK -> {
                Stats.countExit(this)
                prefs.unlocked = true // onResume cuida do resto
            }
            REQ_APP_ACTION -> {
                val action = pendingAction
                pendingAction = null
                action?.invoke()
            }
        }
    }

    // ---------- Menu do app (toque longo) ----------

    private fun showAppMenu(app: AppEntry) {
        menu?.dismiss()
        val simple = !prefs.unlocked
        val dialog = Dialog(this)
        Theme.refresh(this, prefs) // o menu usa as cores do tema do app
        // ... e a fonte escolhida para o app
        val ui: Context = Fonts.get(prefs.appFont).style?.let { ContextThemeWrapper(this, it) } ?: this

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(this@HomeActivity,
                Theme.current.let { if (it.light) it.bg else Palette.blend(it.bg, it.surface, 0.75f) }, 28)
            setPadding(dp(20), dp(20), dp(20), dp(16))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, 0, dp(8))
        }
        header.addView(ImageView(this).apply { setImageDrawable(app.icon(this@HomeActivity)) },
            LinearLayout.LayoutParams(dp(52), dp(52)))
        header.addView(Ui.text(ui, app.label, 22f, bold = true).apply {
            setPadding(dp(16), 0, 0, 0)
            maxLines = 2
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(header)

        /** [locked]: pede o PIN no modo simples (mostra o cadeado pequeno). */
        fun item(text: String, color: Int = Ui.TILE, locked: Boolean = false, action: () -> Unit) =
            box.addView(Ui.button(ui, text, color) { dialog.dismiss(); action() }.apply {
                if (locked && simple) Ui.markLocked(this)
            })

        item(getString(R.string.open)) { Apps.launch(this, app) }
        item(getString(R.string.app_info), locked = true) {
            withPin(simple) { openExternal(Apps.appInfoIntent(app)) { Apps.openAppInfo(this, app) } }
        }
        if (Apps.canUninstall(app)) {
            item(getString(R.string.uninstall), Theme.current.dangerSurface, locked = true) {
                withPin(simple) {
                    val intent = Apps.uninstallIntent(app)
                    openExternal(intent) { startActivity(intent) }
                }
            }
        }
        val shown = app.key in prefs.allowedApps
        if (simple) {
            item(getString(R.string.remove_from_simple_screen), locked = true) {
                withPin(true) { prefs.allowedApps = prefs.allowedApps - app.key; showSimpleMode() }
            }
        } else {
            item(getString(if (shown) R.string.remove_from_simple_mode else R.string.add_to_simple_mode)) {
                prefs.allowedApps = if (shown) prefs.allowedApps - app.key else prefs.allowedApps + app.key
                Toast.makeText(this, getString(if (shown) R.string.removed_from_simple_mode else R.string.added_to_simple_mode),
                    Toast.LENGTH_SHORT).show()
            }
        }
        box.addView(Ui.button(ui, getString(R.string.cancel), Color.TRANSPARENT) { dialog.dismiss() }.apply {
            gravity = Gravity.CENTER
        })

        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(box)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(resources.displayMetrics.widthPixels - dp(40), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.setOnDismissListener { if (menu === dialog) menu = null }
        menu = dialog
        dialog.show()
    }

    /** No modo simples, pede o PIN antes da ação. */
    private fun withPin(required: Boolean, action: () -> Unit) {
        if (!required) return action()
        pendingAction = action
        @Suppress("DEPRECATION")
        startActivityForResult(PinActivity.verify(this), REQ_APP_ACTION)
    }

    /** Abre uma tela do sistema; com o bloqueio total, ela é liberada só até voltar para cá. */
    private fun openExternal(intent: Intent, open: () -> Unit) {
        Kiosk.allowExternal(this, prefs, intent)
        openingExternal = true
        try {
            open()
        } catch (e: Exception) {
            openingExternal = false
            Kiosk.clearExternal(this, prefs)
            Toast.makeText(this, getString(R.string.could_not_open), Toast.LENGTH_SHORT).show()
        }
    }

    override fun onPause() {
        resumed = false
        menu?.dismiss()
        usagePrompt?.dismiss()
        blockedPopup?.dismiss()
        super.onPause()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Launcher: o botão voltar não faz nada.
    }

    companion object {
        const val EXTRA_LOCK = "lock"
        /** Pacote que a proteção fechou (para o aviso na tela simples). */
        const val EXTRA_BLOCKED = "blocked"
        private const val REQ_SETUP = 1
        private const val REQ_UNLOCK = 2
        private const val REQ_APP_ACTION = 3
        /** "Agora não": pergunta de novo depois de um dia. */
        private const val SNOOZE_MS = 24L * 3600_000L
    }
}
