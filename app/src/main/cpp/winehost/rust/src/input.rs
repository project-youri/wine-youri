//! Touch, mouse, keyboard and gamepad from the app to Winedroid.
//!
//! Programs run in their own processes, so input goes to the driver over a socket they all inherit.
//! A Winedroid without that channel is called directly, in this process.
use crate::sys::*;
use crate::text::Buf;

/// The driver's struct android_input_event.
#[repr(C)]
struct Packet {
    kind: i32,
    a: i32,
    b: i32,
    x: f32,
    y: f32,
}
const TOUCH: i32 = 0;
const BUTTON: i32 = 1;
const KEY: i32 = 2;
const SCROLL: i32 = 3;
const TEXT: i32 = 4;

static FD: Global<c_int> = Global::new(-1);
/// The driver's own functions, used when there is no channel (NULL: none), in the order of the
/// names in connect().
static DIRECT: Global<[*mut c_void; 5]> = Global::new([core::ptr::null_mut(); 5]);
static LAST: Global<(f32, f32)> = Global::new((0.0, 0.0)); // where the pointer last was: a button clicks there
static KEYS_LOGGED: Global<u32> = Global::new(0);
static BUTTONS_LOGGED: Global<u32> = Global::new(0);

/// Takes the input functions of wineandroid.so and, when the driver can, opens the channel.
pub unsafe fn connect(driver: *mut c_void) {
    let sym = |name: &CStr| dlsym(driver, name.as_ptr());
    DIRECT.set([
        sym(c"wine_android_input_touch"),
        sym(c"wine_android_input_button"),
        sym(c"wine_android_input_key"),
        sym(c"wine_android_input_scroll"),
        sym(c"wine_android_input_text"),
    ]);
    if sym(c"wine_android_input_channel").is_null() || !open_channel() {
        log(&[b"this Winedroid build only takes input in the app's own process: update Winedroid"]);
    }
}

unsafe fn open_channel() -> bool {
    const AF_UNIX: c_int = 1;
    const SOCK_SEQPACKET: c_int = 5;
    const F_SETFD: c_int = 2;
    const FD_CLOEXEC: c_int = 1;
    if FD.get() >= 0 {
        return true;
    }
    let mut fd = [0 as c_int; 2];
    if socketpair(AF_UNIX, SOCK_SEQPACKET, 0, fd.as_mut_ptr()) != 0 {
        log(&[b"input channel: ", errno_text()]);
        return false;
    }
    fcntl(fd[1], F_SETFD, FD_CLOEXEC); // only the read end goes to Wine's processes
    set_env(c"WINEANDROID_INPUT", &[num(fd[0].into()).bytes()]);
    FD.set(fd[1]);
    true
}

/// Sends a packet when the channel is open; false when the driver must be called instead.
unsafe fn send_packet(kind: i32, a: i32, b: i32, x: f32, y: f32) -> bool {
    const MSG_DONTWAIT: c_int = 0x40;
    const MSG_NOSIGNAL: c_int = 0x4000;
    let fd = FD.get();
    if fd < 0 {
        return false;
    }
    let p = Packet { kind, a, b, x, y };
    let sent = send(fd, (&p as *const Packet).cast(), core::mem::size_of::<Packet>(), MSG_DONTWAIT | MSG_NOSIGNAL);
    if sent < 0 && kind == BUTTON && a >= 0 {
        log(&[b"mouse button not delivered: ", errno_text()]);
    }
    true
}

/// The driver's function number `i` of DIRECT as the function type F.
unsafe fn direct<F>(i: usize) -> Option<F> {
    let p = DIRECT.get()[i];
    (!p.is_null()).then(|| core::mem::transmute_copy::<*mut c_void, F>(&p))
}

unsafe fn button(b: c_int, down: c_int, x: f32, y: f32) {
    if !send_packet(BUTTON, b, down, x, y) {
        if let Some(f) = direct::<extern "C" fn(c_int, c_int, f32, f32)>(1) {
            f(b, down, x, y);
        }
    }
}

#[no_mangle]
pub unsafe extern "C" fn Java_org_projectyouri_winehost_Native_touch(_: Env, _: Obj, action: c_int, id: c_int,
                                                                     mut x: f32, mut y: f32) {
    // the game may be drawn scaled (fullscreen fit): back to Wine's own coordinates
    let k = core::ptr::read_volatile(core::ptr::addr_of!(fit_k));
    let o = core::ptr::read_volatile(core::ptr::addr_of!(fit_o));
    if k[0] > 0.0 && k[1] > 0.0 {
        x = (x - o[0]) / k[0];
        y = (y - o[1]) / k[1];
    }
    LAST.set((x, y));
    if !send_packet(TOUCH, action, id, x, y) {
        if let Some(f) = direct::<extern "C" fn(c_int, c_int, f32, f32)>(0) {
            f(action, id, x, y);
        }
    }
}

