package app.simple.inure.zinure.profiles

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import app.simple.inure.zinure.backup.BackupCommands
import app.simple.inure.zinure.games.GameCommands

/**
 * Zinure: the apps of another profile of this phone (a work profile: Island, Insular,
 * Shelter), for Debloat and Disabled. Android tells an app only its own profile's app
 * state, so the state there is read with `pm` (Shizuku or root), and every command
 * names that profile's user.
 */
object ProfileApps {

    private const val SPLIT = "__ZINURE_DISABLED__"

    /**
     * Never changed in another profile: the profile's owner (hidden, disabled or removed,
     * the profile and its apps cannot be reached), Zinure and its bridge, Shizuku/Sui, and
     * what the Hider never hides.
     */
    val NEVER_TOUCH: Set<String> = GameCommands.NEVER_HIDE + setOf(
            "com.oasisfeng.island", "com.oasisfeng.island.fdroid", "net.typeblog.shelter",
            "com.android.managedprovisioning",
    )

    data class State(val user: Int, val installed: Set<String>, val disabled: Set<String>)

    private fun checked(user: Int): Int {
        require(user in 0..9999) { "bad user: $user" }
        return user
    }

    private fun checked(pkg: String): String {
        require(BackupCommands.isValidPackageName(pkg)) { "bad package name: $pkg" }
        return pkg
    }

    /** The packages installed for [user], then the disabled ones, in one call. */
    fun stateCommand(user: Int) =
        "pm list packages --user ${checked(user)} && echo $SPLIT && pm list packages -d --user ${checked(user)}"

    /**
     * The state from [stateCommand]'s output; null when `pm` did not answer for that
     * user (no such user, or a paused work profile): a profile always has packages.
     */
    fun parse(user: Int, output: String?): State? {
        val text = output ?: return null
        val i = text.indexOf(SPLIT)
        if (i < 0) return null
        val installed = BackupCommands.parsePackages(text.substring(0, i)).toSet()
        if (installed.isEmpty()) return null
        val disabled = BackupCommands.parsePackages(text.substring(i + SPLIT.length)).toSet() intersect installed
        return State(user, installed, disabled)
    }

    fun canTouch(pkg: String) = BackupCommands.isValidPackageName(pkg) && pkg !in NEVER_TOUCH

    const val DISABLE = "disable"
    const val ENABLE = "enable"
    const val UNINSTALL = "uninstall"
    const val RESTORE = "restore"

    /** The `pm` command doing [method] to [pkg] in [user]'s profile only. */
    fun command(method: String, user: Int, pkg: String): String {
        val u = checked(user)
        val p = checked(pkg)
        require(p !in NEVER_TOUCH) { "protected package: $p" }
        return when (method) {
            DISABLE -> "pm disable-user --user $u $p"
            ENABLE -> "pm enable --user $u $p"
            UNINSTALL -> "pm uninstall --user $u $p"
            RESTORE -> "pm install-existing --user $u $p && pm enable --user $u $p"
            else -> throw IllegalArgumentException("bad method: $method")
        }
    }

    /**
     * A copy of [app] (as this profile knows it) showing its state in [state]'s profile:
     * installed or not, enabled or not. Its uid is moved to that user, so whatever reads
     * the uid sees the right profile.
     */
    fun inProfile(app: PackageInfo, state: State): PackageInfo {
        val src = app.applicationInfo ?: ApplicationInfo().apply { packageName = app.packageName }
        val info = ApplicationInfo(src).apply {
            val there = app.packageName in state.installed
            flags = if (there) flags or ApplicationInfo.FLAG_INSTALLED else flags and ApplicationInfo.FLAG_INSTALLED.inv()
            enabled = there && app.packageName !in state.disabled
            uid = state.user * 100000 + src.uid % 100000
            name = src.name
        }
        return PackageInfo().apply {
            packageName = app.packageName
            versionName = app.versionName
            @Suppress("DEPRECATION")
            versionCode = app.versionCode
            if (android.os.Build.VERSION.SDK_INT >= 28) longVersionCode = app.longVersionCode
            firstInstallTime = app.firstInstallTime
            lastUpdateTime = app.lastUpdateTime
            applicationInfo = info
        }
    }

    /** [apps] (all this profile knows, duplicates allowed) as they are in [state]'s profile; only the ones installed there. */
    fun installedIn(apps: List<PackageInfo>, state: State): List<PackageInfo> =
        apps.distinctBy { it.packageName }.filter { it.packageName in state.installed }.map { inProfile(it, state) }
}
