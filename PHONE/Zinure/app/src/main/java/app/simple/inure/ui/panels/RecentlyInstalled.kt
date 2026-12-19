package app.simple.inure.ui.panels

import android.content.pm.PackageInfo
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.ViewModelProvider
import app.simple.inure.R
import app.simple.inure.adapters.home.AdapterRecentlyInstalled
import app.simple.inure.constants.BottomMenuConstants
import app.simple.inure.constants.BundleConstants
import app.simple.inure.decorations.overscroll.CustomVerticalRecyclerView
import app.simple.inure.dialogs.app.AppMenu
import app.simple.inure.extensions.fragments.ScopedFragment
import app.simple.inure.interfaces.adapters.AdapterCallbacks
import app.simple.inure.viewmodels.panels.HomeViewModel
import app.simple.inure.interfaces.menus.BottomMenuCallbacks
import app.simple.inure.zinure.apps.AppsArc
import app.simple.inure.zinure.ui.ZinureUi
import app.simple.inure.apk.utils.PackageUtils.getApplicationInstallTime
import app.simple.inure.preferences.FormattingPreferences

class RecentlyInstalled : ScopedFragment() {

    private var recyclerView: CustomVerticalRecyclerView? = null

    // Zinure: the apps on a curve, and the app chosen there (the list is made anew on the way
    // back from an app's page, and that app is chosen again).
    private var arc: AppsArc? = null
    private var arcChosen: String? = null
    private var adapterRecentlyInstalled: AdapterRecentlyInstalled? = null
    private lateinit var homeViewModel: HomeViewModel

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        if (AppsArc.wanted()) {
            homeViewModel = ViewModelProvider(requireActivity())[HomeViewModel::class.java]
            val a = AppsArc(this, inflater, container, getString(R.string.recently_installed), ZinureUi(requireContext()).dpi(AppsArc.MENU_ROOM),
                            { openAppSearch() },
                            { app, icon -> openAppInfo(app, icon) },
                            { app, _ -> runCatching { AppMenu.newInstance(app).show(childFragmentManager, AppMenu.TAG) } })
            arc = a
            return a.root
        }

        val view = inflater.inflate(R.layout.fragment_recently_installed, container, false)

        recyclerView = view.findViewById(R.id.recently_installed_recycler_view)
        adapterRecentlyInstalled = AdapterRecentlyInstalled()

        homeViewModel = ViewModelProvider(requireActivity())[HomeViewModel::class.java]

        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        if (homeViewModel.shouldShowRecentlyInstalledLoader()) {
            showLoader(manualOverride = true)
        }

        homeViewModel.getRecentlyInstalled().observe(viewLifecycleOwner) {
            postponeEnterTransition()
            hideLoader()

            adapterRecentlyInstalled?.apps = it
            recyclerView?.adapter = adapterRecentlyInstalled
            arc?.submit(it, String.format(getString(R.string.total_apps), it.size), arcChosen, sub = { p -> p.getApplicationInstallTime(requireContext(), FormattingPreferences.getDateFormat()) })

            (view.parent as? ViewGroup)?.doOnPreDraw {
                startPostponedEnterTransition()
            }

            adapterRecentlyInstalled?.setOnItemClickListener(object : AdapterCallbacks {
                override fun onAppClicked(packageInfo: PackageInfo, icon: ImageView) {
                    openAppInfo(packageInfo, icon)
                }

                override fun onAppLongPressed(packageInfo: PackageInfo, icon: ImageView) {
                    try {
                        AppMenu.newInstance(packageInfo)
                            .show(childFragmentManager, AppMenu.TAG)
                    } catch (e: IllegalStateException) {
                        e.printStackTrace()
                    }
                }
            })

            val onMenu = BottomMenuCallbacks { id, _ ->
                when (id) {
                    R.drawable.ic_settings -> {
                        openFragmentSlide(Preferences.newInstance(), Preferences.TAG)
                    }
                    R.drawable.ic_search -> {
                        openFragmentSlide(Search.newInstance(true), Search.TAG)
                    }
                    R.drawable.ic_refresh -> {
                        showLoader(manualOverride = true)
                        homeViewModel.refreshPackageData()
                    }
                }
            }

            // Inure's list hides the menu while it scrolls; the curve sets it up once.
            recyclerView?.let { bottomRightCornerMenu?.initBottomMenuWithRecyclerView(BottomMenuConstants.getGenericBottomMenuItems(), it, onMenu) }
            arc?.menu(bottomRightCornerMenu, BottomMenuConstants.getGenericBottomMenuItems(), onMenu)
        }
    }

    override fun onDestroyView() {
        arc?.chosen?.let { arcChosen = it }
        arc = null
        recyclerView = null
        super.onDestroyView()
    }

    companion object {
        fun newInstance(loading: Boolean = false): RecentlyInstalled {
            val args = Bundle()
            val fragment = RecentlyInstalled()
            args.putBoolean(BundleConstants.LOADING, loading)
            fragment.arguments = args
            return fragment
        }

        const val TAG = "recently_installed"
    }
}
