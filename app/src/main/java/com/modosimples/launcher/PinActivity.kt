package com.modosimples.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.modosimples.launcher.Ui.dp
import com.modosimples.launcher.Ui.padForSystemBars

/** Teclado numérico para criar ou verificar o PIN. */
class PinActivity : ThemedActivity() {

    private lateinit var prefs: Prefs
    private lateinit var title: TextView
    private lateinit var dots: TextView
    private lateinit var message: TextView
    private val entered = StringBuilder()
    private var firstPin: String? = null
    private var mode = MODE_VERIFY

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        mode = intent.getIntExtra(EXTRA_MODE, MODE_VERIFY)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Ui.BG)
        }
        root.padForSystemBars(dp(24), dp(32), dp(24), dp(24))
        title = Ui.text(this, getString(if (mode == MODE_CREATE) R.string.pin_create else R.string.pin_enter), 26f, bold = true)
        dots = Ui.text(this, "", 34f).apply { setPadding(0, dp(24), 0, dp(8)); minHeight = dp(64) }
        message = Ui.text(this, "", 16f, Ui.MUTED).apply { gravity = Gravity.CENTER; minHeight = dp(48) }
        if (mode == MODE_CREATE) message.text = getString(R.string.pin_create_hint)
        root.addView(title); root.addView(dots); root.addView(message)

        val pad = GridLayout(this).apply { columnCount = 3 }
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "OK")
        for (k in keys) {
            pad.addView(Button(this).apply {
                text = k
                val keyBg = if (k == "OK") Ui.ACCENT else Ui.TILE
                setTextColor(Ui.onColor(keyBg))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
                background = Ui.rounded(this@PinActivity, keyBg, 40)
                stateListAnimator = null
                contentDescription = if (k == "⌫") getString(R.string.delete) else k
                setOnClickListener { onKey(k) }
                layoutParams = GridLayout.LayoutParams().apply {
                    width = dp(84); height = dp(84)
                    setMargins(dp(10), dp(10), dp(10), dp(10))
                }
            })
        }
        root.addView(pad, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(16) })

        root.addView(Ui.button(this, getString(R.string.cancel), Ui.BG) { cancel() }.apply { gravity = Gravity.CENTER })

        setContentView(root)
    }

    private fun onKey(k: String) {
        when (k) {
            "⌫" -> if (entered.isNotEmpty()) entered.deleteCharAt(entered.length - 1)
            "OK" -> submit()
            else -> if (entered.length < 8) entered.append(k)
        }
        dots.text = "●".repeat(entered.length)
    }

    private fun submit() {
        message.setTextColor(Ui.MUTED)
        val pin = entered.toString()
        entered.clear()
        if (mode == MODE_VERIFY) verify(pin) else create(pin)
    }

    private fun verify(pin: String) {
        val wait = prefs.lockoutRemainingMs()
        if (wait > 0) {
            message.text = getString(R.string.pin_too_many, (wait + 999) / 1000)
            return
        }
        if (prefs.checkPin(pin)) {
            prefs.resetFailures()
            setResult(RESULT_OK)
            finish()
        } else {
            prefs.registerFailure()
            message.setTextColor(Ui.DANGER)
            message.text = getString(R.string.pin_wrong)
        }
    }

    private fun create(pin: String) {
        if (pin.length < 4) {
            message.text = getString(R.string.pin_too_short)
            return
        }
        val first = firstPin
        if (first == null) {
            firstPin = pin
            title.text = getString(R.string.pin_confirm)
            message.text = getString(R.string.pin_confirm_hint)
        } else if (first == pin) {
            prefs.setPin(pin)
            prefs.resetFailures()
            setResult(RESULT_OK)
            finish()
        } else {
            firstPin = null
            title.text = getString(R.string.pin_create)
            message.text = getString(R.string.pin_mismatch)
        }
    }

    private fun cancel() {
        setResult(RESULT_CANCELED)
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = cancel()

    companion object {
        private const val EXTRA_MODE = "mode"
        private const val MODE_VERIFY = 0
        private const val MODE_CREATE = 1
        fun verify(ctx: Context) = Intent(ctx, PinActivity::class.java).putExtra(EXTRA_MODE, MODE_VERIFY)
        fun create(ctx: Context) = Intent(ctx, PinActivity::class.java).putExtra(EXTRA_MODE, MODE_CREATE)
    }
}
