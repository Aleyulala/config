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
import app.simple.inure.adapters.home.AdapterDisabled
import app.simple.inure.constants.BottomMenuConstants
import app.simple.inure.decorations.overscroll.CustomVerticalRecyclerView
import app.simple.inure.dialogs.app.AppMenu
import app.simple.inure.extensions.fragments.ScopedFragment
import app.simple.inure.interfaces.adapters.AdapterCallbacks
import app.simple.inure.viewmodels.panels.HomeViewModel
import app.simple.inure.zinure.profiles.ProfileAppMenu
import app.simple.inure.zinure.profiles.ProfilePicker
import app.simple.inure.interfaces.menus.BottomMenuCallbacks
import app.simple.inure.zinure.apps.AppsArc
import app.simple.inure.zinure.ui.ZinureUi

class Disabled : ScopedFragment() {

    private var recyclerView: CustomVerticalRecyclerView? = null

    // Zinure: the apps on a curve, and the app chosen there (the list is made anew on the way
    // back from an app's page, and that app is chosen again).
    private var arc: AppsArc? = null
    private var arcChosen: String? = null
    private var adapterDisabled: AdapterDisabled? = null
    private lateinit var homeViewModel: HomeViewModel

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        if (AppsArc.wanted()) {
            homeViewModel = ViewModelProvider(requireActivity())[HomeViewModel::class.java]
            val a = AppsArc(this, inflater, container, getString(R.string.disabled), ZinureUi(requireContext()).dpi(AppsArc.MENU_ROOM),
                            { openAppSearch() },
                            { app, icon -> openApp(app, icon) }, { app, _ -> appMenu(app) })
            arc = a
            return a.root
        }

        val view = inflater.inflate(R.layout.fragment_disabled, container, false)

        recyclerView = view.findViewById(R.id.disabled_recycler_view)
        adapterDisabled = AdapterDisabled()

        homeViewModel = ViewModelProvider(requireActivity())[HomeViewModel::class.java]

        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        if (homeViewModel.shouldShowDisabledLoader()) {
            showLoader(manualOverride = true)
        }

        homeViewModel.getDisabledProblem().observe(viewLifecycleOwner) {
            if (!it.isNullOrEmpty()) {
                hideLoader()
                showWarning(it, false)
                homeViewModel.clearDisabledProblem()
            }
        }

        homeViewModel.getDisabledApps().observe(viewLifecycleOwner) {
            postponeEnterTransition()
            hideLoader()

            adapterDisabled?.apps = it
            recyclerView?.adapter = adapterDisabled
            arc?.submit(it, String.format(getString(R.string.total_apps), it.size), arcChosen)

            (view.parent as? ViewGroup)?.doOnPreDraw {
                startPostponedEnterTransition()
            }

            adapterDisabled?.setOnItemClickListener(object : AdapterCallbacks {
                override fun onAppClicked(packageInfo: PackageInfo, icon: ImageView) {
                    openApp(packageInfo, icon)
                }

                override fun onAppLongPressed(packageInfo: PackageInfo, icon: ImageView) {
                    appMenu(packageInfo)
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
                    R.drawable.ic_people -> {
                        ProfilePicker.show(this@Disabled, ProfilePicker.DISABLED) { reloadDisabled() }
                    }
                }
            }

            // Inure's list hides the menu while it scrolls; the curve sets it up once.
            recyclerView?.let { bottomRightCornerMenu?.initBottomMenuWithRecyclerView(BottomMenuConstants.getDisabledMenuItems(), it, onMenu) }
            arc?.menu(bottomRightCornerMenu, BottomMenuConstants.getDisabledMenuItems(), onMenu)
        }
    }

    /**
     * Zinure: another profile's app gets that profile's actions, not App Info (whose actions
     * all go to this profile).
     */
    private fun openApp(app: PackageInfo, icon: ImageView) {
        ProfilePicker.userOf(app)?.let { user ->
            ProfileAppMenu.show(this, app, user) { reloadDisabled() }
        } ?: openAppInfo(app, icon)
    }

    private fun appMenu(app: PackageInfo) {
        ProfilePicker.userOf(app)?.let { user ->
            ProfileAppMenu.show(this, app, user) { reloadDisabled() }
        } ?: AppMenu.newInstance(app).show(childFragmentManager, AppMenu.TAG)
    }

    private fun reloadDisabled() {
        showLoader(manualOverride = true)
        homeViewModel.refreshDisabledApps()
    }

    override fun onDestroyView() {
        arc?.chosen?.let { arcChosen = it }
        arc = null
        recyclerView = null
        super.onDestroyView()
    }

    companion object {
        fun newInstance(): Disabled {
            val args = Bundle()
            val fragment = Disabled()
            fragment.arguments = args
            return fragment
        }

        const val TAG = "disabled"
    }
}
