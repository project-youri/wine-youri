//! SurfaceControl compositor: every Wine window is a child SurfaceControl of the Surface with its
//! own hardware buffers. Only the pixels of a changed window are copied into one of its buffers,
//! which is handed over in a transaction (position, crop, stacking order and visibility included);
//! the system composes the windows, usually on the display hardware. The windows are updated as
//! fast as Wine draws, the system shows the newest one each refresh.
//! Needs Android 10. The functions are looked up at run time, so the app starts on older systems.
use crate::fb::{self, Shared, MAX_WINDOWS};
use crate::screen::{self, fit};
use crate::sys::*;
use crate::{game, hardware::*};
use core::ptr::{null, null_mut};
use core::sync::atomic::{AtomicU32, Ordering};

const BUFFERS: usize = 3; // per window: one shown, one in flight, one to draw into

pub type Control = *mut c_void; // ASurfaceControl
pub type Transaction = *mut c_void; // ASurfaceTransaction
pub type Stats = *mut c_void; // ASurfaceTransactionStats
pub type OnComplete = unsafe extern "C" fn(*mut c_void, Stats);

/// The ASurfaceControl functions of libandroid.
#[derive(Clone, Copy)]
pub struct Api {
    pub create: unsafe extern "C" fn(*mut Window, *const c_char) -> Control,
    pub release: unsafe extern "C" fn(Control),
    pub begin: unsafe extern "C" fn() -> Transaction,
    pub delete: unsafe extern "C" fn(Transaction),
    pub apply: unsafe extern "C" fn(Transaction),
    pub set_buffer: unsafe extern "C" fn(Transaction, Control, Buffer, c_int),
    pub set_z: unsafe extern "C" fn(Transaction, Control, i32),
    pub set_visibility: unsafe extern "C" fn(Transaction, Control, i8),
    pub set_geometry: unsafe extern "C" fn(Transaction, Control, *const Rect, *const Rect, i32),
    pub set_transparency: unsafe extern "C" fn(Transaction, Control, i8),
    pub set_on_complete: unsafe extern "C" fn(Transaction, *mut c_void, OnComplete),
    pub release_fence: unsafe extern "C" fn(Stats, Control) -> c_int,
    pub reparent: unsafe extern "C" fn(Transaction, Control, Control),
}

pub const OPAQUE: i8 = 2;

static API: Global<Option<Api>> = Global::new(None);
static LOADED: Once = Once::new();

unsafe fn find_api(lib: *mut c_void) -> Option<Api> {
    macro_rules! symbol {
        ($name:literal) => {{
            let p = dlsym(lib, $name.as_ptr());
            if p.is_null() {
                return None;
            }
            core::mem::transmute(p)
        }};
    }
    Some(Api {
        create: symbol!(c"ASurfaceControl_createFromWindow"),
        release: symbol!(c"ASurfaceControl_release"),
        begin: symbol!(c"ASurfaceTransaction_create"),
        delete: symbol!(c"ASurfaceTransaction_delete"),
        apply: symbol!(c"ASurfaceTransaction_apply"),
        set_buffer: symbol!(c"ASurfaceTransaction_setBuffer"),
        set_z: symbol!(c"ASurfaceTransaction_setZOrder"),
        set_visibility: symbol!(c"ASurfaceTransaction_setVisibility"),
        set_geometry: symbol!(c"ASurfaceTransaction_setGeometry"),
        set_transparency: symbol!(c"ASurfaceTransaction_setBufferTransparency"),
        set_on_complete: symbol!(c"ASurfaceTransaction_setOnComplete"),
        release_fence: symbol!(c"ASurfaceTransactionStats_getPreviousReleaseFenceFd"),
        reparent: symbol!(c"ASurfaceTransaction_reparent"),
    })
}

extern "C" fn load() {
    unsafe {
        if !getenv(c"YOURI_GL".as_ptr()).is_null() {
            log(&[b"compositor: YOURI_GL set: OpenGL path"]);
            return;
        }
        let lib = dlopen(c"libandroid.so".as_ptr(), RTLD_NOW);
        if lib.is_null() {
            log(&[b"compositor: no libandroid.so: ", bytes(dlerror())]);
            return;
        }
        API.set(find_api(lib)); // older than Android 10: not there
        let found: &[u8] =
            if API.get().is_some() { b"found" } else { b"missing: OpenGL path" };
        log(&[b"compositor: SurfaceControl API ", found]);
    }
}

