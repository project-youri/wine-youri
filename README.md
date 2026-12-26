<p align="center">
  <img src="docs/images/banner.png" alt="Youri" width="100%">
</p>

# Youri Hub

An Android app for running Windows games on ARM64 phones. It is based on [Winlator-Ludashi](https://github.com/StevenMXZ/Winlator-Ludashi) and runs them on **Winedroid**, a Wine 11 build made natively for Android (Bionic), with no X server.

## Status

Early work in progress, tested on one phone (Unisoc T606, Mali-G57, Android 12).

- A Unity Direct3D 11 game runs with DXVK 1.10.3.
- The latest DXVK still freezes on that game.
- Audio does not work there yet.

## Get the app

Open [Actions](https://github.com/project-youri/wine-youri/actions), pick the newest successful run of `main` and download the APK artifact. On first launch the app downloads what it needs.

## Parts

| Repository | What it is |
| --- | --- |
| [youri-winedroid](https://github.com/project-youri/youri-winedroid) | Wine on Bionic |
| [youri-wrapper](https://github.com/project-youri/youri-wrapper) | Vulkan wrapper |
| [youri-drivers](https://github.com/project-youri/youri-drivers) | GPU drivers |
| [youri-dxvk](https://github.com/project-youri/youri-dxvk) | DXVK |
| [youri-zink](https://github.com/project-youri/youri-zink) | OpenGL through Zink |
| [youri-FEX](https://github.com/project-youri/youri-FEX) | x86 emulation |

## Youri

<p align="center">
  <img src="docs/images/youri.png" alt="Youri in white" width="32%">
  <img src="docs/images/youri-play.gif" alt="Youri holding a phone" width="32%">
  <img src="docs/images/youri-black.png" alt="Youri in black" width="32%">
</p>

Her eyes are blue in white and red in black. When she gets angry they turn red.

<details>
<summary>Expressions</summary>
<p align="center"><img src="docs/images/expressions.png" alt="Expressions" width="100%"></p>
</details>

## Mascot
Youri is based on a free VRoid model by Liska:  
https://twitter.com/LiskaVtuber  
Source: https://booth.pm/en/items/5407874  
Modified (eyes and hair color) with permission.  
Blendshapes: Hanatool.  
The model is not covered by this repo's code license.

# Credits and Third-party apps

  - **Original Winlator** by [brunodev85](https://github.com/brunodev85/winlator)
  - **Original Winlator Bionic** by [Pipetto-crypto](https://github.com/Pipetto-crypto/winlator)
  - **Winlator (coffincolors fork)** by [coffincolors](https://github.com/coffincolors/winlator)
  - Ubuntu RootFs (Bionic Beaver): [releases.ubuntu.com/bionic](https://www.google.com/search?q=https://releases.ubuntu.com/bionic)
  - Wine: [winehq.org](https://www.winehq.org/)
  - Box86/Box64 by [ptitseb](https://github.com/ptitSeb)
  - FEX-Emu by [FEX-Emu](https://github.com/FEX-Emu/FEX)
  - PRoot: [proot-me.github.io](https://proot-me.github.io)
  - Mesa (Turnip/Zink/VirGL): [mesa3d.org](https://www.mesa3d.org)
  - DXVK: [github.com/doitsujin/dxvk](https://github.com/doitsujin/dxvk)
  - VKD3D: [gitlab.winehq.org/wine/vkd3d](https://gitlab.winehq.org/wine/vkd3d)
  - D8VK: [github.com/AlpyneDreams/d8vk](https://github.com/AlpyneDreams/d8vk)
  - CNC DDraw: [github.com/FunkyFr3sh/cnc-ddraw](https://github.com/FunkyFr3sh/cnc-ddraw)
  - [ptitseb](https://github.com/ptitSeb) (Box86/Box64), [Danylo](https://blogs.igalia.com/dpiliaiev/tags/mesa/) (Turnip), [alexvorxx](https://github.com/alexvorxx) (Mods/Tips) and others.
  - Frame Generation (LSFG): adapted from [Eden’s LSFG implementation](https://git.eden-emu.dev/eden-emu/eden/src/branch/master/src/video_core/frame_gen).
  - **WinNative**: credit for half of the Steam integration, from [WinNative](https://github.com/WinNative-Emu/WinNative).
  - **KGSL GPU load monitoring**: adapted from [Bannerlator](https://github.com/The412Banner/Bannerlator), commit [`0ab0473`](https://github.com/The412Banner/Bannerlator/commit/0ab047311ccc55b2911d984727d2d57ac6c0ebf7), originally ported from [DroidDeck](https://github.com/Droid-Deck/DroidDeck) PRs [#1969](https://github.com/Droid-Deck/DroidDeck/pull/1969) and [#1981](https://github.com/Droid-Deck/DroidDeck/pull/1981). Ludashi uses the read-only GPU load fallback, without the GPU clock reader.
  - **BLDP incremental APK updates**: original implementation by [The412Banner](https://github.com/The412Banner) in Bannerlator, commits [`89960a5`](https://github.com/The412Banner/Bannerlator/commit/89960a5c65343e8b75c00e9755a7b8a3b6abc91f) and [`82399dc`](https://github.com/The412Banner/Bannerlator/commit/82399dc898f089dc9a0d85db32bf960980fd4fa7). Ludashi retains BLDP compatibility alongside its new LDU1 format.
  - **itch.io integration**: credits to [DroidDeck](https://github.com/Droid-Deck/DroidDeck) for API and implementation references: store, library and installation in PR [#1064](https://github.com/Droid-Deck/DroidDeck/pull/1064), commit [`7370145`](https://github.com/Droid-Deck/DroidDeck/commit/7370145f89d77b03badefb6f59c0e74710bf8d10); store browsing in PR [#1473](https://github.com/Droid-Deck/DroidDeck/pull/1473); and version selection and free-game installation in PR [#1503](https://github.com/Droid-Deck/DroidDeck/pull/1503).

# License

Winlator Ludashi is licensed under the [GNU General Public License v3.0](LICENSE). Third-party licenses and the original Winlator MIT notice are preserved in [THIRD_PARTY_NOTICES.txt](THIRD_PARTY_NOTICES.txt).
  - **Winlator-Ludashi** by [StevenMXZ](https://github.com/StevenMXZ/Winlator-Ludashi), the base of this app

# License

[GNU General Public License v3.0](LICENSE). Third-party licenses and the original Winlator MIT notice are preserved in [THIRD_PARTY_NOTICES.txt](THIRD_PARTY_NOTICES.txt).
