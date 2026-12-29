//! Starting Wine: in this process (start), and as processes of their own (exec, initPrefix).
use crate::display;
use crate::input;
use crate::sys::{self, *};
use crate::text::{self, Buf};
use core::ptr::{null, null_mut};

#[cfg(target_arch = "aarch64")]
const UNIX_DIR: &[u8] = b"/lib/wine/aarch64-unix";
#[cfg(not(target_arch = "aarch64"))]
const UNIX_DIR: &[u8] = b"/lib/wine/x86_64-unix";

static ROOT: Global<Buf<512>> = Global::new(Buf::new());
static CMD: Global<Buf<2048>> = Global::new(Buf::new());
// Wine keeps argv for as long as it runs: both live here, not on a stack
static LOADER: Global<Buf<640>> = Global::new(Buf::new());
static ARGV: Global<[*const c_char; 1028]> = Global::new([null(); 1028]);

unsafe fn root<'a>() -> &'a [u8] {
    (*ROOT.ptr()).bytes()
}

/// A file of Wine's unix side; an empty name gives the folder.
pub unsafe fn unix_file<const N: usize>(name: &[u8]) -> Buf<N> {
    let slash: &[u8] = if name.is_empty() { b"" } else { b"/" };
    Buf::of(&[root(), UNIX_DIR, slash, name])
}

/// dlopen(); a failure is logged with what is wrong with the file (missing, empty, cut short).
unsafe fn load<const N: usize>(path: &Buf<N>, flags: c_int, name: &[u8]) -> *mut c_void {
    let handle = dlopen(path.ptr(), flags);
    if !handle.is_null() {
        return handle;
    }
    let linker = bytes(dlerror());
    let colon: &[u8] = if name.is_empty() { b"" } else { b": " };
    let fd = open(path.ptr(), 0);
    if fd < 0 {
        log(&[name, colon, b"file missing (", errno_text(), b"): reinstall Winedroid"]);
        return handle;
    }
    let size = lseek(fd, 0, SEEK_END);
    close(fd);
    if size < 4096 {
        log(&[name, colon, b"file is only ", num(size).bytes(), b" bytes: damaged install, reinstall Winedroid"]);
    } else {
        let why: &[u8] = if linker.is_empty() { b"no linker message" } else { linker };
        log(&[name, colon, why, b" (", num(size).bytes(), b" bytes)"]);
    }
    handle
}

/// Processor affinity from the settings ("0,1,6"): Wine's threads and processes inherit it.
unsafe fn set_affinity() {
    let mut set = [0u64; 16]; // cpu_set_t: 1024 processors
    text::cpus(env(c"WINEHOST_CPUS"), |cpu| {
        if cpu < 1024 {
            set[cpu / 64] |= 1 << (cpu % 64);
        }
    });
    if set.iter().any(|&w| w != 0) && sched_setaffinity(0, core::mem::size_of_val(&set), set.as_ptr()) != 0 {
        log(&[b"cannot set processor affinity: ", errno_text()]);
    }
}

extern "C" fn wine_thread(_: *mut c_void) -> *mut c_void {
    unsafe {
        set_affinity();
        let ntdll = load(&unix_file::<640>(b"ntdll.so"), RTLD_NOW | RTLD_GLOBAL, b"ntdll.so");
        if ntdll.is_null() {
            return null_mut();
        }
        let main = dlsym(ntdll, c"__wine_main".as_ptr());
        if main.is_null() {
            log(&[b"no __wine_main: ", bytes(dlerror())]);
            return null_mut();
        }
        let wine_main: extern "C" fn(c_int, *const *const c_char) = core::mem::transmute(main);

        *LOADER.ptr() = Buf::of(&[root(), b"/bin/wine"]);
        let cmd = &mut *CMD.ptr();
        log(&[b"starting wine: ", (*LOADER.ptr()).bytes(), b" ", cmd.bytes()]);
        let argv = &mut *ARGV.ptr();
        argv[0] = (*LOADER.ptr()).ptr();
        let mut argc = 1;
        let base = cmd.mut_bytes().as_mut_ptr();
        // program and arguments, split on white space; double quotes keep spaces inside one argument
        text::split(cmd.mut_bytes(), text::is_space, argv.len() - 2, |at| {
            argv[argc] = base.add(at).cast();
            argc += 1;
        });
        argv[argc] = null();
        wine_main(argc as c_int, argv.as_ptr()); // does not return: Wine calls exit()
    }
    null_mut()
}

extern "C" fn reap(pid: *mut c_void) -> *mut c_void {
    let mut status = 0;
    unsafe { waitpid(pid as usize as c_int, &mut status, 0) };
    log(&[b"task finished: ", hex(status as u64).bytes()]);
    null_mut()
}

