# Proton Youri: migration plan (GameNative → Winedroid)

Goal: keep GameNative's UI/library/controls, replace the Winlator/X11/glibc core with Winedroid
(Bionic Wine embedded in the app process, `wineandroid.drv` drawing on an `ANativeWindow`), make store logins optional.

## How GameNative runs Wine today (found by reading the code)
`XServerScreen.kt` (7.3k lines) builds an `XEnvironment` of components; `BionicProgramLauncherComponent` (1.2k lines)
`exec`s `wine` as a **separate process** (`ProcessHelper.exec`) with `DISPLAY=:0`, talking to a Java X server
(`com/winlator/xserver`, `xconnector`, `renderer`), PulseAudio/ALSA server components for sound, SysV-shm component.

## Why it cannot simply be swapped
Winedroid has no X11. Its display driver needs an `ANativeWindow` **in the same process**, so Wine's loader must run
inside the app (JNI, `libwinedroid.so`) while `wineserver` stays a child process. Input/audio/gamepads are direct calls
(`wine_android_set_surface`, `wine_android_gamepad_*`, AAudio) — no sockets.

## Remove (X11/glibc side)
`com/winlator/xserver`, `xconnector`, `renderer`, `alsaserver`, `sysvshm`, `box86_64`; components `XServerComponent`,
`ALSAServerComponent`, `PulseAudioComponent`, `SysVSharedMemoryComponent`, `VirGL/VortekRendererComponent`,
`GlibcProgramLauncherComponent`; `ubuntufs`, the glibc imagefs installer, Box64/FEXCore preset UI that targets the old launcher.

## Replace
- `BionicProgramLauncherComponent` → `WinedroidLauncher`: JNI start of Wine in-process, spawn wineserver, env (`TMPDIR`, `WINEPREFIX`, `WINE_EGL_LIBRARY`), FEX/DXVK/Zink paths.
- `XServerScreen` render view → `SurfaceView` that calls `wine_android_set_surface`.
- Touch/controller input (`inputcontrols`, `PhysicalControllerHandler`) → `wine_android_gamepad_state` + touch events.
- Component manager: download latest Releases of youri-winedroid / youri-FEX / yuri-dxvk / youri-zink into app storage (self-updating).

## Optional logins
Done: start destination is the offline home screen instead of the Steam login (`PluviaMain.kt`).
Next: gate `SteamService` start-up, add "Add local game (.exe)" to the library.

## Order
1. Native bridge `libwinedroid.so` (JNI) + minimal test activity that runs `notepad.exe` on an AVD.
2. `WinedroidLauncher` + `SurfaceView`, wire input/audio.
3. Delete the X11/glibc code, fix the build.
4. Component updater, local-game flow, then performance work.