#[no_mangle]
pub unsafe extern "C" fn Java_org_projectyouri_winehost_Native_mouseButton(_: Env, _: Obj, b: c_int, down: c_int) {
    if BUTTONS_LOGGED.get() < 20 {
        BUTTONS_LOGGED.set(BUTTONS_LOGGED.get() + 1);
        let how: &[u8] = if FD.get() >= 0 {
            b"channel"
        } else if DIRECT.get()[1].is_null() {
            b"no driver"
        } else {
            b"direct"
        };
        let state: &[u8] = if down != 0 { b" down (" } else { b" up (" };
        log(&[b"touch gave mouse button ", num(b.into()).bytes(), state, how, b")"]);
    }
    let (x, y) = LAST.get();
    button(b, down, x, y);
}

/// Moves the pointer without pressing anything (a button below zero is a plain move in the driver).
#[no_mangle]
pub unsafe extern "C" fn Java_org_projectyouri_winehost_Native_mouseMove(_: Env, _: Obj, x: f32, y: f32) {
    LAST.set((x, y));
    button(-1, 0, x, y);
}

#[no_mangle]
pub unsafe extern "C" fn Java_org_projectyouri_winehost_Native_scroll(_: Env, _: Obj, dx: f32, dy: f32) {
    if !send_packet(SCROLL, 0, 0, dx, dy) {
        if let Some(f) = direct::<extern "C" fn(f32, f32)>(3) {
            f(dx, dy);
        }
    }
}

#[no_mangle]
pub unsafe extern "C" fn Java_org_projectyouri_winehost_Native_key(_: Env, _: Obj, code: c_int, down: c_int) {
    if FD.get() >= 0 && KEYS_LOGGED.get() < 30 {
        KEYS_LOGGED.set(KEYS_LOGGED.get() + 1);
        let state: &[u8] = if down != 0 { b" down" } else { b" up" };
        log(&[b"key ", num(code.into()).bytes(), state]);
    }
    if !send_packet(KEY, code, down, 0.0, 0.0) {
        if let Some(f) = direct::<extern "C" fn(c_int, c_int)>(2) {
            f(code, down);
        }
    }
}

#[no_mangle]
pub unsafe extern "C" fn Java_org_projectyouri_winehost_Native_text(_: Env, _: Obj, codepoint: c_int) {
    if !send_packet(TEXT, codepoint, 0, 0.0, 0.0) {
        if let Some(f) = direct::<extern "C" fn(c_int)>(4) {
            f(codepoint);
        }
    }
}

// The virtual gamepad: winebus.so is loaded by Wine itself, so it is only looked up (never loaded
// here) and only once it exists.
type Connect = extern "C" fn(c_int, *const c_char);
type Disconnect = extern "C" fn(c_int);
type State = extern "C" fn(c_int, c_uint, c_int, c_int, c_int, c_int, c_int, c_int);

#[derive(Clone, Copy)]
struct Bus {
    connect: Option<Connect>,
    disconnect: Option<Disconnect>,
    state: Option<State>,
    connected: bool,
}
static BUS: Global<Bus> = Global::new(Bus { connect: None, disconnect: None, state: None, connected: false });

unsafe fn bus_resolve() -> bool {
    let mut bus = BUS.get();
    if bus.state.is_some() {
        return true;
    }
    let path: Buf<1024> = crate::wine::unix_file(b"winebus.so");
    let h = dlopen(path.ptr(), RTLD_NOW | RTLD_NOLOAD);
    if h.is_null() {
        return false;
    }
    // a NULL from dlsym() is None
    bus.connect = core::mem::transmute::<*mut c_void, Option<Connect>>(dlsym(h, c"wine_android_gamepad_connect".as_ptr()));
    bus.disconnect = core::mem::transmute::<*mut c_void, Option<Disconnect>>(dlsym(h, c"wine_android_gamepad_disconnect".as_ptr()));
    bus.state = core::mem::transmute::<*mut c_void, Option<State>>(dlsym(h, c"wine_android_gamepad_state".as_ptr()));
    BUS.set(bus);
    bus.state.is_some()
}

#[no_mangle]
pub unsafe extern "C" fn Java_org_projectyouri_winehost_Native_padState(_: Env, _: Obj, buttons: c_int, lx: c_int,
                                                                        ly: c_int, rx: c_int, ry: c_int,
                                                                        lt: c_int, rt: c_int) {
    if !BUS.get().connected {
        if !bus_resolve() {
            return;
        }
        let mut bus = BUS.get();
        if let Some(f) = bus.connect {
            f(0, c"Youri Gamepad".as_ptr());
        }
        bus.connected = true;
        BUS.set(bus);
    }
    if let Some(f) = BUS.get().state {
        f(0, buttons as c_uint, lx, ly, rx, ry, lt, rt);
    }
}

#[no_mangle]
pub unsafe extern "C" fn Java_org_projectyouri_winehost_Native_padOff(_: Env, _: Obj) {
    let mut bus = BUS.get();
    if bus.connected {
        if let Some(f) = bus.disconnect {
            f(0);
        }
    }
    bus.connected = false;
    BUS.set(bus);
}
