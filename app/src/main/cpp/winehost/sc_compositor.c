/* SurfaceControl compositor: every Wine window is a child SurfaceControl of the Surface with its own hardware buffers.
 * We only copy the pixels of a changed window into one of its buffers and hand it over in a transaction (position, crop,
 * stacking order and visibility included); the system composes the windows, usually on the display hardware.
 * No frame rate limit here: the windows are updated as fast as Wine draws, the system shows the newest one each refresh.
 * Needs Android 10 (API 29). The functions are looked up at run time, so the app still starts on older systems. */
#include <android/api-level.h>
#include <android/hardware_buffer.h>
#include <android/log.h>
#include <android/native_window.h>
#include <android/rect.h>
#include <dlfcn.h>
#include <errno.h>
#include <poll.h>
#include <stddef.h>
#include <stdlib.h>
#include <string.h>
#include <sys/eventfd.h>
#include <time.h>
#include <unistd.h>

#include "compositor_priv.h"

#define SLOG(...) __android_log_print(ANDROID_LOG_INFO, "sc_compositor", __VA_ARGS__)

#define NBUF 3                    /* buffers per window: one shown, one in flight, one to draw into */

typedef void *(*fn_sc_create)(ANativeWindow *, const char *);
typedef void (*fn_sc_release)(void *);
typedef void *(*fn_st_create)(void);
typedef void (*fn_st_delete)(void *);
typedef void (*fn_st_apply)(void *);
typedef void (*fn_st_set_buffer)(void *, void *, AHardwareBuffer *, int);
typedef void (*fn_st_set_z)(void *, void *, int32_t);
typedef void (*fn_st_set_vis)(void *, void *, int8_t);
typedef void (*fn_st_set_geo)(void *, void *, const ARect *, const ARect *, int32_t);
typedef void (*fn_st_set_transp)(void *, void *, int8_t);
typedef void (*fn_st_on_complete)(void *, void *, void (*)(void *, void *));
typedef int (*fn_stats_fence)(void *, void *);
typedef void (*fn_st_reparent)(void *, void *, void *);

static fn_sc_create SC_CREATE;
static fn_sc_release SC_RELEASE;
static fn_st_create ST_CREATE;
static fn_st_delete ST_DELETE;
static fn_st_apply ST_APPLY;
static fn_st_set_buffer ST_SETBUF;
static fn_st_set_z ST_SETZ;
static fn_st_set_vis ST_SETVIS;
static fn_st_set_geo ST_SETGEO;
static fn_st_set_transp ST_SETTRANSP;
static fn_st_on_complete ST_ONCOMPLETE;
static fn_stats_fence STATS_FENCE;
static fn_st_reparent ST_REPARENT;

int sc_load(void)
{
    static int done, ok;
    void *lib;

    if (done) return ok;
    done = 1;
    if (getenv("YOURI_GL")) { SLOG("YOURI_GL set: OpenGL path"); return 0; }
    if (android_get_device_api_level() < 29) { SLOG("API < 29: OpenGL path"); return 0; }
    lib = dlopen("libandroid.so", RTLD_NOW);
    if (!lib) { SLOG("no libandroid.so: %s", dlerror()); return 0; }
    SC_CREATE = (fn_sc_create)dlsym(lib, "ASurfaceControl_createFromWindow");
    SC_RELEASE = (fn_sc_release)dlsym(lib, "ASurfaceControl_release");
    ST_CREATE = (fn_st_create)dlsym(lib, "ASurfaceTransaction_create");
    ST_DELETE = (fn_st_delete)dlsym(lib, "ASurfaceTransaction_delete");
    ST_APPLY = (fn_st_apply)dlsym(lib, "ASurfaceTransaction_apply");
    ST_SETBUF = (fn_st_set_buffer)dlsym(lib, "ASurfaceTransaction_setBuffer");
    ST_SETZ = (fn_st_set_z)dlsym(lib, "ASurfaceTransaction_setZOrder");
    ST_SETVIS = (fn_st_set_vis)dlsym(lib, "ASurfaceTransaction_setVisibility");
    ST_SETGEO = (fn_st_set_geo)dlsym(lib, "ASurfaceTransaction_setGeometry");
    ST_SETTRANSP = (fn_st_set_transp)dlsym(lib, "ASurfaceTransaction_setBufferTransparency");
    ST_ONCOMPLETE = (fn_st_on_complete)dlsym(lib, "ASurfaceTransaction_setOnComplete");
    STATS_FENCE = (fn_stats_fence)dlsym(lib, "ASurfaceTransactionStats_getPreviousReleaseFenceFd");
    ST_REPARENT = (fn_st_reparent)dlsym(lib, "ASurfaceTransaction_reparent");
    ok = SC_CREATE && SC_RELEASE && ST_CREATE && ST_DELETE && ST_APPLY && ST_SETBUF && ST_SETZ && ST_SETVIS &&
         ST_SETGEO && ST_SETTRANSP && ST_ONCOMPLETE && STATS_FENCE && ST_REPARENT;
    SLOG(ok ? "SurfaceControl API found" : "SurfaceControl API missing: OpenGL path");
    return ok;
}

