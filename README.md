# Pixel Launcher Enhanced (Neoteric OS Integration)

ROM-native, **LSPosed-free** and **root-free** integration of **Pixel Launcher Enhanced (v2.1.4)** for **Neoteric OS (`cnb` / Android 17)**, paired with the **Settings → Apps → YukiVerse → Launcher** switcher between Neoteric Launcher and Pixel Launcher.

---

## Credits & Upstream Attribution

All core features, mod packs, UI/UX, glass shaders, icon/shape editors, previews, and translations come from the original upstream project:

- **Original Author:** [Mahmud0808 (DrDisagree)](https://github.com/Mahmud0808)
- **Original Repository:** [https://github.com/Mahmud0808/PixelLauncherEnhanced](https://github.com/Mahmud0808/PixelLauncherEnhanced)
- **Upstream Base Version:** [v2.1.4](https://github.com/Mahmud0808/PixelLauncherEnhanced/releases/tag/v2.1.4)
- **Original Community & Support:** [Telegram (@DrDsProjects)](https://t.me/DrDsProjects) · [Crowdin Translators](https://crowdin.com/project/pixellauncher-enhanced)

Additional ROM ecosystem credits:
- **Evolution X** (`cnb` / `cp2a`): Android 17 Pixel Launcher (`NexusLauncherRelease`) prebuilt, privileged permissions, overlays, and `cp2a` aconfig flags.
- **libxposed API 102**: Interface specification implemented natively by `ple-hook-runtime`.

---

## Architecture Overview

```mermaid
flowchart LR
    YV["Settings -> Apps -> YukiVerse -> Launcher\n(persist.sys.neoteric.launcher)"]
    YV -->|"0: Neoteric Launcher"| SKIP["Hooks disabled\nYukiVerse & PLE warn user to switch"]
    YV -->|"1: Pixel Launcher"| BOOT["ActivityThread.handleBindApplication\nPixelLauncherHookBootstrap.maybeInit()"]
    BOOT -->|"Dynamically loads\n/system_ext/framework/ple-hook-runtime.jar"| RT["PixelLauncherHookEntry\nRomHookDispatcher + libxposed API 102\n+ RemotePrefsClient"]
    RT -->|"JNI"| ART["com.android.art\ndalvik.system.ArtHookBridge\nart/runtime/rom_hook.{h,cc}"]
    RT -->|"Isolated PathClassLoader"| APP["PixelLauncherEnhanced.apk\n(47 ModPacks, platform-signed priv-app)"]
```

### Key Highlights

1. **No LSPosed / Zygisk required**: `ple-hook-runtime.jar` (`/system_ext/framework/`, intentionally kept off global `PRODUCT_BOOT_JARS`) implements `io.github.libxposed.api` API 102 directly over `dalvik.system.ArtHookBridge` (`art/runtime/rom_hook.{h,cc}`) and `ModulePrefsProvider`.
2. **No Root (`su`) required**: Platform-signed `system_ext/priv-app` with privileged system APIs for launcher restart, force-stop, gestures, status bar panels, Running Services, and root-free wallpaper streaming for frosted/liquid glass.
3. **Smart Launcher Detection**: Activates strictly for `com.google.android.apps.nexuslauncher` when `persist.sys.neoteric.launcher == 1`. When Neoteric Launcher (`0`) is selected, both YukiVerse and Pixel Launcher Enhanced display a warning with a direct shortcut (`org.neoteric.settings.action.LAUNCHER_SWITCH`) to **Settings → Apps → YukiVerse → Launcher**.

---

## License

`PixelLauncherEnhanced` (`app-src/`) is licensed under the **GNU General Public License v3.0 (GPL-3.0)** — see [`app-src/LICENSE`](app-src/LICENSE). All copyright and original authorship belong to [Mahmud0808](https://github.com/Mahmud0808/PixelLauncherEnhanced) and its contributors.
