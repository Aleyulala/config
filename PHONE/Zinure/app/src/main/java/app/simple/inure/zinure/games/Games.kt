package app.simple.inure.zinure.games

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.lifecycleScope
import app.simple.inure.R
import app.simple.inure.decorations.overscroll.CustomVerticalRecyclerView
import app.simple.inure.extensions.fragments.ScopedFragment
import app.simple.inure.interfaces.adapters.AdapterCallbacks
import app.simple.inure.ui.panels.Search
import app.simple.inure.ui.panels.Preferences
import app.simple.inure.zinure.priv.PrivShell
import app.simple.inure.zinure.ui.ZinureUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Zinure "Oyunlar" and "Gizleyici" ([Shelf]): panels of the home screen drawn as Inure's app
 * lists. "Oyun ekle" / "Uygulama ekle" picks apps; they are taken out of the launcher's app
 * drawer ([GameCommands.hide]) and opened from here: a tap unfreezes the app and starts it.
 * Once it is no longer running, coming back to either panel hides it again (a running app is
 * never stopped for that; "Şimdi gizle" in its menu does it at once and closes it).
 * Only apps of this user (this profile) are handled.
 */
class Games : ScopedFragment() {

    private lateinit var recyclerView: CustomVerticalRecyclerView
    private val shelf: Shelf by lazy {
        runCatching { Shelf.valueOf(requireArguments().getString(SHELF)!!) }.getOrDefault(Shelf.GAMES)
    }
    private val adapter by lazy { AdapterGames(shelf) }
    private var busy = false

    private val user get() = android.os.Process.myUid() / 100000

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        val view = inflater.inflate(R.layout.zinure_fragment_games, container, false)
        recyclerView = view.findViewById(R.id.zinure_games_recycler)
        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        adapter.setOnItemClickListener(object : AdapterCallbacks {
            override fun onAppClicked(packageInfo: PackageInfo, icon: ImageView) = play(packageInfo.packageName)

            override fun onAppLongPressed(packageInfo: PackageInfo, icon: ImageView) = gameMenu(packageInfo, icon)
        })
        recyclerView.adapter = adapter
        (view.parent as? ViewGroup)?.doOnPreDraw { startPostponedEnterTransition() }

