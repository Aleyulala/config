package app.simple.inure.zinure.profiles

import android.content.Context
import android.content.pm.PackageInfo
import android.widget.Toast
import androidx.core.content.edit
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import app.simple.inure.R
import app.simple.inure.preferences.SharedPreferences
import app.simple.inure.zinure.backup.BackupCommands
import app.simple.inure.zinure.priv.PrivShell
import app.simple.inure.zinure.ui.ZinureUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Zinure: which profile's apps Debloat and Disabled show ("Profil" in their menus).
 * Stored per panel; -1 (or Zinure's own user) is this profile.
 */
object ProfilePicker {

    const val DEBLOAT = "zinure_profile_debloat"
    const val DISABLED = "zinure_profile_disabled"

    val ownUser get() = android.os.Process.myUid() / 100000

    /** The other profile [key]'s panel shows, or null for this profile. */
    fun user(key: String): Int? {
        val u = runCatching { SharedPreferences.getSharedPreferences().getInt(key, -1) }.getOrDefault(-1)
        return if (u < 0 || u == ownUser) null else u
    }

    fun set(key: String, user: Int?) {
        SharedPreferences.getSharedPreferences().edit { putInt(key, user ?: -1) }
    }

    /** The profile [app] was listed from, when it is not this one (see [ProfileApps.inProfile]). */
    fun userOf(app: PackageInfo?): Int? {
        val uid = app?.applicationInfo?.uid ?: return null
        val u = uid / 100000
        return if (u == ownUser) null else u
    }

    /** " · Island (11)"-like suffix for a header showing [user]'s apps; empty for this profile. */
    fun suffix(context: Context, user: Int?): String =
        if (user == null) "" else "  ·  " + context.getString(R.string.zinure_profile_other, user)

    /** Asks which profile [key]'s panel shows; [changed] runs after a new choice is stored. */
    fun show(fragment: Fragment, key: String, changed: () -> Unit) {
        val ctx = fragment.requireContext()
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            val sh = try {
                withContext(Dispatchers.IO) { PrivShell.obtain() }
            } catch (e: PrivShell.Unavailable) {
                if (!fragment.isAdded) return@launch
                ZinureUi(ctx).dialog()
                    .setTitle(R.string.zinure_profile_title)
                    .setMessage(ctx.getString(R.string.zinure_profile_need_shell, PrivShell.explain(ctx, e).joinToString("\n")))
                    .setPositiveButton(R.string.close, null)
                    .show()
                return@launch
            }
            val users = withContext(Dispatchers.IO) {
                runCatching { BackupCommands.parseUsers(sh.run(BackupCommands.listUsers()).output) }.getOrDefault(emptyList())
            }.filter { it.id != ownUser }
            if (!fragment.isAdded) return@launch
            val current = user(key)
            val work = ctx.getString(R.string.zinure_work_profile)
            val labels = ArrayList<CharSequence>()
            labels.add(mark(ctx.getString(R.string.zinure_profile_this, ownUser), current == null))
            users.forEach { labels.add(mark(it.label(work), current == it.id)) }
            if (users.isEmpty()) {
                Toast.makeText(ctx, R.string.zinure_profile_none, Toast.LENGTH_LONG).show()
                return@launch
            }
            val ui = ZinureUi(ctx)
            ui.dialog()
                .setTitle(R.string.zinure_profile_title)
                .setAdapter(ui.items(labels)) { _, which ->
                    val picked = if (which == 0) null else users[which - 1].id
                    if (picked != current) {
                        set(key, picked)
                        changed()
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun mark(label: String, on: Boolean) = if (on) "✓  $label" else label
}
