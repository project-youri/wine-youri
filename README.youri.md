# wine-youri
Youri's Android-native game runtime: a fork of [GameNative](https://github.com/utkarshdalal/GameNative) (GPL-3.0, based on Pluvia) where the Winlator/X11/glibc core is being replaced by **Winedroid** (Bionic Wine 11 + FEX), with Steam login optional.

Status: fork imported, nothing changed yet. See `LICENSE` and `THIRD_PARTY_NOTICES` for upstream credits.

Components (all built and released automatically by their own repos):
- [youri-winedroid](https://github.com/project-youri/youri-winedroid) — Wine
- [youri-FEX](https://github.com/project-youri/youri-FEX) — x86 emulation
- [yuri-dxvk](https://github.com/project-youri/yuri-dxvk) — Direct3D → Vulkan
- [youri-zink](https://github.com/project-youri/youri-zink) — OpenGL → Vulkan
