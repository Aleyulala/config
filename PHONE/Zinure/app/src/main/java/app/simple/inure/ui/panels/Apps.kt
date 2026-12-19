package app.simple.inure.ui.panels

import android.content.SharedPreferences
import android.content.pm.PackageInfo
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.ViewModelProvider
import app.simple.inure.R
import app.simple.inure.adapters.ui.AdapterApps
import app.simple.inure.apk.utils.PackageUtils.isAppStopped
import app.simple.inure.apk.utils.PackageUtils.isInstalled
import app.simple.inure.apk.utils.PackageUtils.safeApplicationInfo
import app.simple.inure.constants.BottomMenuConstants
import app.simple.inure.constants.BundleConstants
import app.simple.inure.constants.SortConstant
import app.simple.inure.decorations.overscroll.CustomVerticalRecyclerView
import app.simple.inure.decorations.overscroll.VerticalListViewHolder
import app.simple.inure.dialogs.app.AppMenu.Companion.showAppMenu
import app.simple.inure.dialogs.apps.AppsMenu.Companion.newAppsMenuInstance
import app.simple.inure.dialogs.apps.AppsSort.Companion.showAppsSortDialog
import app.simple.inure.dialogs.miscellaneous.GenerateAppData.Companion.showGeneratedDataTypeSelector
import app.simple.inure.extensions.fragments.ScopedFragment
import app.simple.inure.glide.util.ImageLoader.loadAppIcon
import app.simple.inure.interfaces.adapters.AdapterCallbacks
import app.simple.inure.interfaces.menus.BottomMenuCallbacks
import app.simple.inure.preferences.AppsPreferences
import app.simple.inure.ui.viewers.HTML
import app.simple.inure.ui.viewers.JSON
import app.simple.inure.ui.viewers.Markdown
import app.simple.inure.ui.viewers.XML
import app.simple.inure.util.FileUtils.toFileOrNull
import app.simple.inure.util.NullSafety.isNotNull
import app.simple.inure.util.RecyclerViewUtils
import app.simple.inure.util.StringUtils.endsWithAny
import app.simple.inure.util.Sort
import app.simple.inure.viewmodels.panels.AppsViewModel
import app.simple.inure.zinure.apps.AppsArc
import app.simple.inure.zinure.panel.ShelfPage
import app.simple.inure.zinure.panel.TileShelf
import app.simple.inure.zinure.ui.ZinureUi

class Apps : ScopedFragment() {

    /** Inure's list; null when the apps are tiles of one shelf (Zinure, as the home screen). */
    private var appsListRecyclerView: CustomVerticalRecyclerView? = null

    // Zinure: the shelf of tiles, the list's head above it and the apps by package name.
    private var page: ShelfPage? = null
    private var header: VerticalListViewHolder? = null
    private var byPackage: Map<String, PackageInfo> = emptyMap()
    private var menuShown = false

    // Zinure: the apps on a curve, and the app last chosen there (the list is made anew on the
    // way back from its page, and that app is chosen again).
    private var arc: AppsArc? = null
    private var arcChosen: String? = null
    private lateinit var adapter: AdapterApps
    private lateinit var appsViewModel: AppsViewModel

    private val generatedDataTextExtension = arrayOf(".xml", ".txt", ".csv")
    private val markdownExtensions = arrayOf(".md", ".markdown")
    private val jsonExtension = ".json"
    private val htmlExtension = ".html"

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        appsViewModel = ViewModelProvider(requireActivity())[AppsViewModel::class.java]

        if (AppsArc.wanted()) {
            return AppsArc(this, inflater, container, getString(R.string.apps), menuRoom(), {
                openFragmentSlide(Search.newInstance(true), Search.TAG)
            }, { app, icon ->
                openFragmentArc(AppInfo.newInstance(app), icon, AppInfo.TAG)
            }, { app, _ ->
                childFragmentManager.showAppMenu(app)
            }).also { arc = it }.root
        }
        if (ShelfPage.wanted()) return shelfView(inflater, container)

        val view = inflater.inflate(R.layout.fragment_all_apps, container, false)

        appsListRecyclerView = view.findViewById(R.id.all_apps_recycler_view)

