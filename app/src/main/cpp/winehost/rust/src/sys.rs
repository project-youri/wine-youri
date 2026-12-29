//! The C functions of bionic, liblog, libandroid and the compositors that the host uses.
use crate::text::Buf;
pub use core::ffi::{c_char, c_int, c_long, c_uint, c_void, CStr};

pub const RTLD_LOCAL: c_int = 0;
pub const RTLD_LAZY: c_int = 1;
pub const RTLD_NOW: c_int = 2;
pub const RTLD_NOLOAD: c_int = 4;
pub const RTLD_GLOBAL: c_int = 0x100;
pub const O_WRONLY: c_int = 1;
pub const O_CREAT: c_int = 0o100;
pub const O_TRUNC: c_int = 0o1000;
pub const EINTR: c_int = 4;
pub const R_OK: c_int = 4;
pub const SEEK_END: c_int = 2;

pub enum Window {} // ANativeWindow
pub enum File {}
pub enum Dir {}

pub type Env = *mut *const *const c_void; // JNIEnv*
pub type Obj = *mut c_void;

extern "C" {
    pub fn abort() -> !;
    pub fn __errno() -> *mut c_int;
    pub fn strerror(e: c_int) -> *const c_char;
    pub fn getenv(name: *const c_char) -> *const c_char;
    pub fn setenv(name: *const c_char, value: *const c_char, overwrite: c_int) -> c_int;
    pub fn unsetenv(name: *const c_char) -> c_int;
    pub fn strdup(s: *const c_char) -> *mut c_char;
    pub fn free(p: *mut c_void);
    pub fn write(fd: c_int, buf: *const c_void, len: usize) -> isize;
    pub fn send(fd: c_int, buf: *const c_void, len: usize, flags: c_int) -> isize;
    pub fn open(path: *const c_char, flags: c_int, ...) -> c_int;
    pub fn lseek(fd: c_int, at: i64, whence: c_int) -> i64;
    pub fn close(fd: c_int) -> c_int;
    pub fn access(path: *const c_char, mode: c_int) -> c_int;
    pub fn chdir(path: *const c_char) -> c_int;
    pub fn fcntl(fd: c_int, cmd: c_int, ...) -> c_int;
    pub fn socketpair(domain: c_int, kind: c_int, protocol: c_int, fds: *mut c_int) -> c_int;
    pub fn sched_setaffinity(pid: c_int, size: usize, set: *const u64) -> c_int;
    pub fn dlopen(path: *const c_char, flags: c_int) -> *mut c_void;
    pub fn dlsym(handle: *mut c_void, name: *const c_char) -> *mut c_void;
    pub fn dlerror() -> *const c_char;
    pub fn opendir(path: *const c_char) -> *mut Dir;
    pub fn readdir(dir: *mut Dir) -> *const u8; // struct dirent: the name is at byte 19
    pub fn closedir(dir: *mut Dir) -> c_int;
    pub fn fopen(path: *const c_char, mode: *const c_char) -> *mut File;
    pub fn fclose(f: *mut File) -> c_int;
    pub fn freopen(path: *const c_char, mode: *const c_char, f: *mut File) -> *mut File;
    pub fn setvbuf(f: *mut File, buf: *mut c_char, mode: c_int, size: usize) -> c_int;
    pub static stdout: *mut File;
    pub static stderr: *mut File;
    pub static environ: *const *mut c_char;
    pub fn posix_spawn(pid: *mut c_int, path: *const c_char, actions: *const *mut c_void, attr: *const c_void,
                       argv: *const *const c_char, envp: *const *mut c_char) -> c_int;
    pub fn posix_spawn_file_actions_init(actions: *mut *mut c_void) -> c_int;
    pub fn posix_spawn_file_actions_addopen(actions: *mut *mut c_void, fd: c_int, path: *const c_char,
                                            flags: c_int, mode: c_uint) -> c_int;
    pub fn posix_spawn_file_actions_adddup2(actions: *mut *mut c_void, fd: c_int, new: c_int) -> c_int;
    pub fn posix_spawn_file_actions_destroy(actions: *mut *mut c_void) -> c_int;
    pub fn waitpid(pid: c_int, status: *mut c_int, options: c_int) -> c_int;
    pub fn pthread_create(t: *mut c_long, attr: *const c_void, f: extern "C" fn(*mut c_void) -> *mut c_void,
                          arg: *mut c_void) -> c_int;
    pub fn pthread_detach(t: c_long) -> c_int;

    pub fn __android_log_write(prio: c_int, tag: *const c_char, text: *const c_char) -> c_int;
    pub fn ANativeWindow_fromSurface(env: Env, surface: Obj) -> *mut Window;
    pub fn ANativeWindow_release(w: *mut Window);
    pub fn ANativeWindow_getWidth(w: *mut Window) -> i32;
    pub fn ANativeWindow_getHeight(w: *mut Window) -> i32;

    // compositor.c, compositor.h, sc_present.h
    pub fn comp_start(w: *mut Window, width: c_int, height: c_int, env_out: *mut c_char, env_size: c_int) -> c_int;
    pub fn comp_set_window(w: *mut Window);
    pub fn comp_frames() -> c_long;
    pub fn comp_wallpaper(rgba: *const u8, w: c_int, h: c_int);
    pub fn comp_cursor() -> c_int;
    pub fn comp_kbd() -> c_int;
    pub fn sc_present_start(path: *const c_char) -> c_int;
    pub static mut fps_limit: c_int;
    pub static mut fit_mode: c_int;
    pub static fit_k: [f32; 2];
    pub static fit_o: [f32; 2];
}

