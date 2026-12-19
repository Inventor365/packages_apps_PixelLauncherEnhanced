# Pixel Launcher Enhanced (ROM Integration)

ROM-native, **LSPosed-free** and **root-free** integration of **Pixel Launcher Enhanced (`v2.1.19-yuki`, built from upstream `aaff0bb`)** for YukiVerse / PixelOS 17, designed specifically for Pixel Launcher (`com.google.android.apps.nexuslauncher`).

---

## Credits & Upstream Attribution

All core features, mod packs, UI/UX, glass shaders, icon/shape editors, previews, and translations come from the original upstream project:

- **Original Author:** [Mahmud0808 (DrDisagree)](https://github.com/Mahmud0808)
- **Original Repository:** [https://github.com/Mahmud0808/PixelLauncherEnhanced](https://github.com/Mahmud0808/PixelLauncherEnhanced)
- **Upstream Commit:** [`aaff0bb`](https://github.com/Mahmud0808/PixelLauncherEnhanced/commit/aaff0bbf4d5658df7014ad2d93d6f6f0bdbcd5b1) (117 commits ahead of `v2.1.4`, including folders that fit the screen like stock and match the home icon size, resizable folders, Compose menu glass, Smart Drawer rework, and Battery Saver solid backgrounds)
- **ROM Integration & Unreleased Build:** **Made with love by @Yuki** (Yuki's Addons system-wide blur tuning UI, Recents/App Drawer glass hooks, and ROM-native LSPosed-free runtime)
- **Original Community & Support:** [Telegram (@DrDsProjects)](https://t.me/DrDsProjects) · [Crowdin Translators](https://crowdin.com/project/pixellauncher-enhanced)

Additional ROM ecosystem credits:
- **Evolution X** (`bka` / `bp4a`): Pixel Launcher prebuilts, privileged permissions, sysconfigs, and `bp4a` aconfig flags.
- **libxposed API 102**: Interface specification implemented natively by `ple-hook-runtime`.

---

## Architecture Overview

Instead of requiring Magisk, Zygisk, or LSPosed, this integration pairs a minimal native ART hook bridge with a standalone `system_ext` runtime JAR loaded **only** inside Pixel Launcher's main process:

```mermaid
flowchart LR
    QS["Quick Switch\n(persist.sys.default_launcher)"]
    QS -->|"0: Lunaris Launcher"| SKIP["Hooks disabled\nUI warns user to switch"]
    QS -->|"1: Pixel Launcher"| BOOT["ActivityThread.handleBindApplication\nPixelLauncherHookBootstrap.maybeInit()"]
    BOOT -->|"Dynamically loads\n/system_ext/framework/ple-hook-runtime.jar"| RT["PixelLauncherHookEntry\nRomHookDispatcher + libxposed API 102\n+ RemotePrefsClient"]
    RT -->|"JNI"| ART["com.android.art\ndalvik.system.ArtHookBridge\nart/runtime/rom_hook.{h,cc}"]
    RT -->|"Isolated PathClassLoader"| APP["PixelLauncherEnhanced.apk\n(47 ModPacks, platform-signed priv-app)"]
```

### Key Differences from Upstream Xposed Module

1. **No LSPosed / Zygisk required**
   - `runtime/` builds `/system_ext/framework/ple-hook-runtime.jar` (intentionally **not** on global `PRODUCT_BOOT_JARS` so non-launcher apps never see any `io.github.libxposed` classes).
   - Implements `io.github.libxposed.api` (API 102) over the ROM's native `dalvik.system.ArtHookBridge` (`art/runtime/rom_hook.{h,cc}`) and `RemotePrefsClient` backed directly by `ModulePrefsProvider`.
   - Zero hook overhead in every other process (`g_rom_hooks_active` remains `false` outside Pixel Launcher).

2. **No Root (`su`) required**
   - Packaged as a platform-signed privileged app under `/system_ext/priv-app/PixelLauncherEnhanced/` with explicit `privapp-permissions` (`privapp_whitelist_com.drdisagree.pixellauncherenhanced.xml`).
   - Startup root checks and GitHub self-update prompts are removed.
   - Launcher restarts, app force-stop, sleep/screenshot/key gestures, status bar panel toggles, Running Services shortcut, and wallpaper glass streaming (`WallpaperManager.getWallpaperFile(FLAG_SYSTEM)` via `ModulePrefsProvider`) use privileged Android system APIs directly (with root shell fallback only if present).

3. **Pixel Launcher Scope & Smart Quick Switch Detection**
   - Scoped strictly to `com.google.android.apps.nexuslauncher` and gated on `persist.sys.default_launcher == 1`.
   - When Lunaris Launcher (`0`) is selected, hooks do not load and both **Pixel Launcher Enhanced** and **Settings → Singularity → User Interface** warn the user with a one-tap **Open Quick Switch** action (`org.lunaris.settings.action.QUICKSWITCH`).

---

## Repository Layout

```text
packages/apps/PixelLauncherEnhanced/
├── Android.bp                                                 # Installs PixelLauncherEnhanced + privapp whitelist
├── privapp_whitelist_com.drdisagree.pixellauncherenhanced.xml # Privileged permission grants
├── prebuilt/
│   └── PixelLauncherEnhanced.apk                              # Built from app-src/ and re-signed with platform cert
├── runtime/                                                   # Builds /system_ext/framework/ple-hook-runtime.jar
│   ├── Android.bp
│   └── src/
│       ├── io/github/libxposed/api/                           # Binary-compatible libxposed API 102 surface
│       └── com/lunaris/ple/runtime/                           # ArtHookBridge dispatcher, RemotePrefsClient, entry
└── app-src/                                                   # Adapted upstream v2.1.4 Gradle project
```

---

## Companion ROM Repositories

This package relies on companion commits in:
- `art` (`Inventor365/art`, branch `16.2`): `art/runtime/rom_hook.{h,cc}`, `dalvik_system_ArtHookBridge.{h,cc}`, `interpreter.cc`, `instrumentation.cc`, `runtime.cc`
- `libcore` (`Inventor365/libcore`, branch `16.2`): `@hide dalvik.system.ArtHookBridge`
- `frameworks/base` (`Inventor365/frameworks_base-lunaris`, branch `16.2`): `PixelLauncherHookBootstrap`, `ActivityThread`, `KnownPackages.PACKAGE_RECENTS`, QuickSwitch dynamic launcher resolution
- `packages/apps/Settings` (`Inventor365/packages_apps_Settings-lunaris`, branch `16.2`): exported `Settings$QuickSwitchActivity` (`org.lunaris.settings.action.QUICKSWITCH`)
- `packages/apps/Singularity` (`Inventor365/packages_apps_Singularity`, branch `16.2`): Pixel Launcher Enhancements entry with smart launcher detection & warning
- `vendor/pixel/launcher` (`Inventor365/vendor_pixel_launcher`, branch `16.2`): Evolution X `NexusLauncherRelease` prebuilt, permissions, and sysconfigs
- `vendor/lineage` (`Inventor365/vendor_lineage`, branch `16.2`): `WITH_PIXEL_LAUNCHER` wiring and `bp4a` aconfig flags

---

## Rebuilding the APK from `app-src/`

```bash
cd packages/apps/PixelLauncherEnhanced/app-src
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew --no-daemon :app:assembleRelease
cp app/build/outputs/apk/release/*.apk ../prebuilt/PixelLauncherEnhanced.apk
rm -f local.properties
```

Then build the ROM modules from the AOSP root:

```bash
source build/envsetup.sh
lunch lineage_peridot-bp4a-user
m ple-hook-runtime PixelLauncherEnhanced
```

---

## License

`PixelLauncherEnhanced` (`app-src/`) is licensed under the **GNU General Public License v3.0 (GPL-3.0)** — see [`app-src/LICENSE`](app-src/LICENSE). All copyright and original authorship belong to [Mahmud0808](https://github.com/Mahmud0808/PixelLauncherEnhanced) and its contributors.