unsafe fn detached(f: extern "C" fn(*mut c_void) -> *mut c_void, arg: *mut c_void) {
    let mut thread: c_long = 0;
    if pthread_create(&mut thread, null(), f, arg) == 0 {
        pthread_detach(thread);
    }
}

/// "New Task": another program in the running session, started the way Wine starts its own children
/// (the loader with our environment, which points at the same prefix and wineserver).
#[no_mangle]
pub unsafe extern "C" fn Java_org_projectyouri_winehost_Native_exec(env: Env, _: Obj, command: Obj) -> u8 {
    if root().is_empty() {
        return 0;
    }
    let mut line = Buf::<1024>::of(&[JStr::new(env, command).bytes()]);
    let loader = Buf::<640>::of(&[root(), b"/bin/wine"]);
    let mut argv = [null::<c_char>(); 40];
    argv[0] = loader.ptr();
    argv[1] = c"start".as_ptr();
    let mut argc = 2;
    let base = line.mut_bytes().as_mut_ptr();
    text::split(line.mut_bytes(), |c| c == b' ', 36, |at| {
        argv[argc] = base.add(at).cast();
        argc += 1;
    });
    let mut pid = 0;
    let err = posix_spawn(&mut pid, loader.ptr(), null(), null(), argv.as_ptr(), environ);
    if err != 0 {
        log(&[b"cannot start task: ", bytes(strerror(err))]);
        return 0;
    }
    detached(reap, pid as usize as *mut c_void);
    1
}

/// Runs wineboot for a new prefix and waits for it. No window is shown.
#[no_mangle]
pub unsafe extern "C" fn Java_org_projectyouri_winehost_Native_initPrefix(env: Env, _: Obj, jroot: Obj,
                                                                          prefix: Obj, tmp: Obj) {
    let (r, p, t) = (JStr::new(env, jroot), JStr::new(env, prefix), JStr::new(env, tmp));
    let loader = Buf::<640>::of(&[r.bytes(), b"/bin/wine"]);
    let logf = Buf::<640>::of(&[t.bytes(), b"/wineboot.log"]);
    set_env(c"LD_LIBRARY_PATH", &[r.bytes(), UNIX_DIR]);
    set_env(c"WINESERVER", &[r.bytes(), b"/bin/wineserver"]);
    set_env(c"WINELOADER", &[loader.bytes()]);
    set_env(c"WINELOADERNOEXEC", &[b"1"]);
    set_env(c"WINEPREFIX", &[p.bytes()]);
    set_env(c"HOME", &[t.bytes()]);
    set_env(c"TMPDIR", &[t.bytes()]);
    set_env(c"WINEDEBUG", &[b"err+all,fixme-all"]);
    set_env(c"WINEDLLOVERRIDES", &[b"winemenubuilder.exe=d;wineandroid.drv=d"]);

    let argv = [loader.ptr(), c"wineboot".as_ptr(), c"-i".as_ptr(), null()];
    let mut files = null_mut();
    posix_spawn_file_actions_init(&mut files);
    posix_spawn_file_actions_addopen(&mut files, 1, logf.ptr(), O_WRONLY | O_CREAT | O_TRUNC, 0o600);
    posix_spawn_file_actions_adddup2(&mut files, 1, 2);
    let mut pid = 0;
    let err = posix_spawn(&mut pid, loader.ptr(), &files, null(), argv.as_ptr(), environ);
    posix_spawn_file_actions_destroy(&mut files);
    if err != 0 {
        log(&[b"cannot run wineboot: ", bytes(strerror(err))]);
        return;
    }
    let mut status = 0;
    while waitpid(pid, &mut status, 0) < 0 && *__errno() == EINTR {}
    log(&[b"wineboot finished: ", hex(status as u64).bytes()]);
}

/// Wine's screen is the shared framebuffer; the compositor stretches it over the Surface.
unsafe fn start_compositor(window: *mut Window, tmp: &[u8], hz: c_int, scale: c_int, screen: (c_int, c_int)) {
    // scale < 100 renders fewer pixels (faster, and the Windows UI looks bigger)
    let percent = scale.clamp(25, 100);
    let mut w = (ANativeWindow_getWidth(window) * percent / 100) & !1;
    let mut h = (ANativeWindow_getHeight(window) * percent / 100) & !1;
    if screen.0 > 0 && screen.1 > 0 {
        (w, h) = (screen.0 & !1, screen.1 & !1); // the container's screen size
    }
    (w, h) = (w.max(320), h.max(240));
    let mut fb: [c_char; 96] = [0; 96];
    if comp_start(window, w, h, fb.as_mut_ptr(), fb.len() as c_int) != 0 {
        log(&[b"compositor failed to start"]);
        return;
    }
    display::SIZE.set((w, h));
    setenv(c"WINEANDROID_FB".as_ptr(), fb.as_ptr(), 1);
    set_env(c"WINEANDROID_DISPLAY", &[num(w.into()).bytes(), b"x", num(h.into()).bytes(), b"@", num(hz.into()).bytes()]);
    // programs in other processes have no Surface of their own: they send us their pictures
    let present = Buf::<160>::of(&[tmp, b"/winehost-present"]);
    if sc_present_start(present.ptr()) == 0 {
        setenv(c"WINEANDROID_PRESENT".as_ptr(), present.ptr(), 1);
    } else {
        unsetenv(c"WINEANDROID_PRESENT".as_ptr());
    }
}