/// A value kept between calls from Java. All of them come from the app's main thread.
pub struct Global<T>(core::cell::UnsafeCell<T>);
unsafe impl<T> Sync for Global<T> {}
impl<T: Copy> Global<T> {
    pub const fn new(v: T) -> Self {
        Global(core::cell::UnsafeCell::new(v))
    }
    pub fn get(&self) -> T {
        unsafe { self.0.get().read() }
    }
    pub fn set(&self, v: T) {
        unsafe { self.0.get().write(v) }
    }
    pub fn ptr(&self) -> *mut T {
        self.0.get()
    }
}

/// The bytes of a C string; empty for NULL.
pub unsafe fn bytes<'a>(s: *const c_char) -> &'a [u8] {
    if s.is_null() { b"" } else { CStr::from_ptr(s).to_bytes() }
}

pub unsafe fn errno_text<'a>() -> &'a [u8] {
    bytes(strerror(*__errno()))
}

pub unsafe fn env<'a>(name: &CStr) -> &'a [u8] {
    bytes(getenv(name.as_ptr()))
}

/// setenv() with the value made of parts.
pub unsafe fn set_env(name: &CStr, parts: &[&[u8]]) {
    let v = Buf::<2048>::of(parts);
    setenv(name.as_ptr(), v.ptr(), 1);
}

/// One line for logcat and for stderr, which is wine.log once Wine starts.
pub fn log(parts: &[&[u8]]) {
    const PREFIX: &[u8] = b"winehost: ";
    let mut line = Buf::<8192>::of(&[PREFIX]);
    for p in parts {
        line.push(p);
    }
    unsafe {
        __android_log_write(4 /* info */, c"winehost".as_ptr(), line.ptr().add(PREFIX.len()));
        line.push(b"\n");
        write(2, line.ptr().cast(), line.bytes().len());
    }
}

pub fn num(v: i64) -> Buf<24> {
    let mut b = Buf::new();
    b.push_num(v);
    b
}

pub fn hex(v: u64) -> Buf<24> {
    let mut b = Buf::new();
    b.push_hex(v);
    b
}

/// The UTF characters of a Java string, given back when dropped.
pub struct JStr {
    env: Env,
    string: Obj,
    chars: *const c_char,
}

impl JStr {
    pub unsafe fn new(env: Env, string: Obj) -> Self {
        // slots 169 and 170 of JNINativeInterface: GetStringUTFChars, ReleaseStringUTFChars
        let get: extern "C" fn(Env, Obj, *mut u8) -> *const c_char = core::mem::transmute(*(*env).add(169));
        let chars = if string.is_null() { core::ptr::null() } else { get(env, string, core::ptr::null_mut()) };
        JStr { env, string, chars }
    }
    pub fn bytes(&self) -> &[u8] {
        unsafe { bytes(self.chars) }
    }
    pub fn ptr(&self) -> *const c_char {
        if self.chars.is_null() { c"".as_ptr() } else { self.chars }
    }
}

impl Drop for JStr {
    fn drop(&mut self) {
        if !self.chars.is_null() {
            unsafe {
                let release: extern "C" fn(Env, Obj, *const c_char) = core::mem::transmute(*(*self.env).add(170));
                release(self.env, self.string, self.chars);
            }
        }
    }
}

/// The address behind a direct java.nio buffer (slot 230, GetDirectBufferAddress).
pub unsafe fn direct_buffer(env: Env, buffer: Obj) -> *const u8 {
    if buffer.is_null() {
        return core::ptr::null();
    }
    let get: extern "C" fn(Env, Obj) -> *const u8 = core::mem::transmute(*(*env).add(230));
    get(env, buffer)
}
