package com.drdisagree.pixellauncherenhanced.ui.fragments

import android.content.SharedPreferences
import android.os.Bundle
import android.provider.Settings
import androidx.preference.Preference
import com.drdisagree.pixellauncherenhanced.R
import com.drdisagree.pixellauncherenhanced.data.config.RPrefs
import com.drdisagree.pixellauncherenhanced.ui.base.ControlledPreferenceFragmentCompat
import com.drdisagree.pixellauncherenhanced.ui.preferences.ListPreference
import com.drdisagree.pixellauncherenhanced.ui.preferences.SliderPreference
import com.drdisagree.pixellauncherenhanced.ui.preferences.SwitchPreference
import com.drdisagree.pixellauncherenhanced.ui.preferences.YukiGlassPreviewPreference
import com.drdisagree.pixellauncherenhanced.utils.Messages

/**
 * System-wide Liquid Glass, Frosted Blur (ColorOS), and Standard Blur control center
 * ("Yuki's Addons"). Writes directly to Settings.Secure (which WindowManagerService mirrors
 * live to persist.sys.yuki.glass.* for SurfaceFlinger RenderEngine, SystemUI, Settings, and
 * Pixel Launcher with zero reboot required).
 */
class YukiAddonsMods : ControlledPreferenceFragmentCompat() {

    override val title: String
        get() = getString(R.string.fragment_yuki_addons_title)

    override val backButtonEnabled: Boolean
        get() = true

    override val layoutResource: Int
        get() = R.xml.yuki_addons_mods

    override val hasMenu: Boolean
        get() = false

    override val themeResource: Int
        get() = R.style.PrefsThemeCollapsingToolbar

    private var previewPref: YukiGlassPreviewPreference? = null
    private var hydrating = false

    private val secureSyncListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (hydrating || key == null) return@OnSharedPreferenceChangeListener
        if (key in BOOL_DEFAULTS) {
            val v = if (RPrefs.getBoolean(key, BOOL_DEFAULTS[key]!!)) 1 else 0
            writeSecureInt(key, v)
            previewPref?.refresh()
        } else if (key in LIST_DEFAULTS) {
            val v = RPrefs.getString(key, LIST_DEFAULTS[key]!!)?.toIntOrNull()
                ?: LIST_DEFAULTS[key]!!.toInt()
            writeSecureInt(key, v)
            previewPref?.refresh()
        } else if (key in SLIDER_DEFAULTS) {
            val v = RPrefs.getSliderInt(key, SLIDER_DEFAULTS[key]!!)
            writeSecureInt(key, v)
            previewPref?.refresh()
        }
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        hydratePrefsFromSecure()
        super.onCreatePreferences(savedInstanceState, rootKey)
        bindInteractivePrefs()
    }

    private fun bindInteractivePrefs() {
        previewPref = findPreference("yuki_glass_live_preview")

        for ((key, _) in SLIDER_DEFAULTS) {
            findPreference<SliderPreference>(key)?.onSlide = { value ->
                writeSecureInt(key, value)
                previewPref?.refresh()
            }
        }

        findPreference<Preference>("yuki_glass_reset_defaults")?.setOnPreferenceClickListener {
            resetAllToDefaults()
            true
        }
    }

    override fun onResume() {
        super.onResume()
        RPrefs.getPrefs.registerOnSharedPreferenceChangeListener(secureSyncListener)
        previewPref?.refresh()
    }

    override fun onPause() {
        RPrefs.getPrefs.unregisterOnSharedPreferenceChangeListener(secureSyncListener)
        super.onPause()
    }

    private fun hydratePrefsFromSecure() {
        val ctx = context ?: return
        val cr = ctx.contentResolver
        hydrating = true
        try {
            for ((key, def) in BOOL_DEFAULTS) {
                val value = Settings.Secure.getInt(cr, key, if (def) 1 else 0) != 0
                RPrefs.putBoolean(key, value)
            }
            for ((key, def) in LIST_DEFAULTS) {
                val defInt = def.toInt()
                val value = Settings.Secure.getInt(cr, key, defInt)
                RPrefs.putString(key, value.toString())
            }
            for ((key, def) in SLIDER_DEFAULTS) {
                val value = Settings.Secure.getInt(cr, key, def)
                RPrefs.putString(key, """{"":[${value.toFloat()}]}""")
            }
        } finally {
            hydrating = false
        }
    }

    private fun resetAllToDefaults() {
        hydrating = true
        try {
            for ((key, def) in BOOL_DEFAULTS) {
                writeSecureInt(key, if (def) 1 else 0)
                RPrefs.putBoolean(key, def)
                findPreference<SwitchPreference>(key)?.isChecked = def
            }
            for ((key, def) in LIST_DEFAULTS) {
                writeSecureInt(key, def.toInt())
                RPrefs.putString(key, def)
                findPreference<ListPreference>(key)?.value = def
            }
            for ((key, def) in SLIDER_DEFAULTS) {
                writeSecureInt(key, def)
                RPrefs.putString(key, """{"":[${def.toFloat()}]}""")
            }
        } finally {
            hydrating = false
        }
        preferenceScreen?.removeAll()
        setPreferencesFromResource(layoutResource, null)
        bindInteractivePrefs()
        previewPref?.refresh()
        context?.let { Messages.show(it, getString(R.string.yuki_glass_reset_done)) }
    }

    private fun writeSecureInt(key: String, value: Int) {
        val ctx = context ?: return
        runCatching {
            Settings.Secure.putInt(ctx.contentResolver, key, value)
        }
    }

    companion object {
        private val BOOL_DEFAULTS = linkedMapOf(
            "yuki_glass_enabled" to false,
            "yuki_glass_qs_tiles" to true,
            "yuki_glass_notif_cards" to true,
            "yuki_glass_dual_tone" to false,
            "yuki_glass_recents_actions" to true,
        )

        private val LIST_DEFAULTS = linkedMapOf(
            "yuki_glass_style" to "3",
            "yuki_glass_qs_mode" to "-1",
            "yuki_glass_shade_mode" to "-1",
            "yuki_glass_recents_mode" to "-1",
            "yuki_glass_drawer_mode" to "-1",
            "yuki_glass_settings_mode" to "-1",
        )

        private val SLIDER_DEFAULTS = linkedMapOf(
            "yuki_glass_intensity" to 100,
            "yuki_glass_refraction" to 60,
            "yuki_glass_dispersion" to 60,
            "yuki_glass_depth" to 100,
            "yuki_glass_vibrancy" to 15,
            "yuki_glass_rim" to 80,
            "yuki_glass_frost" to 50,
            "yuki_glass_recents_radius" to 34,
            "yuki_glass_drawer_radius" to 34,
            "yuki_glass_drawer_opacity" to 45,
            "yuki_glass_settings_radius" to 34,
            "yuki_glass_settings_opacity" to 76,
        )
    }
}
