//! The compositor as the rest of the host sees it: the shared screen, its thread, the Surface
//! handed to that thread, and the switches and pictures that Java changes while it runs.
use crate::fb::{self, Shared};
use crate::fit::Fit;
use crate::sys::*;
use crate::text::Buf;
use crate::{gles, surface};
use core::ptr::null_mut;
use core::sync::atomic::{AtomicI32, AtomicU64, Ordering};

/// The mapping: written once by `start`, before the threads that read it exist.
pub static SHARED: Global<Shared> = Global::new(Shared::NONE);
pub static EVENT_FD: AtomicI32 = AtomicI32::new(-1);
/// Updates that reached the system.
pub static FRAMES: AtomicU64 = AtomicU64::new(0);
/// 0 = no limit, else the most frames per second sent to the system.
pub static FPS_LIMIT: AtomicI32 = AtomicI32::new(0);
/// Fullscreen fit: 0 off, 1 keep the aspect ratio, 2 stretch.
pub static FIT_MODE: AtomicI32 = AtomicI32::new(1);
/// Grows whenever the transform changes.
pub static FIT_GEN: AtomicI32 = AtomicI32::new(0);
static FIT: Global<Fit> = Global::new(Fit::NONE);

/// The current transform; read by the compositor, the game layers and touch input.
pub fn fit() -> Fit {
    unsafe { core::ptr::read_volatile(FIT.ptr()) }
}

/// Recomputes the transform from the windows just read. Only the compositor thread calls it.
pub fn update_fit(screen: (f32, f32), windows: &[fb::Window]) {
    let new = Fit::of(FIT_MODE.load(Ordering::Relaxed), screen, windows);
    if new != fit() {
        unsafe { core::ptr::write_volatile(FIT.ptr(), new) };
        FIT_GEN.fetch_add(1, Ordering::Release);
    }
}

pub fn frame_shown() {
    FRAMES.fetch_add(1, Ordering::Relaxed);
}

/// The Surface on its way to the compositor thread.
struct Handoff {
    next: *mut Window, // one reference owned by whoever takes it
    generation: u32,
    taken: u32,
}

static LOCK: Mutex = Mutex::new();
static TAKEN: Cond = Cond::new();
static HANDOFF: Global<Handoff> = Global::new(Handoff { next: null_mut(), generation: 0, taken: 0 });

/// The compositor thread's look at the handoff: when the Surface changed since `seen`, `change`
/// runs with the new one (owned by the callee) while the handoff is locked, and the sender is told.
pub unsafe fn take_surface(seen: &mut u32, change: impl FnOnce(*mut Window)) {
    LOCK.lock();
    let h = HANDOFF.ptr();
    if (*h).generation != *seen {
        let next = core::mem::replace(&mut (*h).next, null_mut());
        *seen = (*h).generation;
        change(next);
        (*h).taken = *seen;
        TAKEN.wake_all();
    }
    LOCK.unlock();
}

/// The SurfaceControl path cannot use this Surface: put it back for the OpenGL path.
pub unsafe fn give_back_surface(window: *mut Window) {
    LOCK.lock();
    let h = HANDOFF.ptr();
    if !(*h).next.is_null() {
        ANativeWindow_release((*h).next);
    }
    (*h).next = window;
    LOCK.unlock();
}

/// A new Surface, or null when the old one is going away: returns once the compositor let go of it
/// (or after a second).
pub unsafe fn set_window(window: *mut Window) {
    LOCK.lock();
    let h = HANDOFF.ptr();
    if !(*h).next.is_null() {
        ANativeWindow_release((*h).next);
    }
    if !window.is_null() {
        ANativeWindow_acquire(window);
    }
    (*h).next = window;
    (*h).generation = (*h).generation.wrapping_add(1);
    let generation = (*h).generation;
    if window.is_null() {
        let mut until = Time::now(CLOCK_REALTIME);
        until.sec += 1;
        while ((*h).taken.wrapping_sub(generation) as i32) < 0 && TAKEN.wait_until(&LOCK, &until) {}
    }
    LOCK.unlock();
}

/// Sleeps until Wine reports a change or `timeout_ms` passed.
pub unsafe fn wait_for_change(timeout_ms: c_int) {
    let fd = EVENT_FD.load(Ordering::Relaxed);
    let mut p = PollFd { fd, events: POLLIN, revents: 0 };
    poll(&mut p, 1, timeout_ms);
    let mut v = 0u64;
    read(fd, (&mut v as *mut u64).cast(), 8); // nothing pending: fine
}

extern "C" fn compositor_thread(_: *mut c_void) -> *mut c_void {
    unsafe {
        let shared = SHARED.get();
        if let Some(api) = surface::api() {
            surface::run(api, shared); // only returns when SurfaceControl cannot be used
        }
        gles::run(shared);
    }
    null_mut()
}

