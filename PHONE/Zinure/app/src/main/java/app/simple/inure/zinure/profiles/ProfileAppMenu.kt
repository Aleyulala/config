package app.simple.inure.zinure.profiles

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import app.simple.inure.R
import app.simple.inure.zinure.priv.PrivShell
import app.simple.inure.zinure.ui.ZinureUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Zinure: what a row of another profile's app (Debloat, Disabled) does instead of
 * App Info, whose actions all go to this profile. Every action names that profile's
 * user, and counts as done only when a fresh read of that profile shows it.
 */
object ProfileAppMenu {

    /** The actions offered for [app] as listed from another profile (see [ProfileApps.inProfile]). */
    fun actions(app: PackageInfo): List<String> {
        val info = app.applicationInfo ?: return emptyList()
        val installed = info.flags and ApplicationInfo.FLAG_INSTALLED != 0
        return when {
            !installed -> listOf(ProfileApps.RESTORE)
            info.enabled -> listOf(ProfileApps.DISABLE, ProfileApps.UNINSTALL)
            else -> listOf(ProfileApps.ENABLE, ProfileApps.UNINSTALL)
        }
    }

    /** Whether [state] shows [method] done to [pkg]. */
    fun applied(method: String, pkg: String, state: ProfileApps.State?): Boolean {
        val s = state ?: return false
        return when (method) {
            ProfileApps.DISABLE -> pkg in s.disabled
            ProfileApps.UNINSTALL -> pkg !in s.installed
            else -> pkg in s.installed && pkg !in s.disabled
        }
    }

    fun show(fragment: Fragment, app: PackageInfo, user: Int, done: () -> Unit) {
        val ctx = fragment.requireContext()
        val name = app.applicationInfo?.loadLabel(ctx.packageManager)?.toString() ?: app.packageName
        if (!ProfileApps.canTouch(app.packageName)) {
            ZinureUi(ctx).dialog()
                .setTitle(name)
                .setMessage(ctx.getString(R.string.zinure_profile_protected, name))
                .setPositiveButton(R.string.close, null)
                .show()
            return
        }
        val actions = actions(app)
        val labels = actions.map {
            ctx.getString(when (it) {
                ProfileApps.DISABLE -> R.string.zinure_profile_disable
                ProfileApps.ENABLE -> R.string.zinure_profile_enable
                ProfileApps.UNINSTALL -> R.string.zinure_profile_uninstall
                else -> R.string.zinure_profile_restore
            }, user) as CharSequence
        }
        val ui = ZinureUi(ctx)
        ui.dialog()
            .setTitle(name)
            .setAdapter(ui.items(labels)) { _, which ->
                val method = actions[which]
                if (method == ProfileApps.UNINSTALL) {
                    ZinureUi(ctx).dialog()
                        .setTitle(name)
                        .setMessage(ctx.getString(R.string.zinure_profile_sure_uninstall, name, user))
                        .setPositiveButton(R.string.uninstall) { _, _ -> run(fragment, method, app.packageName, user, done) }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                } else {
                    run(fragment, method, app.packageName, user, done)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun run(fragment: Fragment, method: String, pkg: String, user: Int, done: () -> Unit) {
        val ctx = fragment.requireContext().applicationContext
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            val message = withContext(Dispatchers.IO) {
                try {
                    val sh = PrivShell.obtain()
                    val r = sh.run(ProfileApps.command(method, user, pkg))
                    val after = runCatching { ProfileApps.parse(user, sh.run(ProfileApps.stateCommand(user)).output) }.getOrNull()
                    when {
                        applied(method, pkg, after) -> ctx.getString(R.string.zinure_profile_done, user)
                        !r.isSuccess -> ctx.getString(R.string.zinure_profile_failed, user,
                                (r.error ?: r.output ?: "").trim().ifEmpty { "exit ${r.exitCode}" })
                        else -> ctx.getString(R.string.zinure_profile_not_changed, user)
                    }
                } catch (e: PrivShell.Unavailable) {
                    PrivShell.explain(ctx, e).joinToString("\n")
                } catch (e: Exception) {
                    ctx.getString(R.string.zinure_profile_failed, user, e.message ?: e.javaClass.simpleName)
                }
            }
            Toast.makeText(ctx, message, Toast.LENGTH_LONG).show()
            if (fragment.isAdded) done()
        }
    }
}
