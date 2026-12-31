package com.drdisagree.pixellauncherenhanced.services

import android.app.ActivityManager
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.hardware.input.InputManager
import android.os.Binder
import android.os.IBinder
import android.os.PowerManager
import android.os.RemoteException
import android.os.SystemClock
import android.view.InputEvent
import android.view.KeyEvent
import com.drdisagree.pixellauncherenhanced.ILauncherLayout
import com.drdisagree.pixellauncherenhanced.IRootProviderProxy
import com.drdisagree.pixellauncherenhanced.R
import com.drdisagree.pixellauncherenhanced.utils.LauncherLink
import com.drdisagree.pixellauncherenhanced.utils.RootShell
import com.topjohnwu.superuser.Shell

class RootProviderProxy : Service() {

    override fun onBind(intent: Intent): IBinder {
        return RootProviderProxyIPC(this)
    }

    internal inner class RootProviderProxyIPC(private val serviceContext: Context) :
        IRootProviderProxy.Stub() {

        init {
            rootAllowedPacks = listOf(
                *serviceContext.resources.getStringArray(R.array.root_requirement)
            )
        }

        @Throws(RemoteException::class)
        override fun runCommand(command: String): Array<out String?> {
            ensureSecurity(Binder.getCallingUid())

            handlePrivilegedCommand(command)?.let { return it }

            if (!rootGranted) rootGranted = RootShell.isRootShell()
            if (!rootGranted) {
                return arrayOfNulls(0)
            }

            return try {
                val result = Shell.cmd(command).exec().out
                result.toTypedArray<String>()
            } catch (_: Throwable) {
                arrayOfNulls(0)
            }
        }

        @Throws(RemoteException::class)
        override fun registerLauncherLayout(layout: ILauncherLayout) {
            LauncherLink.attach(ensureSecurity(Binder.getCallingUid()), layout)
        }

        private fun handlePrivilegedCommand(raw: String): Array<String>? {
            val cmd = raw.trim()

            if (cmd.startsWith("killall ")) {
                val pkg = cmd.removePrefix("killall ").trim()
                if (pkg.isNotEmpty() && forceStopPackage(pkg, null)) {
                    return emptyArray()
                }
            }

            if (cmd.startsWith("am force-stop")) {
                val parts = cmd.split(Regex("\\s+"))
                var userId: Int? = null
                var pkg: String? = null
                var i = 2
                while (i < parts.size) {
                    if (parts[i] == "--user" && i + 1 < parts.size) {
                        userId = parts[i + 1].toIntOrNull()
                        i += 2
                    } else {
                        pkg = parts[i]
                        i++
                    }
                }
                if (!pkg.isNullOrEmpty() && forceStopPackage(pkg, userId)) {
                    return emptyArray()
                }
            }

            if (cmd.startsWith("input keyevent ")) {
                val keyCode = cmd.removePrefix("input keyevent ").trim().toIntOrNull()
                if (keyCode != null) {
                    if (keyCode == KeyEvent.KEYCODE_SLEEP || keyCode == KeyEvent.KEYCODE_POWER) {
                        if (goToSleep()) return emptyArray()
                    }
                    if (injectKeyEvent(keyCode)) return emptyArray()
                }
            }

            if (cmd == "cmd statusbar expand-notifications") {
                if (invokeStatusBar("expandNotificationsPanel")) return emptyArray()
            }

            if (cmd == "cmd statusbar expand-settings") {
                if (invokeStatusBar("expandSettingsPanel")) return emptyArray()
            }

            if (cmd.startsWith("am start ") && cmd.contains("RunningServices")) {
                val launched = runCatching {
                    val intent = Intent().apply {
                        component = ComponentName(
                            "com.android.settings",
                            "com.android.settings.Settings\$DevRunningServicesActivity"
                        )
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    serviceContext.startActivity(intent)
                    true
                }.getOrDefault(false)
                if (launched) return emptyArray()
            }

            return null
        }

        private fun forceStopPackage(pkg: String, userId: Int?): Boolean {
            return runCatching {
                val am = serviceContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                if (userId != null) {
                    val method = ActivityManager::class.java.getMethod(
                        "forceStopPackageAsUser",
                        String::class.java,
                        Int::class.javaPrimitiveType
                    )
                    method.invoke(am, pkg, userId)
                } else {
                    val method = ActivityManager::class.java.getMethod(
                        "forceStopPackage",
                        String::class.java
                    )
                    method.invoke(am, pkg)
                }
                true
            }.getOrDefault(false)
        }

        private fun goToSleep(): Boolean {
            return runCatching {
                val pm = serviceContext.getSystemService(Context.POWER_SERVICE) as PowerManager
                val method = PowerManager::class.java.getMethod("goToSleep", Long::class.javaPrimitiveType)
                method.invoke(pm, SystemClock.uptimeMillis())
                true
            }.getOrDefault(false)
        }

        private fun injectKeyEvent(keyCode: Int): Boolean {
            return runCatching {
                val im = serviceContext.getSystemService(Context.INPUT_SERVICE) as InputManager
                val inject = InputManager::class.java.getMethod(
                    "injectInputEvent",
                    InputEvent::class.java,
                    Int::class.javaPrimitiveType
                )
                val now = SystemClock.uptimeMillis()
                inject.invoke(im, KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0), 0)
                inject.invoke(im, KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0), 0)
                true
            }.getOrDefault(false)
        }

        private fun invokeStatusBar(methodName: String): Boolean {
            return runCatching {
                val sb = serviceContext.getSystemService("statusbar") ?: return false
                sb.javaClass.getMethod(methodName).invoke(sb)
                true
            }.getOrDefault(false)
        }

        @Throws(RemoteException::class)
        private fun ensureSecurity(uid: Int): String {
            for (packageName in packageManager.getPackagesForUid(uid).orEmpty()) {
                if (rootAllowedPacks.contains(packageName)) return packageName
            }

            throw RemoteException("Caller uid $uid is not allowed to use privileged proxy")
        }
    }


    companion object {
        var TAG: String = "[PLEnhanced] ${RootProviderProxy::class.java.simpleName}: "
        private var rootAllowedPacks: List<String> = listOf()
        private var rootGranted: Boolean = false
    }
}