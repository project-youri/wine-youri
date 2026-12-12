/* GPU compositor: shows the shared framebuffer on the Surface with OpenGL ES, one frame per change.
 * The Wine processes only write pixels into the shared memory and mark the dirty rectangle. */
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
#include "youri_fb.h"

#define CLOG(...) __android_log_print(ANDROID_LOG_INFO, "compositor", __VA_ARGS__)

static struct youri_fb_header *fb;
static uint8_t *pixels;
static int event_fd = -1;

static pthread_mutex_t mu = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t acked = PTHREAD_COND_INITIALIZER;
static ANativeWindow *next_window;   /* set by comp_set_window, one reference owned by us */
static int window_gen, acked_gen;
static volatile long frames;

static void lock_dirty(void) { while (__atomic_exchange_n(&fb->lock, 1, __ATOMIC_ACQUIRE)) usleep(50); }
static void unlock_dirty(void) { __atomic_store_n(&fb->lock, 0, __ATOMIC_RELEASE); }

static GLuint compile(GLenum type, const char *src)
{
    GLuint s = glCreateShader(type);
    glShaderSource(s, 1, &src, NULL);
    glCompileShader(s);
    return s;
}

static GLuint make_program(void)
{
    GLuint p = glCreateProgram();
    glAttachShader(p, compile(GL_VERTEX_SHADER,
        "attribute vec2 pos; varying vec2 t;"
        "void main() { gl_Position = vec4(pos, 0.0, 1.0); t = vec2((pos.x + 1.0) * 0.5, (1.0 - pos.y) * 0.5); }"));
    glAttachShader(p, compile(GL_FRAGMENT_SHADER,
        "precision mediump float; varying vec2 t; uniform sampler2D s;"
        "void main() { gl_FragColor = texture2D(s, t); }"));
    glBindAttribLocation(p, 0, "pos");
    glLinkProgram(p);
    return p;
}

static void *comp_thread(void *arg)
{
    static const GLfloat quad[] = { -1, -1, 1, -1, -1, 1, 1, 1 };
    const EGLint cfg_attribs[] = { EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
                                   EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8, EGL_NONE };
    const EGLint ctx_attribs[] = { EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE };
    EGLDisplay dpy = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    EGLContext ctx;
    EGLSurface surf = EGL_NO_SURFACE;
    EGLConfig cfg;
    EGLint n = 0, major, minor;
    ANativeWindow *cur = NULL;
    int seen = 0, ready = 0, force = 0;
    long last_present = 0;
    GLuint prog = 0, tex = 0;

    if (!eglInitialize(dpy, &major, &minor)) { CLOG("eglInitialize failed"); return NULL; }
    if (!eglChooseConfig(dpy, cfg_attribs, &cfg, 1, &n) || !n) { CLOG("no EGL config"); return NULL; }
    if ((ctx = eglCreateContext(dpy, cfg, EGL_NO_CONTEXT, ctx_attribs)) == EGL_NO_CONTEXT) { CLOG("no EGL context"); return NULL; }

    for (;;)
    {
        struct pollfd pfd = { event_fd, POLLIN, 0 };
        uint64_t v;
        int x0, y0, x1, y1;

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
                    eglSwapInterval(dpy, 1);
                    if (!ready)
                    {
                        prog = make_program();
                        glGenTextures(1, &tex);
                        glBindTexture(GL_TEXTURE_2D, tex);
                        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
                        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
                        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
                        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
                        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, fb->width, fb->height, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
                        glUseProgram(prog);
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

        poll(&pfd, 1, 50);
        if (read(event_fd, &v, sizeof(v)) < 0) { /* nothing pending */ }
        if (surf == EGL_NO_SURFACE || !ready) continue;
        {   /* even when nothing changed, show the picture again a few times a second: no frame stays stale */
            struct timespec t;
            long ms;
            clock_gettime(CLOCK_MONOTONIC, &t);
            ms = t.tv_sec * 1000L + t.tv_nsec / 1000000L;
            if (ms - last_present > 250) force = 1;
            last_present = ms;
        }

        lock_dirty();
        x0 = fb->dx0; y0 = fb->dy0; x1 = fb->dx1; y1 = fb->dy1;
        fb->dx0 = fb->dy0 = fb->dx1 = fb->dy1 = 0;
        unlock_dirty();
        if (x1 <= x0 || y1 <= y0)
        {
            if (!force) continue;
        }

        if (x1 > x0 && y1 > y0)   /* anything changed: upload the WHOLE frame, a missed dirty rectangle can never leave garbage */
        {
            glBindTexture(GL_TEXTURE_2D, tex);
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, fb->width, fb->height, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
        }
        force = 0;
        {
            EGLint w = 0, h = 0;
            eglQuerySurface(dpy, surf, EGL_WIDTH, &w);
            eglQuerySurface(dpy, surf, EGL_HEIGHT, &h);
            glViewport(0, 0, w, h);
        }
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
        if (eglSwapBuffers(dpy, surf)) frames++;
        else CLOG("eglSwapBuffers failed: 0x%x", eglGetError());
    }
    return NULL;
}

int comp_start(ANativeWindow *window, int width, int height, char *env_out, int env_size)
{
    size_t size = YOURI_FB_HEADER + (size_t)width * height * 4;
    int fd = ASharedMemory_create("youri-fb", size);
    pthread_t th;
    size_t i;

    if (fd < 0) { CLOG("ASharedMemory_create failed"); return -1; }
    fb = mmap(NULL, size, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
    if (fb == MAP_FAILED) { fb = NULL; CLOG("mmap failed"); return -1; }
    pixels = (uint8_t *)fb + YOURI_FB_HEADER;
    memset(fb, 0, YOURI_FB_HEADER);
    fb->magic = YOURI_FB_MAGIC;
    fb->width = width;
    fb->height = height;
    for (i = 0; i < (size_t)width * height; i++) ((uint32_t *)pixels)[i] = 0xff000000;   /* opaque black */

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
