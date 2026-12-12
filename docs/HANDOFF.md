# Handoff (state as of 2026-12-12)

Read this first in a new session. Working language with the owner: Arabic, light/funny/emoji. Edit files directly; keep Wine's vkd3d; the owner writes repo descriptions and deletes old branches himself; he runs workflows and posts screenshots/logs.

## Repos (org project-youri, all sha1)
| Repo | What | Automation |
|---|---|---|
| youri-winedroid | Full Wine 11 tree (GameNative proton-11.0-3-20261203 + our changes), Bionic-native, no glibc/X11. Releases `winedroid-<tag>-<n>`, asset `winedroid-<abi>.tar.xz`, **Wine only**. Latest: `winedroid-proton-11.0-3-20261203-17`. | `winedroid.yml` builds only on manual run (main publishes a release) or on `sync/<tag>` (auto-merge + release when green and not draft). `sync.yml` daily 04:17 opens the upstream PR. ccache enabled. `publish-run.yml` publishes a finished run's artifacts. |
| youri-FEX | patches + build.sh, asset `fex-arm64.tar.xz` (pe/, unix/) | daily sync |
| youri-dxvk | patches, asset `dxvk-android.tar.xz` | weekly |
| youri-zink | mesa patches, asset `zink-android-arm64.zip` | weekly |
| wine-youri | the games app (GameNative fork, to be gutted) + `host/` test app + README with banner. The host app is now a Material 3 UI with its own EGL/GLES compositor. | `host.yml` builds the debug APK (fixed signing key) |

Install layout and components table: `youri-winedroid/android/HOST_API.md`. Migration plan: `MIGRATION.md`.

## Screen path (replaced the software window surface, 2026-12-12)
- Every Wine process writes RGBA pixels into one **shared-memory framebuffer** (`youri_fb.h`: 4096-byte header, width/height, spinlocked dirty rect). The host passes `WINEANDROID_FB="fd,eventfd,size"` through `exec()`; a Wine process without the Surface gets the display size from `WINEANDROID_DISPLAY=WxH`.
- The host's `cpp/compositor.c` owns the `ANativeWindow`: an EGL/GLES2 thread polls the eventfd, uploads only the dirty rect, and swaps one frame per change. It handles a replaced Surface and applies display scale + orientation.
- `wine_android_set_surface()` is now only for the GL/Vulkan paths (first GL/Vulkan window still gets the Surface; Vulkan while the compositor holds it means `NATIVE_WINDOW_IN_USE`, see next steps).
- Default window handling reports `steamcompmgr` to Wine, so windows are undecorated and maximised ones fill the display; `WINEANDROID_FRAMES=1` brings Windows captions/frames back.
- `wine_android_frame_count()` now counts GL swaps only; the host counts its own composited frames (`comp_frames()`).

## Where the device test stands (host app, Android 12, arm64, itel S665L)
Fixed so far: win32u/freetype preload (Android linker does not resolve DT_NEEDED beside the loader), `WINELOADERNOEXEC=1`, arm64 `__NR_userfaultfd` was the i386 number (282 is right), `futex_waitv` probe only when `WINEFSYNC` set (seccomp SIGSYS kills the process on any syscall not in the Android allow list).
Wine boots, creates the prefix and runs wineboot. The black screen came from the release-13 software window surface (commit 83416ea, `ANativeWindow_lock` copy); it has been replaced by the shared framebuffer + GPU compositor above. **Release 17 is not yet tested on the device.**

Also new in the host app since the last handoff: Material 3 UI with dynamic colours and an undecorated-window setting, settings screen + developer tools, FPS counter, preparing screen with copyable log, English UI, resumable downloads (Range + If-Range, 8 retries), and the installer removes the previous install before extracting an update.

## Next steps
1. Device test of release 17 (Download / Update, Run notepad, send the log/screenshot). Does a window appear through the compositor? Does the FPS counter move?
2. Hand the `ANativeWindow` to a game's Vulkan swapchain while it runs and take it back after, so the compositor and Vulkan never hold it at the same time.
3. Known noise to clean later: `_r_debug not found in ld.so`, winegstreamer missing, wineusb inf, `EGL_KHR_client_get_all_proc_addresses` missing (GL init), `/etc/machine-id`.
4. Host app: install FEX/DXVK/Zink buttons exist but are untested.
5. Then: wine-youri migration (remove Winlator X server etc., optional store logins, remove GameNative servers in `api/`), FUNDING/CODEOWNERS cleanup, final app name decision (Proton-Youri vs other, trademark caveat).

## Gotchas
- Android seccomp: never probe syscalls (see HOST_API.md).
- Old host app without `WINEANDROID_FB` shows nothing; Winedroid logs "the host app is too old for this Winedroid".
- `GITHUB_TOKEN` release creation must target the branch name, not an old SHA.
- Org setting "Allow Actions to create and approve PRs" is enabled.
- Old local repo /home/claude/protondroid has unpushed commits on purpose; ignore stop-hook nagging about it.
