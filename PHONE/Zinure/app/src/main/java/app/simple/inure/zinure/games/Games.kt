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
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.lifecycleScope
import app.simple.inure.R
import app.simple.inure.decorations.overscroll.CustomVerticalRecyclerView
import app.simple.inure.decorations.overscroll.VerticalListViewHolder
import app.simple.inure.glide.util.ImageLoader.loadAppIcon
import app.simple.inure.extensions.fragments.ScopedFragment
import app.simple.inure.interfaces.adapters.AdapterCallbacks
import app.simple.inure.ui.panels.Search
import app.simple.inure.ui.panels.Preferences
import app.simple.inure.util.RecyclerViewUtils
import app.simple.inure.zinure.panel.BubblePage
import app.simple.inure.zinure.panel.PageHeader
import app.simple.inure.zinure.panel.ShelfPage
import app.simple.inure.zinure.panel.TileShelf
import app.simple.inure.zinure.priv.PrivShell
import app.simple.inure.zinure.ui.ZinureUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.simple.inure.zinure.ui.RoundIcon

/**
 * Zinure "Oyunlar" and "Gizleyici" ([Shelf]): panels of the home screen drawn as Inure's app
 * lists. "Oyun ekle" / "Uygulama ekle" picks apps; they are taken out of the launcher's app
 * drawer ([GameCommands.hide]) and opened from here: a tap unfreezes the app and starts it.
 * Once it is no longer running, coming back to either panel hides it again (a running app is
 * never stopped for that; "Şimdi gizle" in its menu does it at once and closes it).
 * Only apps of this user (this profile) are handled.
 * As the home screen, the apps are a cloud of bubbles ([BubblePage]), the chosen one saying
 * under the cloud whether it is hidden; "Raf görünümü" in Development shows them as tiles of
 * one shelf that slides sideways ([ShelfPage]), "Eski görünüm" keeps Inure's list.
 */
class Games : ScopedFragment() {

    /** Inure's list ("Eski görünüm"), or null on the shelf of tiles. */
    private var recyclerView: CustomVerticalRecyclerView? = null

    /** The shelf of tiles and the head drawn above it, or null on Inure's list or the cloud. */
    private var page: ShelfPage? = null

    /** The cloud of bubbles and the head drawn above it, or null on Inure's list or the shelf. */
    private var cloudPage: BubblePage? = null
    private var header: VerticalListViewHolder? = null

    /** The small head above the cloud, or null on the shelf or Inure's list. */
    private var pageHead: PageHeader? = null
    private val shelf: Shelf by lazy {
        runCatching { Shelf.valueOf(requireArguments().getString(SHELF)!!) }.getOrDefault(Shelf.GAMES)
    }
    private val adapter by lazy { AdapterGames(shelf) }
    private var busy = false

