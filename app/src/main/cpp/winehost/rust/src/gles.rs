//! OpenGL ES compositor, used when SurfaceControl is not available: draws every Wine window as a
//! textured quad, back to front, on the Surface.
use crate::fb::{self, Shared, MAX_WINDOWS};
use crate::screen::{self, fit};
use crate::sys::*;
use core::ptr::{null, null_mut};
use core::sync::atomic::Ordering;

type Display = *mut c_void;
type Context = *mut c_void;
type Surface = *mut c_void;
type Config = *mut c_void;

extern "C" {
    fn eglGetDisplay(native: *mut c_void) -> Display;
    fn eglInitialize(d: Display, major: *mut i32, minor: *mut i32) -> u32;
    fn eglChooseConfig(d: Display, attribs: *const i32, configs: *mut Config, size: i32, n: *mut i32) -> u32;
    fn eglCreateContext(d: Display, c: Config, share: Context, attribs: *const i32) -> Context;
    fn eglMakeCurrent(d: Display, draw: Surface, read: Surface, c: Context) -> u32;
    fn eglDestroySurface(d: Display, s: Surface) -> u32;
    fn eglGetConfigAttrib(d: Display, c: Config, attribute: i32, value: *mut i32) -> u32;
    fn eglCreateWindowSurface(d: Display, c: Config, w: *mut Window, attribs: *const i32) -> Surface;
    fn eglGetError() -> i32;
    fn eglSwapInterval(d: Display, interval: i32) -> u32;
    fn eglQuerySurface(d: Display, s: Surface, attribute: i32, value: *mut i32) -> u32;
    fn eglSwapBuffers(d: Display, s: Surface) -> u32;
}

extern "C" {
    fn glCreateShader(kind: u32) -> u32;
    fn glShaderSource(shader: u32, n: i32, source: *const *const c_char, len: *const i32);
    fn glCompileShader(shader: u32);
    fn glCreateProgram() -> u32;
    fn glAttachShader(program: u32, shader: u32);
    fn glBindAttribLocation(program: u32, index: u32, name: *const c_char);
    fn glLinkProgram(program: u32);
    fn glGetUniformLocation(program: u32, name: *const c_char) -> i32;
    fn glViewport(x: i32, y: i32, w: i32, h: i32);
    fn glClearColor(r: f32, g: f32, b: f32, a: f32);
    fn glClear(mask: u32);
    fn glGenTextures(n: i32, textures: *mut u32);
    fn glDeleteTextures(n: i32, textures: *const u32);
    fn glBindTexture(target: u32, texture: u32);
    fn glTexParameteri(target: u32, name: u32, value: i32);
    fn glTexImage2D(target: u32, level: i32, internal: i32, w: i32, h: i32, border: i32, format: u32, kind: u32,
                    pixels: *const c_void);
    fn glTexSubImage2D(target: u32, level: i32, x: i32, y: i32, w: i32, h: i32, format: u32, kind: u32,
                       pixels: *const c_void);
    fn glUseProgram(program: u32);
    fn glUniform4f(location: i32, a: f32, b: f32, c: f32, d: f32);
    fn glUniform2f(location: i32, a: f32, b: f32);
    fn glDrawArrays(mode: u32, first: i32, count: i32);
    fn glEnableVertexAttribArray(index: u32);
    fn glVertexAttribPointer(index: u32, size: i32, kind: u32, normalized: u8, stride: i32, at: *const c_void);
}

const EGL_ALPHA_SIZE: i32 = 0x3021;
const EGL_BLUE_SIZE: i32 = 0x3022;
const EGL_GREEN_SIZE: i32 = 0x3023;
const EGL_RED_SIZE: i32 = 0x3024;
const EGL_NATIVE_VISUAL_ID: i32 = 0x302e;
const EGL_NONE: i32 = 0x3038;
const EGL_SURFACE_TYPE: i32 = 0x3033;
const EGL_RENDERABLE_TYPE: i32 = 0x3040;
const EGL_HEIGHT: i32 = 0x3056;
const EGL_WIDTH: i32 = 0x3057;
const EGL_CONTEXT_CLIENT_VERSION: i32 = 0x3098;
const EGL_WINDOW_BIT: i32 = 0x4;
const EGL_OPENGL_ES2_BIT: i32 = 0x4;

