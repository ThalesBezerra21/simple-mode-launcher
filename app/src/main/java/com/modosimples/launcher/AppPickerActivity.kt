package com.modosimples.launcher

import android.app.Activity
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

/** Lista de todos os apps com caixas de seleção. A ordem de seleção define a ordem na tela. */
class AppPickerActivity : ThemedActivity() {

    private lateinit var prefs: Prefs
    private lateinit var selected: LinkedHashSet<String>
    private lateinit var counter: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        selected = LinkedHashSet(prefs.allowedApps)
        val apps = Apps.launchable(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG)
        }
        root.padForSystemBars(dp(16), dp(16), dp(16), dp(16))
        root.addView(Ui.text(this, getString(R.string.picker_title), 26f, bold = true))
        counter = Ui.text(this, "", 15f, Ui.MUTED).apply { setPadding(0, dp(4), 0, dp(8)) }
        root.addView(counter)
        updateCounter()

        // Barra de pesquisa
        val search = EditText(this).apply {
            hint = getString(R.string.search_app)
            setHintTextColor(Ui.MUTED)
            setTextColor(Ui.TEXT)
            textSize = 18f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = Ui.rounded(this@AppPickerActivity, Ui.TILE, 14)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setCompoundDrawablesRelativeWithIntrinsicBounds(android.R.drawable.ic_menu_search, 0, 0, 0)
            compoundDrawablePadding = dp(10)
            contentDescription = getString(R.string.search_app)
        }
        root.addView(search, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) })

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
        setContentView(root)
    }

    private fun updateCounter() {
        counter.text = resources.getQuantityString(R.plurals.picker_counter, selected.size, selected.size)
    }

    private fun save() {
        prefs.allowedApps = selected.toList()
        finish()
    }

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
            (row.getChildAt(0) as ImageView).setImageDrawable(icons.getOrPut(app.key) { app.icon(this@AppPickerActivity) })
            (row.getChildAt(1) as TextView).text = if (app.isWork) "${app.label}  ·  ${getString(R.string.work)}" else app.label
            (row.getChildAt(2) as CheckBox).isChecked = app.key in selected
            return row
        }
    }
}
