package com.modosimples.launcher

import android.app.AlertDialog
import android.app.Dialog
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.modosimples.launcher.Ui.dp
import com.modosimples.launcher.Ui.padForSystemBars
import java.util.Calendar
import java.util.Locale

/** Focus mode: tap a list to start it; create, edit and delete lists (see [Focus]). */
class FocusActivity : ThemedActivity() {

    private lateinit var prefs: Prefs
    private lateinit var content: LinearLayout

    /** Runs after the PIN. */
    private var pendingPin: (() -> Unit)? = null
    /** Starts focus mode after coming back from the Do Not Disturb access screen. */
    private var pendingStart: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.padForSystemBars(dp(20), dp(20), dp(20), dp(32))
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            addView(content)
        })
        // Ready-made lists: dozens of system calls, so read in the background; the screen shows up first.
        if (!prefs.focusSamplesAdded) {
            val app = applicationContext
            kotlin.concurrent.thread(name = "focus-samples", isDaemon = true) {
                val samples = try { Focus.sampleLists(app) } catch (_: Exception) { null }
                runOnUiThread {
                    if (samples != null) Focus.addSamples(prefs, samples)
                    if (!isDestroyed) refresh()
                }
            }
        }
        // The first time, the explanation comes before the notification permission request.
        if (prefs.focusHelpSeen) askNotificationPermission() else showHelp()
    }

    override fun onDestroy() {
        help?.dismiss()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        Kiosk.clearExternal(this, prefs)
        refresh()
        pendingStart?.let { pendingStart = null; it() }
    }

    /** What the screen shows; the screen is only rebuilt when this changes (e.g. back from a dialog). */
    private var builtState: List<Any?>? = null
    private fun screenState(): List<Any?> = listOf(
        prefs.focusListsJson, prefs.focus, prefs.unlocked, prefs.allowedApps, palette,
        Apps.isDefaultHome(this), Apps.changeCount, IconPacks.generation,
    )

    private fun refresh() {
        val state = screenState()
        if (state == builtState) return
        build()
        builtState = state
    }

    private fun build() {
        content.removeAllViews()
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(Ui.text(context, getString(R.string.focus_mode), 30f, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_info)
                setColorFilter(Ui.ACCENT)
                contentDescription = getString(R.string.focus_help)
                background = Ui.rounded(context, Color.TRANSPARENT, 24)
                setPadding(dp(11), dp(11), dp(11), dp(11))
                setOnClickListener { showHelp() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
        })
        content.addView(Ui.text(this, getString(R.string.focus_intro), 16f, Ui.MUTED).apply {
            setPadding(0, dp(6), 0, dp(10))
        })

        val focus = prefs.focus
        if (focus != null) content.addView(activeCard(focus))

        val lists = Focus.lists(prefs)
        content.addView(Ui.text(this, getString(R.string.focus_lists).uppercase(), 12f, Ui.MUTED, bold = true).apply {
            setPadding(dp(4), dp(18), 0, 0)
        })
        if (lists.isEmpty()) content.addView(Ui.text(this, getString(R.string.focus_no_lists), 16f).apply {
            setPadding(dp(4), dp(10), dp(4), dp(6))
        })
        // All lists at once: names and icons are read in parallel and come from the process/disk cache.
        val apps = lists.map { Apps.allowed(this, it.apps) }
        val icons = Icons.get(this, apps.flatMap { it.take(MAX_ICONS) }).iterator()
        lists.forEachIndexed { i, list ->
            content.addView(listRow(list, apps[i].size, List(minOf(apps[i].size, MAX_ICONS)) { icons.next() }))
        }
        content.addView(Ui.button(this, getString(R.string.focus_new_list), if (lists.isEmpty()) Ui.ACCENT else Ui.TILE) {
            edit(Focus.newId())
        }.apply { gravity = Gravity.CENTER })
        if (!Apps.isDefaultHome(this)) content.addView(
            Ui.text(this, getString(R.string.not_default_launcher), 14f, Ui.DANGER).apply { setPadding(dp(4), dp(12), dp(4), 0) })
    }

    private fun card() = LinearLayout(this).apply {
        background = Ui.rounded(this@FocusActivity, Ui.TILE, 20)
        setPadding(dp(20), dp(16), dp(12), dp(16))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10) }
    }

    private fun activeCard(focus: FocusSession): View = card().apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(18), dp(20), dp(18))
        addView(Ui.text(context, getString(R.string.focus_active, focus.list.name), 20f, bold = true))
        addView(Ui.text(context, Focus.untilText(context, focus), 16f, Ui.MUTED).apply { setPadding(0, dp(2), 0, dp(4)) })
        addView(Ui.button(context, getString(R.string.focus_end), Ui.ACCENT) {
            Focus.stop(this@FocusActivity, prefs)
            goHome()
        }.apply { gravity = Gravity.CENTER })
    }

    /** [count]: apps of the list still installed; [icons]: the first ones. */
    private fun listRow(list: FocusList, count: Int, icons: List<Drawable>): View = card().apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setOnClickListener { chooseDuration(list) }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                if (Focus.needsPin(prefs, list.apps)) addView(ImageView(context).apply {
                    setImageDrawable(Ui.lockIcon(context, 14, Ui.MUTED))
                    contentDescription = getString(R.string.lock_legend)
                }, LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(8) })
                addView(Ui.text(context, list.name, 20f, bold = true))
            })
            addView(Ui.text(context, resources.getQuantityString(R.plurals.focus_apps, count, count), 14f, Ui.MUTED))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(8), 0, 0)
                icons.forEach { icon ->
                    addView(ImageView(context).apply {
                        setImageDrawable(icon)
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(8) })
                }
            })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(Ui.button(context, getString(R.string.focus_edit), Color.TRANSPARENT) { edit(list.id) }.apply {
            setTextColor(Ui.ACCENT)
            textSize = 16f
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(12), dp(12), dp(12), dp(12))
            contentDescription = getString(R.string.focus_edit) + " " + list.name
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        })
    }

    private fun edit(id: String) {
        startActivity(Intent(this, AppPickerActivity::class.java).putExtra(AppPickerActivity.EXTRA_FOCUS_LIST, id))
    }

    // ---------- Explanation ----------

    private var help: Dialog? = null

    /** Popup with the animation: opens by itself the first time, and from the info button. */
    private fun showHelp() {
        if (help?.isShowing == true) return
        val dialog = Dialog(this)
        fun seen() {
            if (prefs.focusHelpSeen) return
            prefs.focusHelpSeen = true
            askNotificationPermission()
        }
        val box = Ui.popupBox(this)
        box.addView(Ui.text(this, getString(R.string.focus_help), 23f, bold = true).apply {
            setPadding(dp(4), 0, dp(4), dp(14))
        })
        box.addView(FocusDemoView(this))
        listOf(R.string.focus_help_list, R.string.focus_help_time, R.string.focus_help_end).forEachIndexed { i, step ->
            box.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(4), dp(if (i == 0) 16 else 8), dp(4), 0)
                addView(Ui.text(context, "${i + 1}", 17f, Ui.ACCENT, bold = true).apply { minWidth = dp(24) })
                addView(Ui.text(context, getString(step), 17f),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            })
        }
        box.addView(Ui.button(this, getString(R.string.blocked_ok), Ui.ACCENT) { dialog.dismiss(); seen() }.apply {
            gravity = Gravity.CENTER
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(18)
        })
        dialog.setOnCancelListener { seen() }
        help = dialog
        Ui.showPopup(dialog, box)
    }

    // ---------- Start ----------

    private fun chooseDuration(list: FocusList) {
        val format = MeasureFormat.getInstance(Locale.getDefault(), MeasureFormat.FormatWidth.WIDE)
        val labels = MINUTES.map {
            format.format(if (it < 60) Measure(it, MeasureUnit.MINUTE) else Measure(it / 60, MeasureUnit.HOUR))
        } + getString(R.string.focus_choose_time) + getString(R.string.focus_until_off)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.focus_how_long, list.name))
            .setItems(labels.toTypedArray()) { _, which ->
                when (which) {
                    in MINUTES.indices -> start(list, System.currentTimeMillis() + MINUTES[which] * 60_000L)
                    MINUTES.size -> chooseEndTime(list)
                    else -> start(list, null)
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun chooseEndTime(list: FocusList) {
        val suggestion = Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 1) }
        TimePickerDialog(this, { _, hour, minute ->
            val end = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                // A time that has already passed today means tomorrow.
                if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
            }
            start(list, end.timeInMillis)
        }, suggestion.get(Calendar.HOUR_OF_DAY), suggestion.get(Calendar.MINUTE), DateFormat.is24HourFormat(this)).show()
    }

    /** The PIN comes last, right before starting: simple mode may come back with the dialogs open. */
    private fun start(list: FocusList, until: Long?) {
        // With full lock on, the system screen can't open: starts without it.
        if (list.dnd && !Dnd.hasAccess(this) && !Kiosk.isActive(this)) return askDndAccess(list, until)
        val action = {
            Focus.start(this, prefs, list, until)
            goHome()
        }
        if (Focus.needsPin(prefs, list.apps)) withPin(action) else action()
    }

    private fun withPin(action: () -> Unit) {
        pendingPin = action
        @Suppress("DEPRECATION")
        startActivityForResult(PinActivity.verify(this), REQ_PIN)
    }

    /** The list turns on Do Not Disturb, but Android needs the user's permission for that. */
    private fun askDndAccess(list: FocusList, until: Long?) {
        val open = {
            pendingStart = { start(list, until) } // still without access: asks again
            Kiosk.openOutside(this, prefs, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.focus_dnd))
            .setMessage(getString(R.string.focus_dnd_access, list.name, getString(R.string.app_name)))
            // From simple mode, the system settings need the PIN.
            .setPositiveButton(getString(R.string.allow_usage_access)) { _, _ -> if (prefs.unlocked) open() else withPin(open) }
            .setNegativeButton(getString(R.string.focus_dnd_without)) { _, _ ->
                // Turned off in the list too: doesn't ask every time.
                val without = list.copy(dnd = false)
                Focus.save(this, prefs, without)
                start(without, until)
            }
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PIN) return
        val action = pendingPin
        pendingPin = null
        // After onResume, which comes right after this: it undoes what [Kiosk.openOutside] allows.
        if (resultCode == RESULT_OK && action != null) content.post(action)
    }

    /** The home screen applies the mode (restrictions, notification, protection). */
    private fun goHome() {
        startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    companion object {
        private val MINUTES = listOf(15, 30, 60, 120, 240)
        private const val MAX_ICONS = 6
        private const val REQ_PIN = 1
    }
}
