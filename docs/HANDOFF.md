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
- Shortcut arguments and refresh rate forwarded to Wine (commit 9c13ba9, build green).

## Open problems (from the owner's last test)
1. Rendering is badly broken in game (shaders, colors; e.g. black models). Cause unknown;
   the experimental PanVK on v9 is a suspect, not proven.
2. A Unity game stops with "Couldn't switch to requested monitor resolution 1620x720"
   (DX11, fullscreen). Start at display mode handling in wineandroid and the `WINEANDROID_DISPLAY`
   setup in `winehost.c`.
3. Container desktop: the taskbar shows for a split second, then grey covers the whole screen.
   Surface z-order in `sc_compositor.c` is worth checking; not investigated yet.
4. Container/shortcut settings need a clean-up: many entries do nothing on Winedroid (env vars
   such as `FD_MESA_DEBUG`, `VKD3D_SHADER_MODEL`, `WRAPPER_MAX_IMAGE_COUNT`, sharpness effect,
   codecs and similar). Screen size and refresh rate must really apply to Wine and Vulkan.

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
