package com.drdisagree.pixellauncherenhanced.ui.fragments

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.core.view.doOnPreDraw
import com.drdisagree.pixellauncherenhanced.R
import com.drdisagree.pixellauncherenhanced.data.common.Constants.XPOSED_HOOK_CHECK
import com.drdisagree.pixellauncherenhanced.data.config.RPrefs
import com.drdisagree.pixellauncherenhanced.ui.base.ControlledPreferenceFragmentCompat
import com.drdisagree.pixellauncherenhanced.ui.preferences.DashboardHeroPreference
import com.drdisagree.pixellauncherenhanced.ui.preferences.HookCheckPreference
import com.drdisagree.pixellauncherenhanced.ui.preferences.MasterSwitchPreference
import com.drdisagree.pixellauncherenhanced.ui.preferences.UpdateBannerPreference
import com.drdisagree.pixellauncherenhanced.utils.EnhancementsSwitch
import com.drdisagree.pixellauncherenhanced.utils.LauncherUtils.restartLauncher

class HomePage : ControlledPreferenceFragmentCompat() {

    private var hookCheckPreference: HookCheckPreference? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val startTimeout = Runnable { setStarting(false) }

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
                HookCheckPreference.showHelp(requireContext())
                true
            }

            initializeHookCheck()
        }

        findPreference<MasterSwitchPreference>(ENHANCEMENTS_SWITCH)
            ?.setOnPreferenceChangeListener { _, newValue -> onSwitched(newValue as Boolean) }

        findPreference<UpdateBannerPreference>(UPDATE_BANNER)?.isVisible = false
    }

    private fun onSwitched(enabled: Boolean): Boolean {
        val context = requireContext()
        if (!EnhancementsSwitch.setEnabled(context, enabled)) return false

        RPrefs.putBoolean(XPOSED_HOOK_CHECK, false)
        setStarting(enabled)
        // The hooks load or stay out when the launcher starts.
        context.restartLauncher()
        checkHooks()
        return true
    }

    /** The launcher needs a moment to come back with the hooks, which is not an error yet. */
    private fun setStarting(starting: Boolean) {
        mainHandler.removeCallbacks(startTimeout)
        if (starting) mainHandler.postDelayed(startTimeout, START_TIMEOUT_MS)
        findPreference<DashboardHeroPreference>(DASHBOARD_HERO)?.starting = starting
    }

    private fun checkHooks() {
        HookCheckPreference.isHooked = false
        hookCheckPreference?.initializeHookCheck()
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

        // Settings may have changed it meanwhile.
        findPreference<MasterSwitchPreference>(ENHANCEMENTS_SWITCH)?.isChecked =
            EnhancementsSwitch.isEnabled(requireContext())
        findPreference<DashboardHeroPreference>(DASHBOARD_HERO)?.refresh()

        checkHooks()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(startTimeout)
        super.onDestroy()
    }

    companion object {
        private const val START_TIMEOUT_MS = 6000L
        private const val ENHANCEMENTS_SWITCH = "enhancements_switch"
        private const val DASHBOARD_HERO = "dashboard_hero"
        private const val UPDATE_BANNER = "update_banner"
    }
}
