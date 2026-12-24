/* OpenGL ES compositor (fallback when SurfaceControl is not available): draws every Wine window as a textured quad, back to front, on the Surface with OpenGL ES.
 * The Wine processes only write pixels into their own window buffers in the shared memory. */
#include <EGL/egl.h>
#include <GLES2/gl2.h>
#include <android/log.h>
#include <android/native_window.h>
#include <android/sharedmem.h>
#include <fcntl.h>
#include <poll.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/eventfd.h>
#include <sys/mman.h>
#include <time.h>
#include <unistd.h>

#include "compositor.h"
#include "compositor_priv.h"

#define CLOG(...) __android_log_print(ANDROID_LOG_INFO, "compositor", __VA_ARGS__)

struct youri_fb_header *fb;
uint8_t *arena;
int event_fd = -1;

pthread_mutex_t mu = PTHREAD_MUTEX_INITIALIZER;
volatile int fps_limit;
volatile int fit_mode = 1, fit_gen;
volatile float fit_k[2] = { 1, 1 }, fit_o[2] = { 0, 0 };

void fit_update(const struct youri_window *snap)
{
    float W = fb->width ? fb->width : 1, H = fb->height ? fb->height : 1;
    float kx = 1, ky = 1, ox = 0, oy = 0;
    const struct youri_window *best = NULL;
    int i;

    if (fit_mode)
    {
        for (i = 0; i < YOURI_MAX_WINDOWS; i++)
        {
            const struct youri_window *w = &snap[i];
            uint32_t vw = w->vw < w->w ? w->vw : w->w, vh = w->vh < w->h ? w->vh : w->h;
            if (w->state != YOURI_WIN_VISIBLE || !vw || !vh) continue;
            if (!best || (uint64_t)vw * vh > (uint64_t)(best->vw < best->w ? best->vw : best->w) * (best->vh < best->h ? best->vh : best->h)) best = w;
        }
        if (best)
        {
            float vw = best->vw < best->w ? best->vw : best->w, vh = best->vh < best->h ? best->vh : best->h;
            /* a game window: big enough to be one, not the whole screen already */
            if (vw >= 320 && vh >= 200 && vw * vh >= 0.30f * W * H && (vw < W - 1 || vh < H - 1))
            {
                float tw, th;
                if (fit_mode == 2) { kx = W / vw; ky = H / vh; }
                else { kx = ky = W / vw < H / vh ? W / vw : H / vh; }
                tw = vw * kx; th = vh * ky;
                ox = (W - tw) / 2 - best->x * kx;
                oy = (H - th) / 2 - best->y * ky;
            }
        }
    }
    if (kx != fit_k[0] || ky != fit_k[1] || ox != fit_o[0] || oy != fit_o[1])
    {
        fit_k[0] = kx; fit_k[1] = ky; fit_o[0] = ox; fit_o[1] = oy;
        fit_gen++;
    }
}
pthread_cond_t acked = PTHREAD_COND_INITIALIZER;
ANativeWindow *next_window;   /* set by comp_set_window, one reference owned by us */
int window_gen, acked_gen;
volatile long frames;

void lock_fb(void) { while (__atomic_exchange_n(&fb->lock, 1, __ATOMIC_ACQUIRE)) usleep(50); }
void unlock_fb(void) { __atomic_store_n(&fb->lock, 0, __ATOMIC_RELEASE); }

static GLuint compile(GLenum type, const char *src)
{
    GLuint s = glCreateShader(type);
    glShaderSource(s, 1, &src, NULL);
    glCompileShader(s);
    return s;
}

static GLint rect_loc, scale_loc;

static GLuint make_program(void)
{
    GLuint p = glCreateProgram();
    glAttachShader(p, compile(GL_VERTEX_SHADER,
        "attribute vec2 pos; uniform vec4 r; uniform vec2 sc; varying vec2 t;"
        "void main() { gl_Position = vec4(mix(r.x, r.z, pos.x), mix(r.y, r.w, pos.y), 0.0, 1.0); t = pos * sc; }"));
    glAttachShader(p, compile(GL_FRAGMENT_SHADER,   /* the windows are BGRA in memory */
        "precision mediump float; varying vec2 t; uniform sampler2D s;"
        "void main() { gl_FragColor = vec4(texture2D(s, t).bgr, 1.0); }"));
    glBindAttribLocation(p, 0, "pos");
    glLinkProgram(p);
    rect_loc = glGetUniformLocation(p, "r");
    scale_loc = glGetUniformLocation(p, "sc");
    return p;
}

