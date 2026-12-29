package com.drdisagree.pixellauncherenhanced.utils

import android.content.Context
import android.provider.Settings

/**
 * The ROM loads the hooks into the launcher only while this global setting is on. Settings has the
 * same switch.
 */
object EnhancementsSwitch {

    private const val KEY = "launcher_enhancements"

    fun isEnabled(context: Context): Boolean =
        Settings.Global.getInt(context.contentResolver, KEY, 0) != 0

    fun setEnabled(context: Context, enabled: Boolean): Boolean = runCatching {
        Settings.Global.putInt(context.contentResolver, KEY, if (enabled) 1 else 0)
    }.getOrDefault(false)
}
