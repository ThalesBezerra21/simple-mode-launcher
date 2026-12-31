package com.modosimples.launcher

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.format.Formatter
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.modosimples.launcher.Ui.dp
import com.modosimples.launcher.Ui.padForSystemBars

/**
 * New version: the summary of what changed (from the release notes) and the button to download and install.
 * Opened by the notice at the top of the settings. In simple mode, installing asks for the PIN.
 */
class UpdateActivity : ThemedActivity() {

    private lateinit var prefs: Prefs
    private lateinit var button: Button
    private lateinit var status: TextView
    private var release: Updates.Release? = null
    private var pinOk = false
    private val listener: () -> Unit = { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        pinOk = intent.getBooleanExtra(EXTRA_PIN_OK, false)
        val rel = Updates.available(this) ?: run { finish(); return }
        release = rel

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.padForSystemBars(dp(20), dp(20), dp(20), dp(32))
        content.addView(Ui.text(this, getString(R.string.update_title), 30f, bold = true))
        content.addView(Ui.text(this,
            getString(R.string.update_versions, Updates.installedVersion(this), rel.version),
            16f, Ui.MUTED).apply { setPadding(0, dp(6), 0, dp(20)) })

        val notes = Updates.summaryFor(rel, Updates.installedVersion(this)).ifBlank { getString(R.string.update_no_notes) }
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(this@UpdateActivity, Ui.TILE, 20)
            setPadding(dp(20), dp(18), dp(20), dp(20))
            addView(Ui.text(context, getString(R.string.update_whats_new).uppercase(), 12f, Ui.MUTED, bold = true)
                .apply { setPadding(0, 0, 0, dp(10)) })
            addView(Ui.text(context, notes, 18f).apply { setLineSpacing(dp(4).toFloat(), 1f) })
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        button = Ui.button(this, "", Ui.ACCENT) { onButton() }.apply {
            gravity = Gravity.CENTER
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(24)
        }
        content.addView(button)
        status = Ui.text(this, "", 15f, Ui.MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(12), dp(4), 0)
        }
        content.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        content.addView(Ui.button(this, getString(R.string.update_later)) { finish() }.apply { gravity = Gravity.CENTER })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            addView(content)
        })
    }

    override fun onResume() {
        super.onResume()
        Kiosk.clearExternal(this, prefs)
        Updates.addListener(listener)
        render()
    }

    override fun onPause() {
        Updates.removeListener(listener)
        super.onPause()
    }

    private val locked get() = prefs.pinLocked

    private fun render() {
        val rel = release ?: return
        when (val s = Updates.state) {
            is Updates.State.Downloading -> {
                val pct = if (s.total > 0) (s.done * 100 / s.total).toInt() else 0
                button.text = getString(R.string.cancel)
                status.text = getString(R.string.update_downloading, pct)
                status.setTextColor(Ui.MUTED)
            }
            Updates.State.Installing -> {
                // Android may never answer (its confirmation was closed, say): there must be a way out.
                button.text = getString(R.string.cancel)
                status.text = getString(R.string.update_installing)
                status.setTextColor(Ui.MUTED)
            }
            else -> {
                val size = if (rel.apkBytes > 0) Formatter.formatShortFileSize(this, rel.apkBytes) else null
                button.text = if (size != null) getString(R.string.update_download_size, size) else getString(R.string.update_download)
                if (locked && !pinOk) Ui.markLocked(button) else button.setCompoundDrawablesRelative(null, null, null, null)
                val failure = (s as? Updates.State.Failed)?.why
                status.text = when (failure) {
                    Updates.Failure.NETWORK -> getString(R.string.update_failed_network)
                    Updates.Failure.FILE -> getString(R.string.update_failed_file)
                    Updates.Failure.INSTALL -> getString(R.string.update_failed_install)
                    null -> ""
                }
                status.setTextColor(if (failure != null) Ui.DANGER else Ui.MUTED)
            }
        }
        if (Updates.state !is Updates.State.Idle && Updates.state !is Updates.State.Failed) {
            button.setCompoundDrawablesRelative(null, null, null, null)
        }
    }

    private fun onButton() {
        when (Updates.state) {
            is Updates.State.Downloading, Updates.State.Installing -> Updates.cancel(this)
            else -> protectedAction { start() }
        }
    }

    private fun start() {
        val rel = release ?: return
        // Without Device Owner Android only installs if this app may install apps (user permission).
        if (!Kiosk.isOwner(this) && !packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.update_title))
                .setMessage(getString(R.string.update_allow_install))
                .setNegativeButton(getString(R.string.cancel), null)
                .setPositiveButton(getString(R.string.update_open_settings)) { _, _ -> openInstallPermission() }
                .show()
            return
        }
        Updates.downloadAndInstall(this, rel)
    }

    private fun openInstallPermission() {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
        // The protection (Guard) allows this system screen until coming back here.
        if (prefs.restricted) Kiosk.allowExternal(this, prefs, intent)
        try {
            startActivity(intent)
        } catch (_: Exception) {
            Kiosk.clearExternal(this, prefs)
            Toast.makeText(this, getString(R.string.could_not_open), Toast.LENGTH_SHORT).show()
        }
    }

    private var pendingAction: (() -> Unit)? = null

    /** In simple mode it asks for the PIN first (once per visit). */
    private fun protectedAction(action: () -> Unit) {
        if (!locked || pinOk) {
            action()
        } else {
            pendingAction = action
            @Suppress("DEPRECATION")
            startActivityForResult(PinActivity.verify(this), REQ_PIN)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PIN) return
        val action = pendingAction
        pendingAction = null
        if (resultCode == RESULT_OK) {
            pinOk = true
            render()
            action?.invoke()
        }
    }

    companion object {
        /** The PIN was already entered in the settings: doesn't ask again. */
        const val EXTRA_PIN_OK = "pin_ok"
        private const val REQ_PIN = 1
    }
}
