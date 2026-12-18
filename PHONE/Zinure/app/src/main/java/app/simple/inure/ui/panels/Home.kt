package app.simple.inure.ui.panels

import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageInfo
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.app.ActivityOptionsCompat
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.transition.TransitionManager
import app.simple.inure.BuildConfig
import app.simple.inure.R
import app.simple.inure.adapters.home.AdapterQuickApps
import app.simple.inure.adapters.ui.AdapterHome
import app.simple.inure.constants.Warnings
import app.simple.inure.decorations.edgeeffect.EdgeEffectNestedScrollView
import app.simple.inure.decorations.overscroll.CustomHorizontalRecyclerView
import app.simple.inure.decorations.views.GridRecyclerView
import app.simple.inure.dialogs.app.AppMenu.Companion.showAppMenu
import app.simple.inure.dialogs.app.ChangesReminder.Companion.showChangesReminder
import app.simple.inure.dialogs.home.HomeMenu.Companion.showHomeMenu
import app.simple.inure.extensions.fragments.ScopedFragment
import app.simple.inure.popups.home.PopupMenuLayout
import app.simple.inure.preferences.AccessibilityPreferences
import app.simple.inure.preferences.BehaviourPreferences
import app.simple.inure.preferences.ConfigurationPreferences
import app.simple.inure.preferences.DevelopmentPreferences
import app.simple.inure.preferences.HomePreferences
import app.simple.inure.preferences.MainPreferences
import app.simple.inure.terminal.Term
import app.simple.inure.util.ConditionUtils.invert
import app.simple.inure.util.ConditionUtils.isZero
import app.simple.inure.util.ViewUtils.gone
import app.simple.inure.util.ViewUtils.visible
import app.simple.inure.viewmodels.panels.HomeViewModel
import app.simple.inure.viewmodels.panels.QuickAppsViewModel
import rikka.shizuku.Shizuku

class Home : ScopedFragment() {

    private lateinit var scrollView: EdgeEffectNestedScrollView
    private lateinit var navigationRecyclerView: GridRecyclerView
    private lateinit var quickAppsRecyclerView: CustomHorizontalRecyclerView

    private lateinit var homeViewModel: HomeViewModel
    private lateinit var quickAppViewModel: QuickAppsViewModel
    private lateinit var adapterHome: AdapterHome

    private var data: List<Pair<Int, Int>>? = null

    /**
     * Zinure: a cloud of bubbles, as on a smart watch, or (with "Shelf look") a shelf of tiles
     * that slides sideways, as on a TV launcher; upright, sideways, on TVs and PCs.
     */
    private var panel: app.simple.inure.zinure.panel.ZinureHomeSurface? = null