struct tex_slot { GLuint tex; uint32_t gen, w, h; };

pthread_mutex_t wp_mu = PTHREAD_MUTEX_INITIALIZER;
uint8_t *wp_pix;
int wp_w, wp_h;
volatile int wp_gen;

void comp_wallpaper(const uint8_t *rgba, int w, int h)
{
    uint64_t one = 1;
    size_t i, n = rgba && w > 0 && h > 0 ? (size_t)w * h : 0;

    pthread_mutex_lock(&wp_mu);
    if (!n) { free(wp_pix); wp_pix = NULL; wp_w = wp_h = 0; }
    else
    {
        if (w != wp_w || h != wp_h)
        {
            free(wp_pix);
            wp_pix = malloc(n * 4);
            wp_w = wp_pix ? w : 0; wp_h = wp_pix ? h : 0;
        }
        for (i = 0; wp_pix && i < n; i++)
        {
            wp_pix[i * 4] = rgba[i * 4 + 2];
            wp_pix[i * 4 + 1] = rgba[i * 4 + 1];
            wp_pix[i * 4 + 2] = rgba[i * 4];
            wp_pix[i * 4 + 3] = 255;
        }
    }
    wp_gen++;
    pthread_mutex_unlock(&wp_mu);
    if (!fb) return;
    __atomic_add_fetch(&fb->changes, 1, __ATOMIC_RELEASE);
    if (write(event_fd, &one, sizeof(one)) < 0) { /* the next timed pass draws it */ }
}

/* A window changed while we looked: ask for its rows again. */
static void redirty(int i, int y0, int y1)
{
    struct youri_window *w = &fb->win[i];
    lock_fb();
    if (w->dy1 <= w->dy0) { w->dy0 = y0; w->dy1 = y1; }
    else { if (y0 < w->dy0) w->dy0 = y0; if (y1 > w->dy1) w->dy1 = y1; }
    unlock_fb();
}

