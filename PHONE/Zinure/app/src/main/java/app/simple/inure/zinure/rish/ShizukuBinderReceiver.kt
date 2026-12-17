package app.simple.inure.zinure.rish

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.Parcel
import android.util.Log
import rikka.shizuku.Shizuku

/**
 * Zinure: answers [ZinureRishLoader] with the Shizuku connection Zinure already
 * holds, so rish does not depend on the Shizuku app being awake.
 *
 * Not exported: only processes running as Zinure (the terminal) can reach it.
 * The reply has the same shape as the Shizuku app's own answer
 * (ShellBinderRequestHandler): the binder, then the APK paths that contain
 * the shell code, here one or more separated by ':'.
 */
class ShizukuBinderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ZinureRishLoader.ACTION) return
        val reply = intent.getBundleExtra("data")?.getBinder("binder") ?: return
        val shizuku: IBinder? = runCatching { if (Shizuku.pingBinder()) Shizuku.getBinder() else null }.getOrNull()
        val data = Parcel.obtain()
        try {
            data.writeStrongBinder(shizuku)
            data.writeString(shizukuApks(context).joinToString(":"))
            reply.transact(1, data, null, IBinder.FLAG_ONEWAY)
        } catch (e: Throwable) {
            Log.w(TAG, "rish binder reply failed", e)
        } finally {
            data.recycle()
        }
    }

    companion object {
        private const val TAG = "ZinureRish"

        /** Shizuku's API permission; the app that defines it is the Shizuku manager in use. */
        private const val API_PERMISSION = "moe.shizuku.manager.permission.API_V23"

        /** Stock Shizuku and Shizuku+ (which can be installed next to a small compat app). */
        private val KNOWN = listOf("moe.shizuku.privileged.api", "af.shizuku.plus.api")

        fun shizukuApks(context: Context): List<String> {
            val pm = context.packageManager
            val names = LinkedHashSet<String>()
            runCatching { pm.getPermissionInfo(API_PERMISSION, 0).packageName }.getOrNull()?.let { names.add(it) }
            names.addAll(KNOWN)
            return names.mapNotNull { runCatching { pm.getApplicationInfo(it, 0).sourceDir }.getOrNull() }
                .filter { !it.contains(':') }
                .distinct()
        }
    }
}