const GL_TRIANGLE_STRIP: u32 = 0x5;
const GL_TEXTURE_2D: u32 = 0x0de1;
const GL_UNSIGNED_BYTE: u32 = 0x1401;
const GL_FLOAT: u32 = 0x1406;
const GL_RGBA: u32 = 0x1908;
const GL_NEAREST: i32 = 0x2600;
const GL_LINEAR: i32 = 0x2601;
const GL_TEXTURE_MAG_FILTER: u32 = 0x2800;
const GL_TEXTURE_MIN_FILTER: u32 = 0x2801;
const GL_TEXTURE_WRAP_S: u32 = 0x2802;
const GL_TEXTURE_WRAP_T: u32 = 0x2803;
const GL_COLOR_BUFFER_BIT: u32 = 0x4000;
const GL_CLAMP_TO_EDGE: i32 = 0x812f;
const GL_FRAGMENT_SHADER: u32 = 0x8b30;
const GL_VERTEX_SHADER: u32 = 0x8b31;

const VERTEX: &CStr = c"attribute vec2 pos; uniform vec4 r; uniform vec2 sc; varying vec2 t;\
void main() { gl_Position = vec4(mix(r.x, r.z, pos.x), mix(r.y, r.w, pos.y), 0.0, 1.0); t = pos * sc; }";
// the windows are BGRA in memory
const FRAGMENT: &CStr = c"precision mediump float; varying vec2 t; uniform sampler2D s;\
void main() { gl_FragColor = vec4(texture2D(s, t).bgr, 1.0); }";

unsafe fn compile(kind: u32, source: &CStr) -> u32 {
    let s = glCreateShader(kind);
    glShaderSource(s, 1, &source.as_ptr(), null());
    glCompileShader(s);
    s
}

#[derive(Clone, Copy)]
struct Texture {
    name: u32, // 0 none
    gen: u32,
    w: u32,
    h: u32,
}

const NO_TEXTURE: Texture = Texture { name: 0, gen: 0, w: 0, h: 0 };

/// Everything the drawing keeps from one pass to the next.
pub struct Scene {
    program: u32,
    rect: i32,
    scale: i32,
    textures: [Texture; MAX_WINDOWS],
    paper: u32,
    paper_gen: i32,
    paper_on: bool,
}

impl Scene {
    pub const NEW: Scene = Scene {
        program: 0, rect: 0, scale: 0, textures: [NO_TEXTURE; MAX_WINDOWS], paper: 0, paper_gen: 0, paper_on: false,
    };

    /// Builds the program; needs a current context.
    pub unsafe fn make_program(&mut self) {
        let p = glCreateProgram();
        glAttachShader(p, compile(GL_VERTEX_SHADER, VERTEX));
        glAttachShader(p, compile(GL_FRAGMENT_SHADER, FRAGMENT));
        glBindAttribLocation(p, 0, c"pos".as_ptr());
        glLinkProgram(p);
        self.rect = glGetUniformLocation(p, c"r".as_ptr());
        self.scale = glGetUniformLocation(p, c"sc".as_ptr());
        self.program = p;
    }

    unsafe fn new_texture(name: &mut u32, filter: i32) {
        if *name == 0 {
            glGenTextures(1, name);
        }
        glBindTexture(GL_TEXTURE_2D, *name);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    }

