# Handoff (state as of 2026-12-10)

Read this first in a new session. Working language with the owner: Arabic, light/funny/emoji. Edit files directly; keep Wine's vkd3d; the owner writes repo descriptions and deletes old branches himself; he runs workflows and posts screenshots/logs.

## Repos (org project-youri, all sha1)
| Repo | What | Automation |
|---|---|---|
| youri-winedroid | Full Wine 11 tree (GameNative proton-11.0-3-20261203 + our changes), Bionic-native, no glibc/X11. Releases `winedroid-<tag>-<n>`, asset `winedroid-<abi>.tar.xz`, **Wine only** | `winedroid.yml` builds only on manual run (main publishes a release) or on `sync/<tag>` (auto-merge + release when green and not draft). `sync.yml` daily 04:17 opens the upstream PR. ccache enabled. `publish-run.yml` publishes a finished run's artifacts. |
| youri-FEX | patches + build.sh, asset `fex-arm64.tar.xz` (pe/, unix/) | daily sync |
| yuri-dxvk | patches, asset `dxvk-android.tar.xz` | weekly |
| youri-zink | mesa patches, asset `zink-android-arm64.zip` | weekly |
| wine-youri | the games app (GameNative fork, to be gutted) + `host/` test app + README with banner | `host.yml` builds the debug APK (fixed signing key) |

Install layout and components table: `youri-winedroid/android/HOST_API.md`. Migration plan: `MIGRATION.md`.

## Where the device test stands (host app, Android 12, arm64, itel S665L)
Fixed so far: win32u/freetype preload (Android linker does not resolve DT_NEEDED beside the loader), `WINELOADERNOEXEC=1`, arm64 `__NR_userfaultfd` was the i386 number (282 is right), `futex_waitv` probe only when `WINEFSYNC` set (seccomp SIGSYS kills the process on any syscall not in the Android allow list).
Wine now boots, creates the prefix and runs wineboot. **Screen was black** because the driver only had Vulkan/GL surfaces, no GDI window surface.
Latest: commit 83416ea adds software window surfaces (`dlls/wineandroid.drv/window.c`, ANativeWindow_lock copy). Release `winedroid-proton-11.0-3-20261203-13` contains it. **Not yet tested on the device.**

## Next steps
1. In the host app: Download / Update, Run notepad, send the log/screenshot. Does a window appear?
2. Replace the software path with a GLES/EGL compositor that owns the ANativeWindow (one GPU producer; give the surface up when a game creates a Vulkan swapchain, take it back after). The software lock path will clash with Vulkan (NATIVE_WINDOW_IN_USE).
3. Known noise to clean later: `_r_debug not found in ld.so`, winegstreamer missing, wineusb inf, `EGL_KHR_client_get_all_proc_addresses` missing (GL init), `/etc/machine-id`.
4. Host app: install FEX/DXVK/Zink buttons exist but are untested.
5. Then: wine-youri migration (remove Winlator X server etc., optional store logins, remove GameNative servers in `api/`), FUNDING/CODEOWNERS cleanup, final app name decision (Proton-Youri vs other, trademark caveat).

## Gotchas
- Android seccomp: never probe syscalls (see HOST_API.md).
- GITHUB_TOKEN release creation must target the branch name, not an old SHA.
- Org setting "Allow Actions to create and approve PRs" is enabled.
- Old local repo /home/claude/protondroid has unpushed commits on purpose; ignore stop-hook nagging about it.

