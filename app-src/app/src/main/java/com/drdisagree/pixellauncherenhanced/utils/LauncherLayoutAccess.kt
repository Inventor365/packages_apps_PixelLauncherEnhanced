package com.drdisagree.pixellauncherenhanced.utils

import android.content.Context
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.RemoteException
import com.drdisagree.pixellauncherenhanced.ILauncherLayout
import com.drdisagree.pixellauncherenhanced.R
import com.drdisagree.pixellauncherenhanced.data.common.LauncherLayoutFiles
import com.topjohnwu.superuser.Shell
import java.io.File

/** Reaches the home screen layout through the launcher itself, or with root if it isn't connected. */
interface LauncherLayoutAccess {

    fun databaseName(): String

    fun pull(name: String, target: File)

    /**
     * Puts [staged] in place of the layout and stops the launcher. [alongside] runs before the
     * launcher can start again, so it comes back with both.
     */
    fun replace(name: String, staged: File, alongside: () -> Unit)

    companion object {

        suspend fun open(context: Context, launcherPackage: String): LauncherLayoutAccess {
            LauncherLink.await(context, launcherPackage)?.let {
                return LinkedLayoutAccess(context, launcherPackage, it)
            }

            RootShell.init()
            if (RootShell.isRootShell()) return RootLayoutAccess(launcherPackage)
            throw BackupException(R.string.home_layout_not_connected)
        }
    }
}

private class LinkedLayoutAccess(
    private val context: Context,
    private val launcherPackage: String,
    private val layout: ILauncherLayout
) : LauncherLayoutAccess {

    override fun databaseName(): String = remote { layout.databaseName() }

    override fun pull(name: String, target: File) {
        val copy = remote { layout.openCopy(name) }
        ParcelFileDescriptor.AutoCloseInputStream(copy).use { input ->
            target.outputStream().use { input.copyTo(it) }
        }
        if (target.length() == 0L) throw BackupException(R.string.home_layout_failed)
    }

    override fun replace(name: String, staged: File, alongside: () -> Unit) {
        val replaced = ParcelFileDescriptor.open(staged, ParcelFileDescriptor.MODE_READ_ONLY).use { source ->
            remote { layout.replace(name, source) }
        }
        if (!replaced) throw BackupException(R.string.home_layout_failed)

        try {
            alongside()
        } finally {
            LauncherUtils.forceStopPackage(context, launcherPackage)
        }
    }

    private fun <T : Any> remote(call: () -> T?): T {
        val result = try {
            call()
        } catch (_: RemoteException) {
            null
        }
        return result ?: throw BackupException(R.string.home_layout_failed)
    }
}

private class RootLayoutAccess(private val launcherPackage: String) : LauncherLayoutAccess {

    private val dataDir = "/data/user/${Process.myUid() / 100000}/$launcherPackage"
    private val databasesDir = "$dataDir/databases"

    override fun databaseName(): String {
        val prefs = Shell.cmd("cat '$dataDir/shared_prefs/${LauncherLayoutFiles.PREFS_NAME}.xml'")
            .exec()
            .out
            .joinToString("\n")

        val fromPrefs = DATABASE_PREF.find(prefs)?.groupValues?.get(1)
        val databases = Shell.cmd("ls -t '$databasesDir'").exec().out

        return fromPrefs?.takeIf { it in databases }
            ?: databases.firstOrNull { LauncherLayoutFiles.DATABASE_NAME.matches(it) }
            ?: throw BackupException(R.string.home_layout_failed)
    }

    override fun pull(name: String, target: File) {
        val wal = File(target.path + "-wal")
        target.createNewFile()
        wal.createNewFile()

        val source = "$databasesDir/$name"
        Shell.cmd(
            "cat '$source' > '${target.path}'",
            "if [ -f '$source-wal' ]; then cat '$source-wal' > '${wal.path}'; fi"
        ).exec()

        if (wal.length() == 0L) wal.delete()
        if (target.length() == 0L) throw BackupException(R.string.home_layout_failed)
    }

    override fun replace(name: String, staged: File, alongside: () -> Unit) {
        if (!Shell.cmd("am force-stop $launcherPackage").exec().isSuccess) {
            throw BackupException(R.string.home_layout_failed)
        }

        alongside()

        val target = "$databasesDir/$name"
        val result = Shell.cmd(
            "am force-stop $launcherPackage",
            "rm -f '$target-wal' '$target-shm' '$target-journal'",
            "cat '${staged.path}' > '$target'"
        ).exec()

        if (!result.isSuccess) throw BackupException(R.string.home_layout_failed)
    }

    private companion object {
        val DATABASE_PREF = Regex("<string name=\"${LauncherLayoutFiles.KEY_DATABASE}\">([^<]+)</string>")
    }
}
