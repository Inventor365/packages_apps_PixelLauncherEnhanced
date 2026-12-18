package com.drdisagree.pixellauncherenhanced.utils

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import com.drdisagree.pixellauncherenhanced.PLEnhanced.Companion.appContext
import com.drdisagree.pixellauncherenhanced.data.common.Constants.LAUNCHER3_PACKAGE
import com.drdisagree.pixellauncherenhanced.data.common.Constants.PIXEL_LAUNCHER_PACKAGE

object AppUtils {

    private const val QUICKSWITCH_PROP = "persist.sys.default_launcher"
    private const val QUICKSWITCH_PIXEL_LAUNCHER = 1
    private const val QUICKSWITCH_ACTION = "org.lunaris.settings.action.QUICKSWITCH"
    private const val QUICKSWITCH_ACTIVITY = "com.android.settings.Settings\$QuickSwitchActivity"

    val isPixelLauncherInstalled: Boolean
        get() = isAppInstalled(PIXEL_LAUNCHER_PACKAGE)

    val isLauncher3Installed: Boolean
        get() = isAppInstalled(LAUNCHER3_PACKAGE)

    /**
     * Dynamically resolves the active QuickSwitch launcher package on Lunaris:
     * 1 -> Pixel Launcher, 0 -> Lunaris Launcher (Launcher3), with safe fallback if only one is installed.
     */
    val activeLauncherPackage: String
        get() {
            val selected = getQuickSwitchLauncherIndex()
            return when {
                selected == QUICKSWITCH_PIXEL_LAUNCHER && isPixelLauncherInstalled ->
                    PIXEL_LAUNCHER_PACKAGE
                selected == 0 && isLauncher3Installed -> LAUNCHER3_PACKAGE
                isLauncher3Installed -> LAUNCHER3_PACKAGE
                isPixelLauncherInstalled -> PIXEL_LAUNCHER_PACKAGE
                else -> LAUNCHER3_PACKAGE
            }
        }

    val isPixelLauncher: Boolean
        get() = activeLauncherPackage == PIXEL_LAUNCHER_PACKAGE

    val isLauncher3: Boolean
        get() = activeLauncherPackage == LAUNCHER3_PACKAGE

    val orderedLauncherPackages: List<String>
        get() = if (isPixelLauncher) {
            listOf(PIXEL_LAUNCHER_PACKAGE, LAUNCHER3_PACKAGE)
        } else {
            listOf(LAUNCHER3_PACKAGE, PIXEL_LAUNCHER_PACKAGE)
        }

    fun getQuickSwitchLauncherIndex(): Int {
        return runCatching {
            val spClass = Class.forName("android.os.SystemProperties")
            val getInt = spClass.getMethod("getInt", String::class.java, Int::class.javaPrimitiveType)
            getInt.invoke(null, QUICKSWITCH_PROP, -1) as Int
        }.getOrDefault(-1)
    }


    fun openQuickSwitch(context: Context) {
        val actionIntent = Intent(QUICKSWITCH_ACTION).apply {
            setPackage("com.android.settings")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val explicitIntent = Intent().apply {
            setClassName("com.android.settings", QUICKSWITCH_ACTIVITY)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val singularityIntent = Intent().apply {
            setClassName("com.android.settings", "com.android.settings.Settings\$LunarisSettingsActivity")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(actionIntent)
        }.recoverCatching {
            context.startActivity(explicitIntent)
        }.recoverCatching {
            context.startActivity(singularityIntent)
        }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    private fun isAppInstalled(packageName: String): Boolean {
        return try {
            val pm = appContext.packageManager
            pm.getPackageInfo(packageName, PackageManager.GET_ACTIVITIES)
            pm.getApplicationInfo(packageName, 0).enabled
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }
}
