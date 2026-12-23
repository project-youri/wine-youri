# Handoff: Tono-Youri (branch `ludashi`), state as of 2026-12-23

## Where things are
| What | Where |
| --- | --- |
| App (Winlator-Ludashi based, `youri.tono`, versionCode 110) | wine-youri, branch `ludashi` |
| Wine engine (Wine 11 on Bionic) | youri-winedroid, `main` |
| Vulkan wrapper (Mesa fork + Android WSI patch) | youri-wrapper, `main`, release `nightly` |
| Drivers (PanVK and others) | youri-drivers, `main` |
| DXVK 1.10.3, Zink, FEX | youri-dxvk, youri-zink, youri-fex |

Device: itel S665L, Unisoc T606, Mali-G57 (v9), Android 12, 1620x720.

## Rules of the project
- Replies in Arabic; all app UI text in English.
- No links in commit messages or code comments; no attribution or signature lines.
- Commits as `mrYouri <noreply@users.noreply.github.com>`.
- `ludashi` is not merged into `main` or deleted until the owner says so.
- Engine and driver builds are started by the owner. Check every change with a CI build.
- Bump versionCode before a release. Settings go in Settings screens, not in the in-game sidebar.
- Presentation stays zero-copy.

## Confirmed on the device
- DXVK reaches the menu of a Unity D3D11 game through the wrapper and PanVK.
- The SUBOPTIMAL fix works: the swapchain is no longer rebuilt every frame.

## Built but not tested on the device
- Upscalers, post effects and frame generation (`fx_bridge.cpp`, `FxRenderer`): Wine presents into
  an AImageReader and the old Vulkan renderer draws it. Used only if an effect is on at launch.
  WFG is the engine to try; LSFG probably needs more than the system driver offers.
- Settings: render resolution slider (needed for upscaling to matter).
- Task manager: New Task.
- Shortcut arguments and refresh rate forwarded to Wine.
- Container screen size ("Device native" by default), refresh rate (switches the phone's display
  mode, Wine's mode and `DXVK_FRAME_RATE`), locale and variables now reach Winedroid. The old
  default variables are not passed on. Container and game settings show only what has an effect.
- Grey desktop: fixed in youri-winedroid (the desktop window stays at the bottom of the stacking
  order). Needs Winedroid build 33 or later: reinstall Winedroid in the app.
- DXVK log files (`files/tmp/dxvk`) are part of the run log, to diagnose the items below.
- youri-winedroid now builds and releases on every push to main (documents excepted).

## Open problems
1. Rendering is badly broken in game (shaders, colors; e.g. black models). Cause unknown;
   the experimental PanVK on v9 is a suspect, not proven.
2. A Unity game stops with "Couldn't switch to requested monitor resolution 1620x720"
   (DX11, fullscreen). Win32u logged no failed mode change; get the DXVK log. Possible
   workaround to try: the argument `-screen-fullscreen 0`.

## Other known issues
- A process hang: `RtlpWaitForCriticalSection ... wait timed out` in the Unity game.
- `bcrypt: no encryption support`: the engine is built without it.
- OpenGL through Zink fails to start (`failed to create dri2 screen`).
- No DXVK DLLs in `syswow64`, so 32-bit games do not get DXVK.
- The in-app HUD shows FPS 0 for direct Vulkan output.
- Audio has not been confirmed working.
- The old wrapper recipe is still in youri-drivers (the unified build depends on it).

## Useful log lines
`wrapper:` lines show the surface, swapchain, first presents and errors. Crash and log files
go to the Downloads folder.

## Windows component archives

The archives are in `wincomponents/` and are not packed into the APK. `Compat.COMPONENTS_URL` downloads them from a pinned commit of this repository: keep that commit reachable (a tag or a merged branch) before deleting the branch, or move the URL.
