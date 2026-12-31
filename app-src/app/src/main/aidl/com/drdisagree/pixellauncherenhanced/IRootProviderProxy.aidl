package com.drdisagree.pixellauncherenhanced;

import com.drdisagree.pixellauncherenhanced.ILauncherLayout;

interface IRootProviderProxy {
	String[] runCommand(String command);
	void registerLauncherLayout(ILauncherLayout layout);
}
