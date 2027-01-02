package com.modosimples.launcher

import android.content.Intent

/**
 * Base of the screens that ask for the PIN once per visit: after it's entered, the other protected
 * actions of the same screen run right away. The request code [REQ_PIN] belongs to this class.
 */
abstract class PinOnceActivity : ThemedActivity() {

    /** PIN already entered during this visit. */
    protected var pinOk = false
    private var pendingAction: (() -> Unit)? = null

    /** A protected action would ask for the PIN now. */
    protected val asksPin: Boolean get() = !pinOk && Prefs(this).pinLocked

    /** The PIN was just entered; the action that asked for it runs after onResume. */
    protected open fun onPinEntered() {}

    /** Runs the action; in simple mode it asks for the PIN first (once per visit). */
    protected fun protectedAction(action: () -> Unit) {
        if (!asksPin) return action()
        pendingAction = action
        @Suppress("DEPRECATION")
        startActivityForResult(PinActivity.verify(this), REQ_PIN)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PIN) return
        val action = pendingAction
        pendingAction = null
        if (resultCode != RESULT_OK) return
        pinOk = true
        onPinEntered()
        // After onResume, which comes right after this: it undoes what [Kiosk.openOutside] allows. It also
        // recreates the screen if the theme changed meanwhile; then the action is left out.
        if (action != null) window.decorView.post { if (!isDestroyed) action() }
    }

    protected companion object {
        const val REQ_PIN = 1
    }
}
