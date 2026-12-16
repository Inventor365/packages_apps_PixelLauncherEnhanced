package com.lunaris.ple.runtime;

import android.app.AppComponentFactory;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import dalvik.system.PathClassLoader;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/**
 * Loaded dynamically from {@code /system_ext/framework/ple-hook-runtime.jar} inside the active
 * QuickSwitch launcher's main process ({@code com.google.android.apps.nexuslauncher} or
 * {@code com.android.launcher3}).
 */
public final class PixelLauncherHookEntry {
    private static final String TAG = "PLEHookRuntime";
    private static final String MODULE_MAIN_CLASS =
            "com.drdisagree.pixellauncherenhanced.xposed.ModuleMain";

    private static volatile boolean sInitialized = false;

    private PixelLauncherHookEntry() {}

    public static synchronized void init(
            Context appContext,
            String packageName,
            String processName,
            ApplicationInfo targetAppInfo,
            ApplicationInfo moduleAppInfo,
            ClassLoader targetClassLoader) {
        if (sInitialized) {
            return;
        }
        sInitialized = true;

        try {
            if (!RomHookDispatcher.ensureEnabled()) {
                Log.e(TAG, "Unable to enable ART hook bridge for " + packageName);
                return;
            }

            RomXposedInterfaceImpl xposedImpl =
                    new RomXposedInterfaceImpl(appContext, moduleAppInfo);

            // Mirror LSPosed's classloader isolation: parent is ple-hook-runtime's loader
            // (which resolves io.github.libxposed.api.* + bootclasspath), never targetClassLoader.
            PathClassLoader moduleClassLoader = new PathClassLoader(
                    moduleAppInfo.sourceDir,
                    moduleAppInfo.nativeLibraryDir,
                    PixelLauncherHookEntry.class.getClassLoader());

            String entryClassName = resolveEntryClass(moduleClassLoader);
            Class<?> moduleMainClass = moduleClassLoader.loadClass(entryClassName);
            XposedModule module = (XposedModule) moduleMainClass.getDeclaredConstructor().newInstance();
            module.attachFramework(xposedImpl, () -> {});

            module.onModuleLoaded(new XposedModuleInterface.ModuleLoadedParam() {
                @Override
                public boolean isSystemServer() {
                    return false;
                }

                @Override
                public String getProcessName() {
                    return processName;
                }
            });

            module.onPackageReady(new XposedModuleInterface.PackageReadyParam() {
                @Override
                public String getPackageName() {
                    return packageName;
                }

                @Override
                public ApplicationInfo getApplicationInfo() {
                    return targetAppInfo;
                }

                @Override
                public boolean isFirstPackage() {
                    return true;
                }

                @Override
                public ClassLoader getDefaultClassLoader() {
                    return targetClassLoader;
                }

                @Override
                public ClassLoader getClassLoader() {
                    return targetClassLoader;
                }

                @Override
                public AppComponentFactory getAppComponentFactory() {
                    return null;
                }
            });

            Log.i(TAG, "Initialized PixelLauncherEnhanced ROM hooks for " + packageName);
        } catch (Throwable t) {
            Log.e(TAG, "Failed to initialize PixelLauncherEnhanced hooks", t);
        }
    }

    private static String resolveEntryClass(ClassLoader loader) {
        try (InputStream is = loader.getResourceAsStream("META-INF/xposed/java_init.list")) {
            if (is != null) {
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(is, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        line = line.trim();
                        if (!line.isEmpty() && !line.startsWith("#")) {
                            return line;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return MODULE_MAIN_CLASS;
    }
}
