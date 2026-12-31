//! Host of Winedroid: runs Wine's unix loader inside the app process, gives it the Surface and
//! carries touch, mouse, keyboard and gamepad to it. See android/HOST_API.md in youri-winedroid.
//!
//! No std: libc and liblog are called directly, so the code adds only a few KB to libwinehost.so.
//! The compositors (the C files of libwinehost.so) are still C.
#![cfg_attr(not(test), no_std)]

mod elf;
mod text;

#[cfg(not(test))]
mod display;
#[cfg(not(test))]
mod input;
#[cfg(not(test))]
mod sys;
#[cfg(not(test))]
mod vkprobe;
#[cfg(not(test))]
mod wine;

#[cfg(not(test))]
#[panic_handler]
fn panic(_: &core::panic::PanicInfo) -> ! {
    unsafe { sys::abort() }
}

/// The prebuilt `core` refers to it; with `panic = "abort"` it is never called.
#[cfg(not(test))]
#[no_mangle]
pub extern "C" fn rust_eh_personality() {}
