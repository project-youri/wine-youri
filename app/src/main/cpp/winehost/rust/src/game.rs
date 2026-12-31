//! Game pictures without a copy: a Vulkan program in any Wine process sends us its finished
//! hardware buffers over a unix socket. Each connection is a layer of its own above the Windows
//! windows and its buffer goes on screen as it is. The protocol is that of youri_present.h in
//! youri-winedroid.
use crate::hardware::*;
use crate::screen::{self, fit};
use crate::surface::{self, Control, Stats, Transaction, OPAQUE};
use crate::sys::*;
use core::ptr::null_mut;
use core::sync::atomic::{AtomicBool, Ordering};

const MAGIC: u32 = 0x5250_5259;
const FRAME: u32 = 1; // followed by one AHardwareBuffer_sendHandleToUnixSocket message
const PLAYERS: usize = 8;
const UNACKED: usize = 8;
const GAME_Z: i32 = 1 << 30;

/// The message of a game; a FRAME carries its acquire fence in SCM_RIGHTS, when it has one.
#[repr(C)]
#[derive(Clone, Copy)]
pub struct Message {
    magic: u32,
    kind: u32,
    id: u32, // frame number, we name it when we give the buffer back
    x: i32,  // the window's client area, in Wine screen pixels
    y: i32,
    w: i32,
    h: i32,
    visible: u32,
}

const NO_MESSAGE: Message = Message { magic: 0, kind: 0, id: 0, x: 0, y: 0, w: 0, h: 0, visible: 0 };

#[derive(Clone, Copy)]
struct Player {
    used: bool,
    socket: c_int,
    control: Control,
    serial: u32,             // changes whenever the layer goes away: late callbacks see that
    unacked: [u32; UNACKED], // frames the sender still waits to get back
    last: u32,               // the frame on the layer, 0 none
    bw: i32,                 // size of its buffer
    bh: i32,
    place: Message,
    next_ns: i64, // frame limit
}

const NO_PLAYER: Player = Player {
    used: false, socket: -1, control: null_mut(), serial: 0, unacked: [0; UNACKED], last: 0, bw: 0, bh: 0,
    place: NO_MESSAGE, next_ns: 0,
};

static PLAYER: Global<[Player; PLAYERS]> = Global::new([NO_PLAYER; PLAYERS]);
static LOCK: Mutex = Mutex::new(); // the players and SURFACE
static SURFACE: Global<*mut Window> = Global::new(null_mut());

/// Raw on purpose: several threads reach the players, always under LOCK (a player's own thread
/// also reads its socket, which only it changes).
unsafe fn player(i: usize) -> *mut Player {
    PLAYER.ptr().cast::<Player>().add(i)
}

/// Gives frame `id` back to the sender (once), with a release fence or -1. Takes the fence.
/// LOCK held.
unsafe fn give_back(p: *mut Player, id: u32, fence: c_int) {
    let found = if id == 0 { None } else { (*p).unacked.iter().position(|&u| u == id) };
    if let Some(i) = found {
        (*p).unacked[i] = 0;
        let ack = [MAGIC, id];
        if !send_with_fd((*p).socket, ack.as_ptr().cast(), 8, fence) {
            log(&[b"compositor: cannot give a frame back: ", errno_text()]);
        }
    }
    if fence >= 0 {
        close(fence);
    }
}

struct Pending {
    player: usize,
    serial: u32,
    previous: u32,
    control: Control,
}

unsafe extern "C" fn on_complete(context: *mut c_void, stats: Stats) {
    let d = context.cast::<Pending>();
    let Some(api) = surface::api() else { return };
    LOCK.lock();
    let p = player((*d).player);
    if (*p).used && (*p).serial == (*d).serial && (*p).control == (*d).control {
        give_back(p, (*d).previous, (api.release_fence)(stats, (*d).control));
    }
    LOCK.unlock();
    free(context);
}

/// Takes the layer off the screen and returns every frame it still holds. LOCK held.
unsafe fn drop_layer(p: *mut Player) {
    if let (Some(api), false) = (surface::api(), (*p).control.is_null()) {
        let t = (api.begin)();
        if !t.is_null() {
            (api.set_visibility)(t, (*p).control, 0);
            (api.reparent)(t, (*p).control, null_mut());
            (api.apply)(t);
            (api.delete)(t);
        }
        (api.release)((*p).control);
        (*p).control = null_mut();
        (*p).serial = (*p).serial.wrapping_add(1);
    }
    (*p).last = 0;
    for i in 0..UNACKED {
        let id = (*p).unacked[i];
        if id != 0 {
            give_back(p, id, -1);
        }
    }
}

