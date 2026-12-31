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
pub const PROT_READ: c_int = 1;
pub const PROT_WRITE: c_int = 2;
pub const MAP_SHARED: c_int = 1;
pub const MAP_PRIVATE: c_int = 2;
pub const MAP_FAILED: *mut c_void = usize::MAX as *mut c_void;
pub const POLLIN: i16 = 1;
pub const F_SETFD: c_int = 2;
pub const EFD_NONBLOCK: c_int = 0o4000;
pub const CLOCK_REALTIME: c_int = 0;
pub const CLOCK_MONOTONIC: c_int = 1;
pub const AF_UNIX: c_int = 1;
pub const SOCK_SEQPACKET: c_int = 5;
pub const SOCK_CLOEXEC: c_int = 0o2000000;
pub const ECONNABORTED: c_int = 103;
const SOL_SOCKET: c_int = 1;
const SCM_RIGHTS: c_int = 1;
const MSG_DONTWAIT: c_int = 0x40;
const MSG_NOSIGNAL: c_int = 0x4000;
const MSG_CMSG_CLOEXEC: c_int = 0x4000_0000;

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

    pub fn ANativeWindow_acquire(w: *mut Window);
    pub fn ANativeWindow_setBuffersGeometry(w: *mut Window, width: i32, height: i32, format: i32) -> i32;
    pub fn ASharedMemory_create(name: *const c_char, size: usize) -> c_int;

    pub fn malloc(size: usize) -> *mut c_void;
    pub fn calloc(n: usize, size: usize) -> *mut c_void;
    pub fn mmap(at: *mut c_void, len: usize, prot: c_int, flags: c_int, fd: c_int, offset: i64) -> *mut c_void;
    pub fn munmap(at: *mut c_void, len: usize) -> c_int;
    pub fn read(fd: c_int, buf: *mut c_void, len: usize) -> isize;
    pub fn poll(fds: *mut PollFd, n: usize, timeout_ms: c_int) -> c_int;
    pub fn eventfd(initial: c_uint, flags: c_int) -> c_int;
    pub fn usleep(us: u32) -> c_int;
    pub fn unlink(path: *const c_char) -> c_int;
    pub fn socket(domain: c_int, kind: c_int, protocol: c_int) -> c_int;
    pub fn bind(fd: c_int, address: *const c_void, len: u32) -> c_int;
    pub fn listen(fd: c_int, backlog: c_int) -> c_int;
    pub fn accept4(fd: c_int, address: *mut c_void, len: *mut u32, flags: c_int) -> c_int;
    fn sendmsg(fd: c_int, message: *const MessageHeader, flags: c_int) -> isize;
    fn recvmsg(fd: c_int, message: *mut MessageHeader, flags: c_int) -> isize;
    fn nanosleep(wanted: *const Time, left: *mut Time) -> c_int;
    fn clock_gettime(clock: c_int, out: *mut Time) -> c_int;
    fn pthread_mutex_lock(m: *mut c_void) -> c_int;
    fn pthread_mutex_unlock(m: *mut c_void) -> c_int;
    fn pthread_cond_broadcast(c: *mut c_void) -> c_int;
    fn pthread_cond_timedwait(c: *mut c_void, m: *mut c_void, until: *const Time) -> c_int;
    fn pthread_once(once: *mut c_int, f: extern "C" fn()) -> c_int;
}

