package com.modosimples.launcher

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.modosimples.launcher.Ui.dp
import com.modosimples.launcher.Ui.padForSystemBars

/**
 * Changes the order of the simple screen apps with ▲ / ▼ buttons. With [EXTRA_APPS], orders those
 * apps instead and returns them in the result, without saving.
 */
class OrderActivity : ThemedActivity() {

    private lateinit var prefs: Prefs
    private lateinit var list: LinearLayout
    private var apps = mutableListOf<AppEntry>()
    private var lastMoved: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        apps = Apps.allowed(this, given ?: prefs.allowedApps).toMutableList()

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.padForSystemBars(dp(20), dp(20), dp(20), dp(32))
        content.addView(Ui.text(this, getString(R.string.app_order), 30f, bold = true))
        content.addView(Ui.text(this,
            if (apps.isEmpty()) getString(R.string.no_apps_yet)
            else getString(R.string.order_hint),
            16f, Ui.MUTED).apply { setPadding(0, dp(6), 0, dp(12)) })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(list)
        content.addView(Ui.button(this, getString(R.string.done), Ui.ACCENT) { finish() }.apply { gravity = Gravity.CENTER })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            addView(content)
        })
        render()
    }

    private val given: List<String>? get() = intent.getStringArrayListExtra(EXTRA_APPS)
    private fun keys() = apps.mapTo(ArrayList()) { it.key }

    override fun finish() {
        given?.let { setResult(RESULT_OK, Intent().putExtra(EXTRA_APPS, ArrayList(it))) }
        super.finish()
    }

    private fun move(from: Int, to: Int) {
        if (to !in apps.indices) return
        val app = apps.removeAt(from)
        apps.add(to, app)
        lastMoved = app.key
        if (given == null) prefs.allowedApps = keys() else intent.putExtra(EXTRA_APPS, keys())
        render()
    }

    private fun render() {
        list.removeAllViews()
        // Kept in the process after the first read: moving an app doesn't read the icons again.
        val icons = Icons.get(this, apps)
        apps.forEachIndexed { i, app ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(10), dp(10), dp(10))
                background = Ui.rounded(this@OrderActivity,
                    if (app.key == lastMoved) palette.accentSoft else Ui.TILE, 18)
            }
            row.addView(Ui.text(this, "${i + 1}", 18f, Ui.MUTED, bold = true).apply {
                minWidth = dp(28)
            })
            row.addView(ImageView(this).apply { setImageDrawable(icons[i]) },
                LinearLayout.LayoutParams(dp(44), dp(44)))
            row.addView(Ui.text(this, if (app.isWork) "${app.label} · ${getString(R.string.work)}" else app.label, 19f).apply { setPadding(dp(14), 0, dp(8), 0) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(arrow("▲", getString(R.string.move_up, app.label), i > 0) { move(i, i - 1) })
            row.addView(arrow("▼", getString(R.string.move_down, app.label), i < apps.lastIndex) { move(i, i + 1) })
            list.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) })
        }
    }

    private fun arrow(symbol: String, desc: String, enabled: Boolean, onClick: () -> Unit) =
        Button(this).apply {
            text = symbol
            textSize = 18f
            setTextColor(Ui.TEXT)
            contentDescription = desc
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.25f
            background = Ui.rounded(this@OrderActivity, Palette.blend(Ui.TILE, Ui.TEXT, 0.18f), 14)
            stateListAnimator = null
            setPadding(0, 0, 0, 0)
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52)).apply { marginStart = dp(8) }
        }

    companion object {
        const val EXTRA_APPS = "apps"
    }
}