struct sbuf
{
    AHardwareBuffer *ahb;
    int is_free;                  /* the system let go of it (guarded by smu) */
    int fence;                    /* release fence to wait for before writing, or -1 */
};

struct swin
{
    void *sc;
    uint32_t epoch;               /* changes with every new SurfaceControl or set of buffers */
    uint32_t gen, w, h;           /* the slot's buffer this was made for */
    struct sbuf b[NBUF];
    int cur;                      /* buffer attached last, -1 none */
    int stale;                    /* the window changed and the system has not got it yet */
    int shown;                    /* -1 unknown, else 0/1 */
    int wp;   /* the wallpaper frame its buffer holds */
    int32_t gx, gy, gsw, gsh;     /* geometry sent last */
    uint32_t gvw, gvh;
    int64_t gz;
    int has_geo;
    int gfit;                     /* fit_gen the geometry was made for */
};

static struct swin sw[YOURI_MAX_WINDOWS];
static pthread_mutex_t smu = PTHREAD_MUTEX_INITIALIZER;   /* sw[].b[] flags: the callback runs on a binder thread */
static uint32_t epoch_counter;

struct done_ent { int slot, prev, release; uint32_t epoch; void *sc; };
struct done { int n; struct done_ent e[YOURI_MAX_WINDOWS * 2]; };

static void add_ent(struct done **d, int slot, uint32_t epoch, void *sc, int prev, int release)
{
    struct done_ent *e;
    if (!*d) { *d = malloc(sizeof(**d)); if (!*d) return; (*d)->n = 0; }
    if ((*d)->n >= YOURI_MAX_WINDOWS * 2) return;
    e = &(*d)->e[(*d)->n++];
    e->slot = slot; e->epoch = epoch; e->sc = sc; e->prev = prev; e->release = release;
}

/* A transaction reached the screen: the buffer it replaced is the system's no more. */
static void on_complete(void *ctx, void *stats)
{
    struct done *d = ctx;
    int i;

    pthread_mutex_lock(&smu);
    for (i = 0; i < d->n; i++)
    {
        struct done_ent *e = &d->e[i];
        struct swin *s;
        int fd;

        if (e->release) { SC_RELEASE(e->sc); continue; }
        s = &sw[e->slot];
        if (s->sc != e->sc || s->epoch != e->epoch) continue;
        fd = STATS_FENCE(stats, e->sc);
        if (e->prev >= 0 && e->prev < NBUF && s->b[e->prev].ahb)
        {
            struct sbuf *b = &s->b[e->prev];
            if (b->fence >= 0) close(b->fence);
            b->fence = fd;
            b->is_free = 1;
        }
        else if (fd >= 0) close(fd);
    }
    pthread_mutex_unlock(&smu);
    free(d);
}

static void free_bufs(struct swin *s)
{
    int i;
    for (i = 0; i < NBUF; i++)
    {
        if (s->b[i].ahb) AHardwareBuffer_release(s->b[i].ahb);
        if (s->b[i].fence >= 0) close(s->b[i].fence);
        s->b[i].ahb = NULL; s->b[i].fence = -1; s->b[i].is_free = 0;
    }
    s->cur = -1;
}