/// The API, or None when it is not there or may not be used.
pub fn api() -> Option<Api> {
    LOADED.run(load);
    API.get()
}

#[derive(Clone, Copy)]
struct Picture {
    buffer: Buffer,
    free: bool,   // the system let go of it (guarded by LOCK)
    fence: c_int, // release fence to wait for before writing, or -1
}

const NO_PICTURE: Picture = Picture { buffer: null_mut(), free: false, fence: -1 };

#[derive(Clone, Copy)]
struct Geometry {
    x: i32,
    y: i32,
    surface_w: i32,
    surface_h: i32,
    vw: u32,
    vh: u32,
    z: i64,
    set: bool,
    fit_gen: i32, // FIT_GEN the geometry was made for
}

const NO_GEOMETRY: Geometry =
    Geometry { x: 0, y: 0, surface_w: 0, surface_h: 0, vw: 0, vh: 0, z: 0, set: false, fit_gen: 0 };

#[derive(Clone, Copy)]
struct Slot {
    control: Control,
    epoch: u32, // changes with every new SurfaceControl or set of buffers
    gen: u32,   // the slot's buffer this was made for
    w: u32,
    h: u32,
    pictures: [Picture; BUFFERS],
    current: i32, // picture attached last, -1 none
    stale: bool,  // the window changed and the system has not got it yet
    shown: i32,   // -1 unknown, else 0/1
    wallpaper: i32, // the wallpaper frame its buffer holds
    geometry: Geometry, // sent last
}

const NO_SLOT: Slot = Slot {
    control: null_mut(), epoch: 0, gen: 0, w: 0, h: 0, pictures: [NO_PICTURE; BUFFERS], current: -1, stale: false,
    shown: -1, wallpaper: 0, geometry: NO_GEOMETRY,
};

const ZERO_SLOT: Slot = Slot {
    pictures: [Picture { buffer: null_mut(), free: false, fence: 0 }; BUFFERS], current: 0, shown: 0, ..NO_SLOT
};

// All zeros, so that the slots take no room in the file; reset() gives them their real start.
static SLOTS: Global<[Slot; MAX_WINDOWS]> = Global::new([ZERO_SLOT; MAX_WINDOWS]);
static LOCK: Mutex = Mutex::new(); // the pictures' flags: the callback runs on a binder thread
static EPOCH: AtomicU32 = AtomicU32::new(0);

/// Raw on purpose: the completion callback reaches into the same slots from another thread.
unsafe fn slot(i: usize) -> *mut Slot {
    SLOTS.ptr().cast::<Slot>().add(i)
}

/// Before the first pass. Zero is a real descriptor: a slot must start with "no fence" (-1), or
/// dropping it would close descriptor 0.
pub unsafe fn reset() {
    for i in 0..MAX_WINDOWS {
        slot(i).write(NO_SLOT);
    }
}

fn next_epoch() -> u32 {
    EPOCH.fetch_add(1, Ordering::Relaxed).wrapping_add(1)
}

/// What a transaction replaces, told to us once it reached the screen.
#[derive(Clone, Copy)]
struct Entry {
    slot: usize,
    previous: i32,
    release: bool,
    epoch: u32,
    control: Control,
}

const ENTRIES: usize = MAX_WINDOWS * 2;

#[repr(C)]
struct Done {
    n: usize,
    entries: [Entry; ENTRIES],
}

unsafe fn add_entry(done: &mut *mut Done, entry: Entry) {
    if done.is_null() {
        *done = malloc(core::mem::size_of::<Done>()).cast();
        if done.is_null() {
            return;
        }
        (**done).n = 0;
    }
    let d = *done;
    if (*d).n >= ENTRIES {
        return;
    }
    core::ptr::addr_of_mut!((*d).entries).cast::<Entry>().add((*d).n).write(entry);
    (*d).n += 1;
}