        return view
    }

    /** Zinure: the apps as tiles of one shelf that slides sideways, as the home screen. */
    private fun shelfView(inflater: LayoutInflater, container: ViewGroup?): View {
        val view = inflater.inflate(R.layout.zinure_fragment_shelf, container, false)
        val ui = ZinureUi(requireContext())
        val tiles = TileShelf(requireContext(), ui, captions = false)
        val p = ShelfPage(requireContext(), ui, tiles, ui.dpi(120), insets = true)
        view.findViewById<FrameLayout>(R.id.zinure_shelf_host)
            .addView(p, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        tiles.loadIcon = { icon, row ->
            byPackage[row.tag]?.let { app ->
                icon.transitionName = app.packageName
                if (app.isInstalled()) {
                    icon.loadAppIcon(app.packageName, app.safeApplicationInfo.enabled || app.isAppStopped())
                } else {
                    icon.loadAppIcon(app.packageName, false, app.safeApplicationInfo.sourceDir.toFileOrNull())
                }
            }
            true
        }
        // By the package the tile stands for, never by where it sits.
        tiles.onTap = { row, long, tile ->
            byPackage[row.tag]?.let { app ->
                if (long) {
                    childFragmentManager.showAppMenu(app)
                } else {
                    openFragmentArc(AppInfo.newInstance(app), tile.icon, AppInfo.TAG)
                }
            }
        }
        page = p
        return view
    }

    /** Zinure: shows [apps] on the shelf, with the list's head (how many, sorted by what) above. */
    private fun showTiles(apps: ArrayList<PackageInfo>) {
        val p = page ?: return
        val h = header ?: adapter.onCreateViewHolder(p, RecyclerViewUtils.TYPE_HEADER).also {
            header = it
            p.setTop(it.itemView)
        }
        adapter.onBindViewHolder(h, 0)
        byPackage = apps.associateBy { it.packageName }
        p.shelf.submit(apps.map {
            ZinureUi.Row(0, it.safeApplicationInfo.name ?: it.packageName, accent = true,
                         dim = !it.safeApplicationInfo.enabled, tag = it.packageName)
        })
    }

    /** Room for the floating menu under the curve. */
    private fun menuRoom() = ZinureUi(requireContext()).dpi(AppsArc.MENU_ROOM)

    /** Zinure: shows [apps] on the curve, with how many and how they are sorted under the title. */
    private fun showArc(apps: ArrayList<PackageInfo>) {
        val a = arc ?: return
        val parts = listOf(String.format(getString(R.string.total_apps), apps.size), category(), sorting())
        a.submit(apps, parts.filterNot { it.isNullOrEmpty() }.joinToString(" · "), arcChosen)
    }

    /** What Inure's list writes in its head: which apps; said only when only some are shown. */
    private fun category(): String? = when (AppsPreferences.getAppsType()) {
        SortConstant.USER -> getString(R.string.user)
        SortConstant.SYSTEM -> getString(R.string.system)
        else -> null
    }

    /** What Inure's list writes in its head: how the apps are sorted. */
    private fun sorting(): String? {
        val by = when (AppsPreferences.getSortStyle()) {
            Sort.NAME -> R.string.name
            Sort.PACKAGE_NAME -> R.string.package_name
            Sort.INSTALL_DATE -> R.string.install_date
            Sort.SIZE -> R.string.app_size
            Sort.UPDATE_DATE -> R.string.update_date
            Sort.TARGET_SDK -> R.string.target_sdk
            Sort.MIN_SDK -> R.string.minimum_sdk
            else -> return null
        }
        return getString(R.string.zinure_apps_sort, getString(by))
    }

    override fun onDestroyView() {
        arc?.chosen?.let { arcChosen = it }
        arc = null
        page = null
        header = null
        menuShown = false
        appsListRecyclerView = null
        super.onDestroyView()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        postponeEnterTransition()

        if (appsViewModel.shouldShowLoader()) {
            showLoader(manualOverride = true)
        }

        appsViewModel.getAppData().observe(viewLifecycleOwner) { it ->
            postponeEnterTransition()
            hideLoader()

            adapter = AdapterApps(it)
            appsListRecyclerView?.adapter = adapter
            showTiles(it)
            showArc(it)

            (view.parent as? ViewGroup)?.doOnPreDraw {
                startPostponedEnterTransition()
            }

            adapter.setOnItemClickListener(object : AdapterCallbacks {
                override fun onAppClicked(packageInfo: PackageInfo, icon: ImageView) {
                    openFragmentArc(AppInfo.newInstance(packageInfo), icon, AppInfo.TAG)
                }

                override fun onAppLongPressed(packageInfo: PackageInfo, icon: ImageView) {
                    childFragmentManager.showAppMenu(packageInfo)
                }
            })

            val onMenu = BottomMenuCallbacks { id, _ ->
                when (id) {
                    R.drawable.ic_filter -> {
                        childFragmentManager.showAppsSortDialog()
                    }

                    R.drawable.ic_settings -> {
                        childFragmentManager.newAppsMenuInstance().setOnGenerateListClicked {
                            if ((appsViewModel.getAppData().value ?: it).isNotEmpty()) {
                                childFragmentManager.showGeneratedDataTypeSelector().onGenerateData {
                                    showLoader(manualOverride = true)
                                    kotlin.runCatching {
                                        appsViewModel.generateAppsData(appsViewModel.getAppData().value ?: it)

                                    }.onFailure {
                                        showWarning(it.message ?: "Failed to generate data", goBack = false)
                                    }
                                }
                            } else {
                                showWarning("ERR: empty list", goBack = false)
                            }
                        }
                    }

                    R.drawable.ic_search -> {
                        openFragmentSlide(Search.newInstance(true), Search.TAG)
                    }

                    R.drawable.ic_refresh -> {
                        showLoader(manualOverride = true)
                        appsViewModel.refreshPackageData()
                    }
                }
            }

            val list = appsListRecyclerView
            if (list != null) {
                bottomRightCornerMenu?.initBottomMenuWithRecyclerView(BottomMenuConstants.getAllAppsBottomMenuItems(), list, onMenu)
            } else if (!menuShown) {
                // The shelf slides sideways: the menu is not hidden by scrolling, and is set up
                // once (a new sort or filter brings new data, not a new menu).
                menuShown = true
                bottomRightCornerMenu?.initBottomMenu(BottomMenuConstants.getAllAppsBottomMenuItems(), onMenu)
            }
        }

        appsViewModel.getGeneratedDataPath().observe(viewLifecycleOwner) { path ->
            if (path.isNotNull()) {
                hideLoader()

                /**
                 * We are using empty [PackageInfo] object because we don't want to show
                 * any app info in the toolbar, it's a file viewer for data generated by
                 * the app itself.
                 *
                 * isRaw = true because we are using the viewer for special purpose
                 * of viewing the generated data
                 */
                when {
                    path.endsWithAny(*generatedDataTextExtension) -> {
                        openFragmentSlide(XML.newInstance(PackageInfo(), false /* Not needed? */, path, true), XML.TAG)
                    }

                    path.endsWith(htmlExtension) -> {
                        openFragmentSlide(HTML.newInstance(PackageInfo(), path, true), HTML.TAG)
                    }

                    path.endsWith((jsonExtension)) -> {
                        openFragmentSlide(JSON.newInstance(PackageInfo(), path, true), JSON.TAG)
                    }

                    path.endsWithAny(*markdownExtensions) -> {
                        openFragmentSlide(Markdown.newInstance(PackageInfo(), path, true), Markdown.TAG)
                    }
                }

                appsViewModel.clearGeneratedAppsDataLiveData()
            } else {
                hideLoader()
            }
        }
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        when (key) {
            AppsPreferences.SORT_STYLE,
            AppsPreferences.IS_SORTING_REVERSED,
            AppsPreferences.APPS_CATEGORY,
            AppsPreferences.APPS_FILTER,
            AppsPreferences.COMBINE_FILTER,
            AppsPreferences.FILTER_STYLE,
            AppsPreferences.APPS_TYPE -> {
                appsViewModel.loadAppData()
            }
        }
    }

    companion object {
        fun newInstance(loading: Boolean = false): Apps {
            val args = Bundle()
            val fragment = Apps()
            args.putBoolean(BundleConstants.LOADING, loading)
            fragment.arguments = args
            return fragment
        }

        const val TAG = "Apps"
    }
}
