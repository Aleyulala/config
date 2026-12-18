package app.simple.inure.zinure.guard

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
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
 * Zinure: the three switches it adds to Preferences → Development.
 *
 *  - Device admin: Zinure as a device administrator with no policies at all. Some
 *    phones (Vivo among them) leave administrators running more often; it does not
 *    promise that. While it is on, Zinure cannot be uninstalled.
 *  - Keep wireless debugging on (Android 11+): switched on again when it goes off.
 *  - Keep accessibility services on: the services that were on are put back when
 *    Android (or the phone's battery manager) switches them off.
 *
 * The last two write secure settings, which needs WRITE_SECURE_SETTINGS, granted once
 * through Shizuku or root (or with adb by the user); [GuardService] keeps watching.
 */
object ZinureGuard {

    const val DEVICE_ADMIN = "zinure_device_admin"
    const val KEEP_ADB_WIFI = "zinure_keep_adb_wifi"
    const val KEEP_ACCESSIBILITY = "zinure_keep_accessibility"

    /** The accessibility services kept on (':' between them); never shown or logged. */
    private const val WANTED = "zinure_accessibility_wanted"

    const val ADB_WIFI = "adb_wifi_enabled"
    const val A11Y_SERVICES = Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    const val A11Y_ON = Settings.Secure.ACCESSIBILITY_ENABLED

    val keys = setOf(DEVICE_ADMIN, KEEP_ADB_WIFI, KEEP_ACCESSIBILITY)

    fun isGuardKey(key: String) = key in keys

    private fun prefs() = SharedPreferences.getSharedPreferences()

    fun keepAdb(): Boolean = runCatching { prefs().getBoolean(KEEP_ADB_WIFI, false) }.getOrDefault(false)

    fun keepAccessibility(): Boolean = runCatching { prefs().getBoolean(KEEP_ACCESSIBILITY, false) }.getOrDefault(false)

    /** Whether the watching service has anything to do. */
    fun anyWatch(): Boolean = keepAdb() || keepAccessibility()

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
        else -> DevelopmentPreferences.get(key)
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
                    message(activity, R.string.zinure_guard_adb_title, activity.getString(R.string.zinure_guard_adb_on))
                }
            }
            KEEP_ACCESSIBILITY -> secure(activity, key, on, show) {
                val now = GuardRules.parse(Settings.Secure.getString(activity.contentResolver, A11Y_SERVICES))
                setWanted(now)
                message(activity, R.string.zinure_guard_a11y_title, activity.getString(R.string.zinure_guard_a11y_on, now.size))
            }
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
