package app.simple.inure.zinure.guard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.simple.inure.R

/**
 * Zinure: watches what the user asked to keep on (Preferences → Development) and puts it
 * back: wireless debugging (Global adb_wifi_enabled, Android 11+) and the accessibility
 * services that were on (Secure enabled_accessibility_services). It also holds the
 * one-pixel window that turns every app to landscape. Runs only while one of them is on,
 * with a quiet notification; [GuardBootReceiver] starts it after a restart.
 */
class GuardService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val adbBackoff = GuardRules.Backoff()
    private val a11yBackoff = GuardRules.Backoff(firstMs = 2_000L, maxMs = 5 * 60_000L)
    private var adbObserver: ContentObserver? = null
    private var a11yObserver: ContentObserver? = null
    private var wifiCallback: ConnectivityManager.NetworkCallback? = null
    private var adbState = GuardRules.Adb.NOTHING
    private var landscapeView: View? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm?.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.zinure_guard_channel), NotificationManager.IMPORTANCE_MIN))
        }
        ServiceCompat.startForeground(this, NOTIFICATION, notification(),
                                      if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!ZinureGuard.anyWatch()) {
            stopSelf()
            return START_NOT_STICKY
        }
        watch()
        checkAdb()
        checkAccessibility()
        checkLandscape()
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        dropLandscape()
        adbObserver?.let { contentResolver.unregisterContentObserver(it) }
        a11yObserver?.let { contentResolver.unregisterContentObserver(it) }
        wifiCallback?.let { runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(it) } }
        super.onDestroy()
    }

    private fun observer(block: () -> Unit) = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) = block()
    }

    /** Listens only for what is switched on now. */
    private fun watch() {
        if (ZinureGuard.keepAdb() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (adbObserver == null) {
                adbObserver = observer { checkAdb() }.also {
                    contentResolver.registerContentObserver(Settings.Global.getUriFor(ZinureGuard.ADB_WIFI), false, it)
                    contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED), false, it)
                }
            }
            if (wifiCallback == null) {
                wifiCallback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        // A new network: try at once again.
                        handler.post {
                            adbBackoff.reset()
                            checkAdb()
                        }
                    }

                    override fun onLost(network: Network) {
                        handler.post { checkAdb() }
                    }
                }.also { cb ->
                    runCatching {
                        getSystemService(ConnectivityManager::class.java)?.registerNetworkCallback(
                                NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), cb)
                    }
                }
            }
        } else {
            adbObserver?.let { contentResolver.unregisterContentObserver(it) }
            adbObserver = null
            wifiCallback?.let { runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(it) } }
            wifiCallback = null
        }
        if (ZinureGuard.keepAccessibility()) {
            if (a11yObserver == null) {
                a11yObserver = observer { checkAccessibility() }.also {
                    contentResolver.registerContentObserver(Settings.Secure.getUriFor(ZinureGuard.A11Y_SERVICES), false, it)
                    contentResolver.registerContentObserver(Settings.Secure.getUriFor(ZinureGuard.A11Y_ON), false, it)
                }
            }
        } else {
            a11yObserver?.let { contentResolver.unregisterContentObserver(it) }
            a11yObserver = null
        }
    }

    private fun global(name: String): Int? = runCatching { Settings.Global.getInt(contentResolver, name) }.getOrNull()

    private fun onWifi(): Boolean = runCatching {
        val cm = getSystemService(ConnectivityManager::class.java)
        cm?.allNetworks?.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true } == true
    }.getOrDefault(false)

    private val recheckAdb = Runnable { checkAdb() }
    private val adbHeld = Runnable { if (global(ZinureGuard.ADB_WIFI) == 1) adbBackoff.reset() }

    private fun checkAdb() {
        handler.removeCallbacks(recheckAdb)
        if (!ZinureGuard.keepAdb() || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            adbState = GuardRules.Adb.NOTHING
            refresh()
            return
        }
        adbState = GuardRules.adb(global(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED), global(ZinureGuard.ADB_WIFI), onWifi())
        when (adbState) {
            GuardRules.Adb.ENABLE -> {
                val now = System.currentTimeMillis()
                if (adbBackoff.allowed(now) && ZinureGuard.canWriteSecure(this)) {
                    adbBackoff.tried(now)
                    runCatching { Settings.Global.putInt(contentResolver, ZinureGuard.ADB_WIFI, 1) }
                }
                // Looked at again when the wait is over, in case it was switched back.
                handler.postDelayed(recheckAdb, adbBackoff.waitLeft(System.currentTimeMillis()) + 1_000L)
            }
            GuardRules.Adb.NOTHING -> {
                // On and still on a minute later: the next time it goes off, it is tried at once.
                handler.removeCallbacks(adbHeld)
                handler.postDelayed(adbHeld, 60_000L)
            }
            else -> Unit
        }
        refresh()
    }

    private val recheckA11y = Runnable { checkAccessibility() }

    private fun checkAccessibility() {
        handler.removeCallbacks(recheckA11y)
        if (!ZinureGuard.keepAccessibility()) {
            refresh()
            return
        }
        val current = Settings.Secure.getString(contentResolver, ZinureGuard.A11Y_SERVICES)
        // A service the user switched on since is kept too.
        val wanted = GuardRules.learn(ZinureGuard.wanted(), current)
        if (wanted != ZinureGuard.wanted()) ZinureGuard.setWanted(wanted)
        val restored = GuardRules.restore(current, wanted, ZinureGuard.installedServices(this))
        if (restored != null && ZinureGuard.canWriteSecure(this)) {
            val now = System.currentTimeMillis()
            if (a11yBackoff.allowed(now)) {
                a11yBackoff.tried(now)
                runCatching {
                    Settings.Secure.putString(contentResolver, ZinureGuard.A11Y_SERVICES, restored)
                    Settings.Secure.putInt(contentResolver, ZinureGuard.A11Y_ON, 1)
                }
            }
            handler.postDelayed(recheckA11y, a11yBackoff.waitLeft(System.currentTimeMillis()) + 1_000L)
        } else if (restored == null) {
            a11yBackoff.reset()
            // The list is whole but accessibility itself was switched off.
            val on = runCatching { Settings.Secure.getInt(contentResolver, ZinureGuard.A11Y_ON) }.getOrNull()
            if (wanted.isNotEmpty() && on != 1 && ZinureGuard.canWriteSecure(this)) {
                runCatching { Settings.Secure.putInt(contentResolver, ZinureGuard.A11Y_ON, 1) }
            }
        }
        refresh()
    }

    /** Puts up or takes down the window that turns every app to landscape. */
    private fun checkLandscape() {
        if (ZinureGuard.forceLandscape() && ZinureGuard.canOverlay(this)) {
            if (landscapeView == null) {
                val view = View(this)
                runCatching { getSystemService(WindowManager::class.java)?.addView(view, ZinureGuard.landscapeParams()) }
                    .onSuccess { landscapeView = view }
            }
        } else {
            dropLandscape()
        }
        refresh()
    }

    private fun dropLandscape() {
        landscapeView?.let { v -> runCatching { getSystemService(WindowManager::class.java)?.removeView(v) } }
        landscapeView = null
    }

    private fun refresh() {
        runCatching { getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION, notification()) }
    }

    private fun notification(): Notification {
        val lines = ArrayList<String>()
        if (ZinureGuard.keepAdb()) {
            lines += getString(when (adbState) {
                GuardRules.Adb.NEED_DEV_OPTIONS -> R.string.zinure_guard_n_adb_dev
                GuardRules.Adb.WAIT_FOR_WIFI -> R.string.zinure_guard_n_adb_wifi
                else -> R.string.zinure_guard_n_adb_on
            })
        }
        if (ZinureGuard.keepAccessibility()) lines += getString(R.string.zinure_guard_n_a11y, ZinureGuard.wanted().size)
        if (ZinureGuard.forceLandscape()) {
            lines += getString(if (landscapeView != null) R.string.zinure_guard_n_landscape else R.string.zinure_guard_n_landscape_permission)
        }
        if (ZinureGuard.needsSecure() && !ZinureGuard.canWriteSecure(this)) lines += getString(R.string.zinure_guard_n_permission)
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_security)
            .setContentTitle(getString(R.string.zinure_guard_n_title))
            .setContentText(lines.joinToString(" · "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val CHANNEL = "zinure_guard"
        private const val NOTIFICATION = 4172
    }
}
