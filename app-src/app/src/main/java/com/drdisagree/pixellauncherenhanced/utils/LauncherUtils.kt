package com.drdisagree.pixellauncherenhanced.utils

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.drdisagree.pixellauncherenhanced.R
import com.drdisagree.pixellauncherenhanced.data.common.Constants.PIXEL_LAUNCHER_PACKAGE
import com.drdisagree.pixellauncherenhanced.data.config.RPrefs
import com.drdisagree.pixellauncherenhanced.xposed.utils.BootLoopProtector.LOAD_TIME_KEY_KEY
import com.drdisagree.pixellauncherenhanced.xposed.utils.BootLoopProtector.PACKAGE_STRIKE_KEY_KEY
import com.topjohnwu.superuser.Shell
import java.util.Calendar

object LauncherUtils {

    fun Context.restartLauncher() {
        if (!AppUtils.isPixelLauncherSelected) {
            Messages.show(this, getString(R.string.pixel_launcher_not_selected_status))
            AppUtils.openLauncherSettings(this)
            return
        }

        Messages.show(this, getString(R.string.restarting_launcher))

        Handler(Looper.getMainLooper()).postDelayed({
            resetBootloopProtectorForPackage(PIXEL_LAUNCHER_PACKAGE)
            val stopped = forceStopPackage(this, PIXEL_LAUNCHER_PACKAGE)
            if (!stopped) {
                Shell.cmd("killall $PIXEL_LAUNCHER_PACKAGE").submit()
            }
        }, 300)
    }

    fun forceStopPackage(context: Context, packageName: String): Boolean {
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val method = ActivityManager::class.java.getMethod("forceStopPackage", String::class.java)
            method.invoke(am, packageName)
            true
        }.getOrDefault(false)
    }

    fun resetBootloopProtectorForPackage(packageName: String) {
        val loadTimeKey = String.format("%s%s", LOAD_TIME_KEY_KEY, packageName)
        val strikeKey = String.format("%s%s", PACKAGE_STRIKE_KEY_KEY, packageName)
        val currentTime = Calendar.getInstance().time.time

        RPrefs.putLong(loadTimeKey, currentTime)
        RPrefs.putInt(strikeKey, 0)
    }
}