package app.simple.inure.zinure.guard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Zinure: starts [GuardService] after a restart or an update, when one of its switches is on. */
class GuardBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> ZinureGuard.sync(context)
        }
    }
}
