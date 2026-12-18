package app.simple.inure.zinure.games

import app.simple.inure.zinure.backup.BackupCommands

/**
 * Zinure "Oyunlar": shell commands that take a game out of the launcher's app drawer and
 * bring it back.
 *
 * A game is hidden with `pm disable-user`: the whole app is frozen for one user, so no
 * launcher shows it (Android 10+ launchers draw an icon even for apps without a launcher
 * activity, so disabling only that activity would not hide it). It is the one state the
 * shell of Shizuku may set on another app; root can set it too. While frozen, the game
 * cannot run: no notifications, no background work. Opening it from Zinure unfreezes it
 * (`pm enable`) first; its icon is in the drawer again until it is hidden again.
 *
 * Every package name is checked before it reaches a command.
 */
object GameCommands {

    /** Apps that must never be hidden: Zinure, its Island bridge, Shizuku/Sui (needed to unhide). */
    val NEVER_HIDE = setOf(
            "app.zinure", "app.zinure.bridge",
            "moe.shizuku.privileged.api", "moe.shizuku.manager", "rikka.sui",
            "com.android.settings", "com.android.vending", "com.android.systemui",
            // Work-profile managers: hidden, the profile and its apps cannot be reached.
            "com.oasisfeng.island", "com.oasisfeng.island.fdroid", "net.typeblog.shelter",
            // Root managers.
            "com.topjohnwu.magisk", "io.github.huskydg.magisk", "io.github.vvb2060.magisk",
            "me.weishu.kernelsu", "com.rifsxd.ksunext", "me.bmax.apatch",
    )

    private fun checked(pkg: String): String {
        require(BackupCommands.isValidPackageName(pkg)) { "bad package name: $pkg" }
        return pkg
    }

    private fun checked(user: Int): Int {
        require(user in 0..9999) { "bad user: $user" }
        return user
    }

    /** Takes [pkg] out of the app drawer of [user] (freezes it). */
    fun hide(pkg: String, user: Int) = "pm disable-user --user ${checked(user)} ${checked(pkg)}"

    /** Brings [pkg] back for [user] (unfreezes it): it can run and is in the drawer again. */
    fun show(pkg: String, user: Int) = "pm enable --user ${checked(user)} ${checked(pkg)}"

    /** True when `pm` said the new state was set ("Package x new state: disabled-user"). */
    fun succeeded(output: String, pkg: String): Boolean =
        output.lineSequence().any { it.contains(pkg) && it.contains("new state") }

    /** Printed first when `pidof` can see [running]'s caller: proof that the answer can be trusted. */
    const val SEEN = "__zinure_seen__"

    /**
     * Prints, one per line, the packages of [pkgs] whose main process is running. The first
     * line asks about [self] (Zinure, which is running while it asks): when `pidof` is missing
     * or cannot see other processes, [SEEN] is not printed and [parseRunning] gives null, so
     * that no game is hidden (and closed) only because it could not be seen.
     */
    fun running(pkgs: Collection<String>, self: String): String =
        "pidof ${checked(self)} >/dev/null 2>&1 && echo $SEEN\n" +
            pkgs.map { checked(it) }.joinToString("\n") { "pidof $it >/dev/null 2>&1 && echo $it" } + "\ntrue"

    /** The running packages of [asked], or null when the answer cannot be trusted (see [running]). */
    fun parseRunning(output: String, asked: Collection<String>): Set<String>? {
        val lines = output.lineSequence().map { it.trim() }.toList()
        if (SEEN !in lines) return null
        return lines.filter { it in asked }.toSet()
    }

    /**
     * Whether an app may be offered in "Oyun ekle": an app the user installed (not a system
     * app), not one of [NEVER_HIDE], not the launcher or the keyboard in use ([homePackages]).
     */
    fun canHide(pkg: String, isSystem: Boolean, homePackages: Set<String>): Boolean =
        BackupCommands.isValidPackageName(pkg) && !isSystem && pkg !in NEVER_HIDE && pkg !in homePackages
}
