package com.drdisagree.pixellauncherenhanced.utils

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import com.drdisagree.pixellauncherenhanced.PLEnhanced.Companion.appContext
import com.drdisagree.pixellauncherenhanced.data.common.Constants.PIXEL_LAUNCHER_PACKAGE

object AppUtils {

    private const val LAUNCHER_PROP = "persist.sys.neoteric.launcher"
    private const val LAUNCHER_PIXEL = 1
    private const val LAUNCHER_SETTINGS_ACTION = "org.neoteric.settings.action.LAUNCHER_SWITCH"
    private const val LAUNCHER_SETTINGS_ACTIVITY = "com.android.settings.Settings\$YukiVerseLauncherActivity"
    private const val YUKIVERSE_ACTIVITY = "com.android.settings.Settings\$YukiVerseActivity"

    val isPixelLauncher: Boolean
        get() = isPixelLauncherSelected

    val isLauncher3: Boolean
        get() = false

    val isPixelLauncherInstalled: Boolean
        get() = isAppInstalled(PIXEL_LAUNCHER_PACKAGE)

    val isPixelLauncherSelected: Boolean
        get() = getActiveLauncherIndex() == LAUNCHER_PIXEL && isPixelLauncherInstalled

    val isPixelLauncherHome: Boolean
        get() = runCatching {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolved = appContext.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            resolved?.activityInfo?.packageName == PIXEL_LAUNCHER_PACKAGE
        }.getOrDefault(false)

    fun getActiveLauncherIndex(): Int {
        return runCatching {
            val spClass = Class.forName("android.os.SystemProperties")
            val getInt = spClass.getMethod("getInt", String::class.java, Int::class.javaPrimitiveType)
            getInt.invoke(null, LAUNCHER_PROP, 0) as Int
        }.getOrDefault(0)
    }

    fun openLauncherSettings(context: Context) {
        val actionIntent = Intent(LAUNCHER_SETTINGS_ACTION).apply {
            setPackage("com.android.settings")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val explicitIntent = Intent().apply {
            setClassName("com.android.settings", LAUNCHER_SETTINGS_ACTIVITY)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val yukiVerseIntent = Intent().apply {
            setClassName("com.android.settings", YUKIVERSE_ACTIVITY)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(actionIntent)
        }.recoverCatching {
            context.startActivity(explicitIntent)
        }.recoverCatching {
            context.startActivity(yukiVerseIntent)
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