        val menu = arrayListOf(
                Pair(R.drawable.ic_add, shelf.add),
                Pair(-1, -1),
                Pair(R.drawable.ic_refresh, R.string.refresh),
                Pair(-1, -1),
                Pair(R.drawable.ic_settings, R.string.preferences),
                Pair(-1, -1),
                Pair(R.drawable.ic_search, R.string.search),
        )
        bottomRightCornerMenu?.initBottomMenuWithRecyclerView(menu, recyclerView) { id, _ ->
            when (id) {
                R.drawable.ic_add -> if (!busy) pickGames()
                R.drawable.ic_refresh -> if (!busy) refresh(rehide = true)
                R.drawable.ic_settings -> openFragmentSlide(Preferences.newInstance(), Preferences.TAG)
                R.drawable.ic_search -> openFragmentSlide(Search.newInstance(true), Search.TAG)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Back from an app: hide again what Zinure opened and is not running any more.
        refresh(rehide = true)
    }

    // ------------------------------------------------------------------------------------ list

    private fun refresh(rehide: Boolean) {
        lifecycleScope.launch {
            if (rehide && Shelf.values().any { it.opened().isNotEmpty() }) hideClosedApps()
            val pm = requireContext().packageManager
            val (apps, labels) = withContext(Dispatchers.IO) {
                val list = ArrayList<PackageInfo>()
                for (pkg in shelf.apps()) {
                    // Frozen apps are disabled: without this flag they are not found.
                    val info = runCatching { packageInfo(pm, pkg) }.getOrNull()
                    if (info == null) shelf.remove(pkg) else list.add(info)
                }
                val names = list.associate { it.packageName to label(pm, it.applicationInfo) }
                list.sortBy { names[it.packageName]?.lowercase() }
                list to names
            }
            if (!isAdded) return@launch
            adapter.labels = labels
            adapter.opened = shelf.opened()
            adapter.apps = apps
            @Suppress("NotifyDataSetChanged")
            adapter.notifyDataSetChanged()
        }
    }

    private fun packageInfo(pm: PackageManager, pkg: String): PackageInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS)
        }

    private fun label(pm: PackageManager, app: ApplicationInfo?): String =
        app?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() } ?: app?.packageName.orEmpty()

    // ------------------------------------------------------------------------------- the shell

    /** Root or Shizuku, or null after saying why there is none. */
    private suspend fun shell(): PrivShell? = try {
        withContext(Dispatchers.IO) { PrivShell.obtain() }
    } catch (e: PrivShell.Unavailable) {
        if (isAdded) {
            val why = PrivShell.explain(requireContext(), e).joinToString("\n")
            showWarning(getString(shelf.needShell, why), goBack = false)
        }
        null
    }

    /** Runs [command] for [pkg]; true when `pm` reports the new state. */
    private suspend fun setState(sh: PrivShell, command: String, pkg: String): Boolean {
        val r = withContext(Dispatchers.IO) { runCatching { sh.run(command) }.getOrNull() }
        val out = (r?.output.orEmpty() + "\n" + r?.error.orEmpty())
        val ok = r != null && GameCommands.succeeded(out, pkg)
        if (!ok && isAdded) {
            showWarning(getString(R.string.zinure_games_failed, pkg, out.trim().ifEmpty { "?" }.take(300)), goBack = false)
        }
        return ok
    }

    /** Hides again the apps of both lists that Zinure opened and that are no longer running. */
    private suspend fun hideClosedApps() {
        val opened = Shelf.values().flatMap { s -> s.opened().filter { it in s.apps() }.map { s to it } }
        if (opened.isEmpty()) return
        val pkgs = opened.map { it.second }.distinct()
        val self = requireContext().packageName
        val sh = runCatching { withContext(Dispatchers.IO) { PrivShell.obtain() } }.getOrNull() ?: return
        // Null when it cannot be told which apps run: then nothing is hidden (hiding closes an app).
        val running = withContext(Dispatchers.IO) {
            runCatching { GameCommands.parseRunning(sh.run(GameCommands.running(pkgs, self)).output.orEmpty(), pkgs) }.getOrNull()
        } ?: return
        for ((s, pkg) in opened) {
            if (pkg in running) continue
            if (setState(sh, GameCommands.hide(pkg, user), pkg)) s.markHidden(pkg)
        }
    }

    private fun work(job: suspend () -> Unit) {
        if (busy) return
        busy = true
        lifecycleScope.launch {
            try {
                job()
            } finally {
                busy = false
            }
        }
    }

    // ---------------------------------------------------------------------------------- actions

    /** Unfreezes [pkg] when it is hidden, then starts it. */
    private fun play(pkg: String) = work {
        val pm = requireContext().packageManager
        val enabled = runCatching { packageInfo(pm, pkg).applicationInfo?.enabled }.getOrNull() ?: false
        if (!enabled) {
            val sh = shell() ?: return@work
            if (!setState(sh, GameCommands.show(pkg, user), pkg)) return@work
            shelf.markOpened(pkg)
        }
        if (!isAdded) return@work
        val intent = pm.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent == null || runCatching { startActivity(intent) }.isFailure) {
            showWarning(getString(R.string.zinure_games_no_launch, adapter.labels[pkg] ?: pkg), goBack = false)
            refresh(rehide = false)
        }
    }

    private fun gameMenu(app: PackageInfo, icon: ImageView) {
        val pkg = app.packageName
        val hidden = app.applicationInfo?.enabled == false
        val items = ArrayList<Pair<Int, () -> Unit>>()
        items += shelf.open to { play(pkg) }
        if (!hidden) items += shelf.hideNow to { hideNow(pkg) }
        items += shelf.remove to { removeGame(pkg, hidden) }
        items += R.string.app_information to { openAppInfo(app, icon) }
        dialog()
            .setTitle(adapter.labels[pkg] ?: pkg)
            .setAdapter(ZinureUi(requireContext()).items(items.map { getString(it.first) })) { _, which -> items[which].second() }
            .show()
    }

    /** Hides [pkg] at once; a running game is closed by that. */
    private fun hideNow(pkg: String) = work {
        val sh = shell() ?: return@work
        if (setState(sh, GameCommands.hide(pkg, user), pkg)) shelf.markHidden(pkg)
        refresh(rehide = false)
    }

    /** Takes [pkg] off the list; when it was hidden, it comes back to the drawer. */
    private fun removeGame(pkg: String, hidden: Boolean) = work {
        if (hidden) {
            val sh = shell() ?: return@work
            if (!setState(sh, GameCommands.show(pkg, user), pkg)) return@work
        }
        shelf.remove(pkg)
        refresh(rehide = false)
    }

    /**
     * "Oyun ekle" / "Uygulama ekle": apps this user installed and can open, not on either list
     * yet (games first in Oyunlar); chosen ones are hidden.
     */
    private fun pickGames() = work {
        val ctx = requireContext()
        val pm = ctx.packageManager
        val candidates = withContext(Dispatchers.IO) {
            // The launchers and the keyboard in use: hidden, the phone could not be used.
            val keyboard = runCatching {
                android.provider.Settings.Secure.getString(ctx.contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)
                    ?.substringBefore('/')
            }.getOrNull()
            val homes = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
                .map { it.activityInfo.packageName }.toSet() + listOfNotNull(keyboard)
            val have = Shelf.allApps()
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.activityInfo.applicationInfo }
                .distinctBy { it.packageName }
                .filter { it.packageName !in have }
                .filter { GameCommands.canHide(it.packageName, it.flags and ApplicationInfo.FLAG_SYSTEM != 0, homes) }
                .map { Triple(it.packageName, label(pm, it), isGame(it)) }
                .sortedWith(compareBy({ shelf.gamesFirst && !it.third }, { it.second.lowercase() }))
        }
        if (!isAdded) return@work
        if (candidates.isEmpty()) {
            Toast.makeText(ctx, R.string.zinure_games_none_to_add, Toast.LENGTH_LONG).show()
            return@work
        }
        val labels = candidates.map { (_, name, game) -> if (game && shelf.gamesFirst) getString(R.string.zinure_games_is_game, name) else name }
        val checked = BooleanArray(candidates.size)
        dialog()
            .setTitle(shelf.pickTitle)
            .setMultiChoiceItems(labels.toTypedArray(), checked) { _, which, on -> checked[which] = on }
            .setPositiveButton(shelf.add) { _, _ ->
                val chosen = candidates.filterIndexed { i, _ -> checked[i] }.map { it.first }
                if (chosen.isNotEmpty()) addGames(chosen)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun isGame(app: ApplicationInfo): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            app.category == ApplicationInfo.CATEGORY_GAME
        } else {
            @Suppress("DEPRECATION")
            app.flags and ApplicationInfo.FLAG_IS_GAME != 0
        }

    private fun addGames(pkgs: List<String>) = work {
        shelf.add(pkgs)
        val sh = shell()
        if (sh != null) {
            for (pkg in pkgs) setState(sh, GameCommands.hide(pkg, user), pkg)
        }
        refresh(rehide = false)
    }

    /** An AlertDialog in Inure's dialog look from its first frame. */
    private fun dialog(): AlertDialog.Builder = ZinureUi(requireContext()).dialog()

    companion object {
        private const val SHELF = "zinure_shelf"

        fun newInstance(shelf: Shelf = Shelf.GAMES): Games = Games().apply {
            arguments = Bundle().apply { putString(SHELF, shelf.name) }
        }

        val TAG = Shelf.GAMES.tag
    }
}
