<div align="center">

<img src="docs/banner.png" alt="Proton-Youri 0.1.x" width="100%"/>

**A Proton native for Android.** Windows games on your phone through Bionic-native Wine, FEX, DXVK and Zink, with no glibc, no X11 and no Steam login required.

[![Status](https://img.shields.io/badge/status-beta-8a85d8?style=flat-square)](#status)
[![License](https://img.shields.io/badge/license-GPL%203.0-blue?style=flat-square)](LICENSE)

</div>

---

## What is this?

Proton-Youri is the games app of the Youri project. It runs Wine **in-process on Android's own libc (Bionic)**, so there is no Linux userland on the side, no X server and no extra RAM spent on a translation layer. The goal is simple: high FPS, low RAM, low CPU, low GPU.

## Components

Everything below is built and published automatically by its own repository, and the app pulls the libraries from their GitHub Releases.

| Repo | Role |
|---|---|
| [youri-winedroid](https://github.com/project-youri/youri-winedroid) | Wine 11, Bionic-native, tracks upstream automatically |
| [youri-FEX](https://github.com/project-youri/youri-FEX) | x86 / x86-64 emulation on ARM64 |
| [yuri-dxvk](https://github.com/project-youri/yuri-dxvk) | Direct3D 8/9/10/11 to Vulkan |
| [youri-zink](https://github.com/project-youri/youri-zink) | OpenGL to Vulkan |

## Status

Early beta. The runtime is being moved from the inherited glibc/X11 core to Winedroid, see [MIGRATION.md](MIGRATION.md). Local `.exe` games and optional store logins are the target; nothing requires a Steam account to start.

## Test host

`host/` is a tiny app that downloads the latest Winedroid release, starts Wine on a SurfaceView and logs to `files/tmp/wine.log`. Its APK is built by the `host` workflow.

## License

[GPL 3.0](LICENSE). Third-party credits are in [THIRD_PARTY_NOTICES](THIRD_PARTY_NOTICES).

## Star History

<a href="https://www.star-history.com/?repos=project-youri%2Fwine-youri&type=date&legend=top-left">
 <picture>
   <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/chart?repos=project-youri/wine-youri&type=date&theme=dark&legend=top-left" />
   <source media="(prefers-color-scheme: light)" srcset="https://api.star-history.com/chart?repos=project-youri/wine-youri&type=date&legend=top-left" />
   <img alt="Star History Chart" src="https://api.star-history.com/chart?repos=project-youri/wine-youri&type=date&legend=top-left" />
 </picture>
</a>
