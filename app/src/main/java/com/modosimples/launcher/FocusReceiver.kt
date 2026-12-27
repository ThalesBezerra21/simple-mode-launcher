package com.modosimples.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Starts or ends focus mode at the scheduled times, even with the screen off. It's called by the
 * alarm set in [Focus], and when the phone's clock or time zone changes, since the times move.
 */
class FocusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = Prefs(context)
        Focus.apply(context, prefs)
        // The notification and the protection: from an exact alarm Android lets services start in the
        // background. Coming from normal mode, the protection isn't running yet.
        if (prefs.focus != null || prefs.unlocked) NormalModeService.start(context)
        UsageGuardService.start(context)
    }
}
