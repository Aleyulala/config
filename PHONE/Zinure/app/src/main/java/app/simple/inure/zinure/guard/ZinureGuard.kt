package app.simple.inure.zinure.guard

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import app.simple.inure.R
import app.simple.inure.preferences.DevelopmentPreferences
import app.simple.inure.preferences.SharedPreferences
import app.simple.inure.zinure.priv.PrivShell
import app.simple.inure.zinure.ui.ZinureUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Zinure: the switches it adds to Preferences → Development.
 *
 *  - Device admin: Zinure as a device administrator with no policies at all. Some
 *    phones (Vivo among them) leave administrators running more often; it does not
 *    promise that. While it is on, Zinure cannot be uninstalled.
 *  - Keep wireless debugging on (Android 11+): switched on again when it goes off.
 *  - Keep accessibility services on: the services that were on are put back when
 *    Android (or the phone's battery manager) switches them off.
 *  - Force apps to landscape: a one-pixel window that asks for sensor landscape; the
 *    window manager lets a visible window above the apps decide the orientation, and an
 *    app that asks for portrait is then laid out in landscape (not letterboxed) on a
 *    phone. Needs "display over other apps"; removing the window undoes it all.
 *
 * The last two write secure settings, which needs WRITE_SECURE_SETTINGS, granted once
 * through Shizuku or root (or with adb by the user); [GuardService] keeps watching.
 */
object ZinureGuard {

    const val DEVICE_ADMIN = "zinure_device_admin"
    const val KEEP_ADB_WIFI = "zinure_keep_adb_wifi"
    const val KEEP_ACCESSIBILITY = "zinure_keep_accessibility"
    const val FORCE_LANDSCAPE = "zinure_force_landscape"

    /** The accessibility services kept on (':' between them); never shown or logged. */
    private const val WANTED = "zinure_accessibility_wanted"

    const val ADB_WIFI = "adb_wifi_enabled"
    const val A11Y_SERVICES = Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    const val A11Y_ON = Settings.Secure.ACCESSIBILITY_ENABLED

    val keys = setOf(DEVICE_ADMIN, KEEP_ADB_WIFI, KEEP_ACCESSIBILITY, FORCE_LANDSCAPE)

    /** The landscape switch went to Android's permission screen; it turns on when we are back with it. */
    private var landscapeAsked = false

    fun isGuardKey(key: String) = key in keys

    private fun prefs() = SharedPreferences.getSharedPreferences()

    fun keepAdb(): Boolean = runCatching { prefs().getBoolean(KEEP_ADB_WIFI, false) }.getOrDefault(false)

    fun keepAccessibility(): Boolean = runCatching { prefs().getBoolean(KEEP_ACCESSIBILITY, false) }.getOrDefault(false)

    fun forceLandscape(): Boolean = runCatching { prefs().getBoolean(FORCE_LANDSCAPE, false) }.getOrDefault(false)

    /** The two switches that write secure settings. */
    fun needsSecure(): Boolean = keepAdb() || keepAccessibility()

    /** Whether the watching service has anything to do. */
    fun anyWatch(): Boolean = needsSecure() || forceLandscape()

    fun canOverlay(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

    /**
     * The invisible window that turns every app to landscape: one pixel in the corner, never
     * focused or touched, see-through enough that touches below it are never blocked.
     */
    fun landscapeParams(): WindowManager.LayoutParams {
        @Suppress("DEPRECATION")
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }
        return WindowManager.LayoutParams(1, 1, type,
                                          WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                                                  WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                                                  WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                                                  WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                                          PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            screenOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            alpha = 0.8F
            title = "Zinure landscape"
        }
    }

    /** The command that lets Zinure draw over other apps, for Shizuku or root. */
    fun overlayGrantCommand(user: Int, pkg: String): String {
        require(user in 0..9999) { "bad user" }
        require(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+").matches(pkg)) { "bad package name" }
        return "appops set --user $user $pkg SYSTEM_ALERT_WINDOW allow"
    }

    fun wanted(): List<String> = GuardRules.parse(runCatching { prefs().getString(WANTED, null) }.getOrNull())

    fun setWanted(list: List<String>?) = prefs().edit { if (list == null) remove(WANTED) else putString(WANTED, GuardRules.join(list)) }

    fun admin(context: Context) = ComponentName(context, ZinureAdminReceiver::class.java)

    fun isAdmin(context: Context): Boolean =
        runCatching { context.getSystemService(DevicePolicyManager::class.java)?.isAdminActive(admin(context)) == true }.getOrDefault(false)

    fun canWriteSecure(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** The adb line that grants it by hand (when there is no Shizuku or root). */
    fun adbGrantLine(context: Context) = "adb shell pm grant ${context.packageName} ${Manifest.permission.WRITE_SECURE_SETTINGS}"

    /** What the switch shows: the real state for the administrator, the stored choice for the rest. */
    fun shown(context: Context, key: String): Boolean = when (key) {
        DEVICE_ADMIN -> isAdmin(context)
        FORCE_LANDSCAPE -> forceLandscape() && canOverlay(context)
        else -> DevelopmentPreferences.get(key)
    }

    /**
     * Development is on screen again: a landscape switch that waited for Android's permission
     * screen turns on now if the permission was given; nothing stays half on.
     */
    fun resumed(context: Context) {
        if (landscapeAsked) {
            landscapeAsked = false
            if (canOverlay(context)) DevelopmentPreferences.set(FORCE_LANDSCAPE, true)
        }
        if (forceLandscape() && !canOverlay(context)) DevelopmentPreferences.set(FORCE_LANDSCAPE, false)
        sync(context)
    }

    /** The accessibility services installed now, as "pkg/cls". */
    fun installedServices(context: Context): Set<String> = runCatching {
        @Suppress("DEPRECATION")
        context.packageManager.queryIntentServices(Intent(AccessibilityService.SERVICE_INTERFACE), PackageManager.GET_META_DATA)
            .mapNotNull { r -> r.serviceInfo?.let { GuardRules.normalize(it.packageName + "/" + it.name) } }
            .toSet()
    }.getOrDefault(emptySet())

    /** Starts or stops [GuardService] for the stored choices. */
    fun sync(context: Context) {
        val app = context.applicationContext
        if (anyWatch()) {
            runCatching { ContextCompat.startForegroundService(app, Intent(app, GuardService::class.java)) }
        } else {
            runCatching { app.stopService(Intent(app, GuardService::class.java)) }
        }
    }

    /**
     * The user flipped [key] to [on] in Development. [show] puts the switch back to what is
     * true now (when it could not be done, or the answer comes later, as for the administrator).
     */
    fun toggled(activity: FragmentActivity, key: String, on: Boolean, show: (Boolean) -> Unit) {
        when (key) {
            DEVICE_ADMIN -> admin(activity, on, show)
            KEEP_ADB_WIFI -> {
                if (on && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    show(false)
                    message(activity, R.string.zinure_guard_adb_title, activity.getString(R.string.zinure_guard_adb_old))
                    return
                }
                secure(activity, key, on, show) {
                    message(activity, R.string.zinure_guard_adb_title, together(activity, R.string.zinure_guard_adb_on))
                }
            }
            KEEP_ACCESSIBILITY -> secure(activity, key, on, show) {
                val now = GuardRules.parse(Settings.Secure.getString(activity.contentResolver, A11Y_SERVICES))
                setWanted(now)
                message(activity, R.string.zinure_guard_a11y_title,
                        activity.getString(R.string.zinure_guard_a11y_on, now.size) + "\n\n" + activity.getString(R.string.zinure_guard_together))
            }
            FORCE_LANDSCAPE -> landscape(activity, on, show)
        }
    }

    private fun together(activity: FragmentActivity, text: Int) =
        activity.getString(text) + "\n\n" + activity.getString(R.string.zinure_guard_together)

    private fun landscape(activity: FragmentActivity, on: Boolean, show: (Boolean) -> Unit) {
        if (!on) {
            landscapeAsked = false
            DevelopmentPreferences.set(FORCE_LANDSCAPE, false)
            show(false)
            sync(activity)
            return
        }
        activity.lifecycleScope.launch {
            if (!canOverlay(activity)) {
                // Through Shizuku or root at once when there is one; quietly nothing when not.
                withContext(Dispatchers.IO) { grantOverlay(activity) }
            }
            if (canOverlay(activity)) {
                DevelopmentPreferences.set(FORCE_LANDSCAPE, true)
                show(true)
                sync(activity)
                message(activity, R.string.zinure_guard_landscape_title, together(activity, R.string.zinure_guard_landscape_on))
                return@launch
            }
            DevelopmentPreferences.set(FORCE_LANDSCAPE, false)
            show(false)
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + activity.packageName))
            val opened = runCatching { activity.startActivity(intent) }.isSuccess
            landscapeAsked = opened
            if (!opened) {
                message(activity, R.string.zinure_guard_landscape_title, activity.getString(R.string.zinure_guard_landscape_no_screen))
            } else {
                android.widget.Toast.makeText(activity, R.string.zinure_guard_landscape_permission, android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    /** Lets Zinure draw over other apps through Shizuku or root; false when there is neither. */
    private suspend fun grantOverlay(context: Context): Boolean {
        val user = android.os.Process.myUid() / 100000
        return try {
            PrivShell.obtain().run(overlayGrantCommand(user, context.packageName)).isSuccess
        } catch (e: Exception) {
            false
        }
    }

    private fun admin(activity: FragmentActivity, on: Boolean, show: (Boolean) -> Unit) {
        if (on) {
            // Android asks; the switch follows isAdminActive when the screen comes back.
            show(isAdmin(activity))
            val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin(activity))
                .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, activity.getString(R.string.zinure_guard_admin_explain))
            runCatching { activity.startActivity(intent) }.onFailure {
                message(activity, R.string.zinure_guard_admin_title, activity.getString(R.string.zinure_guard_failed, it.message ?: it.javaClass.simpleName))
            }
        } else {
            runCatching { activity.getSystemService(DevicePolicyManager::class.java)?.removeActiveAdmin(admin(activity)) }
            // Android removes it a moment later.
            show(false)
        }
    }

    /** A switch that writes secure settings: the permission first, then [done]. */
    private fun secure(activity: FragmentActivity, key: String, on: Boolean, show: (Boolean) -> Unit, done: () -> Unit) {
        if (!on) {
            DevelopmentPreferences.set(key, false)
            if (key == KEEP_ACCESSIBILITY) setWanted(null)
            show(false)
            sync(activity)
            return
        }
        activity.lifecycleScope.launch {
            val problem = if (canWriteSecure(activity)) null else withContext(Dispatchers.IO) { grant(activity) }
            if (problem != null || !canWriteSecure(activity)) {
                DevelopmentPreferences.set(key, false)
                show(false)
                message(activity, R.string.zinure_guard_permission_title,
                        activity.getString(R.string.zinure_guard_permission_needed, problem ?: "", adbGrantLine(activity)))
                return@launch
            }
            DevelopmentPreferences.set(key, true)
            show(true)
            done()
            sync(activity)
        }
    }

    /** Grants WRITE_SECURE_SETTINGS to Zinure itself through Shizuku or root; null when it worked. */
    private suspend fun grant(context: Context): String? {
        val pkg = context.packageName
        if (!Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+").matches(pkg)) return "bad package name"
        val user = android.os.Process.myUid() / 100000
        return try {
            val r = PrivShell.obtain().run("pm grant --user $user $pkg ${Manifest.permission.WRITE_SECURE_SETTINGS}")
            if (r.isSuccess) null else (r.error ?: r.output ?: "").trim().ifEmpty { "exit ${r.exitCode}" }
        } catch (e: PrivShell.Unavailable) {
            PrivShell.explain(context, e).joinToString("\n")
        } catch (e: Exception) {
            e.message ?: e.javaClass.simpleName
        }
    }

    private fun message(activity: FragmentActivity, title: Int, text: String) {
        if (activity.isFinishing) return
        ZinureUi(activity).dialog()
            .setTitle(title)
            .setMessage(text)
            .setPositiveButton(R.string.close, null)
            .show()
    }
}