/// A transaction reached the screen: the buffer it replaced is the system's no more.
unsafe extern "C" fn on_complete(context: *mut c_void, stats: Stats) {
    let done = context.cast::<Done>();
    let Some(api) = API.get() else { return };
    LOCK.lock();
    for i in 0..(*done).n {
        let e = core::ptr::addr_of!((*done).entries).cast::<Entry>().add(i).read();
        if e.release {
            (api.release)(e.control);
            continue;
        }
        let s = slot(e.slot);
        if (*s).control != e.control || (*s).epoch != e.epoch {
            continue;
        }
        let fence = (api.release_fence)(stats, e.control);
        if e.previous >= 0 && (e.previous as usize) < BUFFERS && !(*s).pictures[e.previous as usize].buffer.is_null() {
            let p = &mut (*s).pictures[e.previous as usize];
            if p.fence >= 0 {
                close(p.fence);
            }
            p.fence = fence;
            p.free = true;
        } else if fence >= 0 {
            close(fence);
        }
    }
    LOCK.unlock();
    free(context);
}

unsafe fn free_pictures(s: *mut Slot) {
    for p in &mut (*s).pictures {
        if !p.buffer.is_null() {
            AHardwareBuffer_release(p.buffer);
        }
        if p.fence >= 0 {
            close(p.fence);
        }
        *p = NO_PICTURE;
    }
    (*s).current = -1;
}

unsafe fn allocate(s: *mut Slot, w: u32, h: u32) -> bool {
    let mut d = Description {
        width: w,
        height: h,
        layers: 1,
        format: FORMAT_R8G8B8A8_UNORM,
        usage: USAGE_CPU_WRITE_OFTEN | USAGE_GPU_SAMPLED_IMAGE | USAGE_COMPOSER_OVERLAY,
        ..Description::NONE
    };
    for i in 0..BUFFERS {
        let p = core::ptr::addr_of_mut!((*s).pictures[i]);
        if AHardwareBuffer_allocate(&d, &mut (*p).buffer) != 0 {
            d.usage &= !USAGE_COMPOSER_OVERLAY;
            if AHardwareBuffer_allocate(&d, &mut (*p).buffer) != 0 {
                log(&[b"compositor: buffer ", num(w.into()).bytes(), b"x", num(h.into()).bytes(), b" failed"]);
                return false;
            }
        }
        (*p).fence = -1;
        (*p).free = true;
    }
    (*s).current = -1;
    true
}

unsafe fn wait_fence(fd: c_int) {
    let mut p = PollFd { fd, events: POLLIN, revents: 0 };
    while poll(&mut p, 1, 100) < 0 && *__errno() == EINTR {}
}

/// Copies the top left vw x vh pixels of a BGRA picture (row length `w`) into a hardware buffer
/// (RGBA).
unsafe fn fill(p: *mut Picture, source: *const u8, w: usize, vw: usize, vh: usize) -> bool {
    if (*p).fence >= 0 {
        wait_fence((*p).fence);
        close((*p).fence);
        (*p).fence = -1;
    }
    let mut d = Description::NONE;
    AHardwareBuffer_describe((*p).buffer, &mut d);
    let mut to: *mut c_void = null_mut();
    if AHardwareBuffer_lock((*p).buffer, USAGE_CPU_WRITE_OFTEN, -1, null(), &mut to) != 0 || to.is_null() {
        return false;
    }
    for y in 0..vh {
        screen::swap_red_blue(
            core::slice::from_raw_parts(source.cast::<u32>().add(y * w), vw),
            core::slice::from_raw_parts_mut(to.cast::<u32>().add(y * d.stride as usize), vw),
            0,
        );
    }
    AHardwareBuffer_unlock((*p).buffer, null_mut());
    true
}

/// The desktop window shows the wallpaper when there is one.
unsafe fn fill_desktop(s: *mut Slot, p: *mut Picture, source: *const u8, w: usize, vw: usize, vh: usize) -> bool {
    screen::with_wallpaper(|wp| {
        (*s).wallpaper = screen::WALLPAPER_GEN.load(Ordering::Acquire);
        if !wp.pixels.is_null() && wp.w as usize >= vw && wp.h as usize >= vh {
            fill(p, wp.pixels, wp.w as usize, vw, vh)
        } else {
            fill(p, source, w, vw, vh)
        }
    })
}

unsafe fn transaction(api: &Api, tx: &mut Transaction) -> Transaction {
    if tx.is_null() {
        *tx = (api.begin)();
    }
    *tx
}