/* Draws every visible window, back to front. Returns 1 when another pass is needed. */
static int draw_scene(struct tex_slot *ts, GLuint prog, int vw, int vh)
{
    struct youri_window snap[YOURI_MAX_WINDOWS];
    int order[YOURI_MAX_WINDOWS], n = 0, i, j, again = 0;

    lock_fb();
    for (i = 0; i < YOURI_MAX_WINDOWS; i++)
    {
        snap[i] = fb->win[i];
        fb->win[i].dy0 = fb->win[i].dy1 = 0;
    }
    unlock_fb();
    fit_update(snap);

    glViewport(0, 0, vw, vh);
    glClearColor(0, 0, 0, 1);
    glClear(GL_COLOR_BUFFER_BIT);

    for (i = 0; i < YOURI_MAX_WINDOWS; i++)
    {
        struct youri_window *w = &snap[i];
        struct tex_slot *t = &ts[i];
        if (w->state == YOURI_WIN_FREE || !w->w || !w->h || (uint64_t)w->off + (uint64_t)w->w * w->h * 4 > ARENA_BYTES)
        {
            if (t->tex) { glDeleteTextures(1, &t->tex); memset(t, 0, sizeof(*t)); }
            continue;
        }
        if (!t->tex || t->gen != w->gen || t->w != w->w || t->h != w->h)
        {
            if (!t->tex) glGenTextures(1, &t->tex);
            glBindTexture(GL_TEXTURE_2D, t->tex);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, w->w, w->h, 0, GL_RGBA, GL_UNSIGNED_BYTE, NULL);
            t->gen = w->gen; t->w = w->w; t->h = w->h;
            w->dy0 = 0; w->dy1 = w->h;   /* new buffer: everything */
        }
        if (w->dy1 > w->dy0)
        {
            int y0 = w->dy0 < 0 ? 0 : w->dy0, y1 = w->dy1 > (int)w->h ? (int)w->h : w->dy1;
            uint32_t s1 = __atomic_load_n(&fb->win[i].seq, __ATOMIC_ACQUIRE), s2;
            if (y1 > y0)
            {
                if (s1 & 1) { redirty(i, y0, y1); again = 1; }   /* a writer is in the middle of it */
                else
                {
                    glBindTexture(GL_TEXTURE_2D, t->tex);
                    glTexSubImage2D(GL_TEXTURE_2D, 0, 0, y0, w->w, y1 - y0, GL_RGBA, GL_UNSIGNED_BYTE,
                                    arena + w->off + (size_t)y0 * w->w * 4);
                    s2 = __atomic_load_n(&fb->win[i].seq, __ATOMIC_ACQUIRE);
                    if (s1 != s2) { redirty(i, y0, y1); again = 1; }   /* torn: upload it again */
                }
            }
        }
        if (w->state == YOURI_WIN_VISIBLE && w->vw && w->vh) order[n++] = i;
    }

    for (i = 1; i < n; i++)   /* insertion sort by z, back to front */
    {
        int k = order[i];
        for (j = i - 1; j >= 0 && snap[order[j]].z > snap[k].z; j--) order[j + 1] = order[j];
        order[j + 1] = k;
    }

    static GLuint paper;
    static int paper_gen, paper_on;
    pthread_mutex_lock(&wp_mu);
    if (paper_gen != wp_gen || (wp_pix && !paper))
    {
        paper_gen = wp_gen;
        paper_on = wp_pix != NULL;
        if (paper_on)
        {
            if (!paper) glGenTextures(1, &paper);
            glBindTexture(GL_TEXTURE_2D, paper);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, wp_w, wp_h, 0, GL_RGBA, GL_UNSIGNED_BYTE, wp_pix);
        }
    }
    pthread_mutex_unlock(&wp_mu);

    glUseProgram(prog);
    for (i = 0; i < n; i++)
    {
        struct youri_window *w = &snap[order[i]];
        float W = fb->width ? fb->width : 1, H = fb->height ? fb->height : 1;
        glBindTexture(GL_TEXTURE_2D, ts[order[i]].tex);
        uint32_t vw = w->vw < w->w ? w->vw : w->w, vh = w->vh < w->h ? w->vh : w->h;   /* only the window, not the padding */
        float x0 = w->x * fit_k[0] + fit_o[0], y0 = w->y * fit_k[1] + fit_o[1];
        float x1 = x0 + vw * fit_k[0], y1 = y0 + vh * fit_k[1];
        glUniform4f(rect_loc, x0 / W * 2 - 1, 1 - y0 / H * 2, x1 / W * 2 - 1, 1 - y1 / H * 2);
        glUniform2f(scale_loc, (float)vw / w->w, (float)vh / w->h);
        if (w->z == 0 && paper_on)
        {
            glBindTexture(GL_TEXTURE_2D, paper);
            glUniform2f(scale_loc, 1, 1);
        }
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    }
    return again;
}

