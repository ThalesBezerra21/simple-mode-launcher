package com.modosimples.launcher

import android.app.AlertDialog
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import com.modosimples.launcher.Ui.dp
import com.modosimples.launcher.Ui.padForSystemBars
import kotlin.concurrent.thread

/**
 * List of all apps with checkboxes. The selection order sets the order on the screen.
 * Chooses the simple mode apps or, with [EXTRA_FOCUS_LIST], the name, background and
 * apps of a focus list.
 */
class AppPickerActivity : ThemedActivity() {

    private lateinit var prefs: Prefs
    private lateinit var selected: LinkedHashSet<String>
    private lateinit var counter: TextView

    /** Id of the focus list being edited (a new one if it doesn't exist yet); null = simple mode apps. */
    private var focusId: String? = null
    private var focusList: FocusList? = null
    private var nameField: EditText? = null
    private var openedUnlocked = false
    /** Background of the focus list (null = default). */
    private var wallpaper: String? = null
    private var wallpaperRow: LinearLayout? = null
    private var wallpaperPopup: Dialog? = null
    /** List to save after the PIN. */
    private var pendingList: FocusList? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        openedUnlocked = prefs.unlocked
        focusId = intent.getStringExtra(EXTRA_FOCUS_LIST)
        focusList = Focus.find(prefs, focusId)
        selected = LinkedHashSet(if (focusId == null) prefs.allowedApps else focusList?.apps.orEmpty())
        wallpaper = focusList?.wallpaper
        // Choosing a photo leaves to another app, which may rebuild this screen: keeps what wasn't saved yet.
        savedInstanceState?.let {
            selected = LinkedHashSet(it.getStringArrayList(STATE_APPS).orEmpty())
            wallpaper = it.getString(STATE_WALLPAPER)
        }
        val apps = Apps.launchable(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG)
        }
        root.padForSystemBars(dp(16), dp(16), dp(16), dp(16))
        root.addView(Ui.text(this, getString(when {
            focusId == null -> R.string.picker_title
            focusList == null -> R.string.focus_new_list
            else -> R.string.focus_edit_list
        }), 26f, bold = true))
        counter = Ui.text(this, "", 15f, Ui.MUTED).apply { setPadding(0, dp(4), 0, dp(8)) }
        root.addView(counter)
        updateCounter()

        if (focusId != null) {
            nameField = field(R.string.focus_list_name).apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                imeOptions = EditorInfo.IME_ACTION_DONE
                filters = arrayOf(InputFilter.LengthFilter(MAX_NAME))
                setText(savedInstanceState?.getString(STATE_NAME) ?: focusList?.name.orEmpty())
            }
            root.addView(nameField, fieldParams())
            wallpaperRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = Ui.rounded(context, Ui.TILE, 14)
                setPadding(dp(16), dp(8), dp(12), dp(8))
                setOnClickListener { chooseWallpaper() }
            }
            root.addView(wallpaperRow, fieldParams())
            showWallpaper()
        }

        // Search bar
        val search = field(R.string.search_app).apply {
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setCompoundDrawablesRelativeWithIntrinsicBounds(android.R.drawable.ic_menu_search, 0, 0, 0)
            compoundDrawablePadding = dp(10)
        }
        root.addView(search, fieldParams())

        val adapter = Adapter(apps)
        val list = ListView(this).apply {
            divider = null
            this.adapter = adapter
            emptyView = null
            setOnItemClickListener { _, view, pos, _ ->
                val pkg = adapter.getItem(pos).key
                if (!selected.remove(pkg)) selected.add(pkg)
                (view as LinearLayout).findViewWithTag<CheckBox>("check").isChecked = pkg in selected
                updateCounter()
            }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                adapter.filter(s?.toString().orEmpty())
                list.setSelection(0)
            }
        })
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(Ui.button(this, getString(R.string.save), Ui.ACCENT) { save() }.apply { gravity = Gravity.CENTER })
        if (focusList != null) root.addView(
            Ui.button(this, getString(R.string.delete), Theme.current.dangerSurface) { confirmDelete() }
                .apply { gravity = Gravity.CENTER })
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        Kiosk.clearExternal(this, prefs) // back from the photo picker
        // The screen turned off and simple mode came back: from now on choosing its apps needs the PIN.
        // A focus list checks the PIN when saving.
        if (focusId == null && openedUnlocked && !prefs.unlocked) finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(STATE_APPS, ArrayList(selected))
        outState.putString(STATE_WALLPAPER, wallpaper)
        outState.putString(STATE_NAME, nameField?.text?.toString())
    }

    override fun onDestroy() {
        wallpaperPopup?.dismiss()
        // Photos replaced, or chosen and not saved.
        if (isFinishing && focusId != null) Look.cleanFocusPhotos(this, prefs)
        super.onDestroy()
    }

    // ---------- Background of the focus list ----------

    private fun wallpaperName(choice: String?): String = when {
        choice == null -> getString(R.string.wallpaper_default)
        Look.isPhoto(choice) -> getString(R.string.your_photo)
        else -> getString(Look.PRESETS[choice.removePrefix("preset:").toInt()].name)
    }

    /** Row with the current background: title, name and thumbnail. */
    private fun showWallpaper() {
        val row = wallpaperRow ?: return
        row.removeAllViews()
        row.addView(Ui.text(this, getString(R.string.background), 18f),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(Ui.text(this, wallpaperName(wallpaper), 15f, Ui.MUTED))
        row.addView(WallpaperSwatch.thumb(this, wallpaper ?: prefs.wallpaper).apply {
            background = Ui.rounded(context, Ui.BG, 8)
            clipToOutline = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(28), dp(44)).apply { marginStart = dp(12) })
    }

    private fun chooseWallpaper() {
        if (wallpaperPopup?.isShowing == true) return
        val dialog = Dialog(this)
        val box = Ui.popupBox(this)
        box.addView(Ui.text(this, getString(R.string.background), 23f, bold = true).apply { setPadding(dp(4), 0, dp(4), dp(12)) })
        val swatches = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun add(choice: String?) = swatches.addView(
            WallpaperSwatch(this, wallpaperName(choice), WallpaperSwatch.thumb(this, choice ?: prefs.wallpaper)).apply {
                mark(choice == wallpaper)
                setOnClickListener {
                    wallpaper = choice
                    showWallpaper()
                    dialog.dismiss()
                }
            })
        add(null)
        wallpaper?.takeIf { Look.isPhoto(it) }?.let { add(it) }
        swatches.addView(WallpaperSwatch(this, getString(R.string.choose_photo), WallpaperSwatch.plus(this)).apply {
            setOnClickListener { dialog.dismiss(); pickPhoto() }
        })
        Look.PRESETS.indices.forEach { add("preset:$it") }
        box.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(swatches)
        })
        box.addView(Ui.button(this, getString(R.string.cancel), Color.TRANSPARENT) { dialog.dismiss() }
            .apply { gravity = Gravity.CENTER })
        wallpaperPopup = dialog
        Ui.showPopup(dialog, box)
    }

    private fun pickPhoto() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
        // With full lock, allows the image picker only while it's open.
        Kiosk.allowExternal(this, prefs, intent)
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_PHOTO)
        } catch (_: Exception) {
            Kiosk.clearExternal(this, prefs)
            Toast.makeText(this, getString(R.string.could_not_open_gallery), Toast.LENGTH_LONG).show()
        }
    }

    private fun usePhoto(uri: Uri) {
        Toast.makeText(this, getString(R.string.applying_photo), Toast.LENGTH_SHORT).show()
        val app = applicationContext
        thread {
            val choice = Look.saveFocusPhoto(app, uri)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (choice != null) { wallpaper = choice; showWallpaper() }
                else Toast.makeText(this, getString(R.string.could_not_use_image), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun field(label: Int) = EditText(this).apply {
        hint = getString(label)
        contentDescription = getString(label)
        setHintTextColor(Ui.MUTED)
        setTextColor(Ui.TEXT)
        textSize = 18f
        isSingleLine = true
        background = Ui.rounded(this@AppPickerActivity, Ui.TILE, 14)
        setPadding(dp(16), dp(14), dp(16), dp(14))
    }

    private fun fieldParams() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(8) }

    private fun updateCounter() {
        counter.text = resources.getQuantityString(
            if (focusId == null) R.plurals.picker_counter else R.plurals.focus_apps, selected.size, selected.size)
    }

    /** [leaving]: called by Back, which closes the screen without saving if the PIN isn't entered. */
    private fun save(leaving: Boolean = false) {
        val id = focusId
        if (id == null) {
            prefs.allowedApps = selected.toList()
        } else {
            if (selected.isEmpty()) {
                Toast.makeText(this, getString(R.string.choose_one_app), Toast.LENGTH_SHORT).show()
                return
            }
            val name = nameField?.text?.toString()?.trim().orEmpty().ifEmpty { getString(R.string.focus_mode) }
            val list = FocusList(id, name, selected.toList(), wallpaper)
            // Only the apps being added count: renaming or removing apps doesn't open anything new.
            if (Focus.needsPin(prefs, selected - focusList?.apps.orEmpty().toSet())) {
                pendingList = list
                @Suppress("DEPRECATION")
                startActivityForResult(PinActivity.verify(this), if (leaving) REQ_PIN_LEAVING else REQ_PIN)
                return
            }
            Focus.save(prefs, list)
        }
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PHOTO) {
            if (resultCode == RESULT_OK) data?.data?.let { usePhoto(it) }
            return
        }
        if (requestCode != REQ_PIN && requestCode != REQ_PIN_LEAVING) return
        val list = pendingList
        pendingList = null
        if (resultCode == RESULT_OK && list != null) {
            Focus.save(prefs, list)
            finish()
        } else if (requestCode == REQ_PIN_LEAVING) finish()
    }

    private fun confirmDelete() {
        val list = focusList ?: return
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.focus_delete_q, list.name))
            .setPositiveButton(getString(R.string.delete)) { _, _ ->
                Focus.delete(prefs, list.id)
                finish()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    /** Back saves, except a focus list without apps, which is left as it was. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = if (focusId != null && selected.isEmpty()) finish() else save(leaving = true)

    private inner class Adapter(private val all: List<AppEntry>) : BaseAdapter() {
        private val icons = HashMap<String, Drawable>()
        private val keys = all.associate { it.key to Apps.normalize(it.label + if (it.isWork) " " + getString(R.string.work) else "") }
        private var apps = all

        fun filter(query: String) {
            val q = Apps.normalize(query.trim())
            apps = if (q.isEmpty()) all else all.filter { keys[it.key]!!.contains(q) }
            notifyDataSetChanged()
        }

        override fun getCount() = apps.size
        override fun getItem(position: Int) = apps[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val ctx = this@AppPickerActivity
            val row = (convertView as? LinearLayout) ?: LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(10), dp(4), dp(10))
                addView(ImageView(ctx), LinearLayout.LayoutParams(dp(44), dp(44)))
                addView(Ui.text(ctx, "", 18f).apply { setPadding(dp(16), 0, dp(8), 0) },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(CheckBox(ctx).apply {
                    tag = "check"; isClickable = false; isFocusable = false
                    Theme.tint(this)
                })
            }
            val app = apps[position]
            (row.getChildAt(0) as ImageView).setImageDrawable(icons.getOrPut(app.key) { Icons.get(ctx, listOf(app)).first() })
            (row.getChildAt(1) as TextView).text = if (app.isWork) "${app.label}  ·  ${getString(R.string.work)}" else app.label
            (row.getChildAt(2) as CheckBox).isChecked = app.key in selected
            return row
        }
    }

    companion object {
        /** Id of the focus list to edit; with an id that doesn't exist, creates that list. */
        const val EXTRA_FOCUS_LIST = "focus_list"
        private const val MAX_NAME = 40
        private const val REQ_PIN = 1
        private const val REQ_PIN_LEAVING = 2
        private const val REQ_PHOTO = 3
        private const val STATE_APPS = "apps"
        private const val STATE_NAME = "name"
        private const val STATE_WALLPAPER = "wallpaper"
    }
}
