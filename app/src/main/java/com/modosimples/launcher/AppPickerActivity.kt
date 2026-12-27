package com.modosimples.launcher

import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.text.Editable
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.modosimples.launcher.Ui.dp
import com.modosimples.launcher.Ui.padForSystemBars

/**
 * List of all apps with checkboxes. The selection order sets the order on the screen.
 * Chooses the simple mode apps or, with [EXTRA_APPS], starts from those apps and returns the
 * chosen ones in the result, without saving (the apps of a focus list, see [FocusListActivity]).
 */
class AppPickerActivity : ThemedActivity() {

    private lateinit var prefs: Prefs
    private lateinit var selected: LinkedHashSet<String>
    private lateinit var counter: TextView

    /** Apps received to choose from; null = simple mode apps. */
    private var given: List<String>? = null
    private var openedUnlocked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        openedUnlocked = prefs.unlocked
        given = intent.getStringArrayListExtra(EXTRA_APPS)
        // The screen was rebuilt (theme, rotation...): keeps the choice.
        selected = LinkedHashSet(savedInstanceState?.getStringArrayList(EXTRA_APPS) ?: given ?: prefs.allowedApps)
        val apps = Apps.launchable(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG)
        }
        root.padForSystemBars(dp(16), dp(16), dp(16), dp(16))
        root.addView(Ui.text(this, getString(if (given == null) R.string.picker_title else R.string.apps), 26f, bold = true))
        counter = Ui.text(this, "", 15f, Ui.MUTED).apply { setPadding(0, dp(4), 0, dp(8)) }
        root.addView(counter)
        updateCounter()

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
        root.addView(Ui.button(this, getString(if (given == null) R.string.save else R.string.done), Ui.ACCENT) { save() }
            .apply { gravity = Gravity.CENTER })
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        // The screen turned off and simple mode came back: from now on choosing its apps needs the PIN.
        // A focus list checks the PIN when it's saved.
        if (given == null && openedUnlocked && !prefs.unlocked) finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(EXTRA_APPS, ArrayList(selected))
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
            if (given == null) R.plurals.picker_counter else R.plurals.focus_apps, selected.size, selected.size)
    }

    private fun save() {
        if (given == null) prefs.allowedApps = selected.toList()
        else setResult(RESULT_OK, Intent().putStringArrayListExtra(EXTRA_APPS, ArrayList(selected)))
        finish()
    }

    /** Back keeps the choice too. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = save()

    private inner class Adapter(private val all: List<AppEntry>) : BaseAdapter() {
        private val icons = HashMap<String, Drawable>()
        private val keys = all.associate { it.key to Apps.normalize(it.label + if (it.isWork) " " + getString(R.string.work) else "") }
        private var apps = all

        fun filter(query: String) {
            val q = Apps.normalize(query.trim())
            apps = if (q.isEmpty()) all else all.filter { keys[it.key]!!.contains(q) }
            notifyDataSetChanged()
        }

        /** The icon, or an empty space until it's read. */
        private fun showIcon(view: ImageView, app: AppEntry) {
            view.tag = app.key
            val icon = icons[app.key] ?: Icons.getOrLater(this@AppPickerActivity, app) { late ->
                icons[app.key] = late
                if (view.tag == app.key) view.setImageDrawable(late) // the row may show another app by now
            }?.also { icons[app.key] = it }
            view.setImageDrawable(icon)
        }

        private var lastPosition = 0

        /** Starts reading the icons of the next rows, in the direction of the scroll. */
        private fun prefetchFrom(position: Int) {
            val next = if (position >= lastPosition) position + 1..position + ROWS_AHEAD else position - ROWS_AHEAD until position
            lastPosition = position
            val missing = next.mapNotNull { apps.getOrNull(it) }.filter { it.key !in icons }
            if (missing.isNotEmpty()) Icons.prefetch(this@AppPickerActivity, missing)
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
            showIcon(row.getChildAt(0) as ImageView, app)
            prefetchFrom(position)
            (row.getChildAt(1) as TextView).text = if (app.isWork) "${app.label}  ·  ${getString(R.string.work)}" else app.label
            (row.getChildAt(2) as CheckBox).isChecked = app.key in selected
            return row
        }
    }

    companion object {
        /** Keys of the apps to start from, and of the chosen ones in the result. */
        const val EXTRA_APPS = "apps"
        /** About one screen of rows. */
        private const val ROWS_AHEAD = 10
    }
}
