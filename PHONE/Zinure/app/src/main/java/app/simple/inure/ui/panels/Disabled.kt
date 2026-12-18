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

class Disabled : ScopedFragment() {

    private lateinit var recyclerView: CustomVerticalRecyclerView
    private var adapterDisabled: AdapterDisabled? = null
    private lateinit var homeViewModel: HomeViewModel

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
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
            recyclerView.adapter = adapterDisabled

            (view.parent as? ViewGroup)?.doOnPreDraw {
                startPostponedEnterTransition()
            }

            adapterDisabled?.setOnItemClickListener(object : AdapterCallbacks {
                override fun onAppClicked(packageInfo: PackageInfo, icon: ImageView) {
                    // Zinure: another profile's app gets that profile's actions, not App Info
                    // (whose actions all go to this profile).
                    ProfilePicker.userOf(packageInfo)?.let { user ->
                        ProfileAppMenu.show(this@Disabled, packageInfo, user) { reloadDisabled() }
                    } ?: openAppInfo(packageInfo, icon)
                }

                override fun onAppLongPressed(packageInfo: PackageInfo, icon: ImageView) {
                    ProfilePicker.userOf(packageInfo)?.let { user ->
                        ProfileAppMenu.show(this@Disabled, packageInfo, user) { reloadDisabled() }
                    } ?: AppMenu.newInstance(packageInfo)
                        .show(childFragmentManager, AppMenu.TAG)
                }
            })

            bottomRightCornerMenu?.initBottomMenuWithRecyclerView(BottomMenuConstants.getDisabledMenuItems(), recyclerView) { id, _ ->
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
        }
    }

    private fun reloadDisabled() {
        showLoader(manualOverride = true)
        homeViewModel.refreshDisabledApps()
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
