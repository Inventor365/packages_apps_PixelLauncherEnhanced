package com.drdisagree.pixellauncherenhanced.utils

import android.content.Context
import android.os.SystemClock
import com.drdisagree.pixellauncherenhanced.ILauncherLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Running launchers that offered access to their home screen layout. */
object LauncherLink {

    private val layouts = ConcurrentHashMap<String, ILauncherLayout>()

    fun attach(launcherPackage: String, layout: ILauncherLayout) {
        layouts[launcherPackage] = layout
        runCatching {
            layout.asBinder().linkToDeath({ layouts.remove(launcherPackage, layout) }, 0)
        }.onFailure { layouts.remove(launcherPackage, layout) }
    }

    /** Waits for the launcher to connect, which takes a moment after either side restarted. */
    suspend fun await(context: Context, launcherPackage: String): ILauncherLayout? = withContext(Dispatchers.IO) {
        layouts[launcherPackage]?.let { return@withContext it }
        if (!EnhancementsSwitch.isEnabled(context)) return@withContext null

        startLauncherProcess(context, launcherPackage)
        val deadline = SystemClock.elapsedRealtime() + CONNECT_TIMEOUT_MS
        while (layouts[launcherPackage] == null && SystemClock.elapsedRealtime() < deadline) delay(POLL_MS)
        layouts[launcherPackage]
    }

    private fun startLauncherProcess(context: Context, launcherPackage: String) {
        runCatching {
            context.contentResolver.acquireUnstableContentProviderClient("$launcherPackage.grid_control")?.close()
        }
    }

    private const val CONNECT_TIMEOUT_MS = 8000L
    private const val POLL_MS = 100L
}
