package app.simple.inure.zinure.games

import app.simple.inure.preferences.SharedPreferences

/**
 * The games of the Oyunlar panel (package names, this user only) and the ones Zinure has
 * unfrozen to open, which it hides again once they are closed.
 */
object GameStore {

    private const val GAMES = "zinure_games"
    private const val OPENED = "zinure_games_opened"

    private fun read(key: String): Set<String> =
        runCatching { SharedPreferences.getSharedPreferences().getStringSet(key, emptySet())?.toSet() }
            .getOrNull().orEmpty()

    private fun write(key: String, value: Set<String>) {
        // A new set each time: Android keeps the one it returned and may not save changes to it.
        SharedPreferences.getSharedPreferences().edit().putStringSet(key, HashSet(value)).apply()
    }

    fun games(): Set<String> = read(GAMES)

    fun add(pkgs: Collection<String>) = write(GAMES, games() + pkgs)

    fun remove(pkg: String) {
        write(GAMES, games() - pkg)
        write(OPENED, opened() - pkg)
    }

    /** Games unfrozen by Zinure to be opened; hidden again when no longer running. */
    fun opened(): Set<String> = read(OPENED)

    fun markOpened(pkg: String) = write(OPENED, opened() + pkg)

    fun markHidden(pkg: String) = write(OPENED, opened() - pkg)
}