static int alloc_bufs(struct swin *s, uint32_t w, uint32_t h)
{
    AHardwareBuffer_Desc d;
    int i;

    memset(&d, 0, sizeof(d));
    d.width = w; d.height = h; d.layers = 1;
    d.format = AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
    d.usage = AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN | AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE |
              AHARDWAREBUFFER_USAGE_COMPOSER_OVERLAY;
    for (i = 0; i < NBUF; i++)
    {
        if (AHardwareBuffer_allocate(&d, &s->b[i].ahb) != 0)
        {
            d.usage &= ~AHARDWAREBUFFER_USAGE_COMPOSER_OVERLAY;
            if (AHardwareBuffer_allocate(&d, &s->b[i].ahb) != 0) { SLOG("buffer %ux%u failed", w, h); return -1; }
        }
        s->b[i].fence = -1;
        s->b[i].is_free = 1;
    }
    s->cur = -1;
    return 0;
}

static void wait_fence(int fd)
{
    struct pollfd p = { fd, POLLIN, 0 };
    int r;
    do r = poll(&p, 1, 100); while (r < 0 && errno == EINTR);
}

/* Copies the top-left vw x vh pixels of the shared buffer (BGRA, row length w) into a hardware buffer (RGBA). */
static int fill(struct sbuf *b, const uint8_t *src, uint32_t w, uint32_t vw, uint32_t vh)
{
    AHardwareBuffer_Desc d;
    void *p = NULL;
    uint32_t y, x;

    if (b->fence >= 0) { wait_fence(b->fence); close(b->fence); b->fence = -1; }
    AHardwareBuffer_describe(b->ahb, &d);
    if (AHardwareBuffer_lock(b->ahb, AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN, -1, NULL, &p) != 0 || !p) return -1;
    for (y = 0; y < vh; y++)
    {
        const uint32_t *s = (const uint32_t *)(src + (size_t)y * w * 4);
        uint32_t *o = (uint32_t *)((uint8_t *)p + (size_t)y * d.stride * 4);
        for (x = 0; x < vw; x++)   /* B,G,R,A bytes become R,G,B,A: swap the outer two bytes */
        {
            uint32_t v = s[x];
            o[x] = (v & 0xff00ff00u) | ((v >> 16) & 0xffu) | ((v & 0xffu) << 16);
        }
    }
    AHardwareBuffer_unlock(b->ahb, NULL);
    return 0;
}

/* The desktop window shows the wallpaper when there is one. */
static int fill_desktop(struct swin *s, struct sbuf *b, const uint8_t *src, uint32_t w, uint32_t vw, uint32_t vh)
{
    int r;

    pthread_mutex_lock(&wp_mu);
    s->wp = wp_gen;
    if (wp_pix && (uint32_t)wp_w >= vw && (uint32_t)wp_h >= vh) r = fill(b, wp_pix, wp_w, vw, vh);
    else r = fill(b, src, w, vw, vh);
    pthread_mutex_unlock(&wp_mu);
    return r;
}

static void *get_tx(void **tx)
{
    if (!*tx) *tx = ST_CREATE();
    return *tx;
}

/* The window is gone (or the Surface): hide and let go of its SurfaceControl. */
static void retire(int i, void **tx, struct done **d, int tx_ok)
{
    struct swin *s = &sw[i];

    pthread_mutex_lock(&smu);
    if (s->sc)
    {
        void *t = tx_ok ? get_tx(tx) : NULL;
        if (t)
        {
            ST_SETVIS(t, s->sc, 0);
            ST_REPARENT(t, s->sc, NULL);
            add_ent(d, i, s->epoch, s->sc, -1, 1);   /* released once the system applied the hide */
        }
        else SC_RELEASE(s->sc);
        s->sc = NULL;
    }
    free_bufs(s);
    memset(&s->gx, 0, sizeof(*s) - offsetof(struct swin, gx));
    s->shown = -1; s->stale = 0; s->w = s->h = s->gen = 0; s->cur = -1;
    for (int j = 0; j < NBUF; j++) s->b[j].fence = -1;   /* the memset above made them 0 */
    pthread_mutex_unlock(&smu);
}

