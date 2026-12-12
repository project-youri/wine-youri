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
