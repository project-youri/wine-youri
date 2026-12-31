//! The screen as Java sees it: surfaces, the compositor's switches and what it reports.
use crate::screen;
use crate::sys::*;
use core::ptr::null_mut;
use core::sync::atomic::Ordering;

/// Wine's screen size while the compositor runs, (0, 0) without it.
pub static SIZE: Global<(c_int, c_int)> = Global::new((0, 0));
/// Effects path: Wine's Vulkan/GL window is this surface instead of the screen (set before start).
pub static GAME: Global<*mut Window> = Global::new(null_mut());
/// wine_android_set_surface and wine_android_frame_count of the driver.
pub static SET_SURFACE: Global<Option<extern "C" fn(*mut Window, c_int)>> = Global::new(None);
pub static FRAMES: Global<Option<extern "C" fn() -> c_uint>> = Global::new(None);

fn compositing() -> bool {
    SIZE.get().0 != 0
}

pub unsafe fn window_of(env: Env, surface: Obj) -> *mut Window {
    if surface.is_null() { null_mut() } else { ANativeWindow_fromSurface(env, surface) }
}

#[no_mangle]
pub unsafe extern "C" fn Java_org_projectyouri_winehost_Native_wallpaper(env: Env, _: Obj, pixels: Obj, w: c_int,
                                                                         h: c_int) {
    let p = direct_buffer(env, pixels);
    if compositing() {
        screen::set_wallpaper(p, w, h);
    }
}

#[no_mangle]
pub unsafe extern "C" fn Java_org_projectyouri_winehost_Native_setGameSurface(env: Env, _: Obj, surface: Obj) {
    if !GAME.get().is_null() {
        ANativeWindow_release(GAME.get());
    }
    GAME.set(window_of(env, surface));
}

/// A new Surface after the old one was destroyed (null: it is gone, Wine must let go of it).
#[no_mangle]
pub unsafe extern "C" fn Java_org_projectyouri_winehost_Native_setSurface(env: Env, _: Obj, surface: Obj) {
    let w = window_of(env, surface);
    if compositing() {
        screen::set_window(w); // returns once the compositor let go of the old Surface
    }
    if let (Some(set), true) = (SET_SURFACE.get(), GAME.get().is_null()) {
        set(w, 0);
    }
    if !w.is_null() {
        ANativeWindow_release(w); // both users took their own reference
    }
}

/// Wine's screen size (w << 32 | h): touch coordinates must be scaled to it.
#[no_mangle]
pub extern "C" fn Java_org_projectyouri_winehost_Native_displaySize(_: Env, _: Obj) -> i64 {
    let (w, h) = SIZE.get();
    (i64::from(w) << 32) | i64::from(h)
}

#[no_mangle]
pub unsafe extern "C" fn Java_org_projectyouri_winehost_Native_cursor(_: Env, _: Obj) -> c_int {
    if compositing() { screen::cursor() as c_int } else { 0 }
}

/// 1 while Wine has a text caret (the soft keyboard is wanted), 0 when not, -1 when unknown.
#[no_mangle]
pub unsafe extern "C" fn Java_org_projectyouri_winehost_Native_kbd(_: Env, _: Obj) -> c_int {
    if compositing() { screen::kbd() } else { -1 }
}

/// 0 = no limit, else the most frames per second shown.
#[no_mangle]
pub unsafe extern "C" fn Java_org_projectyouri_winehost_Native_setFpsLimit(_: Env, _: Obj, n: c_int) {
    screen::FPS_LIMIT.store(n.max(0), Ordering::Relaxed);
}

/// 0 = off, 1 = keep the aspect ratio, 2 = stretch.
#[no_mangle]
pub unsafe extern "C" fn Java_org_projectyouri_winehost_Native_setFit(_: Env, _: Obj, mode: c_int) {
    screen::FIT_MODE.store(if (0..=2).contains(&mode) { mode } else { 1 }, Ordering::Relaxed);
}

/// Frames shown so far, or -1 when nothing counts them.
#[no_mangle]
pub unsafe extern "C" fn Java_org_projectyouri_winehost_Native_frames(_: Env, _: Obj) -> i64 {
    if compositing() {
        return screen::frames() as i64;
    }
    FRAMES.get().map_or(-1, |f| i64::from(f()))
}