/// The window is gone (or the Surface): hide and let go of its SurfaceControl. Without a
/// transaction it is released at once.
unsafe fn retire(api: &Api, i: usize, mut batch: Option<(&mut Transaction, &mut *mut Done)>) {
    let s = slot(i);
    LOCK.lock();
    let control = (*s).control;
    if !control.is_null() {
        let mut hidden = false;
        if let Some((tx, done)) = batch.as_mut() {
            let t = transaction(api, tx);
            if !t.is_null() {
                (api.set_visibility)(t, control, 0);
                (api.reparent)(t, control, null_mut());
                // released once the system applied the hide
                add_entry(done, Entry { slot: i, previous: -1, release: true, epoch: (*s).epoch, control });
                hidden = true;
            }
        }
        if !hidden {
            (api.release)(control);
        }
        (*s).control = null_mut();
    }
    free_pictures(s);
    (*s).geometry = NO_GEOMETRY;
    (*s).shown = -1;
    (*s).stale = false;
    (*s).gen = 0;
    (*s).w = 0;
    (*s).h = 0;
    LOCK.unlock();
}

/// What a pass found out about the Surface.
#[derive(Clone, Copy, Default)]
pub struct Outcome {
    pub created_any: bool,
    pub failed: bool,
}

/// One pass over all windows. True when it wants to run again soon (no free buffer, torn read).
pub unsafe fn pass(api: &Api, shared: Shared, window: *mut Window, surface_w: i32, surface_h: i32,
                   outcome: &mut Outcome) -> bool {
    let mut snap = [fb::Window::NONE; MAX_WINDOWS];
    let mut done: *mut Done = null_mut();
    let mut tx: Transaction = null_mut();
    let mut again = false;
    let (screen_w, screen_h) = shared.screen();
    let (sx, sy) = (surface_w as f32 / screen_w, surface_h as f32 / screen_h);

    shared.take(&mut snap);
    screen::update_fit((screen_w, screen_h), &snap);

    for (i, w) in snap.iter().enumerate() {
        let s = slot(i);
        if !w.has_buffer() {
            if !(*s).control.is_null() || !(*s).pictures[0].buffer.is_null() {
                retire(api, i, Some((&mut tx, &mut done)));
            }
            continue;
        }
        if (*s).control.is_null() {
            (*s).control = (api.create)(window, c"youri-window".as_ptr());
            if (*s).control.is_null() {
                log(&[b"compositor: ASurfaceControl_createFromWindow failed"]);
                outcome.failed = true;
                continue;
            }
            outcome.created_any = true;
            (*s).epoch = next_epoch();
            (*s).shown = -1;
            (*s).stale = true;
            (*s).current = -1;
        }
        if w.dy1 > w.dy0 || (w.z == 0 && (*s).wallpaper != screen::WALLPAPER_GEN.load(Ordering::Acquire)) {
            (*s).stale = true;
        }
        if (*s).pictures[0].buffer.is_null() || (*s).gen != w.gen || (*s).w != w.w || (*s).h != w.h {
            LOCK.lock();
            free_pictures(s);
            (*s).epoch = next_epoch();
            LOCK.unlock();
            if !allocate(s, w.w, w.h) {
                free_pictures(s);
                again = true;
                continue;
            }
            (*s).gen = w.gen;
            (*s).w = w.w;
            (*s).h = w.h;
            (*s).stale = true;
        }

        let (vw, vh) = w.visible_size();
        let visible = w.state == fb::WIN_VISIBLE && vw != 0 && vh != 0;

        if visible && ((*s).stale || (*s).current < 0) {
            let before = shared.seq(i);
            let mut chosen = None;
            LOCK.lock();
            for j in 0..BUFFERS {
                if (*s).pictures[j].free && j as i32 != (*s).current {
                    (*s).pictures[j].free = false;
                    chosen = Some(j);
                    break;
                }
            }
            LOCK.unlock();
            if let Some(k) = chosen {
                let p = core::ptr::addr_of_mut!((*s).pictures[k]);
                let give_up = || {
                    LOCK.lock();
                    (*p).free = true;
                    LOCK.unlock();
                };
                let (row, cw, ch) = (w.w as usize, vw as usize, vh as usize);
                let filled = before & 1 == 0 // else a writer is in the middle of it
                    && if w.z == 0 {
                        fill_desktop(s, p, shared.pixels(w), row, cw, ch)
                    } else {
                        fill(p, shared.pixels(w), row, cw, ch)
                    };
                if !filled || shared.seq(i) != before {
                    give_up(); // or torn
                    again = true;
                } else {
                    let t = transaction(api, &mut tx);
                    if t.is_null() {
                        give_up();
                        again = true;
                    } else {
                        (api.set_buffer)(t, (*s).control, (*p).buffer, -1);
                        // opaque: the alpha byte of a Wine window means nothing
                        (api.set_transparency)(t, (*s).control, OPAQUE);
                        add_entry(&mut done, Entry {
                            slot: i, previous: (*s).current, release: false, epoch: (*s).epoch, control: (*s).control,
                        });
                        (*s).current = k as i32;
                        (*s).stale = false;
                    }
                }
            } else {
                again = true; // all in flight: try again in a moment
            }
        }

        let showing = visible && (*s).current >= 0;
        if showing {
            let g = (*s).geometry;
            let fit_gen = screen::FIT_GEN.load(Ordering::Acquire);
            if !g.set || g.x != w.x || g.y != w.y || g.vw != vw || g.vh != vh || g.z != w.z
                || g.surface_w != surface_w || g.surface_h != surface_h || g.fit_gen != fit_gen
            {
                let source = Rect { left: 0, top: 0, right: vw as i32, bottom: vh as i32 };
                let target = Rect::on_surface(fit().apply(w.x, w.y, vw as f32, vh as f32), sx, sy);
                let t = transaction(api, &mut tx);
                if !t.is_null() {
                    (api.set_geometry)(t, (*s).control, &source, &target, 0);
                    (api.set_z)(t, (*s).control, w.z as i32);
                    (*s).geometry = Geometry {
                        x: w.x, y: w.y, surface_w, surface_h, vw, vh, z: w.z, set: true, fit_gen,
                    };
                }
            }
        }
        if !(*s).control.is_null() && i32::from(showing) != (*s).shown {
            let t = transaction(api, &mut tx);
            if !t.is_null() {
                (*s).shown = i32::from(showing);
                (api.set_visibility)(t, (*s).control, i8::from(showing));
            }
        }
    }

    if tx.is_null() {
        free(done.cast());
    } else {
        if !done.is_null() && (*done).n != 0 {
            (api.set_on_complete)(tx, done.cast(), on_complete);
        } else {
            free(done.cast());
        }
        (api.apply)(tx);
        (api.delete)(tx);
        screen::frame_shown(); // new content, a move, a stacking change
    }
    again
}