/// A value kept between calls from Java. All of them come from the app's main thread.
pub struct Global<T>(core::cell::UnsafeCell<T>);
unsafe impl<T> Sync for Global<T> {}
impl<T> Global<T> {
    pub const fn new(v: T) -> Self {
        Global(core::cell::UnsafeCell::new(v))
    }
    pub fn ptr(&self) -> *mut T {
        self.0.get()
    }
}
impl<T: Copy> Global<T> {
    pub fn get(&self) -> T {
        unsafe { self.0.get().read() }
    }
    pub fn set(&self, v: T) {
        unsafe { self.0.get().write(v) }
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

#[repr(C)]
pub struct PollFd {
    pub fd: c_int,
    pub events: i16,
    pub revents: i16,
}

#[repr(C)]
pub struct UnixAddress {
    pub family: u16,
    pub path: [u8; 108],
}

/// struct timespec.
#[repr(C)]
#[derive(Clone, Copy)]
pub struct Time {
    pub sec: i64,
    pub nsec: i64,
}

impl Time {
    pub fn now(clock: c_int) -> Time {
        let mut t = Time { sec: 0, nsec: 0 };
        unsafe { clock_gettime(clock, &mut t) };
        t
    }
    pub fn ms(self) -> i64 {
        self.sec * 1000 + self.nsec / 1_000_000
    }
    pub fn ns(self) -> i64 {
        self.sec * 1_000_000_000 + self.nsec
    }
}

/// Sleeps; nothing for zero or less.
pub fn sleep_ns(ns: i64) {
    if ns > 0 {
        let t = Time { sec: ns / 1_000_000_000, nsec: ns % 1_000_000_000 };
        unsafe { nanosleep(&t, core::ptr::null_mut()) };
    }
}

/// A pthread mutex: all zeros is bionic's (and glibc's) initial state.
#[repr(C, align(8))]
pub struct Mutex(core::cell::UnsafeCell<[u32; 10]>);
unsafe impl Sync for Mutex {}
impl Mutex {
    pub const fn new() -> Self {
        Mutex(core::cell::UnsafeCell::new([0; 10]))
    }
    pub fn lock(&self) {
        unsafe { pthread_mutex_lock(self.0.get().cast()) };
    }
    pub fn unlock(&self) {
        unsafe { pthread_mutex_unlock(self.0.get().cast()) };
    }
}

/// A pthread condition variable, zeros as above.
#[repr(C, align(8))]
pub struct Cond(core::cell::UnsafeCell<[u32; 12]>);
unsafe impl Sync for Cond {}
impl Cond {
    pub const fn new() -> Self {
        Cond(core::cell::UnsafeCell::new([0; 12]))
    }
    pub fn wake_all(&self) {
        unsafe { pthread_cond_broadcast(self.0.get().cast()) };
    }
    /// False once `until` (CLOCK_REALTIME) passed.
    pub fn wait_until(&self, held: &Mutex, until: &Time) -> bool {
        unsafe { pthread_cond_timedwait(self.0.get().cast(), held.0.get().cast(), until) == 0 }
    }
}

pub struct Once(core::cell::UnsafeCell<c_int>);
unsafe impl Sync for Once {}
impl Once {
    pub const fn new() -> Self {
        Once(core::cell::UnsafeCell::new(0))
    }
    pub fn run(&self, f: extern "C" fn()) {
        unsafe { pthread_once(self.0.get(), f) };
    }
}

/// A detached thread.
pub fn spawn(f: extern "C" fn(*mut c_void) -> *mut c_void, arg: *mut c_void) -> bool {
    let mut thread: c_long = 0;
    unsafe {
        if pthread_create(&mut thread, core::ptr::null(), f, arg) != 0 {
            return false;
        }
        pthread_detach(thread);
    }
    true
}

/// struct msghdr of 64-bit Linux.
#[repr(C)]
struct MessageHeader {
    name: *mut c_void,
    name_len: u32,
    iov: *mut IoVec,
    iov_len: usize,
    control: *mut c_void,
    control_len: usize,
    flags: c_int,
}

#[repr(C)]
struct IoVec {
    base: *mut c_void,
    len: usize,
}

/// The ancillary data for one descriptor: struct cmsghdr and the descriptor.
#[repr(C, align(8))]
struct Rights {
    len: usize,
    level: c_int,
    kind: c_int,
    fd: c_int,
    pad: c_int,
}

/// Sends a packet, with a descriptor when `fd` >= 0; never waits.
pub unsafe fn send_with_fd(socket: c_int, data: *const u8, len: usize, fd: c_int) -> bool {
    let mut iov = IoVec { base: data as *mut c_void, len };
    let mut rights = Rights { len: 20, level: SOL_SOCKET, kind: SCM_RIGHTS, fd, pad: 0 };
    let mut header: MessageHeader = core::mem::zeroed();
    header.iov = &mut iov;
    header.iov_len = 1;
    if fd >= 0 {
        header.control = (&mut rights as *mut Rights).cast();
        header.control_len = core::mem::size_of::<Rights>();
    }
    sendmsg(socket, &header, MSG_NOSIGNAL | MSG_DONTWAIT) >= 0
}

/// Receives a packet: (length, or 0 and less at the end; the descriptor that came with it, or -1).
pub unsafe fn receive_with_fd(socket: c_int, data: *mut u8, len: usize) -> (isize, c_int) {
    let mut iov = IoVec { base: data.cast(), len };
    let mut rights = Rights { len: 0, level: 0, kind: 0, fd: -1, pad: -1 };
    loop {
        let mut header: MessageHeader = core::mem::zeroed();
        header.iov = &mut iov;
        header.iov_len = 1;
        header.control = (&mut rights as *mut Rights).cast();
        header.control_len = core::mem::size_of::<Rights>();
        let n = recvmsg(socket, &mut header, MSG_CMSG_CLOEXEC);
        if n < 0 && *__errno() == EINTR {
            continue;
        }
        let came = n >= 0 && header.control_len >= 20 && rights.level == SOL_SOCKET && rights.kind == SCM_RIGHTS;
        return (n, if came { rights.fd } else { -1 });
    }
}