    /// Draws every visible window, back to front, on a `vw` x `vh` surface. True when another
    /// pass is needed.
    pub unsafe fn draw(&mut self, shared: Shared, vw: i32, vh: i32) -> bool {
        let mut snap = [fb::Window::NONE; MAX_WINDOWS];
        let mut order = [0usize; MAX_WINDOWS];
        let (mut n, mut again) = (0, false);

        shared.take(&mut snap);
        screen::update_fit(shared.screen(), &snap);

        glViewport(0, 0, vw, vh);
        glClearColor(0.0, 0.0, 0.0, 1.0);
        glClear(GL_COLOR_BUFFER_BIT);

        for (i, w) in snap.iter_mut().enumerate() {
            let t = &mut self.textures[i];
            if !w.has_buffer() {
                if t.name != 0 {
                    glDeleteTextures(1, &t.name);
                    *t = NO_TEXTURE;
                }
                continue;
            }
            if t.name == 0 || t.gen != w.gen || t.w != w.w || t.h != w.h {
                Self::new_texture(&mut t.name, GL_NEAREST);
                glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA as i32, w.w as i32, w.h as i32, 0, GL_RGBA, GL_UNSIGNED_BYTE,
                             null());
                (t.gen, t.w, t.h) = (w.gen, w.w, w.h);
                (w.dy0, w.dy1) = (0, w.h as i32); // new buffer: everything
            }
            if w.dy1 > w.dy0 {
                let (y0, y1) = (w.dy0.max(0), w.dy1.min(w.h as i32));
                let before = shared.seq(i);
                if y1 > y0 {
                    if before & 1 != 0 {
                        shared.redirty(i, y0, y1); // a writer is in the middle of it
                        again = true;
                    } else {
                        glBindTexture(GL_TEXTURE_2D, t.name);
                        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, y0, w.w as i32, y1 - y0, GL_RGBA, GL_UNSIGNED_BYTE,
                                        shared.pixels(w).add(y0 as usize * w.w as usize * 4).cast());
                        if shared.seq(i) != before {
                            shared.redirty(i, y0, y1); // torn: upload it again
                            again = true;
                        }
                    }
                }
            }
            if w.state == fb::WIN_VISIBLE && w.vw != 0 && w.vh != 0 {
                order[n] = i;
                n += 1;
            }
        }

        for i in 1..n {
            // insertion sort by z, back to front
            let k = order[i];
            let mut j = i;
            while j > 0 && snap[order[j - 1]].z > snap[k].z {
                order[j] = order[j - 1];
                j -= 1;
            }
            order[j] = k;
        }

        screen::with_wallpaper(|wp| {
            let generation = screen::WALLPAPER_GEN.load(Ordering::Acquire);
            if self.paper_gen != generation || (!wp.pixels.is_null() && self.paper == 0) {
                self.paper_gen = generation;
                self.paper_on = !wp.pixels.is_null();
                if self.paper_on {
                    Self::new_texture(&mut self.paper, GL_LINEAR);
                    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA as i32, wp.w, wp.h, 0, GL_RGBA, GL_UNSIGNED_BYTE,
                                 wp.pixels.cast());
                }
            }
        });

        glUseProgram(self.program);
        let (sw, sh) = shared.screen();
        let fit = fit();
        for &i in &order[..n] {
            let w = &snap[i];
            glBindTexture(GL_TEXTURE_2D, self.textures[i].name);
            let (cw, ch) = w.visible_size(); // only the window, not the padding
            let (x0, y0, x1, y1) = fit.apply(w.x, w.y, cw as f32, ch as f32);
            glUniform4f(self.rect, x0 / sw * 2.0 - 1.0, 1.0 - y0 / sh * 2.0, x1 / sw * 2.0 - 1.0,
                        1.0 - y1 / sh * 2.0);
            glUniform2f(self.scale, cw as f32 / w.w as f32, ch as f32 / w.h as f32);
            if w.z == 0 && self.paper_on {
                glBindTexture(GL_TEXTURE_2D, self.paper);
                glUniform2f(self.scale, 1.0, 1.0);
            }
            glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
        }
        again
    }
}