/// The Surface the game layers belong on (null: gone). Called by the compositor thread, which
/// keeps its reference until the next call.
pub unsafe fn set_window(window: *mut Window) {
    LOCK.lock();
    for i in 0..PLAYERS {
        if (*player(i)).used {
            drop_layer(player(i));
        }
    }
    SURFACE.set(window);
    LOCK.unlock();
}

/// Where the window is on the Surface, following the fullscreen fit of the Windows windows.
/// LOCK held, SURFACE and the layer exist.
unsafe fn place_layer(api: &surface::Api, p: *mut Player, t: Transaction) {
    let g = (*p).place;
    let visible = g.visible != 0 && g.w > 0 && g.h > 0 && (*p).bw > 0 && (*p).bh > 0;
    let shared = screen::SHARED.get();
    if visible && !shared.is_none() {
        let (screen_w, screen_h) = shared.screen();
        let sx = ANativeWindow_getWidth(SURFACE.get()) as f32 / screen_w;
        let sy = ANativeWindow_getHeight(SURFACE.get()) as f32 / screen_h;
        let source = Rect { left: 0, top: 0, right: (*p).bw, bottom: (*p).bh };
        let target = Rect::on_surface(fit().apply(g.x, g.y, g.w as f32, g.h as f32), sx, sy);
        (api.set_geometry)(t, (*p).control, &source, &target, 0);
        (api.set_z)(t, (*p).control, GAME_Z);
    }
    (api.set_visibility)(t, (*p).control, i8::from(visible));
}

/// Shows one buffer. Takes the fence.
unsafe fn show_frame(api: &surface::Api, i: usize, message: &Message, buffer: Buffer, fence: c_int) {
    let p = player(i);
    let mut d = Description::NONE;
    AHardwareBuffer_describe(buffer, &mut d);

    LOCK.lock();
    (*p).place = *message;
    if let Some(free_at) = (*p).unacked.iter().position(|&u| u == 0) {
        (*p).unacked[free_at] = message.id;
    }
    let window = SURFACE.get();
    if !window.is_null() && (*p).control.is_null() {
        (*p).control = (api.create)(window, c"youri-game".as_ptr());
    }
    let pending: *mut Pending = if window.is_null() || (*p).control.is_null() {
        null_mut()
    } else {
        malloc(core::mem::size_of::<Pending>()).cast()
    };
    let t = if pending.is_null() { null_mut() } else { (api.begin)() };
    if t.is_null() {
        // no Surface (the app is in the background): nothing to show it on
        free(pending.cast());
        if fence >= 0 {
            close(fence);
        }
        give_back(p, message.id, -1);
        LOCK.unlock();
        usleep(15000);
        return;
    }
    if (*p).bw != d.width as i32 || (*p).bh != d.height as i32 {
        log(&[b"compositor: game picture ", num(d.width.into()).bytes(), b"x", num(d.height.into()).bytes()]);
    }
    (*p).bw = d.width as i32;
    (*p).bh = d.height as i32;
    (api.set_buffer)(t, (*p).control, buffer, fence);
    (api.set_transparency)(t, (*p).control, OPAQUE);
    place_layer(api, p, t);
    pending.write(Pending { player: i, serial: (*p).serial, previous: (*p).last, control: (*p).control });
    (api.set_on_complete)(t, pending.cast(), on_complete);
    (api.apply)(t);
    (api.delete)(t);
    (*p).last = message.id;
    screen::frame_shown();
    LOCK.unlock();
}

unsafe fn limit_frames(p: *mut Player) {
    let limit = screen::FPS_LIMIT.load(Ordering::Relaxed);
    if limit <= 0 {
        return;
    }
    let mut now = Time::now(CLOCK_MONOTONIC).ns();
    if (*p).next_ns > now {
        sleep_ns((*p).next_ns - now);
        now = (*p).next_ns;
    }
    (*p).next_ns = now + 1_000_000_000 / i64::from(limit);
}