/* One pass over all windows. Returns 1 when it wants to run again soon (no free buffer, torn read, ...). */
static int scene(ANativeWindow *win, int surf_w, int surf_h, int *created_any, int *failed)
{
    struct youri_window snap[YOURI_MAX_WINDOWS];
    struct done *d = NULL;
    void *tx = NULL;
    int again = 0, submitted = 0, i;
    float sx = (float)surf_w / (fb->width ? fb->width : 1), sy = (float)surf_h / (fb->height ? fb->height : 1);

    lock_fb();
    for (i = 0; i < YOURI_MAX_WINDOWS; i++)
    {
        snap[i] = fb->win[i];
        fb->win[i].dy0 = fb->win[i].dy1 = 0;
    }
    unlock_fb();
    fit_update(snap);

    for (i = 0; i < YOURI_MAX_WINDOWS; i++)
    {
        struct youri_window *w = &snap[i];
        struct swin *s = &sw[i];
        uint32_t vw, vh;
        int visible, k;

        if (w->state == YOURI_WIN_FREE || !w->w || !w->h || (uint64_t)w->off + (uint64_t)w->w * w->h * 4 > ARENA_BYTES)
        {
            if (s->sc || s->b[0].ahb) retire(i, &tx, &d, 1);
            continue;
        }
        if (!s->sc)
        {
            s->sc = SC_CREATE(win, "youri-window");
            if (!s->sc) { SLOG("ASurfaceControl_createFromWindow failed"); *failed = 1; continue; }
            *created_any = 1;
            s->epoch = ++epoch_counter;
            s->shown = -1; s->stale = 1; s->cur = -1;
        }
        if (w->dy1 > w->dy0 || (w->z == 0 && s->wp != wp_gen)) s->stale = 1;
        if (!s->b[0].ahb || s->gen != w->gen || s->w != w->w || s->h != w->h)
        {
            pthread_mutex_lock(&smu);
            free_bufs(s);
            s->epoch = ++epoch_counter;
            pthread_mutex_unlock(&smu);
            if (alloc_bufs(s, w->w, w->h) != 0) { free_bufs(s); again = 1; continue; }
            s->gen = w->gen; s->w = w->w; s->h = w->h;
            s->stale = 1;
        }

        vw = w->vw < w->w ? w->vw : w->w;
        vh = w->vh < w->h ? w->vh : w->h;
        visible = w->state == YOURI_WIN_VISIBLE && vw && vh;

        if (visible && (s->stale || s->cur < 0))
        {
            uint32_t s1 = __atomic_load_n(&fb->win[i].seq, __ATOMIC_ACQUIRE), s2;

            k = -1;
            pthread_mutex_lock(&smu);
            for (int j = 0; j < NBUF; j++)
                if (s->b[j].is_free && j != s->cur) { k = j; s->b[j].is_free = 0; break; }
            pthread_mutex_unlock(&smu);
            if (k < 0) again = 1;                        /* all in flight: try again in a moment */
            else if (s1 & 1) { again = 1; s->b[k].is_free = 1; }   /* a writer is in the middle of it */
            else if (w->z == 0 ? fill_desktop(s, &s->b[k], arena + w->off, w->w, vw, vh) != 0
                               : fill(&s->b[k], arena + w->off, w->w, vw, vh) != 0) { again = 1; pthread_mutex_lock(&smu); s->b[k].is_free = 1; pthread_mutex_unlock(&smu); }
            else
            {
                s2 = __atomic_load_n(&fb->win[i].seq, __ATOMIC_ACQUIRE);
                if (s1 != s2) { again = 1; pthread_mutex_lock(&smu); s->b[k].is_free = 1; pthread_mutex_unlock(&smu); }   /* torn */
                else
                {
                    void *t = get_tx(&tx);
                    if (t)
                    {
                        ST_SETBUF(t, s->sc, s->b[k].ahb, -1);
                        ST_SETTRANSP(t, s->sc, 2);   /* opaque: the alpha byte of a Wine window means nothing */
                        add_ent(&d, i, s->epoch, s->sc, s->cur, 0);
                        s->cur = k;
                        s->stale = 0;
                        submitted = 1;
                    }
                    else { pthread_mutex_lock(&smu); s->b[k].is_free = 1; pthread_mutex_unlock(&smu); again = 1; }
                }
            }
        }

        if (visible && s->cur >= 0)
        {
            if (!s->has_geo || s->gx != w->x || s->gy != w->y || s->gvw != vw || s->gvh != vh || s->gz != w->z ||
                s->gsw != surf_w || s->gsh != surf_h || s->gfit != fit_gen)
            {
                ARect src = { 0, 0, (int32_t)vw, (int32_t)vh };
                float fx0 = w->x * fit_k[0] + fit_o[0], fy0 = w->y * fit_k[1] + fit_o[1];
                ARect dst = { (int32_t)(fx0 * sx + 0.5f), (int32_t)(fy0 * sy + 0.5f),
                              (int32_t)((fx0 + vw * fit_k[0]) * sx + 0.5f), (int32_t)((fy0 + vh * fit_k[1]) * sy + 0.5f) };
                void *t = get_tx(&tx);
                if (t)
                {
                    ST_SETGEO(t, s->sc, &src, &dst, 0);
                    ST_SETZ(t, s->sc, (int32_t)w->z);
                    s->gx = w->x; s->gy = w->y; s->gvw = vw; s->gvh = vh; s->gz = w->z;
                    s->gsw = surf_w; s->gsh = surf_h; s->gfit = fit_gen; s->has_geo = 1;
                }
            }
        }
        if (s->sc && (visible && s->cur >= 0 ? 1 : 0) != s->shown)
        {
            void *t = get_tx(&tx);
            if (t) { s->shown = visible && s->cur >= 0 ? 1 : 0; ST_SETVIS(t, s->sc, (int8_t)s->shown); }
        }
    }

    if (tx)
    {
        if (d && d->n) ST_ONCOMPLETE(tx, d, on_complete);
        else free(d);
        ST_APPLY(tx);
        ST_DELETE(tx);
        frames++;   /* every update that reached the system counts: new content, a move, a stacking change */
        (void)submitted;
    }
    else free(d);
    return again;
}