pub unsafe fn drop_all(api: &Api) {
    for i in 0..MAX_WINDOWS {
        retire(api, i, None);
    }
}

/// The SurfaceControl compositor loop. Returns only when it cannot work on this device: the
/// Surface is handed back and the OpenGL path takes over.
pub unsafe fn run(api: Api, shared: Shared) {
    let mut current: *mut Window = null_mut();
    let mut seen = 0;
    let (mut again, mut force) = (false, true);
    let mut outcome = Outcome::default();
    let mut last_changes = 0;
    let mut last_pass = 0;

    reset();
    loop {
        screen::take_surface(&mut seen, |next| {
            // the Surface changed or went away
            drop_all(&api);
            game::set_window(null_mut());
            if !current.is_null() {
                ANativeWindow_release(current);
            }
            current = next;
            game::set_window(current);
            force = true;
            outcome = Outcome::default();
        });

        screen::wait_for_change(if again { 2 } else { 100 });
        if current.is_null() {
            continue;
        }

        let start = Time::now(CLOCK_MONOTONIC);
        let changes = shared.changes();
        if changes == last_changes && !force && !again && start.ms() - last_pass <= 250 {
            continue;
        }
        last_changes = changes;
        last_pass = start.ms();
        force = false;

        again = pass(&api, shared, current, ANativeWindow_getWidth(current), ANativeWindow_getHeight(current),
                     &mut outcome);
        let limit = screen::FPS_LIMIT.load(Ordering::Relaxed);
        if limit > 0 {
            // frame limit: the next pass starts no sooner than one frame time after this one began
            sleep_ns(1_000_000_000 / i64::from(limit) - (Time::now(CLOCK_MONOTONIC).ns() - start.ns()));
        }
        if outcome.failed && !outcome.created_any {
            // the system refuses SurfaceControls for this Surface: use OpenGL instead
            drop_all(&api);
            game::set_window(null_mut());
            screen::give_back_surface(current);
            log(&[b"compositor: falling back to the OpenGL compositor"]);
            return;
        }
    }
}