/// Serves one connection until it closes.
pub unsafe fn serve(i: usize) {
    let p = player(i);
    let Some(api) = surface::api() else { return };
    loop {
        let mut message = NO_MESSAGE;
        let (n, fence) = receive_with_fd((*p).socket, (&mut message as *mut Message).cast(),
                                         core::mem::size_of::<Message>());
        if n <= 0 {
            break;
        }
        if n as usize != core::mem::size_of::<Message>() || message.magic != MAGIC {
            if fence >= 0 {
                close(fence);
            }
            break;
        }
        if message.kind == FRAME {
            let mut buffer: Buffer = null_mut();
            if AHardwareBuffer_recvHandleFromUnixSocket((*p).socket, &mut buffer) != 0 || buffer.is_null() {
                log(&[b"compositor: a game picture did not arrive"]);
                if fence >= 0 {
                    close(fence);
                }
                break;
            }
            limit_frames(p);
            show_frame(&api, i, &message, buffer, fence);
            AHardwareBuffer_release(buffer); // the transaction holds its own reference
        } else {
            if fence >= 0 {
                close(fence);
            }
            LOCK.lock();
            (*p).place = message;
            if !SURFACE.get().is_null() && !(*p).control.is_null() {
                let t = (api.begin)();
                if !t.is_null() {
                    place_layer(&api, p, t);
                    (api.apply)(t);
                    (api.delete)(t);
                }
            }
            LOCK.unlock();
        }
    }

    LOCK.lock();
    drop_layer(p);
    close((*p).socket);
    (*p).used = false;
    (*p).serial = (*p).serial.wrapping_add(1);
    LOCK.unlock();
}

extern "C" fn player_thread(arg: *mut c_void) -> *mut c_void {
    unsafe { serve(arg as usize) };
    null_mut()
}

/// A free player for this socket.
pub unsafe fn join(socket: c_int) -> Option<usize> {
    LOCK.lock();
    let found = (0..PLAYERS).find(|&i| !(*player(i)).used);
    if let Some(i) = found {
        let serial = (*player(i)).serial.wrapping_add(1);
        player(i).write(Player { used: true, socket, serial, ..NO_PLAYER });
    }
    LOCK.unlock();
    found
}

extern "C" fn listen_thread(arg: *mut c_void) -> *mut c_void {
    let server = arg as usize as c_int;
    loop {
        unsafe {
            let socket = accept4(server, null_mut(), null_mut(), SOCK_CLOEXEC);
            if socket < 0 {
                if *__errno() == EINTR || *__errno() == ECONNABORTED {
                    continue;
                }
                log(&[b"compositor: game pictures: accept: ", errno_text()]);
                return null_mut();
            }
            let joined = join(socket);
            if let Some(i) = joined {
                if spawn(player_thread, i as *mut c_void) {
                    continue;
                }
            }
            log(&[b"compositor: game pictures: no room for another one"]);
            if let Some(i) = joined {
                LOCK.lock();
                (*player(i)).used = false;
                LOCK.unlock();
            }
            close(socket);
        }
    }
}

/// Listens on the unix socket at `path`. False when this device cannot do it.
pub unsafe fn listen(path: *const c_char) -> bool {
    static STARTED: AtomicBool = AtomicBool::new(false);
    if STARTED.load(Ordering::Acquire) {
        return true;
    }
    let name = bytes(path);
    let mut address = UnixAddress { family: AF_UNIX as u16, path: [0; 108] };
    if surface::api().is_none() || name.len() >= address.path.len() {
        return false;
    }
    address.path[..name.len()].copy_from_slice(name);
    unlink(path);
    let server = socket(AF_UNIX, SOCK_SEQPACKET | SOCK_CLOEXEC, 0);
    if server < 0
        || bind(server, (&address as *const UnixAddress).cast(), core::mem::size_of::<UnixAddress>() as u32) != 0
        || crate::sys::listen(server, 4) != 0
        || !spawn(listen_thread, server as usize as *mut c_void)
    {
        log(&[b"compositor: game pictures: ", bytes(path), b": ", errno_text()]);
        if server >= 0 {
            close(server);
        }
        return false;
    }
    STARTED.store(true, Ordering::Release);
    true
}