static void drop_all(void)
{
    int i;
    for (i = 0; i < YOURI_MAX_WINDOWS; i++) retire(i, NULL, NULL, 0);
}

int sc_thread(void)
{
    ANativeWindow *cur = NULL;
    int seen = 0, again = 0, force = 1, created_any = 0, failed = 0;
    uint32_t last_changes = 0;
    long last_pass = 0;

    /* fence 0 is a real descriptor (stdin): every buffer starts with "no fence" or the first drop_all() closes fd 0 */
    for (int i = 0; i < YOURI_MAX_WINDOWS; i++)
    {
        sw[i].cur = -1; sw[i].shown = -1;
        for (int j = 0; j < NBUF; j++) sw[i].b[j].fence = -1;
    }

    for (;;)
    {
        struct pollfd pfd = { event_fd, POLLIN, 0 };
        struct timespec t;
        uint64_t v;
        uint32_t changes;
        long ms;

        pthread_mutex_lock(&mu);
        if (window_gen != seen)   /* the Surface changed or went away */
        {
            drop_all();
            if (cur) ANativeWindow_release(cur);
            cur = next_window;
            next_window = NULL;
            seen = window_gen;
            force = 1;
            created_any = failed = 0;
            acked_gen = seen;
            pthread_cond_broadcast(&acked);
        }
        pthread_mutex_unlock(&mu);

        poll(&pfd, 1, again ? 2 : 100);
        if (read(event_fd, &v, sizeof(v)) < 0) { /* nothing pending */ }
        if (!cur) continue;

        clock_gettime(CLOCK_MONOTONIC, &t);
        ms = t.tv_sec * 1000L + t.tv_nsec / 1000000L;
        changes = __atomic_load_n(&fb->changes, __ATOMIC_ACQUIRE);
        if (changes == last_changes && !force && !again && ms - last_pass <= 250) continue;
        last_changes = changes;
        last_pass = ms;
        force = 0;
        struct timespec pass_start = t;

        again = scene(cur, ANativeWindow_getWidth(cur), ANativeWindow_getHeight(cur), &created_any, &failed);
        if (fps_limit > 0)   /* frame limit: the next pass starts no sooner than one frame time after this one began */
        {
            struct timespec now;
            long spent, frame_ns = 1000000000L / fps_limit;
            clock_gettime(CLOCK_MONOTONIC, &now);
            spent = (now.tv_sec - pass_start.tv_sec) * 1000000000L + (now.tv_nsec - pass_start.tv_nsec);
            if (spent < frame_ns)
            {
                struct timespec nap = { 0, frame_ns - spent };
                nanosleep(&nap, NULL);
            }
        }
        if (failed && !created_any)   /* the system refuses SurfaceControls for this Surface: use OpenGL instead */
        {
            drop_all();
            pthread_mutex_lock(&mu);
            if (next_window) ANativeWindow_release(next_window);
            next_window = cur;        /* handed back, the OpenGL loop takes it from here */
            pthread_mutex_unlock(&mu);
            SLOG("falling back to the OpenGL compositor");
            return 1;
        }
    }
}
