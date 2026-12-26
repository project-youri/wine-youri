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
  <img src="docs/images/youri.png" alt="Youri in white" width="45%">
  <img src="docs/images/youri-black.png" alt="Youri in black" width="45%">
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

# Credits

- [Winlator-Ludashi](https://github.com/StevenMXZ/Winlator-Ludashi) by StevenMXZ, the base this app is built on
- [GameNative](https://github.com/utkarshdalal/GameNative), for the native Wine work

# License

Winlator Ludashi is licensed under the [GNU General Public License v3.0](LICENSE). Third-party licenses and the original Winlator MIT notice are preserved in [THIRD_PARTY_NOTICES.txt](THIRD_PARTY_NOTICES.txt).
  - **Winlator-Ludashi** by [StevenMXZ](https://github.com/StevenMXZ/Winlator-Ludashi), the base of this app

# License

[GNU General Public License v3.0](LICENSE). Third-party licenses and the original Winlator MIT notice are preserved in [THIRD_PARTY_NOTICES.txt](THIRD_PARTY_NOTICES.txt).
