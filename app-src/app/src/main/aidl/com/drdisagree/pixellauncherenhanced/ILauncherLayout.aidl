package com.drdisagree.pixellauncherenhanced;

import android.os.ParcelFileDescriptor;

/** The home screen layout, served from inside the launcher that owns it. */
interface ILauncherLayout {
	/** File name of the layout in use, or null if there is none. */
	String databaseName();

	/** A complete copy of the layout, or null if it could not be read. */
	ParcelFileDescriptor openCopy(String name);

	/**
	 * Puts source in place of the layout. The launcher keeps running on the old one, unable to
	 * write, so the caller has to stop it right after this returns true.
	 */
	boolean replace(String name, in ParcelFileDescriptor source);
}
