package com.modosimples.launcher

import android.app.NotificationManager
import android.content.Context
import android.os.Build

/**
 * Do Not Disturb during focus mode, for the lists that ask for it ([FocusList.dnd]).
 *
 * Uses the "priority only" mode, so the exceptions the user chose in Android (calls, alarms,
 * people...) keep coming through. The user grants the access once in Settings.
 */
object Dnd {

    private fun manager(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)

    fun hasAccess(ctx: Context) = manager(ctx).isNotificationPolicyAccessGranted

    /**
     * Makes Do Not Disturb match the focus session, called on every change of it. Only turns off
     * what it turned on: if the user already had it on, or changed it meanwhile, it stays that way.
     */
    fun sync(ctx: Context, prefs: Prefs) {
        val wanted = prefs.focus?.list?.dnd == true
        if (wanted == prefs.dndOn) return
        if (!hasAccess(ctx)) {
            if (!wanted) prefs.dndOn = false // access taken away: Android already undid it
            return
        }
        val nm = manager(ctx)
        // Since Android 15 this only changes a rule of this app, and never what the user turned on.
        val ownRule = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM
        val from = if (wanted) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY
        val to = if (wanted) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL
        val change = ownRule || nm.currentInterruptionFilter == from
        if (change) nm.setInterruptionFilter(to)
        prefs.dndOn = wanted && change
    }
}