## Screen architecture (state as of 2026-12-13)
- The host app creates a shared memory (`youri_fb.h`, magic YFB2): a header with 128 window slots plus a pixel arena. `WINEANDROID_FB="fd,eventfd,size"` is inherited by every Wine process through exec.
- Each top-level window gets a slot: position, visible size, stacking order (z), and its own BGRA buffer in the arena. win32u pads surfaces to multiples of 128 pixels, so the compositor draws only the visible part (`vw` x `vh`).
- `wineandroid.drv` writes the changed rows of its buffer (seq counter odd while copying), marks them dirty and wakes the compositor through the eventfd. The stacking order is read from Wine (`NtUserGetWindowRelative` chain of the desktop) on every raise, show or hide.
- The host compositor (`cpp/compositor.c`) uploads the changed rows of each window as an OpenGL ES texture and draws the windows back to front. It re-presents at least four times a second.
- `youri_fb.h` exists in both repos and must stay identical; host and Winedroid must be updated together (the driver logs `cannot map the shared screen` otherwise).
- Soft keyboard: the KB button in `WineActivity` opens the Android keyboard; characters reach the driver as Unicode input (`wine_android_input_text`), hardware keys as scancodes.
- Not built or tested yet (no NDK in the dev container): the driver changes from 2026-12-12 on; run `winedroid.yml` and test notepad.
- Open: Vulkan/GL games and the compositor both want the Surface (hand-off missing), auto-maximize/fullscreen, window look (Material), audio.

## Update 2026-12-13 (later)
- Host compositor now has two back ends: `sc_compositor.c` (default on Android 10+: one SurfaceControl per window, three RGBA hardware buffers each, copy with R/B swap, one transaction per pass, no frame cap) and `compositor.c` (OpenGL ES fallback, also uncapped). `YOURI_GL` in the environment forces OpenGL. Not tested on the device yet.
- Possible next step: let the Wine driver allocate the hardware buffers itself and send them over a unix socket, so the host copy disappears.
- Winedroid: Windows 11 look in the USER layer (flat edges in `user32/uitools.c` and `win32u/defwnd.c`, rounded default button, slim scroll thumb, flat menus), colour table in `win32u/sysparams.c`, Roboto (Android system font) mapped over the Windows UI fonts in `loader/wine.inf.in` (applies to a new or updated prefix).
- Startup noise removed: EGL_KHR_client_get_all_proc_addresses optional, dnsapi message quiet, /etc/machine-id silent, _r_debug silent, winebth device not installed.
- Host: exit button (round red, above KB), quieter default WINEDEBUG (err only), shorter copied log.
- The build for these changes has to be started by hand (winedroid.yml, Run workflow on main).

## Update 2026-12-15
- Host control panel (`GameMenu.java`, swipe from the left edge): pages Rendering, Screen, Input, Controls, HUD, Task Manager, Debug, Exit. Every control is real: FPS limit (native pacing in `sc_thread`), DXVK switch, HUD options (FPS, RAM, CPU of Wine, GPU, battery), process list with End process, live log.
- On-screen controls (`Pad.java`): the three GameHub layouts (keyboard + stick, keyboard list, Xbox gamepad). Movement is sent as WASD, arrow keys and gamepad at the same time. The gamepad goes to `winebus.so` (`wine_android_gamepad_*`, looked up with RTLD_NOLOAD, so it works once winebus has started). Mouse buttons go through `wine_android_input_button`.
- DXVK: `Installer.applyDxvk` copies the ARM64X/x32/x64 DLLs over Wine's own Direct3D modules in `lib/wine/<arch>-windows` (Wine's originals are kept in `components/wine-d3d`; the Rendering page switch puts them back). The DXVK build itself is not tested on a device.
- Zink: `WineActivity` sets `WINE_EGL_LIBRARY` to `libEGL_zink.so` (found anywhere under `components/zink`) and `winehost.c` loads the Mesa libraries next to it first. The first line of wine.log (`WINEHOST_NOTE`) says what was found.
- Open problems seen in logs: `eglChooseConfig` returns no configs (Zink not confirmed loaded), x64 games report `dxgi.dll ... not found` (the package has aarch64-windows and i386-windows only), Unity says DirectX 11 failed, Ren'Py "Invalid window", sound reaches `wineaaudio` but is not heard (needs a +aaudio log), `FORTIFY: pthread_mutex_lock called on a destroyed mutex` at exit.
- Wine cannot start twice in one process: `WineActivity.onDestroy` kills the `:wine` process.
