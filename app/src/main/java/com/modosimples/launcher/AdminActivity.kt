package com.modosimples.launcher

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.modosimples.launcher.Ui.dp
import com.modosimples.launcher.Ui.padForSystemBars
import java.util.Date

/**
 * Settings. They open in any mode. With simple mode on, the important changes
 * (apps, PIN, launcher, leaving simple mode…) ask for the PIN; the appearance doesn't.
 */
class AdminActivity : PinOnceActivity() {

    private lateinit var prefs: Prefs
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout

    private val handler = Handler(Looper.getMainLooper())
    private val refreshStats = object : Runnable {
        override fun run() {
            loadStats()
            handler.postDelayed(this, 30_000)
        }
    }
    private var statsCard: View? = null
    /** Last numbers computed (the screen shows them again while it recomputes). */
    private var lastDay: Stats.Day? = null
    /** The same for the focus list in use: its id and how long the phone was used today while it was on. */
    private var lastFocusUse: Pair<String, Long?>? = null
    /** Only the latest request counts (an older one may finish later). */
    private var statsRequest = 0

    /** Computes today's numbers in the background and swaps the card when they're ready. */
    private fun loadStats() {
        val req = ++statsRequest
        val app = applicationContext
        statsExecutor.execute {
            val now = Prefs(app)
            val list = now.focus?.list?.id
            val result: () -> Unit = try {
                if (list == null) Stats.today(app, now).let { { lastDay = it } }
                else Stats.usedToday(app, FocusHistory.on(app, list, Clock.today())).let { { lastFocusUse = list to it } }
            } catch (_: Exception) { return@execute }
            handler.post {
                if (req != statsRequest || isDestroyed) return@post
                result()
                statsCard?.let { old ->
                    val idx = content.indexOfChild(old)
                    if (idx >= 0) {
                        content.removeViewAt(idx)
                        statsCard = buildSummaryCard()
                        content.addView(statsCard, idx)
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        if (!prefs.hasPin()) {
            // Not set up yet: HomeActivity takes care of creating the PIN.
            startActivity(Intent(this, HomeActivity::class.java)); finish(); return
        }
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.padForSystemBars(dp(20), dp(20), dp(20), dp(32))
        scroll = ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            addView(content)
        }
        setContentView(scroll)
        if (prefs.unlocked) askNotificationPermission()
    }

    override fun onResume() {
        super.onResume()
        Kiosk.clearExternal(this, prefs)
        // Coming back from a sub-screen with nothing changed: only today's numbers are updated.
        if (builtState == null || builtState != screenState()) build() else loadStats()
        handler.postDelayed(refreshStats, 30_000)
        Updates.addListener(updatesListener)
        Updates.checkIfDue(this)
        // Appearance is usually the next screen: the list of icon packs (which reads the APK of the
        // downloaded ones) gets ready in the background.
        val app = applicationContext
        handler.postDelayed({ Icons.pool.execute { runCatching { IconPacks.available(app) } } }, 500)
    }

    override fun onPause() {
        handler.removeCallbacks(refreshStats)
        Updates.removeListener(updatesListener)
        super.onPause()
    }

    private val locked get() = !prefs.unlocked

    /** An update check finished: shows or removes the new version notice. */
    private val updatesListener: () -> Unit = { if (builtState != screenState()) build() }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_NEW_PIN && resultCode == RESULT_OK)
            Toast.makeText(this, getString(R.string.pin_changed), Toast.LENGTH_SHORT).show()
    }

    // ---------- Screen ----------

    private fun build() = Perf.section("Admin.build") { builtState = screenState(); buildNow() }

    /** Everything the screen shows (except today's numbers); if it didn't change, no rebuild is needed. */
    private var builtState: List<Any?>? = null
    private fun screenState(): List<Any?> = Perf.section("Admin.state") {
        listOf(
            prefs.snapshot(), prefs.focus, pinOk, Apps.isDefaultHome(this), Kiosk.isOwner(this),
            Apps.changeCount, palette, DateFormat.is24HourFormat(this), Updates.available(this)?.version,
        )
    }

    private fun buildNow() {
        val y = scroll.scrollY
        content.removeAllViews()

        content.addView(heading(Ui.text(this, getString(R.string.app_name), 30f, bold = true)))
        content.addView(statusLine())
        Updates.available(this)?.let { content.addView(updateBanner(it)) }

        statsCard = buildSummaryCard()
        content.addView(statsCard)
        loadStats()

        content.addView(
            if (locked) Ui.button(this, getString(R.string.exit_simple_mode), Ui.ACCENT) { exitSimpleMode() }.withLock()
            else Ui.button(this, getString(R.string.activate_now), Ui.ACCENT) { activateSimpleMode() }
        )

        val focus = prefs.focus
        section(getString(R.string.focus_mode))
        val focusRow = row(getString(R.string.focus_lists), focus?.list?.name ?: "${Focus.lists(prefs).size}") {
            startActivity(Intent(this, FocusActivity::class.java))
        }
        if (focus == null) group(focusRow)
        else group(focusRow, row(getString(R.string.focus_end), needsPin = Focus.scheduled(prefs)) { endFocus() })

        section(getString(R.string.simple_screen))
        group(
            row(getString(R.string.apps), "${prefs.allowedApps.size}", needsPin = true) {
                protectedAction { startActivity(Intent(this, AppPickerActivity::class.java)) }
            },
            row(getString(R.string.appearance)) {
                startActivity(Intent(this, AppearanceActivity::class.java))
            },
        )

        section(getString(R.string.security))
        group(
            row(getString(R.string.on_exit_label), Perf.section("Admin.launcherLabel") { normalLauncherLabel() }, needsPin = true) {
                protectedAction { chooseNormalLauncher() }
            },
            switchRow(getString(R.string.autolock), prefs.autoLockOnScreenOff) {
                protectedAction { prefs.autoLockOnScreenOff = !prefs.autoLockOnScreenOff; build() }
            },
            row(getString(R.string.change_pin), needsPin = true) {
                protectedAction {
                    @Suppress("DEPRECATION")
                    startActivityForResult(PinActivity.create(this), REQ_NEW_PIN)
                }
            },
        )

        section(getString(R.string.system))
        val isDefault = Perf.section("Admin.isDefaultHome") { Apps.isDefaultHome(this) }
        val owner = Perf.section("Admin.isOwner") { Kiosk.isOwner(this) }
        group(
            row(getString(R.string.default_launcher),
                getString(if (isDefault) R.string.yes else R.string.no),
                valueColor = if (isDefault) Ui.MUTED else Ui.DANGER, needsPin = true) {
                protectedAction { Kiosk.openOutside(this, prefs, Intent(Settings.ACTION_HOME_SETTINGS)) }
            },
            row(getString(R.string.full_lock), onOff(owner)) { showFullLockInfo(owner) },
            row(getString(R.string.version), Updates.installedVersion(this)) { checkForUpdate() },
        )
        if (!isDefault) note(getString(R.string.not_default_launcher), Ui.DANGER)

        if (asksPin) {
            content.addView(Ui.text(this, "", 13f, Ui.MUTED).apply {
                text = Ui.withInlineLock(this@AdminActivity, getString(R.string.lock_legend))
                gravity = Gravity.CENTER
                setPadding(0, dp(24), 0, 0)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun onOff(on: Boolean) = getString(if (on) R.string.state_on else R.string.state_off)

    /** Marks the button with the small lock when it's going to ask for the PIN. */
    private fun Button.withLock(): Button {
        if (asksPin) Ui.markLocked(this)
        return this
    }

    private fun statusLine(): View {
        prefs.focus?.let {
            return Ui.text(this, getString(R.string.focus_active, it.list.name) + "  ·  " + Focus.untilText(this, it), 15f, Ui.MUTED)
                .apply { setPadding(0, dp(4), 0, 0) }
        }
        val since = DateFormat.getTimeFormat(this).format(Date(prefs.modeSince))
        val label = getString(if (locked) R.string.simple_mode_active else R.string.normal_mode_active)
        val color = if (locked) SIMPLE_COLOR else NORMAL_COLOR
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, 0)
            addView(View(context).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
            }, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(8) })
            addView(Ui.text(context, getString(R.string.status_since, label, since), 15f, Ui.MUTED))
        }
    }

    /** New version notice, at the top and in the accent color; opens the screen with the summary and the download. */
    private fun updateBanner(release: Updates.Release): View {
        val fg = Ui.onColor(Ui.ACCENT)
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(this@AdminActivity, Ui.ACCENT, 20)
            setPadding(dp(20), dp(18), dp(16), dp(18))
            isClickable = true
            setOnClickListener { openUpdate() }
            addView(Ui.text(context, "↓", 26f, fg, bold = true).apply { setPadding(0, 0, dp(16), 0) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(heading(Ui.text(context, getString(R.string.update_available), 19f, fg, bold = true)))
                addView(Ui.text(context, getString(R.string.update_available_hint, release.version), 15f,
                    Palette.withAlpha(fg, 210)).apply { setPadding(0, dp(2), 0, 0) })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(Ui.text(context, "›", 26f, fg).apply { setPadding(dp(10), 0, 0, dp(2)) })
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(20) }
        }
    }

    private fun openUpdate() {
        startActivity(Intent(this, UpdateActivity::class.java).putExtra(UpdateActivity.EXTRA_PIN_OK, pinOk))
    }

    /** Tap on the "Version" row: looks for a new version now. */
    private fun checkForUpdate() {
        Toast.makeText(this, getString(R.string.update_checking), Toast.LENGTH_SHORT).show()
        Updates.check(this) { result ->
            if (isDestroyed) return@check
            when (result) {
                Updates.CheckResult.NEW -> openUpdate()
                Updates.CheckResult.UP_TO_DATE ->
                    Toast.makeText(this, getString(R.string.update_up_to_date), Toast.LENGTH_SHORT).show()
                Updates.CheckResult.FAILED ->
                    Toast.makeText(this, getString(R.string.update_check_failed), Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** The card at the top: about the focus list in use or, outside focus mode, about the day. */
    private fun buildSummaryCard(): View =
        prefs.focus?.let { buildFocusCard(it.list) } ?: buildStatsCard(lastDay ?: Stats.quick(this))

    private fun emptyCard() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Ui.rounded(this@AdminActivity, Ui.TILE, 20)
        setPadding(dp(20), dp(18), dp(20), dp(20))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(20) }
    }

    /** How long the focus list has been on: today, in each of the last seven days and in all of them. */
    private fun buildFocusCard(list: FocusList): View {
        val card = emptyCard()
        val week = FocusHistory.week(this, list.id)
        val today = week.keys.last()
        val active = ChartPlot.duration(week.getValue(today))
        // The line above the card says which list it is.
        card.addView(Ui.text(this, getString(R.string.focus_active_today), 15f, Ui.MUTED))
        card.addView(Ui.text(this, active, 34f, Ui.TEXT, bold = true).apply { setPadding(0, 0, 0, dp(8)) })

        val scale = ChartPlot.scaleFor(week.values.max())
        val columns = week.map { (day, ms) ->
            val color = if (day == today) palette.accent else ChartPlot.quietColor(palette)
            ChartColumn(this, if (ms > 0) listOf(color to ms) else emptyList(), scale * 60_000L, dimmed = false)
        }
        card.addView(ChartPlot.plot(this, palette, columns, scale, 64))
        card.addView(ChartPlot.weekdays(this, week.keys.toList(), today))

        val hasAccess = Stats.hasUsageAccess(this)
        val use = lastFocusUse?.takeIf { it.first == list.id }?.second
        val rows = listOfNotNull(
            getString(R.string.last_7_days) to ChartPlot.duration(week.values.sum()),
            (getString(R.string.focus_use_today) to (use?.let { ChartPlot.duration(it) } ?: "…")).takeIf { hasAccess },
        )
        for ((label, value) in rows) card.addView(valueRow(label, value))
        card.contentDescription = (listOf(getString(R.string.focus_active, list.name), getString(R.string.focus_active_today) + ", " + active) +
            rows.filter { it.second != "…" }.map { (label, value) -> "$label, $value" }).joinToString(". ")
        if (hasAccess) linkToUsage(card) else {
            card.addView(View(this), LinearLayout.LayoutParams(1, dp(16)))
            askForUsageAccess(card)
        }
        return card
    }

    private fun valueRow(label: String, value: String) = LinearLayout(this).apply {
        setPadding(0, dp(8), 0, 0)
        addView(Ui.text(context, label, 15f, Ui.MUTED), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(Ui.text(context, value, 15f, Ui.TEXT, bold = true).apply { setPadding(dp(12), 0, 0, 0) })
    }

    /** How long the phone was used during each focus list that was on today, if any was. Returns the description for the card. */
    private fun addFocusUse(card: LinearLayout, day: Stats.Day): String {
        val lists = Focus.lists(prefs).filter { FocusHistory.on(this, it.id, Clock.today()).isNotEmpty() }
        if (lists.isEmpty()) return ""
        val title = getString(R.string.focus_use_today)
        card.addView(heading(Ui.text(this, title.uppercase(), 12f, Ui.MUTED, bold = true)).apply { setPadding(0, dp(18), 0, 0) })
        // Without a time yet: still computing, or the list started after the last numbers.
        val rows = lists.map { it.name to day.focusMs[it.id]?.let(ChartPlot::duration) }
        for ((name, use) in rows) card.addView(valueRow(name, use ?: "…"))
        val known = rows.filter { it.second != null }
        return if (known.isEmpty()) "" else " $title: " + known.joinToString("; ") { (name, use) -> "$name, $use" } + "."
    }

    /** Without the permission there's no way to know when the screen was in use. */
    private fun askForUsageAccess(card: LinearLayout) {
        val possible = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        card.addView(Ui.text(this, getString(if (possible) R.string.usage_needs_access else R.string.usage_needs_p), 15f, Ui.MUTED))
        if (possible) card.addView(Ui.button(this, getString(R.string.allow_usage_access), Ui.ACCENT) {
            protectedAction { openUsageAccessSettings() }
        }.withLock().apply { gravity = Gravity.CENTER; setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f) })
    }

    /** The whole card opens the usage time by app. */
    private fun linkToUsage(card: LinearLayout) {
        card.addView(Ui.text(this, getString(R.string.usage_by_app) + "  ›", 15f, Ui.ACCENT, bold = true)
            .apply { setPadding(0, dp(14), 0, 0) })
        card.setOnClickListener { startActivity(Intent(this, UsageActivity::class.java)) }
        card.contentDescription = "${card.contentDescription} " + getString(R.string.usage_by_app)
    }

    /** Card with today's numbers. */
    private fun buildStatsCard(day: Stats.Day): View {
        val card = emptyCard()
        card.addView(heading(Ui.text(this, getString(R.string.today), 12f, Ui.MUTED, bold = true)))

        // Exits from simple mode
        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            // Centers the text on the number: aligning by the baseline depends on the space each font
            // reserves below the digits (on Samsung the text sat too low).
            gravity = Gravity.CENTER_VERTICAL
            isBaselineAligned = false
            setPadding(0, dp(4), 0, dp(12))
            // Without cutting the font padding: in fonts like Samsung's the digits are taller.
            addView(Ui.text(context, "${day.exits}", 44f, Ui.TEXT, bold = true))
            addView(Ui.text(context,
                resources.getQuantityString(R.plurals.exits_label, day.exits),
                15f, Ui.MUTED).apply { setPadding(dp(12), 0, 0, 0) })
        })

        if (!day.hasAccess) {
            askForUsageAccess(card)
            card.contentDescription = resources.getQuantityString(R.plurals.stats_desc_exits, day.exits, day.exits) + " " +
                getString(R.string.stats_desc_no_access)
            return card
        }

        card.addView(heading(Ui.text(this, getString(R.string.usage_header), 12f, Ui.MUTED, bold = true))
            .apply { setPadding(0, 0, 0, dp(8)) })

        // Proportion bar
        val total = (day.simpleMs + day.normalMs).coerceAtLeast(1)
        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable().apply { cornerRadius = dp(4).toFloat(); setColor(palette.line) }
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            if (day.simpleMs > 0) addView(View(context).apply { setBackgroundColor(SIMPLE_COLOR) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, day.simpleMs.toFloat() / total))
            if (day.normalMs > 0) addView(View(context).apply { setBackgroundColor(NORMAL_COLOR) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, day.normalMs.toFloat() / total))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8)))

        // Times
        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, 0)
            addView(timeColumn(getString(R.string.simple_mode), day.simpleMs.takeUnless { day.loading }, SIMPLE_COLOR),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(timeColumn(getString(R.string.normal_mode), day.normalMs.takeUnless { day.loading }, NORMAL_COLOR),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        })
        card.contentDescription = resources.getQuantityString(R.plurals.stats_desc_exits, day.exits, day.exits) +
            if (day.loading) "" else " " +
                getString(R.string.stats_desc_times, Stats.formatDuration(day.simpleMs), Stats.formatDuration(day.normalMs))
        card.contentDescription = "${card.contentDescription}" + addFocusUse(card, day)
        linkToUsage(card)
        return card
    }

    /** [ms] null = still computing (shows "…" instead, with the same height). */
    private fun timeColumn(label: String, ms: Long?, color: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(View(context).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
            }, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(8) })
            addView(Ui.text(context, label, 14f, Ui.MUTED))
        })
        addView(Ui.text(context, ms?.let { Stats.formatDuration(it) } ?: "…", 20f, Ui.TEXT, bold = true).apply {
            setPadding(0, dp(2), 0, 0)
        })
    }

    private fun section(title: String) {
        content.addView(heading(Ui.text(this, title.uppercase(), 12f, Ui.MUTED, bold = true)).apply {
            setPadding(dp(4), dp(28), 0, dp(8))
        })
    }

    /** Screen titles with the font chosen for the launcher (the one of the app names). */
    private fun heading(t: TextView): TextView = t.apply {
        Fonts.typeface(this@AdminActivity, prefs.labelFont, Typeface.BOLD)?.let { typeface = it }
    }

    /** Rows grouped in a single card, separated by a thin line. */
    private fun group(vararg rows: View) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(Ui.TILE); cornerRadius = dp(18).toFloat() }
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        rows.forEachIndexed { i, r ->
            if (i > 0) box.addView(View(this).apply { setBackgroundColor(palette.line) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { marginStart = dp(18) })
            box.addView(r)
        }
        content.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun rowBase(title: String, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(56)
        setPadding(dp(18), dp(12), dp(14), dp(12))
        background = RippleDrawable(ColorStateList.valueOf(palette.ripple), null, ColorDrawable(Color.WHITE))
        isClickable = true
        setOnClickListener { onClick() }
        addView(Ui.text(context, title, 17f, Ui.TEXT),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    /** Row: title on the left; value, lock (if it asks for the PIN) and arrow on the right. */
    private fun row(
        title: String, value: String? = null, valueColor: Int = Ui.MUTED,
        needsPin: Boolean = false, onClick: () -> Unit
    ): View = rowBase(title, onClick).apply {
        if (value != null) addView(Ui.text(context, value, 15f, valueColor).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            maxWidth = dp(150)
            setPadding(dp(12), 0, 0, 0)
        })
        if (needsPin && asksPin) addView(ImageView(context).apply {
            setImageDrawable(Ui.lockIcon(context, 14, Ui.MUTED))
        }, LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginStart = dp(10) })
        addView(Ui.text(context, "›", 22f, Palette.withAlpha(Ui.MUTED, 160)).apply {
            setPadding(dp(10), 0, 0, dp(2))
        })
    }

    /** Row with a switch; the tap goes through [onToggle] (which may ask for the PIN first). */
    private fun switchRow(title: String, checked: Boolean, onToggle: () -> Unit): View = rowBase(title, onToggle).apply {
        if (asksPin) addView(ImageView(context).apply {
            setImageDrawable(Ui.lockIcon(context, 14, Ui.MUTED))
        }, LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(10) })
        addView(Switch(context).apply {
            isChecked = checked
            isClickable = false
            isFocusable = false
            Theme.tintSwitch(this, palette)
        })
    }

    private fun note(text: String, color: Int) {
        content.addView(Ui.text(this, text, 14f, color).apply { setPadding(dp(4), dp(8), dp(4), 0) })
    }

    // ---------- Explanations (kept in a dialog so the screen doesn't fill up with text) ----------

    private fun showFullLockInfo(on: Boolean) {
        val b = AlertDialog.Builder(this).setTitle(getString(R.string.full_lock))
        if (on) {
            b.setMessage(getString(R.string.full_lock_on))
                .setNegativeButton(getString(R.string.disable_full_lock)) { _, _ -> protectedAction { confirmRemoveOwner() } }
                .setPositiveButton(getString(R.string.close), null)
        } else {
            val cmd = "adb shell dpm set-device-owner $packageName/.AdminReceiver"
            val msg = getString(R.string.full_lock_off) + "\n\n" + cmd
            b.setMessage(android.text.SpannableString(msg).apply {
                setSpan(android.text.style.TypefaceSpan("monospace"), msg.length - cmd.length, msg.length,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            })
                .setNeutralButton(getString(R.string.copy_command)) { _, _ ->
                    getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("adb", cmd))
                    Toast.makeText(this, getString(R.string.copied), Toast.LENGTH_SHORT).show()
                }
                .setPositiveButton(getString(R.string.close), null)
        }
        b.show()
    }

    // ---------- Actions ----------

    private fun activateSimpleMode() {
        if (prefs.allowedApps.isEmpty()) {
            Toast.makeText(this, getString(R.string.choose_one_app), Toast.LENGTH_LONG).show()
            startActivity(Intent(this, AppPickerActivity::class.java))
            return
        }
        if (!Focus.scheduled(prefs)) Focus.stop(this, prefs) // a scheduled one ends in simple mode
        prefs.unlocked = false
        startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    private fun exitSimpleMode() = protectedAction {
        Stats.countExit(this)
        Focus.stop(this, prefs, all = true)
        prefs.unlocked = true
        // HomeActivity ends the full lock and opens normal mode.
        startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    /** Back to the mode underneath; HomeActivity applies it. */
    private fun endFocus() {
        val action = {
            Focus.stop(this, prefs)
            startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
        }
        if (Focus.scheduled(prefs)) protectedAction(action) else action()
    }

    /** Opens the system screen where usage data access is granted. */
    private fun openUsageAccessSettings() {
        Kiosk.openOutside(this, prefs, Stats.usageAccessIntent(this))
    }

    private fun normalLauncherLabel(): String {
        val cn = prefs.normalLauncher?.let { ComponentName.unflattenFromString(it) }
            ?: return getString(R.string.this_app_list)
        return Apps.otherLaunchers(this).firstOrNull { it.activityInfo.packageName == cn.packageName }
            ?.loadLabel(packageManager)?.toString() ?: getString(R.string.this_app_list)
    }

    private fun chooseNormalLauncher() {
        val launchers = Apps.otherLaunchers(this)
        val names = listOf(getString(R.string.this_launcher_app_list)) + launchers.map { it.loadLabel(packageManager).toString() }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.on_exit_open))
            .setItems(names.toTypedArray()) { _, which ->
                prefs.normalLauncher = if (which == 0) null else launchers[which - 1].activityInfo.let {
                    ComponentName(it.packageName, it.name).flattenToString()
                }
                build()
            }
            .show()
    }

    private fun confirmRemoveOwner() {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.disable_full_lock_q))
            .setMessage(getString(R.string.disable_full_lock_msg))
            .setPositiveButton(getString(R.string.disable)) { _, _ -> Kiosk.removeOwner(this); build() }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    companion object {
        /** One statistics computation at a time, off the main thread. */
        private val statsExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
        private const val REQ_NEW_PIN = 2 // 1 is REQ_PIN, of PinOnceActivity
        private val SIMPLE_COLOR = Color.rgb(76, 141, 255)
        private val NORMAL_COLOR = Color.rgb(255, 159, 10)
    }
}
