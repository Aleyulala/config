package app.simple.inure.zinure.games

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import app.simple.inure.R
import app.simple.inure.preferences.SharedPreferences

/**
 * The two Zinure panels that take apps out of the launcher's app drawer and open them from
 * Zinure: "Oyunlar" (games, next to "Uygulamalar") and "Gizleyici" (any app, at the bottom
 * of the home screen). Each keeps its own list (package names, this user only) and the apps
 * Zinure unfroze to open, which are hidden again once they are closed. An app is on one
 * list at most.
 */
enum class Shelf(
        private val key: String,
        @StringRes val title: Int,
        @DrawableRes val icon: Int,
        @StringRes val total: Int,
        @StringRes val hint: Int,
        @StringRes val add: Int,
        @StringRes val pickTitle: Int,
        @StringRes val open: Int,
        @StringRes val hideNow: Int,
        @StringRes val remove: Int,
        @StringRes val needShell: Int,
        /** Whether "add" lists games first and marks them. */
        val gamesFirst: Boolean,
        /** Said under the empty shelf of tiles. */
        @StringRes val empty: Int,
) {
    GAMES("zinure_games", R.string.zinure_games_title, R.drawable.zinure_ic_games, R.string.zinure_games_total,
          R.string.zinure_games_hint, R.string.zinure_games_add, R.string.zinure_games_pick_title,
          R.string.zinure_games_play, R.string.zinure_games_hide_now, R.string.zinure_games_remove,
          R.string.zinure_games_need_shell, gamesFirst = true, empty = R.string.zinure_games_empty),

    HIDER("zinure_hider", R.string.zinure_hider_title, R.drawable.ic_visibility_off, R.string.zinure_hider_total,
          R.string.zinure_hider_hint, R.string.zinure_hider_add, R.string.zinure_hider_pick_title,
          R.string.zinure_hider_open, R.string.zinure_hider_hide_now, R.string.zinure_hider_remove,
          R.string.zinure_hider_need_shell, gamesFirst = false, empty = R.string.zinure_hider_empty);

    /** The fragment tag of the panel. */
    val tag get() = key

    private val openedKey get() = key + "_opened"

    fun apps(): Set<String> = read(key)

    fun add(pkgs: Collection<String>) = write(key, apps() + pkgs)

    fun remove(pkg: String) {
        write(key, apps() - pkg)
        write(openedKey, opened() - pkg)
    }

    /** Apps of this list unfrozen by Zinure to be opened; hidden again when no longer running. */
    fun opened(): Set<String> = read(openedKey)

    fun markOpened(pkg: String) = write(openedKey, opened() + pkg)

    fun markHidden(pkg: String) = write(openedKey, opened() - pkg)

    companion object {
        /** Apps on any list: none of them is offered again. */
        fun allApps(): Set<String> = values().flatMap { it.apps() }.toSet()

        private fun read(key: String): Set<String> =
            runCatching { SharedPreferences.getSharedPreferences().getStringSet(key, emptySet())?.toSet() }
                .getOrNull().orEmpty()

        private fun write(key: String, value: Set<String>) {
            // A new set each time: Android keeps the one it returned and may not save changes to it.
            SharedPreferences.getSharedPreferences().edit().putStringSet(key, HashSet(value)).apply()
        }
    }
}
