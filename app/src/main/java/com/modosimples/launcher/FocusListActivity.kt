package com.modosimples.launcher

import android.app.AlertDialog
import android.app.Dialog
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.modosimples.launcher.Ui.dp
import com.modosimples.launcher.Ui.padForSystemBars

/**
 * Creates or edits a focus list: name, apps (chosen in [AppPickerActivity]), look (in
 * [AppearanceActivity]), Do Not Disturb and the times when it starts by itself. Saved at the end.
 */
class FocusListActivity : ThemedActivity() {

    private lateinit var prefs: Prefs
    /** Id of the list; a new one if it doesn't exist yet. */
    private lateinit var id: String
    /** The list as it's saved, or null. */
    private var saved: FocusList? = null

    private lateinit var nameField: EditText
    private lateinit var dndSwitch: Switch
    private lateinit var appsRow: LinearLayout
    private lateinit var lookRow: LinearLayout
    private lateinit var scheduleBox: LinearLayout
    private var apps: List<String> = emptyList()
    private var look: Map<LookPart, String> = emptyMap()
    private var schedules: List<FocusSchedule> = emptyList()

    /** PIN already entered on this screen. */
    private var pinOk = false
    private var pendingPin: (() -> Unit)? = null
    /** Saves after coming back from the Do Not Disturb access screen. */
    private var pendingSave: (() -> Unit)? = null
    private var dialog: Dialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        id = intent.getStringExtra(EXTRA_ID) ?: run { finish(); return }
        saved = Focus.find(prefs, id)
        // The screen was rebuilt (photo picker, theme...): keeps what wasn't saved yet.
        val list = savedInstanceState?.getString(STATE_LIST)?.let { Focus.unpack(it) } ?: saved
        apps = list?.apps.orEmpty()
        look = list?.look.orEmpty()
        schedules = list?.schedules.orEmpty()

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isFocusableInTouchMode = true // instead of the name: the keyboard only opens when it's tapped
        }
        content.setPadding(0, 0, 0, dp(12))
        content.addView(Ui.text(this, getString(if (saved == null) R.string.focus_new_list else R.string.focus_edit_list), 30f, bold = true))

        content.addView(header(getString(R.string.focus_list_name)))
        nameField = nameField(list?.name.orEmpty())
        content.addView(nameField, LinearLayout.LayoutParams(MATCH, WRAP))

        appsRow = row { startActivityForResult(Intent(this, AppPickerActivity::class.java)
            .putStringArrayListExtra(AppPickerActivity.EXTRA_APPS, ArrayList(apps)), REQ_APPS) }
        content.addView(appsRow, rowParams(20))
        showApps()
        lookRow = row { startActivityForResult(Intent(this, AppearanceActivity::class.java)
            .putExtra(AppearanceActivity.EXTRA_LIST, Focus.pack(current())), REQ_LOOK) }
        content.addView(lookRow, rowParams(8))
        dndSwitch = Switch(this).apply {
            text = getString(R.string.focus_dnd)
            setTextColor(Ui.TEXT)
            textSize = 18f
            background = Ui.rounded(context, Ui.TILE, 16)
            setPadding(dp(16), dp(16), dp(14), dp(16))
            Theme.tintSwitch(this, palette)
            isSaveEnabled = false // comes back with the rest of the list
            isChecked = list?.dnd ?: true
        }
        content.addView(dndSwitch, rowParams(8))
        showLook()

        content.addView(header(getString(R.string.focus_schedules)))
        scheduleBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(scheduleBox)
        showSchedules()

        if (saved != null) content.addView(
            Ui.button(this, getString(R.string.delete), Theme.current.dangerSurface) { confirmDelete() }.apply {
                gravity = Gravity.CENTER
                (layoutParams as LinearLayout.LayoutParams).topMargin = dp(28)
            })

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG)
            padForSystemBars(dp(20), dp(20), dp(20), dp(16))
            addView(ScrollView(context).apply { addView(content) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
            addView(Ui.button(context, getString(R.string.save), Ui.ACCENT) { save() }.apply { gravity = Gravity.CENTER })
        }
        setContentView(root)
        // The app picker needs the full list: starts reading it once this screen is showing.
        root.post { Apps.prewarm(this) }
    }

    override fun onResume() {
        super.onResume()
        Kiosk.clearExternal(this, prefs)
        pendingSave?.let { pendingSave = null; it() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_LIST, Focus.pack(current()))
    }

    override fun onDestroy() {
        dialog?.dismiss()
        // Photos replaced, or chosen and not saved.
        if (isFinishing) Look.cleanFocusPhotos(this, prefs)
        super.onDestroy()
    }

    /** The list as it is on the screen now. */
    private fun current() =
        FocusList(id, nameField.text.toString().trim(), apps, look, dndSwitch.isChecked, schedules)

    private fun nameOrDefault() = current().name.ifEmpty { getString(R.string.focus_mode) }

    // ---------- Rows ----------

    private fun header(text: String) = Ui.text(this, text.uppercase(), 12f, Ui.MUTED, bold = true).apply {
        setPadding(dp(4), dp(20), 0, dp(8))
    }

    private fun rowParams(top: Int) = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(top) }

    /** With an outline and a pencil, so it looks like something to type in, unlike the rows below it. */
    private fun nameField(name: String) = EditText(this).apply {
        fun outline(focused: Boolean) {
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Ui.BG)
                setStroke(dp(2), if (focused) Ui.ACCENT else palette.line)
            }
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        hint = getString(R.string.focus_list_name)
        contentDescription = getString(R.string.focus_list_name)
        setHintTextColor(Ui.MUTED)
        setTextColor(Ui.TEXT)
        textSize = 20f
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        isSingleLine = true
        imeOptions = EditorInfo.IME_ACTION_DONE
        filters = arrayOf(InputFilter.LengthFilter(MAX_NAME))
        val pencil = getDrawable(R.drawable.ic_edit)!!.mutate().apply { setTint(Ui.ACCENT); setBounds(0, 0, dp(22), dp(22)) }
        setCompoundDrawablesRelative(null, null, pencil, null)
        compoundDrawablePadding = dp(12)
        outline(false)
        setOnFocusChangeListener { _, focused -> outline(focused) }
        setOnEditorActionListener { v, action, _ -> if (action == EditorInfo.IME_ACTION_DONE) v.clearFocus(); false }
        isSaveEnabled = false
        setText(name)
        setSelection(text.length)
    }

    @Suppress("DEPRECATION")
    private fun row(onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = Ui.rounded(context, Ui.TILE, 16)
        minimumHeight = dp(60)
        setPadding(dp(16), dp(10), dp(14), dp(10))
        setOnClickListener { onClick() }
    }

    private fun chevron() = Ui.text(this, "›", 22f, Ui.MUTED).apply { setPadding(dp(10), 0, 0, 0) }

    /** How many apps, and the icons of the first ones. */
    private fun showApps() {
        appsRow.removeAllViews()
        val entries = Apps.allowed(this, apps)
        appsRow.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(context).apply {
                addView(Ui.text(context, getString(R.string.apps), 18f), LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(Ui.text(context, resources.getQuantityString(R.plurals.focus_apps, entries.size, entries.size), 15f,
                    if (entries.isEmpty()) Ui.ACCENT else Ui.MUTED))
            })
            if (entries.isNotEmpty()) addView(LinearLayout(context).apply {
                setPadding(0, dp(8), 0, 0)
                Icons.get(context, entries.take(MAX_ICONS)).forEach { icon ->
                    addView(ImageView(context).apply {
                        setImageDrawable(icon)
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(8) })
                }
                if (entries.size > MAX_ICONS) addView(Ui.text(context, "+${entries.size - MAX_ICONS}", 14f, Ui.MUTED).apply {
                    gravity = Gravity.CENTER_VERTICAL
                }, LinearLayout.LayoutParams(WRAP, MATCH))
            })
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        appsRow.addView(chevron())
    }

    /** Default or custom, and a thumbnail of the background. */
    private fun showLook() {
        lookRow.removeAllViews()
        lookRow.addView(Ui.text(this, getString(R.string.appearance), 18f), LinearLayout.LayoutParams(0, WRAP, 1f))
        lookRow.addView(Ui.text(this, getString(if (look.isEmpty()) R.string.look_default else R.string.look_custom), 15f, Ui.MUTED))
        lookRow.addView(WallpaperSwatch.thumb(this, FocusLook(prefs, look).wallpaper).apply {
            background = Ui.rounded(context, Ui.BG, 8)
            clipToOutline = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(26), dp(40)).apply { marginStart = dp(12) })
        lookRow.addView(chevron())
    }

    // ---------- Scheduled times ----------

    private fun showSchedules() {
        scheduleBox.removeAllViews()
        if (schedules.isEmpty()) scheduleBox.addView(Ui.text(this, getString(R.string.focus_schedule_hint), 15f, Ui.MUTED).apply {
            setPadding(dp(4), 0, dp(4), dp(2))
        })
        for (s in schedules) {
            val others = Focus.overlaps(prefs, id, s).map { it.first.name }.distinct()
            scheduleBox.addView(row { editSchedule(s) }.apply {
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(Ui.text(context, s.timeText(context), 18f, bold = true))
                    addView(Ui.text(context, s.dayText(context), 15f, Ui.MUTED))
                    if (others.isNotEmpty())
                        addView(Ui.text(context, getString(R.string.focus_overlap_row, others.joinToString(", ")), 14f, Ui.DANGER))
                }, LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(chevron())
            }, rowParams(8))
        }
        scheduleBox.addView(Ui.button(this, "+  " + getString(R.string.focus_schedule_add)) { editSchedule(null) }.apply {
            setTextColor(Ui.onColor(Ui.TILE))
            gravity = Gravity.CENTER
        })
    }

    /** [old] null = a new one. [draft]: goes back to what was being edited, after the overlap warning. */
    private fun editSchedule(old: FocusSchedule?, draft: FocusSchedule? = old) {
        if (dialog?.isShowing == true) return
        dialog = FocusScheduleDialog(this, draft,
            onSave = { s ->
                val overlaps = Focus.overlaps(prefs, id, s)
                if (overlaps.isEmpty()) replaceSchedule(old, s) else warnOverlap(old, s, overlaps)
            },
            onDelete = if (old == null) null else { -> replaceSchedule(old, null) },
        ).also { it.show() }
    }

    private fun replaceSchedule(old: FocusSchedule?, new: FocusSchedule?) {
        schedules = when {
            old == null -> schedules + listOfNotNull(new)
            else -> schedules.mapNotNull { if (it.id == old.id) new else it }
        }
        showSchedules()
    }

    /** Another list has the same time: says which one will be used. */
    private fun warnOverlap(old: FocusSchedule?, s: FocusSchedule, overlaps: List<Pair<FocusList, FocusSchedule>>) {
        val text = overlaps.joinToString("\n\n") { (list, other) ->
            val winner = if (other.createdAt > s.createdAt) list.name else nameOrDefault()
            getString(R.string.focus_overlap_body, list.name, other.text(this), winner)
        }
        dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.focus_overlap_title))
            .setMessage(text)
            .setPositiveButton(getString(R.string.focus_overlap_keep)) { _, _ -> replaceSchedule(old, s) }
            .setNegativeButton(getString(R.string.focus_overlap_change)) { d, _ ->
                d.dismiss()
                dialog = null
                editSchedule(old, s)
            }
            .show()
    }

    // ---------- Saving ----------

    /** [leaving]: called by Back, which closes the screen without saving if the PIN isn't entered. */
    private fun save(leaving: Boolean = false) {
        if (apps.isEmpty()) {
            Toast.makeText(this, getString(R.string.choose_one_app), Toast.LENGTH_SHORT).show()
            return
        }
        val old = saved
        if (current() == old) { finish(); return }
        // A scheduled start can't ask for the access, so it's asked now. (With full lock the system screen can't open.)
        if (schedules.isNotEmpty() && dndSwitch.isChecked && !Dnd.hasAccess(this) && !Kiosk.isActive(this)) {
            dialog = Dnd.askAccess(this, nameOrDefault(), onOpen = {
                val open = {
                    pendingSave = { save(leaving) } // still without access: asks again
                    Dnd.openAccessScreen(this, prefs)
                }
                if (prefs.pinLocked) withPin(false, open) else open()
            }, onWithout = {
                dndSwitch.isChecked = false
                save(leaving)
            })
            return
        }
        // During a scheduled session, any change. Otherwise only what may open something new counts: apps being added, or a time added or changed (it
        // starts without asking) in a list with apps from outside simple mode.
        val opensMore = Focus.needsPin(prefs, apps - old?.apps.orEmpty().toSet()) ||
            (schedules - old?.schedules.orEmpty().toSet()).isNotEmpty() && Focus.needsPin(prefs, apps)
        val action = {
            finish()
            Focus.save(this, prefs, current().copy(name = nameOrDefault()))
        }
        if (opensMore) withPin(leaving, action) else action()
    }

    private fun withPin(leaving: Boolean, action: () -> Unit) {
        if (pinOk) { action(); return }
        pendingPin = action
        @Suppress("DEPRECATION")
        startActivityForResult(PinActivity.verify(this), if (leaving) REQ_PIN_LEAVING else REQ_PIN)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_APPS -> data?.getStringArrayListExtra(AppPickerActivity.EXTRA_APPS)?.let { apps = it; showApps() }
            REQ_LOOK -> data?.getStringExtra(AppearanceActivity.EXTRA_LIST)?.let {
                val list = Focus.unpack(it)
                look = list.look
                apps = list.apps // same apps, maybe in another order
                showLook()
                showApps()
            }
            REQ_PIN, REQ_PIN_LEAVING -> {
                val action = pendingPin
                pendingPin = null
                if (resultCode == RESULT_OK && action != null) {
                    pinOk = true
                    // After onResume, which comes right after this: it undoes what [Kiosk.openOutside] allows.
                    scheduleBox.post(action)
                } else if (requestCode == REQ_PIN_LEAVING) finish()
            }
        }
    }

    private fun confirmDelete() {
        val list = saved ?: return
        dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.focus_delete_q, list.name))
            .setPositiveButton(getString(R.string.delete)) { _, _ ->
                val action = {
                    finish()
                    Focus.delete(this, prefs, list.id)
                }
                if (Focus.scheduled(prefs)) withPin(false, action) else action()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    /** Back saves, except a list without apps, which is left as it was. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = if (apps.isEmpty()) finish() else save(leaving = true)

    companion object {
        /** Id of the list to edit; with an id that doesn't exist, creates that list. */
        const val EXTRA_ID = "focus_list"
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val MAX_NAME = 40
        private const val MAX_ICONS = 6
        private const val REQ_PIN = 1
        private const val REQ_PIN_LEAVING = 2
        private const val REQ_LOOK = 3
        private const val REQ_APPS = 4
        private const val STATE_LIST = "list"
    }
}