static void *comp_thread(void *arg)
{
    static const GLfloat quad[] = { 0, 0, 1, 0, 0, 1, 1, 1 };
    const EGLint cfg_attribs[] = { EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
                                   EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8, EGL_NONE };
    const EGLint ctx_attribs[] = { EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE };
    EGLDisplay dpy = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    EGLContext ctx;
    EGLSurface surf = EGL_NO_SURFACE;
    EGLConfig cfg;
    EGLint n = 0, major, minor;
    ANativeWindow *cur = NULL;
    int seen = 0, ready = 0, force = 0, again = 0;
    uint32_t last_changes = 0;
    long last_present = 0;
    GLuint prog = 0;
    static struct tex_slot ts[YOURI_MAX_WINDOWS];

    if (sc_load() && !sc_thread()) return NULL;   /* sc_thread only returns when SurfaceControl cannot be used */
    CLOG("OpenGL compositor");

    if (!eglInitialize(dpy, &major, &minor)) { CLOG("eglInitialize failed"); return NULL; }
    if (!eglChooseConfig(dpy, cfg_attribs, &cfg, 1, &n) || !n) { CLOG("no EGL config"); return NULL; }
    if ((ctx = eglCreateContext(dpy, cfg, EGL_NO_CONTEXT, ctx_attribs)) == EGL_NO_CONTEXT) { CLOG("no EGL context"); return NULL; }

    for (;;)
    {
        struct pollfd pfd = { event_fd, POLLIN, 0 };
        uint64_t v;
        uint32_t changes;
        struct timespec t;
        long ms;

        pthread_mutex_lock(&mu);
        if (window_gen != seen)   /* the Surface changed or went away */
        {
            if (surf != EGL_NO_SURFACE)
            {
                eglMakeCurrent(dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
                eglDestroySurface(dpy, surf);
                surf = EGL_NO_SURFACE;
            }
            if (cur) ANativeWindow_release(cur);
            cur = next_window;
            next_window = NULL;
            seen = window_gen;
            if (cur)
            {
                EGLint fmt;
                eglGetConfigAttrib(dpy, cfg, EGL_NATIVE_VISUAL_ID, &fmt);
                ANativeWindow_setBuffersGeometry(cur, 0, 0, fmt);
                surf = eglCreateWindowSurface(dpy, cfg, cur, NULL);
                if (surf == EGL_NO_SURFACE) CLOG("eglCreateWindowSurface failed: 0x%x", eglGetError());
                else if (eglMakeCurrent(dpy, surf, surf, ctx))
                {
                    eglSwapInterval(dpy, 0);   /* no cap: Wine may draw faster than the screen refreshes */
                    if (!ready)
                    {
                        prog = make_program();
                        glEnableVertexAttribArray(0);
                        glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 0, quad);
                        ready = 1;
                    }
                    force = 1;
                }
            }
            acked_gen = seen;
            pthread_cond_broadcast(&acked);
        }
        pthread_mutex_unlock(&mu);

        poll(&pfd, 1, again ? 0 : 50);
        if (read(event_fd, &v, sizeof(v)) < 0) { /* nothing pending */ }
        if (surf == EGL_NO_SURFACE || !ready) continue;

        clock_gettime(CLOCK_MONOTONIC, &t);
        ms = t.tv_sec * 1000L + t.tv_nsec / 1000000L;
        changes = __atomic_load_n(&fb->changes, __ATOMIC_ACQUIRE);
        /* even when nothing changed, show the picture again a few times a second: no frame stays stale */
        if (changes == last_changes && !force && !again && ms - last_present <= 250) continue;
        last_changes = changes;
        last_present = ms;
        force = 0;

        {
            EGLint w = 0, h = 0;
            eglQuerySurface(dpy, surf, EGL_WIDTH, &w);
            eglQuerySurface(dpy, surf, EGL_HEIGHT, &h);
            again = draw_scene(ts, prog, w, h);
        }
        if (eglSwapBuffers(dpy, surf)) frames++;
        else CLOG("eglSwapBuffers failed: 0x%x", eglGetError());
    }
    return NULL;
}

int comp_start(ANativeWindow *window, int width, int height, char *env_out, int env_size)
{
    size_t size = YOURI_ARENA_OFFSET + ARENA_BYTES;
    int fd = ASharedMemory_create("youri-fb", size);
    pthread_t th;

    if (fd < 0) { CLOG("ASharedMemory_create failed"); return -1; }
    fb = mmap(NULL, size, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
    if (fb == MAP_FAILED) { fb = NULL; CLOG("mmap failed"); return -1; }
    arena = (uint8_t *)fb + YOURI_ARENA_OFFSET;
    memset(fb, 0, sizeof(*fb));
    fb->magic = YOURI_FB_MAGIC;
    fb->width = width;
    fb->height = height;
    fb->arena_size = ARENA_BYTES;

    event_fd = eventfd(0, EFD_NONBLOCK);
    if (event_fd < 0) { CLOG("eventfd failed"); return -1; }
    /* both descriptors must survive exec(): the Wine processes are started that way and inherit them */
    fcntl(fd, F_SETFD, 0);
    fcntl(event_fd, F_SETFD, 0);
    snprintf(env_out, env_size, "%d,%d,%zu", fd, event_fd, size);

    pthread_create(&th, NULL, comp_thread, NULL);
    pthread_detach(th);
    comp_set_window(window);
    return 0;
}

void comp_set_window(ANativeWindow *window)
{
    struct timespec ts;
    int gen;

    pthread_mutex_lock(&mu);
    if (next_window) ANativeWindow_release(next_window);
    if (window) ANativeWindow_acquire(window);
    next_window = window;
    gen = ++window_gen;
    if (!window)   /* the Surface is going away: wait until the compositor has let go of it */
    {
        clock_gettime(CLOCK_REALTIME, &ts);
        ts.tv_sec += 1;
        while (acked_gen < gen && pthread_cond_timedwait(&acked, &mu, &ts) == 0) { }
    }
    pthread_mutex_unlock(&mu);
}

long comp_frames(void) { return frames; }
int comp_cursor(void) { return fb ? (int)__atomic_load_n(&fb->cursor, __ATOMIC_ACQUIRE) : 0; }
int comp_kbd(void) { return fb ? (int)__atomic_load_n(&fb->kbd, __ATOMIC_ACQUIRE) : -1; }
