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
 * Home screen. In simple mode it shows only the chosen apps, in large tiles.
 * To leave: touch and hold the lock, choose for how long and enter the PIN.
 * In focus mode it shows the apps of the focus list, whatever the mode underneath.
 * In normal mode, forwards to the chosen launcher (or shows all apps).
 */
class HomeActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var screen: SimpleScreenView

    /** App menu action, or leaving simple mode, waiting for the PIN. */
    private var pendingAction: (() -> Unit)? = null
    /** true right after opening a system screen allowed under full lock. */
    private var openingExternal = false
    private var menu: Dialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        screen = SimpleScreenView(this)
        setContentView(screen)
        setupSearch()
        screen.focusButton.setOnClickListener { startActivity(Intent(this, FocusActivity::class.java)) }
        handleLockExtra(intent)
        handleBlockedExtra(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // "Home" button with the home screen already open: goes back to the first page.
        if (hasWindowFocus()) screen.firstPage()
        clearSearch()
        handleLockExtra(intent)
        handleBlockedExtra(intent)
    }

    /** Taps on the notifications: "Back to simple mode" and "End focus mode". */
    private fun handleLockExtra(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_LOCK, false) == true) {
            prefs.unlocked = false
            intent.removeExtra(EXTRA_LOCK)
        }
        // "End focus mode" button of the focus notification.
        if (intent?.getBooleanExtra(EXTRA_END_FOCUS, false) == true) {
            intent.removeExtra(EXTRA_END_FOCUS)
            endFocus()
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true

        // First run: create the PIN.
        if (!prefs.hasPin()) {
            @Suppress("DEPRECATION")
            startActivityForResult(PinActivity.create(this), REQ_SETUP)
            return
        }

        // Coming back from a system screen (uninstall, info): locks again.
        if (openingExternal) openingExternal = false else Kiosk.clearExternal(this, prefs)

        // Surprise of the day: the first launch of the day draws background, fonts and icons.
        if (DailyShuffle.applyIfDue(this, prefs)) Theme.refresh(this)
        showCurrentMode()
        // Later, so it doesn't compete with the screen: Android forgets the usage events after a few days.
        screen.postDelayed({ if (!isDestroyed) UsageHistory.syncInBackground(this) }, 5000)
    }

    private fun showCurrentMode() {
        screen.removeCallbacks(focusTimer)
        Focus.sync(this, prefs)
        val look = prefs.activeLook
        Perf.section("Home.applyLook") { screen.applyLook(look) }
        // Icon pack: read in the background; the icons swap on their own when it's ready.
        // If it's already in memory, the grid below is built with it (no second build).
        var shown = false
        IconPacks.sync(this, look.iconPack) { if (shown && !isDestroyed) screen.refreshIcons() }
        if (prefs.restricted) showSimpleMode(look) else showNormalMode()
        shown = true
        Focus.nextChange(prefs)?.let {
            screen.postDelayed(focusTimer, (it - Clock.now()).coerceAtLeast(0) + 50)
        }
    }

    /** Focus mode starts or ends by itself with the home screen open. */
    private val focusTimer = Runnable { if (resumed) showCurrentMode() }

    private fun showSimpleMode(look: ScreenLook = prefs.activeLook) =
        Perf.section("Home.showSimpleMode") { showSimpleModeNow(look) }

    private fun showSimpleModeNow(look: ScreenLook) {
        val focus = prefs.focus
        leavingSimpleMode = true
        screen.showContent(true)
        if (focus != null) NormalModeService.start(this) else NormalModeService.stop(this)
        Perf.section("Kiosk.enter") { Kiosk.enter(this, prefs) }
        UsageGuardService.start(this)
        val apps = Apps.allowed(this, prefs.activeApps)

        showFocusText(focus)
        if (focus != null) screen.actionButton.apply {
            setImageResource(R.drawable.ic_close)
            alpha = 0.75f
            contentDescription = getString(R.string.focus_end)
            setOnLongClickListener(null)
            setOnClickListener { confirmEndFocus() }
        } else screen.actionButton.apply {
            setImageResource(R.drawable.ic_lock)
            alpha = 0.75f
            contentDescription = getString(R.string.exit_hold_desc)
            setOnClickListener {
                Toast.makeText(this@HomeActivity, getString(R.string.exit_hold_toast), Toast.LENGTH_SHORT).show()
            }
            setOnLongClickListener {
                chooseNormalTime()
                true
            }
        }

        clearSearch()
        screen.searchBox.visibility = View.GONE
        screen.settingsButton.visibility = View.VISIBLE
        screen.settingsButton.setOnClickListener { startActivity(Intent(this, AdminActivity::class.java)) }

        screen.emptyText.visibility = if (apps.isEmpty()) View.VISIBLE else View.GONE
        screen.emptyText.text = getString(R.string.home_empty)
        screen.showApps(apps, look,
            // The app menu changes the simple mode apps and leads to system screens: not in focus mode.
            onLongClick = if (focus == null) { app -> showAppMenu(app) } else null) {
            Apps.launch(this, it)
        }
        // After the screen has shown up: full list in the background (normal mode and search).
        screen.postDelayed({ if (!isDestroyed) Apps.prewarm(this) }, 3000)
        if (blockedPackage != null) showBlockedPopup() else checkUsageAccess()
    }

    /** Leaves simple mode: first for how long, then the PIN. */
    private fun chooseNormalTime() {
        Apps.prepareNormalMode(this)
        menu?.dismiss()
        Theme.refresh(this)
        // This screen is always dark underneath; the dialog follows the app theme, as in the settings.
        val ui = ContextThemeWrapper(this, if (Theme.current.light) R.style.AppTheme_Light else R.style.AppTheme)
        Fonts.applyTo(ui.theme, prefs.appFont)
        val dialog = DurationDialog.show(ui, getString(R.string.normal_mode)) { until ->
            withPin(true) {
                Stats.countExit(this)
                prefs.unlock(until) // onResume takes care of the rest
            }
        }
        dialog.setOnDismissListener { if (menu === dialog) menu = null }
        menu = dialog
    }

    // ---------- Focus mode ----------

    private fun showFocusText(focus: FocusSession?) {
        screen.focusText.visibility = if (focus != null) View.VISIBLE else View.GONE
        if (focus == null) return
        val until = Focus.untilText(this, focus.until)
        screen.focusText.text = if (focus.until == null) getString(R.string.focus_active, focus.list.name)
        else getString(R.string.focus_active, focus.list.name) + "\n" + until
    }

    /** Ends focus mode, or asks for the PIN first if it's a scheduled one (and returns false). */
    private fun endFocus(): Boolean {
        if (Focus.scheduled(prefs)) {
            @Suppress("DEPRECATION")
            startActivityForResult(PinActivity.verify(this), REQ_END_FOCUS)
            return false
        }
        Focus.stop(this, prefs)
        return true
    }

    /** Same as the button in the notification (which may be turned off for this app). */
    private fun confirmEndFocus() {
        menu?.dismiss()
        val dialog = Dialog(this)
        val ui = popupContext()
        val box = Ui.popupBox(this)
        box.addView(Ui.text(ui, getString(R.string.focus_end_q), 23f, bold = true).apply {
            setPadding(dp(4), 0, dp(4), dp(10))
        })
        box.addView(Ui.button(ui, getString(R.string.focus_end), Ui.ACCENT) {
            dialog.dismiss()
            if (endFocus()) showCurrentMode()
        }.apply {
            gravity = Gravity.CENTER
            if (Focus.scheduled(prefs)) Ui.markLocked(this)
        })
        box.addView(Ui.button(ui, getString(R.string.cancel), Color.TRANSPARENT) { dialog.dismiss() }
            .apply { gravity = Gravity.CENTER })
        dialog.setOnDismissListener { if (menu === dialog) menu = null }
        menu = dialog
        Ui.showPopup(dialog, box)
    }

    // ---------- Usage access request (simple mode protection) ----------

    private var usagePrompt: Dialog? = null
    /** true after tapping "Turn on": when coming back, confirms or asks again. */
    private var awaitingUsageAccess = false
    private var resumed = false

    /**
     * Without usage access the protection ([UsageGuardService]) doesn't run, and recents and other
     * apps open outside the simple screen. Shows the request (with the animation) until it's granted.
     */
    private fun checkUsageAccess() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return // without the needed events
        if (Kiosk.isOwner(this) || Stats.hasUsageAccess(this)) {
            if (awaitingUsageAccess) {
                awaitingUsageAccess = false
                Toast.makeText(this, getString(R.string.protection_enabled), Toast.LENGTH_LONG).show()
            }
            return
        }
        val retry = awaitingUsageAccess
        awaitingUsageAccess = false
        if (!retry && Clock.now() < prefs.usagePromptSnoozedUntil) return
        if (usagePrompt?.isShowing == true) return
        // A moment later: the simple screen shows up first.
        screen.postDelayed({
            if (resumed && prefs.restricted && usagePrompt?.isShowing != true && blockedPopup?.isShowing != true &&
                !Stats.hasUsageAccess(this)) {
                showUsagePrompt()
            }
        }, 500)
    }

    private fun showUsagePrompt() {
        menu?.dismiss()
        val dialog = Dialog(this)
        val ui = popupContext()
        val box = Ui.popupBox(this)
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
            prefs.usagePromptSnoozedUntil = Clock.now() + SNOOZE_MS
        }
        box.addView(Ui.button(ui, getString(R.string.usage_prompt_later), Color.TRANSPARENT) {
            later()
            dialog.dismiss()
        }.apply { gravity = Gravity.CENTER })

        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnCancelListener { later() } // back button = "Not now"
        dialog.setOnDismissListener { if (usagePrompt === dialog) usagePrompt = null }
        usagePrompt = dialog
        Ui.showPopup(dialog, box)
    }

    // ---------- Blocked app notice ----------

    /** Package the protection just closed (pending notice). */
    private var blockedPackage: String? = null
    private var blockedPopup: Dialog? = null

    /** The protection closed an outside app and came back here: remembers which one, to tell. */
    private fun handleBlockedExtra(intent: Intent?) {
        val pkg = intent?.getStringExtra(EXTRA_BLOCKED) ?: return
        intent.removeExtra(EXTRA_BLOCKED)
        if (pkg != packageName) blockedPackage = pkg
    }

    /** Tells that the app isn't on the simple screen (only "Got it"). */
    private fun showBlockedPopup() {
        val pkg = blockedPackage ?: return
        blockedPackage = null
        if (!prefs.restricted) return
        val focus = prefs.focus
        menu?.dismiss()
        usagePrompt?.dismiss()
        blockedPopup?.dismiss()

        // Name and icon as on the simple screen (icon pack); otherwise, the system ones.
        val app = Apps.allowed(this, listOf(pkg)).firstOrNull()
        val label = app?.label ?: try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Exception) { null }
        val icon = try { app?.let { Icons.get(this, listOf(it)).first() } ?: packageManager.getApplicationIcon(pkg) } catch (_: Exception) { null }

        val dialog = Dialog(this)
        val ui = popupContext()
        val box = Ui.popupBox(this)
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
            when {
                label == null -> getString(R.string.blocked_title_generic)
                focus != null -> getString(R.string.focus_blocked_title, label)
                else -> getString(R.string.blocked_title, label)
            },
            21f, bold = true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(header)
        box.addView(Ui.text(ui,
            if (focus != null) getString(R.string.focus_blocked_body, focus.list.name) else getString(R.string.blocked_body), 17f, Ui.MUTED).apply {
            setPadding(dp(4), 0, dp(4), dp(6))
        })
        box.addView(Ui.button(ui, getString(R.string.blocked_ok), Ui.ACCENT) { dialog.dismiss() }
            .apply { gravity = Gravity.CENTER })
        dialog.setOnDismissListener { if (blockedPopup === dialog) blockedPopup = null }
        blockedPopup = dialog
        Ui.showPopup(dialog, box)
    }

    // ---------- Popups in the simple screen style ----------

    /** Context with the font chosen for the app (and the theme colors up to date). */
    private fun popupContext(): Context {
        Theme.refresh(this)
        return Fonts.get(prefs.appFont).style?.let { ContextThemeWrapper(this, it) } ?: this
    }

    /** The simple screen was the last thing shown: the launcher of normal mode fades in over it. */
    private var leavingSimpleMode = false

    private fun showNormalMode() = Perf.section("Home.showNormalMode") { showNormalModeNow() }

    private fun showNormalModeNow() {
        showFocusText(null)
        Kiosk.exit(this)
        UsageGuardService.stop(this)
        NormalModeService.start(this)

        val launcher = Apps.normalLauncherIntent(this, prefs.normalLauncher)
        val fade = leavingSimpleMode
        leavingSimpleMode = false
        if (launcher != null) {
            // Only the background while the launcher opens, not the simple screen that was just left.
            screen.showContent(false)
            startActivity(launcher)
            @Suppress("DEPRECATION")
            if (fade) overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            else overridePendingTransition(0, 0)
            return
        }
        screen.showContent(true)

        // No alternative launcher: list of all apps.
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
            // Search text of each app prepared once, not on every typed letter.
            val work = getString(R.string.work)
            searchKeys = apps.map { Apps.normalize(if (it.isWork) it.label + " " + work else it.label) }
        }
        screen.searchBox.visibility = View.VISIBLE
        showFiltered()
    }

    // ---------- Search (list of all apps) ----------

    private var allApps: List<AppEntry> = emptyList()
    private var searchKeys: List<String> = emptyList()
    private var filtered: List<AppEntry> = emptyList()

    private fun setupSearch() {
        screen.searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (!prefs.restricted) { showFiltered(); screen.firstPage() }
            }
        })
        // "Go" on the keyboard opens the first result.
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
        screen.showApps(filtered, prefs, Look.SIZE_MINI, showLabels = true, onLongClick = { showAppMenu(it) }) {
            launchFromSearch(it)
        }
    }

    private fun launchFromSearch(app: AppEntry) {
        Apps.launch(this, app)
        clearSearch()
    }

    /** Clears the search and hides the keyboard. */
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
            REQ_END_FOCUS -> Focus.stop(this, prefs) // onResume shows the mode underneath
            REQ_APP_ACTION -> {
                val action = pendingAction
                pendingAction = null
                action?.invoke()
            }
        }
    }

    // ---------- App menu (long press) ----------

    private fun showAppMenu(app: AppEntry) {
        menu?.dismiss()
        val simple = !prefs.unlocked
        val dialog = Dialog(this)
        Theme.refresh(this) // the menu uses the app theme colors
        // ... and the font chosen for the app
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
        header.addView(ImageView(this).apply { setImageDrawable(Icons.get(this@HomeActivity, listOf(app)).first()) },
            LinearLayout.LayoutParams(dp(52), dp(52)))
        header.addView(Ui.text(ui, app.label, 22f, bold = true).apply {
            setPadding(dp(16), 0, 0, 0)
            maxLines = 2
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(header)

        /** [locked]: asks for the PIN in simple mode (shows the small lock). */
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

    /** In simple mode, asks for the PIN before the action. */
    private fun withPin(required: Boolean, action: () -> Unit) {
        if (!required) return action()
        pendingAction = action
        @Suppress("DEPRECATION")
        startActivityForResult(PinActivity.verify(this), REQ_APP_ACTION)
    }

    /** Opens a system screen; with full lock, it's allowed only until coming back here. */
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
        screen.removeCallbacks(focusTimer)
        menu?.dismiss()
        usagePrompt?.dismiss()
        blockedPopup?.dismiss()
        super.onPause()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Launcher: the back button does nothing.
    }

    companion object {
        const val EXTRA_LOCK = "lock"
        const val EXTRA_END_FOCUS = "end_focus"
        /** Package the protection closed (for the notice on the simple screen). */
        const val EXTRA_BLOCKED = "blocked"
        private const val REQ_SETUP = 1
        private const val REQ_APP_ACTION = 2
        private const val REQ_END_FOCUS = 3
        /** "Not now": asks again after a day. */
        private const val SNOOZE_MS = 24L * 3600_000L
    }
}