/// Creates the shared screen (width x height, window slots and pixel arena) and the compositor
/// thread. `env` gets "fd,eventfd,size" for WINEANDROID_FB.
pub unsafe fn start(window: *mut Window, width: c_int, height: c_int) -> Option<Buf<96>> {
    let size = fb::ARENA_OFFSET + fb::ARENA_BYTES;
    let fd = ASharedMemory_create(c"youri-fb".as_ptr(), size);
    if fd < 0 {
        log(&[b"compositor: ASharedMemory_create failed"]);
        return None;
    }
    let map = mmap(null_mut(), size, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
    if map == MAP_FAILED {
        log(&[b"compositor: mmap failed"]);
        close(fd);
        return None;
    }
    let shared = Shared { header: map.cast(), arena: map.cast::<u8>().add(fb::ARENA_OFFSET) };
    core::ptr::write_bytes(shared.header, 0, 1);
    (*shared.header).magic = fb::MAGIC;
    (*shared.header).width = width as u32;
    (*shared.header).height = height as u32;
    (*shared.header).arena_size = fb::ARENA_BYTES as u32;
    SHARED.set(shared);

    let event = eventfd(0, EFD_NONBLOCK);
    if event < 0 {
        log(&[b"compositor: eventfd failed"]);
        return None;
    }
    EVENT_FD.store(event, Ordering::Relaxed);
    // both descriptors must survive exec(): the Wine processes are started that way and inherit them
    fcntl(fd, F_SETFD, 0);
    fcntl(event, F_SETFD, 0);

    let mut env = Buf::<96>::new();
    env.push_num(fd.into());
    env.push(b",");
    env.push_num(event.into());
    env.push(b",");
    env.push_num(size as i64);

    spawn(compositor_thread, null_mut());
    set_window(window);
    Some(env)
}

/// Frames swapped so far.
pub fn frames() -> u64 {
    FRAMES.load(Ordering::Relaxed)
}

/// Pointer shape Wine asks for.
pub unsafe fn cursor() -> u32 {
    let s = SHARED.get();
    if s.is_none() { 0 } else { s.cursor() }
}

/// 1 when a text caret exists in Wine, 0 not, -1 unknown.
pub unsafe fn kbd() -> c_int {
    let s = SHARED.get();
    if s.is_none() { -1 } else { s.kbd() as c_int }
}

/// The desktop wallpaper, BGRA like the Wine windows: drawn in place of the desktop window, the
/// one with z = 0.
pub struct Wallpaper {
    pub pixels: *mut u8, // null: none
    pub w: c_int,
    pub h: c_int,
}

static WALLPAPER_LOCK: Mutex = Mutex::new();
static WALLPAPER: Global<Wallpaper> = Global::new(Wallpaper { pixels: null_mut(), w: 0, h: 0 });
/// Grows with every new picture.
pub static WALLPAPER_GEN: AtomicI32 = AtomicI32::new(0);

/// Runs `f` with the wallpaper locked.
pub unsafe fn with_wallpaper<R>(f: impl FnOnce(&Wallpaper) -> R) -> R {
    WALLPAPER_LOCK.lock();
    let r = f(&*WALLPAPER.ptr());
    WALLPAPER_LOCK.unlock();
    r
}

/// A wallpaper frame in RGBA, or null to remove it.
pub unsafe fn set_wallpaper(rgba: *const u8, w: c_int, h: c_int) {
    let n = if !rgba.is_null() && w > 0 && h > 0 { w as usize * h as usize } else { 0 };
    WALLPAPER_LOCK.lock();
    let wp = &mut *WALLPAPER.ptr();
    if n == 0 {
        free(wp.pixels.cast());
        *wp = Wallpaper { pixels: null_mut(), w: 0, h: 0 };
    } else {
        if w != wp.w || h != wp.h {
            free(wp.pixels.cast());
            wp.pixels = malloc(n * 4).cast();
            (wp.w, wp.h) = if wp.pixels.is_null() { (0, 0) } else { (w, h) };
        }
        if !wp.pixels.is_null() {
            swap_red_blue(
                core::slice::from_raw_parts(rgba.cast(), n),
                core::slice::from_raw_parts_mut(wp.pixels.cast(), n),
                0xff00_0000,
            );
        }
    }
    WALLPAPER_GEN.fetch_add(1, Ordering::Release);
    WALLPAPER_LOCK.unlock();
    let shared = SHARED.get();
    if shared.is_none() {
        return;
    }
    shared.changed();
    let one = 1u64;
    write(EVENT_FD.load(Ordering::Relaxed), (&one as *const u64).cast(), 8); // else the next timed pass draws it
}

/// BGRA pixels to RGBA and back: the outer two bytes of each swap places. `set` is ORed in.
#[inline(never)]
pub fn swap_red_blue(from: &[u32], to: &mut [u32], set: u32) {
    for (o, &v) in to.iter_mut().zip(from) {
        *o = (v & 0xff00_ff00) | ((v >> 16) & 0xff) | ((v & 0xff) << 16) | set;
    }
}
