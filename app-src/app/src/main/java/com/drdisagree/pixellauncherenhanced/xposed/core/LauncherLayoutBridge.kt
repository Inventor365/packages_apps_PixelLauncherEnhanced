package com.drdisagree.pixellauncherenhanced.xposed.core

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Binder
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.Process
import com.drdisagree.pixellauncherenhanced.BuildConfig
import com.drdisagree.pixellauncherenhanced.ILauncherLayout
import com.drdisagree.pixellauncherenhanced.data.common.LauncherLayoutFiles
import com.drdisagree.pixellauncherenhanced.xposed.mods.toolkit.log
import java.io.File

/**
 * Lets the app back up and restore the home screen layout without root. The files belong to the
 * launcher, so this runs inside it and passes the contents over as file descriptors.
 */
object LauncherLayoutBridge : ILauncherLayout.Stub() {

    private val context: Context
        get() = ModuleRuntime.context

    private val workFile: File
        get() = File(context.noBackupFilesDir, WORK_FILE)

    // Stays locked until the launcher stops: a write that is cut off would leave a journal of the
    // old layout next to the new one.
    @Volatile
    private var lockedLayout: SQLiteDatabase? = null

    override fun databaseName(): String? = guarded { currentName() }

    override fun openCopy(name: String): ParcelFileDescriptor? = guarded {
        if (name != currentName()) return@guarded null
        val copy = workFile
        SQLiteDatabase.deleteDatabase(copy)
        try {
            openLayout(name).use { it.execSQL("VACUUM INTO ?", arrayOf(copy.path)) }
            ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY)
        } finally {
            SQLiteDatabase.deleteDatabase(copy)
        }
    }

    override fun replace(name: String, source: ParcelFileDescriptor): Boolean = guarded {
        if (name != currentName() || lockedLayout != null) return@guarded false

        val staged = workFile
        SQLiteDatabase.deleteDatabase(staged)
        ParcelFileDescriptor.AutoCloseInputStream(source).use { input ->
            staged.outputStream().use { output ->
                input.copyTo(output)
                output.fd.sync()
            }
        }
        if (staged.length() == 0L) return@guarded false

        val target = context.getDatabasePath(name)
        val layout = openLayout(name)
        try {
            layout.beginTransaction()
            JOURNAL_SUFFIXES.forEach { File(target.path + it).delete() }
            check(staged.renameTo(target)) { "Couldn't move the restored layout into place" }
        } catch (throwable: Throwable) {
            if (layout.inTransaction()) layout.endTransaction()
            layout.close()
            staged.delete()
            throw throwable
        }

        lockedLayout = layout
        Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, STOP_TIMEOUT_MS)
        true
    } == true

    private fun currentName(): String? {
        val stored = context.getSharedPreferences(LauncherLayoutFiles.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(LauncherLayoutFiles.KEY_DATABASE, null)

        return stored?.takeIf { context.getDatabasePath(it).isFile }
            ?: context.databaseList()
                .filter { LauncherLayoutFiles.DATABASE_NAME.matches(it) }
                .maxByOrNull { context.getDatabasePath(it).lastModified() }
    }

    private fun openLayout(name: String): SQLiteDatabase = SQLiteDatabase.openDatabase(
        context.getDatabasePath(name).path,
        null,
        SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS
    )

    private inline fun <T> guarded(block: () -> T): T? {
        val appUid = context.packageManager.getPackageUid(BuildConfig.APPLICATION_ID, 0)
        if (Binder.getCallingUid() != appUid) throw SecurityException("Only the app can use the layout")

        return try {
            block()
        } catch (throwable: Throwable) {
            log(this, throwable)
            null
        }
    }

    private const val WORK_FILE = "ple_home_layout.db"
    private const val STOP_TIMEOUT_MS = 5000L
    private val JOURNAL_SUFFIXES = listOf("-journal", "-wal", "-shm")
}
