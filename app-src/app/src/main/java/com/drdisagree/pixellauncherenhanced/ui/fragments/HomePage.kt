package com.drdisagree.pixellauncherenhanced.ui.fragments

import android.os.Bundle
import android.view.View
import androidx.core.view.doOnPreDraw
import com.drdisagree.pixellauncherenhanced.R
import com.drdisagree.pixellauncherenhanced.data.common.Constants.XPOSED_HOOK_CHECK
import com.drdisagree.pixellauncherenhanced.ui.base.ControlledPreferenceFragmentCompat
import com.drdisagree.pixellauncherenhanced.ui.preferences.DashboardHeroPreference
import com.drdisagree.pixellauncherenhanced.ui.preferences.HookCheckPreference
import com.drdisagree.pixellauncherenhanced.ui.preferences.UpdateBannerPreference
import com.drdisagree.pixellauncherenhanced.utils.AppUtils
class HomePage : ControlledPreferenceFragmentCompat() {

    private var hookCheckPreference: HookCheckPreference? = null

    override val title: String
        get() = getString(R.string.app_name)

    override val backButtonEnabled: Boolean
        get() = false

    override val layoutResource: Int
        get() = R.xml.home_page

    override val hasMenu: Boolean
        get() = false

    override val themeResource: Int
        get() = R.style.PrefsThemeCollapsingToolbar

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        super.onCreatePreferences(savedInstanceState, rootKey)

        findPreference<HookCheckPreference>(XPOSED_HOOK_CHECK)?.apply {
            hookCheckPreference = this

            setOnPreferenceClickListener {
                if (!AppUtils.isPixelLauncherSelected) {
                    AppUtils.openLauncherSettings(requireContext())
                } else {
                    HookCheckPreference.showHelp(requireContext())
                }
                true
            }

            initializeHookCheck()
        }

        findPreference<UpdateBannerPreference>(UPDATE_BANNER)?.isVisible = false
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        postponeEnterTransition()
        view.doOnPreDraw { startPostponedEnterTransition() }
    }

    override fun updateScreen(key: String?) {
        super.updateScreen(key)
        findPreference<DashboardHeroPreference>(DASHBOARD_HERO)?.refresh()
        findPreference<UpdateBannerPreference>(UPDATE_BANNER)?.isVisible = false
    }

    override fun onResume() {
        super.onResume()

        HookCheckPreference.isHooked = false
        hookCheckPreference?.initializeHookCheck()
    }

    companion object {
        private const val DASHBOARD_HERO = "dashboard_hero"
        private const val UPDATE_BANNER = "update_banner"
    }
}