/// KEY=VALUE lines from the Settings screen: they override everything set before.
unsafe fn apply_settings(lines: *const c_char) {
    let copy = strdup(lines);
    if copy.is_null() {
        return;
    }
    let len = bytes(copy).len();
    text::settings(core::slice::from_raw_parts_mut(copy.cast::<u8>(), len + 1), |name, value| {
        setenv(name.cast(), value.cast(), 1);
    });
    free(copy.cast());
}

/// The files x86 translation needs: the loader error c0000135 only says a DLL was not found.
unsafe fn check_files(prefix: &[u8]) {
    const NEEDED: [&[u8]; 5] = [
        b"lib/wine/aarch64-windows/libarm64ecfex.dll",
        b"lib/wine/aarch64-unix/libarm64ecfex.so",
        b"lib/wine/aarch64-windows/libwow64fex.dll",
        b"lib/wine/aarch64-unix/libwow64fex.so",
        b"lib/wine/aarch64-windows/xtajit64.dll",
    ];
    let there = |path: Buf<700>| access(path.ptr(), R_OK) == 0;
    for file in NEEDED {
        let state: &[u8] = if there(Buf::of(&[root(), b"/", file])) { b": present" } else { b": MISSING" };
        log(&[file, state]);
    }
    let dll = Buf::of(&[prefix, b"/drive_c/windows/system32/libarm64ecfex.dll"]);
    let state: &[u8] = if there(dll) { b"present" } else { b"missing" };
    log(&[b"prefix system32/libarm64ecfex.dll: ", state]);
}

/// Zink (desktop OpenGL on Vulkan): Android's linker finds a library's own dependencies only when
/// they are already loaded, so Mesa's pieces next to WINE_EGL_LIBRARY are loaded first, deepest
/// dependency first. They are loaded RTLD_LOCAL: Mesa's own copies of common libraries must not
/// take over the symbols of Wine and FEX.
unsafe fn load_zink() {
    let egl = env(c"WINE_EGL_LIBRARY");
    let Some(slash) = egl.iter().rposition(|&c| c == b'/') else { return };
    let egl = Buf::<600>::of(&[egl]);
    let dir = Buf::<512>::of(&[&egl.bytes()[..slash]]);
    let flags = RTLD_NOW | RTLD_LOCAL;
    let d = opendir(dir.ptr());
    if !d.is_null() {
        loop {
            let entry = readdir(d);
            if entry.is_null() {
                break;
            }
            let name = bytes(entry.add(19).cast());
            if name.starts_with(b"libgallium") {
                load(&Buf::<600>::of(&[dir.bytes(), b"/", name]), flags, b"");
            }
        }
        closedir(d);
    }
    let gles = Buf::<600>::of(&[dir.bytes(), b"/libGLESv2_zink.so"]);
    if access(gles.ptr(), R_OK) == 0 {
        load(&gles, flags, b"");
    }
    if !load(&egl, flags, b"").is_null() {
        log(&[b"Zink loaded from ", dir.bytes()]);
    }
}

/// Loads the Android display driver into this process and hands it the Surface.
unsafe fn load_driver(window: *mut Window, hz: c_int) {
    // ntdll first, so that the driver's symbols resolve
    load(&unix_file::<640>(b"ntdll.so"), RTLD_NOW | RTLD_GLOBAL, b"ntdll.so");
    // Android's linker does not look next to the loading library: DT_NEEDED "win32u.so" of
    // wineandroid.so (and winevulkan.so, ...) is only found if it is already loaded
    load(&unix_file::<640>(b"win32u.so"), RTLD_NOW | RTLD_GLOBAL, b"win32u.so");
    // Wine dlopen()s "libfreetype.so" by soname: the same linker rule
    load(&unix_file::<640>(b"libfreetype.so"), RTLD_NOW | RTLD_GLOBAL, b"libfreetype.so");
    let driver = load(&unix_file::<640>(b"wineandroid.so"), RTLD_LAZY | RTLD_GLOBAL, b"wineandroid.so");
    if driver.is_null() {
        return;
    }
    // a NULL from dlsym() is None
    let set = core::mem::transmute::<*mut c_void, Option<extern "C" fn(*mut Window, c_int)>>(
        dlsym(driver, c"wine_android_set_surface".as_ptr()));
    display::SET_SURFACE.set(set);
    display::FRAMES.set(core::mem::transmute::<*mut c_void, Option<extern "C" fn() -> c_uint>>(
        dlsym(driver, c"wine_android_frame_count".as_ptr())));
    input::connect(driver);
    match set {
        Some(set) => set(if display::GAME.get().is_null() { window } else { display::GAME.get() }, hz),
        None => log(&[b"wine_android_set_surface not found"]),
    }
}