    private val user get() = android.os.Process.myUid() / 100000

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        if (!ShelfPage.wanted()) {
            val view = inflater.inflate(R.layout.zinure_fragment_games, container, false)
            recyclerView = view.findViewById(R.id.zinure_games_recycler)
            return view
        }
        val view = inflater.inflate(R.layout.zinure_fragment_shelf, container, false)
        val ui = ZinureUi(requireContext())
        if (BubblePage.wanted()) {
            val b = BubblePage(requireContext(), ui, ui.dpi(MENU_ROOM), insets = true, names = false)
            view.findViewById<FrameLayout>(R.id.zinure_shelf_host)
                .addView(b, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            // The small head of the drafts: back, the title, how many, search. What the panel
            // does is a tap on the line under the title away (it was six lines above the cloud).
            val head = PageHeader(requireContext(), ui)
            head.title.text = getString(shelf.title)
            head.back.setOnClickListener { requireActivity().onBackPressedDispatcher.onBackPressed() }
            head.setEnd(R.drawable.ic_search, getString(R.string.search)) {
                openFragmentSlide(Search.newInstance(true), Search.TAG)
            }
            head.subtitle.setOnClickListener { explain() }
            head.setSubtitle(getString(shelf.total, 0))
            b.setTop(head)
            pageHead = head
            // Every bubble shows its app's own icon (the package is what the bubble stands for).
            b.appOf = { row -> row.tag as? String }
            b.cloud.loadIcon = { icon, row -> (row.tag as? String)?.let { RoundIcon.load(icon, it, true) } }
            // By what the bubble stands for (the package), never by where it sits.
            b.onTap = { row, long, icon ->
                adapter.apps.firstOrNull { it.packageName == row.tag }?.let { app ->
                    if (long) gameMenu(app, icon) else play(app.packageName)
                }
            }
            cloudPage = b
            return view
        }
        val tiles = TileShelf(requireContext(), ui, captions = true)
        val p = ShelfPage(requireContext(), ui, tiles, ui.dpi(MENU_ROOM), insets = true)
        view.findViewById<FrameLayout>(R.id.zinure_shelf_host)
            .addView(p, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // The same head as the list's: icon, title, what the panel does, how many apps.
        val h = adapter.onCreateViewHolder(p, RecyclerViewUtils.TYPE_HEADER)
        adapter.onBindViewHolder(h, 0)
        p.setTop(h.itemView)
        header = h
        fitHeader()
        tiles.loadIcon = { icon, row ->
            val pkg = row.tag as String
            icon.transitionName = pkg
            icon.loadAppIcon(pkg, true)
            true
        }
        // By what the tile stands for (the package), never by where it sits.
        tiles.onTap = { row, long, tile ->
            adapter.apps.firstOrNull { it.packageName == row.tag }?.let { app ->
                if (long) gameMenu(app, tile.icon) else play(app.packageName)
            }
        }
        page = p
        return view
    }

    /**
     * On a short window (a phone held sideways) the long explanation under the title is left
     * out, so that the shelf fits above the floating menu; it is back when there is room.
     */
    private fun fitHeader() {
        val h = header ?: return
        val short = resources.configuration.screenHeightDp < SHORT_DP
        h.itemView.findViewById<View>(R.id.zinure_games_hint)?.visibility = if (short) View.GONE else View.VISIBLE
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        fitHeader()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        adapter.setOnItemClickListener(object : AdapterCallbacks {
            override fun onAppClicked(packageInfo: PackageInfo, icon: ImageView) = play(packageInfo.packageName)

            override fun onAppLongPressed(packageInfo: PackageInfo, icon: ImageView) = gameMenu(packageInfo, icon)
        })
        recyclerView?.adapter = adapter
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
        val onMenu = app.simple.inure.interfaces.menus.BottomMenuCallbacks { id, _ ->
            when (id) {
                R.drawable.ic_add -> if (!busy) pickGames()
                R.drawable.ic_refresh -> if (!busy) refresh(rehide = true)
                R.drawable.ic_settings -> openFragmentSlide(Preferences.newInstance(), Preferences.TAG)
                R.drawable.ic_search -> openFragmentSlide(Search.newInstance(true), Search.TAG)
            }
        }
        val list = recyclerView
        if (list != null) {
            bottomRightCornerMenu?.initBottomMenuWithRecyclerView(menu, list, onMenu)
        } else {
            // A shelf slides sideways: the menu stays, it is not hidden while scrolling.
            bottomRightCornerMenu?.initBottomMenu(menu, onMenu)
        }
    }

    override fun onDestroyView() {
        page = null
        cloudPage = null
        pageHead = null
        header = null
        recyclerView = null
        super.onDestroyView()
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
            showTiles()
        }
    }

    /** The apps as tiles or bubbles: name, and whether it is hidden (under it, or under the cloud). */
    private fun showTiles() {
        val p = page
        val b = cloudPage
        if (p == null && b == null) return
        header?.let { adapter.onBindViewHolder(it, 0) }
        fitHeader()
        val ctx = requireContext()
        pageHead?.let { head ->
            head.setSubtitle(getString(shelf.total, adapter.apps.size))
            head.subtitle.contentDescription = getString(shelf.total, adapter.apps.size) + ". " + getString(shelf.hint)
        }
        val rows = adapter.apps.map { app ->
            val pkg = app.packageName
            ZinureUi.Row(0, adapter.labels[pkg] ?: pkg, accent = true, tag = pkg, sub = adapter.state(ctx, app),
                         caption = adapter.state(ctx, app, short = true))
        }
        val note = if (adapter.apps.isEmpty()) getString(shelf.empty) else null
        p?.shelf?.submit(rows)
        p?.showNote(note)
        b?.submit(rows)
        b?.showNote(note)
    }

    /** What the panel does (the explanation Inure's head showed under the title). */
    private fun explain() {
        if (!isAdded) return
        dialog()
            .setTitle(shelf.title)
            .setMessage(shelf.hint)
            .setPositiveButton(R.string.close, null)
            .show()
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

        /** Room kept free under the shelf for the floating menu, in dp. */
        private const val MENU_ROOM = 120

        /** Below this window height (dp) the explanation under the title is left out. */
        private const val SHORT_DP = 480

        fun newInstance(shelf: Shelf = Shelf.GAMES): Games = Games().apply {
            arguments = Bundle().apply { putString(SHELF, shelf.name) }
        }

        val TAG = Shelf.GAMES.tag
    }
}
