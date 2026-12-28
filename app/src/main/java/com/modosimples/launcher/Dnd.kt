package com.modosimples.launcher

import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

/**
 * Do Not Disturb during focus mode, for the lists that ask for it ([FocusList.dnd]).
 *
 * Uses the "priority only" mode, so the exceptions the user chose in Android (calls, alarms,
 * people...) keep coming through. The user grants the access once in Settings.
 */
object Dnd {

    private fun manager(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)

    /**
     * A list turns on Do Not Disturb, but Android needs the user's permission for that: [onOpen] must
     * end up in [openAccessScreen], and [onWithout] turns the option off, so it isn't asked every time.
     */
    fun askAccess(a: Activity, listName: String, onOpen: () -> Unit, onWithout: () -> Unit): AlertDialog =
        AlertDialog.Builder(a)
            .setTitle(a.getString(R.string.focus_dnd))
            .setMessage(a.getString(R.string.focus_dnd_access, listName, a.getString(R.string.app_name)))
            .setPositiveButton(a.getString(R.string.allow_usage_access)) { _, _ -> onOpen() }
            .setNegativeButton(a.getString(R.string.focus_dnd_without)) { _, _ -> onWithout() }
            .show()

    fun openAccessScreen(a: Activity, prefs: Prefs) =
        Kiosk.openOutside(a, prefs, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))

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
