package com.drdisagree.pixellauncherenhanced.data.common

/** Where the launcher keeps its home screen layout. */
object LauncherLayoutFiles {

    const val PREFS_NAME = "com.android.launcher3.prefs"
    const val KEY_DATABASE = "migration_src_db_file"

    /** The two groups are the grid's columns and rows. The default grid has none. */
    val DATABASE_NAME = Regex("launcher(?:_(\\d+)_by_(\\d+))?\\.db")
}