#[no_mangle]
pub unsafe extern "C" fn Java_org_projectyouri_winehost_Native_start(env: Env, _: Obj, surface: Obj, jroot: Obj,
                                                                     prefix: Obj, tmp: Obj, exe: Obj, hz: c_int,
                                                                     envs: Obj, scale: c_int, screen_w: c_int,
                                                                     screen_h: c_int) {
    let (r, p) = (JStr::new(env, jroot), JStr::new(env, prefix));
    let (t, e) = (JStr::new(env, tmp), JStr::new(env, exe));
    let hz = if hz > 1 { hz } else { 60 };

    *ROOT.ptr() = Buf::of(&[r.bytes()]);
    let window = ANativeWindow_fromSurface(env, surface);
    start_compositor(window, t.bytes(), hz, scale, (screen_w, screen_h));

    let cmd = &mut *CMD.ptr();
    *cmd = Buf::of(&[e.bytes()]);
    // desktop mode: explorer asks for a display mode the Android driver does not have otherwise
    let (w, h) = display::SIZE.get();
    if w != 0 {
        text::fill_auto(cmd, w, h);
    }
    // Windows programs expect to start in their own folder: many load files by relative path
    if let Some(dir) = text::working_dir(cmd.bytes()) {
        let dir = Buf::<640>::of(&[dir]);
        if chdir(dir.ptr()) == 0 {
            log(&[b"working folder ", dir.bytes()]);
        } else {
            log(&[b"cannot enter ", dir.bytes(), b": ", errno_text()]);
        }
    }

    // child processes (explorer, services, ...) are exec'd and do not inherit the dlopen()s here:
    // their linker needs the folder to resolve "libfreetype.so" by soname
    let unix_dir = unix_file::<640>(b"");
    set_env(c"LD_LIBRARY_PATH", &[unix_dir.bytes()]);
    set_env(c"WINEPREFIX", &[p.bytes()]);
    set_env(c"HOME", &[t.bytes()]);
    set_env(c"TMPDIR", &[t.bytes()]); // FEX uses a file instead of shm_open
    set_env(c"WINESERVER", &[root(), b"/bin/wineserver"]);
    set_env(c"WINELOADER", &[root(), b"/bin/wine"]);
    // without this __wine_main execv()s wine-preloader and replaces the whole app process
    set_env(c"WINELOADERNOEXEC", &[b"1"]);
    set_env(c"WINEDEBUG", &[b"err+all,fixme-all"]);
    set_env(c"WINEDLLOVERRIDES", &[b"winemenubuilder.exe=d"]);
    if !envs.is_null() {
        apply_settings(JStr::new(env, envs).ptr());
    }
    // the settings may replace LD_LIBRARY_PATH (Zink adds its folder): Wine's own must stay in it
    if let Some(path) = text::with_wine_dir::<2048>(unix_dir.bytes(), sys::env(c"LD_LIBRARY_PATH")) {
        setenv(c"LD_LIBRARY_PATH".as_ptr(), path.ptr(), 1);
    }

    let logf = Buf::<640>::of(&[t.bytes(), b"/wine.log"]);
    let f = fopen(logf.ptr(), c"w".as_ptr());
    if !f.is_null() {
        fclose(f);
    }
    freopen(logf.ptr(), c"a".as_ptr(), stdout);
    freopen(logf.ptr(), c"a".as_ptr(), stderr);
    setvbuf(stderr, null_mut(), 2 /* _IONBF */, 0);
    for (name, prefix) in [(c"WINEHOST_NOTE", &b""[..]), (c"WINEHOST_SETTINGS", b"settings:")] {
        if !getenv(name.as_ptr()).is_null() {
            log(&[prefix, sys::env(name)]);
        }
    }
    check_files(p.bytes());
    load_zink();
    load_driver(window, hz);
    ANativeWindow_release(window); // the compositor and the driver hold their own references
    detached(wine_thread, null_mut());
}