    private fun getHomeLayout(): Int {
        return when {
            DevelopmentPreferences.get(DevelopmentPreferences.CLASSIC_HOME) -> R.layout.fragment_home
            DevelopmentPreferences.get(DevelopmentPreferences.SHELF_HOME) -> R.layout.zinure_home_panel
            else -> R.layout.zinure_home_bubbles
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        val view = inflater.inflate(getHomeLayout(), container, false)

        panel = view.findViewById<app.simple.inure.zinure.panel.ZinurePanelView>(R.id.zinure_panel)
            ?: view.findViewById<app.simple.inure.zinure.panel.BubbleHomeView>(R.id.zinure_bubbles)
        if (panel == null) {
            scrollView = view.findViewById(R.id.home_scroll_view)
            quickAppsRecyclerView = view.findViewById(R.id.quick_app_recycler_view)
            navigationRecyclerView = view.findViewById(R.id.home_menu)
        }

        homeViewModel = ViewModelProvider(requireActivity())[HomeViewModel::class.java]
        quickAppViewModel = ViewModelProvider(requireActivity())[QuickAppsViewModel::class.java]

        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        if (MainPreferences.shouldShowChangeLogReminder()) {
            childFragmentManager.showChangesReminder()
        } else {
            MainPreferences.setChangeLogReminder(BuildConfig.VERSION_CODE)
        }

        panel?.callbacks = object : app.simple.inure.zinure.panel.ZinurePanelView.Callbacks {
            override fun onItem(item: app.simple.inure.zinure.panel.ZinurePanelView.Item, icon: ImageView) {
                val app = item.app
                if (app != null) openAppInfo(app, icon) else onMenu(item.key, icon)
            }

            override fun onItemLong(item: app.simple.inure.zinure.panel.ZinurePanelView.Item, icon: ImageView) {
                item.app?.let { childFragmentManager.showAppMenu(it) }
            }

            override fun onHeader(key: Int, view: ImageView) = onMenu(key, view)
        }

        homeViewModel.getMenuItems().observe(viewLifecycleOwner) {
            postponeEnterTransition()
            data = it

            panel?.let { panel ->
                panel.setMenu(it)
                (view.parent as? ViewGroup)?.doOnPreDraw {
                    startPostponedEnterTransition()
                }
                return@observe
            }

            adapterHome = AdapterHome(it)
            setLayoutManager()

            adapterHome.setOnAppInfoMenuCallback(object : AdapterHome.AdapterHomeMenuCallbacks {
                override fun onMenuItemClicked(source: Int, icon: ImageView) {
                    onMenu(source, icon)
                }
            })

            navigationRecyclerView.adapter = adapterHome

            if (AccessibilityPreferences.isAnimationReduced().invert()) {
                navigationRecyclerView.scheduleLayoutAnimation()
            } else {
                navigationRecyclerView.layoutAnimation = null
            }

            (view.parent as? ViewGroup)?.doOnPreDraw {
                startPostponedEnterTransition()
            }
        }

        quickAppViewModel.getQuickApps().observe(viewLifecycleOwner) {
            panel?.let { panel ->
                panel.setApps(it)
                return@observe
            }

            if (it.size.isZero()) {
                quickAppsRecyclerView.gone(false)
            } else {
                quickAppsRecyclerView.visible(false)
            }

            val adapterQuickApps = AdapterQuickApps(it as ArrayList<PackageInfo>)

            adapterQuickApps.seyOnQuickAppAdapterCallbackListener(object : AdapterQuickApps.Companion.QuickAppsAdapterCallbacks {
                override fun onQuickAppClicked(packageInfo: PackageInfo, icon: ImageView) {
                    openAppInfo(packageInfo, icon)
                }

                override fun onQuickAppLongClicked(packageInfo: PackageInfo, icon: ImageView, anchor: ViewGroup) {
                    childFragmentManager.showAppMenu(packageInfo)
                }
            })

            quickAppsRecyclerView.adapter = adapterQuickApps
        }
    }

    /** What a menu entry, a header button or a tile of the Zinure home opens. */
    private fun onMenu(source: Int, icon: ImageView) {
        when (source) {
            R.string.apps -> {
                openFragmentArc(Apps.newInstance(), icon, Apps.TAG)
            }

            R.string.analytics -> {
                openFragmentArc(Analytics.newInstance(), icon, Analytics.TAG)
            }

            R.string.zinure_games_title -> {
                openFragmentArc(app.simple.inure.zinure.games.Games.newInstance(), icon, app.simple.inure.zinure.games.Games.TAG)
            }

            R.string.zinure_hider_title -> {
                val hider = app.simple.inure.zinure.games.Shelf.HIDER
                openFragmentArc(app.simple.inure.zinure.games.Games.newInstance(hider), icon, hider.tag)
            }

            R.string.zinure_backup_title -> {
                startActivity(Intent(requireActivity(), app.simple.inure.zinure.backup.DataBackupActivity::class.java))
            }

            R.string.zinure_files_title -> {
                startActivity(Intent(requireActivity(), app.simple.inure.zinure.files.ProfileFilesActivity::class.java))
            }

            R.string.zinure_archive_title -> {
                startActivity(Intent(requireActivity(), app.simple.inure.zinure.files.ArchiveActivity::class.java))
            }

            R.string.terminal -> {
                val intent = Intent(requireActivity(), Term::class.java)
                if (BehaviourPreferences.isArcAnimationOn()) {
                    val options = ActivityOptionsCompat.makeSceneTransitionAnimation(requireActivity(), icon, icon.transitionName)
                    startActivity(intent, options.toBundle())
                } else {
                    startActivity(intent)
                }
            }

            R.string.usage_statistics -> {
                openFragmentArc(Statistics.newInstance(), icon, Statistics.TAG)
            }
            R.string.batch -> {
                openFragmentArc(Batch.newInstance(), icon, Batch.TAG)
            }

            R.string.notes -> {
                openFragmentArc(Notes.newInstance(), icon, Notes.TAG)
            }

            R.string.tags -> {
                openFragmentArc(Tags.newInstance(), icon, Tags.TAG)
            }

            R.string.untagged -> {
                openFragmentArc(Untagged.newInstance(), icon, Untagged.TAG)
            }

            R.string.music -> {
                openFragmentArc(Music.newInstance(), icon, Music.TAG)
            }

            R.string.recently_installed -> {
                openFragmentArc(RecentlyInstalled.newInstance(), icon, RecentlyInstalled.TAG)
            }

            R.string.recently_updated -> {
                openFragmentArc(RecentlyUpdated.newInstance(), icon, RecentlyUpdated.TAG)
            }

            R.string.most_used -> {
                openFragmentArc(MostUsed.newInstance(), icon, MostUsed.TAG)
            }

            R.string.uninstalled -> {
                openFragmentArc(Uninstalled.newInstance(), icon, Uninstalled.TAG)
            }

            R.string.disabled -> {
                openFragmentArc(Disabled.newInstance(), icon, Disabled.TAG)
            }

            R.string.foss -> {
                openFragmentArc(FOSS.newInstance(), icon, FOSS.TAG)
            }

            R.string.debloat -> {
                openFragmentArc(Debloat.newInstance(), icon, Debloat.TAG)
            }

            R.string.crash_report -> {
                openFragmentArc(StackTraces.newInstance(), icon, StackTraces.TAG)
            }

            R.string.battery_optimization -> {
                if (ConfigurationPreferences.isUsingRoot()) {
                    openFragmentArc(BatteryOptimization.newInstance(), icon, BatteryOptimization.TAG)
                } else
                    if (ConfigurationPreferences.isUsingShizuku()) {
                        if (Shizuku.pingBinder()) {
                            openFragmentArc(BatteryOptimization.newInstance(), icon, BatteryOptimization.TAG)
                        } else {
                            showWarning(Warnings.getShizukuFailedWarning(), goBack = false)
                        }
                    } else {
                        openFragmentArc(BatteryOptimization.newInstance(), icon, BatteryOptimization.TAG)
                    }
            }

            R.string.boot_manager -> {
                openFragmentArc(BootManager.newInstance(), icon, BootManager.TAG)
            }

            R.string.terminal_commands -> {
                openFragmentArc(TerminalCommands.newInstance(), icon, TerminalCommands.TAG)
            }

            R.string.APKs -> {
                openFragmentArc(APKs.newInstance(), icon, APKs.TAG)
            }

            // Header

            R.string.app_name -> {
                openWebPage(getString(R.string.credits))
            }

            R.string.search -> {
                openFragmentArc(Search.newInstance(firstLaunch = true), icon, Search.TAG)
            }

            R.string.preferences -> {
                Log.d(TAG, "onMenuItemClicked: ${icon.transitionName}")
                openFragmentArc(Preferences.newInstance(), icon, Preferences.TAG)
            }

            R.string.menus -> {
                childFragmentManager.showHomeMenu()
            }
        }
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        when (key) {
            HomePreferences.HOME_MENU_LAYOUT -> {
                if (panel == null) setLayoutManager()
            }
        }
    }

    private fun setLayoutManager() {
        // Clear the adapter
        navigationRecyclerView.adapter = null

        when (HomePreferences.getMenuLayout()) {
            PopupMenuLayout.GRID -> {
                val spanCount = getInteger(R.integer.span_count)
                val gridLayoutManager = GridLayoutManager(context, spanCount)

                gridLayoutManager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int): Int {
                        return if (data?.get(position)?.first?.isZero() == true || data?.get(position)?.first == 1) {
                            spanCount
                        } else {
                            1
                        }
                    }
                }

                navigationRecyclerView.layoutManager = gridLayoutManager
            }

            PopupMenuLayout.VERTICAL -> {
                navigationRecyclerView.layoutManager = LinearLayoutManager(requireContext())
            }
        }

        navigationRecyclerView.adapter = adapterHome

        if (AccessibilityPreferences.isAnimationReduced().invert()) {
            navigationRecyclerView.post {
                TransitionManager.beginDelayedTransition(navigationRecyclerView)
            }
        }
    }

    override fun onDestroyView() {
        panel?.callbacks = null
        panel = null
        super.onDestroyView()
    }

    override fun setupBackPressedDispatcher() {
        /* no-op */
    }

    companion object {
        fun newInstance(): Home {
            val args = Bundle()
            val fragment = Home()
            fragment.arguments = args
            return fragment
        }

        const val TAG = "Home"
    }
}
