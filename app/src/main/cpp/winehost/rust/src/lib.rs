//! Host of Winedroid: runs Wine's unix loader inside the app process, gives it the Surface and
//! carries touch, mouse, keyboard and gamepad to it. See android/HOST_API.md in youri-winedroid.
//!
//! No std: libc, liblog, libandroid, EGL and GLES are called directly, so the code adds little to
//! libwinehost.so. All of the library is here, the compositors included.
#![cfg_attr(not(test), no_std)]

mod elf;
#[cfg_attr(test, allow(dead_code))]
mod fb;
mod fit;
mod text;

#[cfg(not(test))]
mod display;
#[cfg(not(test))]
mod game;
#[cfg(not(test))]
mod gles;
#[cfg(not(test))]
mod hardware;
#[cfg(not(test))]
mod input;
#[cfg(not(test))]
mod screen;
#[cfg(not(test))]
mod surface;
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
