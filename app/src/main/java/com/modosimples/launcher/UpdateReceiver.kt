package com.modosimples.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper

/**
 * Updating the app wipes the default launcher choice. As Device Owner, the app
 * sets itself as the home screen again and goes back to it.
 */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext
        Focus.apply(app, Prefs(app)) // the update may have dropped the alarm of the scheduled focus times
        val pending = goAsync()
        val handler = Handler(Looper.getMainLooper())

        // Right after the update Android may not have registered the admin
        // again yet; tries for a few seconds.
        fun attempt(n: Int) {
            try {
                val owner = Kiosk.isOwner(app)
                android.util.Log.i("ModoSimples", "package updated; device owner=$owner (attempt $n)")
                if (owner) {
                    Kiosk.pinAsHome(app)
                    // Opens as the home screen (not as a regular task), like the Home button.
                    app.startActivity(
                        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                            .setPackage(app.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
                pending.finish()
            } catch (e: SecurityException) {
                android.util.Log.w("ModoSimples", "admin not available yet: ${e.message}")
                if (n < 8) handler.postDelayed({ attempt(n + 1) }, 1000) else pending.finish()
            } catch (e: Exception) {
                pending.finish()
            }
        }
        attempt(0)
    }
}
