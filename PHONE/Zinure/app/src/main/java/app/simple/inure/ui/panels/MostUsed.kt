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
import app.simple.inure.adapters.home.AdapterMostUsed
import app.simple.inure.constants.BottomMenuConstants
import app.simple.inure.constants.BundleConstants
import app.simple.inure.decorations.overscroll.CustomVerticalRecyclerView
import app.simple.inure.dialogs.app.AppMenu
import app.simple.inure.dialogs.miscellaneous.UsageStatsPermission
import app.simple.inure.dialogs.miscellaneous.UsageStatsPermission.Companion.showUsageStatsPermissionDialog
import app.simple.inure.extensions.fragments.ScopedFragment
import app.simple.inure.interfaces.adapters.AdapterCallbacks
import app.simple.inure.util.PermissionUtils.checkForUsageAccessPermission
import app.simple.inure.viewmodels.panels.HomeViewModel
import app.simple.inure.interfaces.menus.BottomMenuCallbacks
import app.simple.inure.zinure.apps.AppsArc
import app.simple.inure.zinure.ui.ZinureUi
import java.util.concurrent.TimeUnit

class MostUsed : ScopedFragment() {

    private var recyclerView: CustomVerticalRecyclerView? = null

    // Zinure: the apps on a curve, and the app chosen there (the list is made anew on the way
    // back from an app's page, and that app is chosen again).
    private var arc: AppsArc? = null
    private var arcChosen: String? = null
    private lateinit var homeViewModel: HomeViewModel
    private lateinit var adapterMostUsed: AdapterMostUsed

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        if (AppsArc.wanted()) {
            homeViewModel = ViewModelProvider(requireActivity())[HomeViewModel::class.java]
            val a = AppsArc(this, inflater, container, getString(R.string.most_used), ZinureUi(requireContext()).dpi(AppsArc.MENU_ROOM),
                            { openAppSearch() },
                            { app, icon -> openAppInfo(app, icon) },
                            { app, _ -> AppMenu.newInstance(app).show(childFragmentManager, AppMenu.TAG) })
            arc = a
            return a.root
        }

        val view = inflater.inflate(R.layout.fragment_most_used, container, false)

        recyclerView = view.findViewById(R.id.most_used_recycler_view)
        homeViewModel = ViewModelProvider(requireActivity())[HomeViewModel::class.java]

        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        if (homeViewModel.shouldShowMostUsedLoader()) {
            showLoader(manualOverride = true)
        }

        if (!requireContext().checkForUsageAccessPermission()) {
            childFragmentManager.showUsageStatsPermissionDialog()
                .setOnUsageStatsPermissionCallbackListener(
                        object : UsageStatsPermission.Companion.UsageStatsPermissionCallbacks {
                            override fun onClosedAfterGrant() {
                                showLoader(manualOverride = true)
                                homeViewModel.refreshMostUsed()
                            }
                        })
        }

        homeViewModel.getMostUsed().observe(viewLifecycleOwner) {
            postponeEnterTransition()
            hideLoader()

            adapterMostUsed = AdapterMostUsed(it)
            recyclerView?.adapter = adapterMostUsed
            val used = it.associate { s -> s.packageInfo?.packageName to s.totalTimeUsed }
            arc?.submit(it.mapNotNull { s -> s.packageInfo }, String.format(getString(R.string.total_apps), it.size), arcChosen,
                        sub = { p -> usedFor(used[p.packageName]) })

            (view.parent as? ViewGroup)?.doOnPreDraw {
                startPostponedEnterTransition()
            }

            adapterMostUsed.setCallback(object : AdapterCallbacks {
                override fun onAppClicked(packageInfo: PackageInfo, icon: ImageView) {
                    openAppInfo(packageInfo, icon)
                }

                override fun onAppLongPressed(packageInfo: PackageInfo, icon: ImageView) {
                    AppMenu.newInstance(packageInfo)
                        .show(childFragmentManager, AppMenu.TAG)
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
                        homeViewModel.refreshMostUsed()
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

    /** What Inure's list says under an app: how long it was used. */
    private fun usedFor(ms: Long?): String? {
        ms ?: return null
        val unit = TimeUnit.MILLISECONDS
        return when {
            unit.toSeconds(ms) < 60 -> getString(R.string.used_for_seconds, unit.toSeconds(ms).toString())
            unit.toMinutes(ms) < 60 -> getString(R.string.used_for_short, unit.toMinutes(ms).toString())
            else -> getString(R.string.used_for_long, unit.toHours(ms).toString(), (unit.toMinutes(ms) % 60).toString())
        }
    }

    companion object {
        fun newInstance(loader: Boolean = false): MostUsed {
            val args = Bundle()
            val fragment = MostUsed()
            args.putBoolean(BundleConstants.LOADING, loader)
            fragment.arguments = args
            return fragment
        }

        const val TAG = "most_used"
    }
}