static SCENE: Global<Scene> = Global::new(Scene::NEW);
static QUAD: [f32; 8] = [0.0, 0.0, 1.0, 0.0, 0.0, 1.0, 1.0, 1.0];

/// The OpenGL compositor loop; returns only when EGL cannot be set up.
pub unsafe fn run(shared: Shared) {
    let config_wanted: [i32; 13] = [
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL_SURFACE_TYPE, EGL_WINDOW_BIT, EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8,
        EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8, EGL_NONE,
    ];
    let context_wanted: [i32; 3] = [EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE];
    let display = eglGetDisplay(null_mut());
    let mut surface: Surface = null_mut();
    let mut config: Config = null_mut();
    let (mut count, mut major, mut minor) = (0, 0, 0);
    let mut current: *mut Window = null_mut();
    let mut seen = 0;
    let (mut ready, mut force, mut again) = (false, false, false);
    let mut last_changes = 0;
    let mut last_present = 0;

    log(&[b"compositor: OpenGL compositor"]);
    if eglInitialize(display, &mut major, &mut minor) == 0 {
        log(&[b"compositor: eglInitialize failed"]);
        return;
    }
    if eglChooseConfig(display, config_wanted.as_ptr(), &mut config, 1, &mut count) == 0 || count == 0 {
        log(&[b"compositor: no EGL config"]);
        return;
    }
    let context = eglCreateContext(display, config, null_mut(), context_wanted.as_ptr());
    if context.is_null() {
        log(&[b"compositor: no EGL context"]);
        return;
    }
    let scene = &mut *SCENE.ptr();

    loop {
        screen::take_surface(&mut seen, |next| {
            // the Surface changed or went away
            if !surface.is_null() {
                eglMakeCurrent(display, null_mut(), null_mut(), null_mut());
                eglDestroySurface(display, surface);
                surface = null_mut();
            }
            if !current.is_null() {
                ANativeWindow_release(current);
            }
            current = next;
            if current.is_null() {
                return;
            }
            let mut format = 0;
            eglGetConfigAttrib(display, config, EGL_NATIVE_VISUAL_ID, &mut format);
            ANativeWindow_setBuffersGeometry(current, 0, 0, format);
            surface = eglCreateWindowSurface(display, config, current, null());
            if surface.is_null() {
                log(&[b"compositor: eglCreateWindowSurface failed: ", hex(eglGetError() as u64).bytes()]);
            } else if eglMakeCurrent(display, surface, surface, context) != 0 {
                eglSwapInterval(display, 0); // no cap: Wine may draw faster than the screen refreshes
                if !ready {
                    scene.make_program();
                    glEnableVertexAttribArray(0);
                    glVertexAttribPointer(0, 2, GL_FLOAT, 0, 0, QUAD.as_ptr().cast());
                    ready = true;
                }
                force = true;
            }
        });

        screen::wait_for_change(if again { 0 } else { 50 });
        if surface.is_null() || !ready {
            continue;
        }

        let ms = Time::now(CLOCK_MONOTONIC).ms();
        let changes = shared.changes();
        // even when nothing changed, show the picture again a few times a second: no frame stays stale
        if changes == last_changes && !force && !again && ms - last_present <= 250 {
            continue;
        }
        last_changes = changes;
        last_present = ms;
        force = false;

        let (mut w, mut h) = (0, 0);
        eglQuerySurface(display, surface, EGL_WIDTH, &mut w);
        eglQuerySurface(display, surface, EGL_HEIGHT, &mut h);
        again = scene.draw(shared, w, h);
        if eglSwapBuffers(display, surface) != 0 {
            screen::frame_shown();
        } else {
            log(&[b"compositor: eglSwapBuffers failed: ", hex(eglGetError() as u64).bytes()]);
        }
    }
}
