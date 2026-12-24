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
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/eventfd.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <time.h>
#include <unistd.h>

#include "compositor_priv.h"
#include "sc_present.h"
#include "youri_present.h"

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

static int sc_ok;

static void load_once(void)
{
    void *lib;

    if (getenv("YOURI_GL")) { SLOG("YOURI_GL set: OpenGL path"); return; }
    if (android_get_device_api_level() < 29) { SLOG("API < 29: OpenGL path"); return; }
    lib = dlopen("libandroid.so", RTLD_NOW);
    if (!lib) { SLOG("no libandroid.so: %s", dlerror()); return; }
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
    sc_ok = SC_CREATE && SC_RELEASE && ST_CREATE && ST_DELETE && ST_APPLY && ST_SETBUF && ST_SETZ && ST_SETVIS &&
         ST_SETGEO && ST_SETTRANSP && ST_ONCOMPLETE && STATS_FENCE && ST_REPARENT;
    SLOG(sc_ok ? "SurfaceControl API found" : "SurfaceControl API missing: OpenGL path");
}

int sc_load(void)
{
    static pthread_once_t once = PTHREAD_ONCE_INIT;

    pthread_once(&once, load_once);
    return sc_ok;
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

/* Game pictures (youri_present.h): a Vulkan program in any Wine process sends us its finished hardware buffers. Each
 * connection is a layer of its own above the Windows windows; its buffer goes on screen as it is, nothing is copied. */
#define NPRESENT 8
#define NUNACKED 8
#define GAME_Z (1 << 30)

struct player
{
    int used, sock;
    void *sc;
    uint32_t serial;                 /* changes whenever sc goes away: late callbacks see that */
    uint32_t unacked[NUNACKED];      /* frames the sender still waits to get back */
    uint32_t last;                   /* the frame on the layer, 0 none */
    int bw, bh;                      /* size of its buffer */
    struct youri_present_msg geo;
    long long next_ns;               /* frame limit */
};

struct pdone { struct player *p; uint32_t serial, prev; void *sc; };

static struct player players[NPRESENT];
static pthread_mutex_t pmu = PTHREAD_MUTEX_INITIALIZER;   /* players, pwin */
static ANativeWindow *pwin;

/* Gives frame id back to the sender (once), with a release fence or -1. Takes the fence. pmu held. */
static void give_back(struct player *p, uint32_t id, int fence)
{
    struct youri_present_ack ack = { YOURI_PRESENT_MAGIC, id };
    struct iovec iov = { &ack, sizeof(ack) };
    union { struct cmsghdr align; char buf[CMSG_SPACE(sizeof(int))]; } control;
    struct msghdr hdr;
    int i;

    for (i = 0; i < NUNACKED; i++) if (id && p->unacked[i] == id) break;
    if (i < NUNACKED)
    {
        p->unacked[i] = 0;
        memset(&hdr, 0, sizeof(hdr));
        hdr.msg_iov = &iov;
        hdr.msg_iovlen = 1;
        if (fence >= 0)
        {
            struct cmsghdr *c;
            memset(&control, 0, sizeof(control));
            hdr.msg_control = control.buf;
            hdr.msg_controllen = sizeof(control.buf);
            c = CMSG_FIRSTHDR(&hdr);
            c->cmsg_level = SOL_SOCKET;
            c->cmsg_type = SCM_RIGHTS;
            c->cmsg_len = CMSG_LEN(sizeof(int));
            memcpy(CMSG_DATA(c), &fence, sizeof(int));
        }
        if (sendmsg(p->sock, &hdr, MSG_NOSIGNAL | MSG_DONTWAIT) < 0) SLOG("cannot give a frame back: %s", strerror(errno));
    }
    if (fence >= 0) close(fence);
}

static void on_present_complete(void *ctx, void *stats)
{
    struct pdone *d = ctx;

    pthread_mutex_lock(&pmu);
    if (d->p->used && d->p->serial == d->serial && d->p->sc == d->sc) give_back(d->p, d->prev, STATS_FENCE(stats, d->sc));
    pthread_mutex_unlock(&pmu);
    free(d);
}

/* Takes the layer off the screen and returns every frame it still holds. pmu held. */
static void drop_layer(struct player *p)
{
    int i;

    if (p->sc)
    {
        void *t = ST_CREATE();
        if (t)
        {
            ST_SETVIS(t, p->sc, 0);
            ST_REPARENT(t, p->sc, NULL);
            ST_APPLY(t);
            ST_DELETE(t);
        }
        SC_RELEASE(p->sc);
        p->sc = NULL;
        p->serial++;
    }
    p->last = 0;
    for (i = 0; i < NUNACKED; i++) if (p->unacked[i]) give_back(p, p->unacked[i], -1);
}

void sc_present_window(ANativeWindow *win)
{
    int i;

    pthread_mutex_lock(&pmu);
    for (i = 0; i < NPRESENT; i++) if (players[i].used) drop_layer(&players[i]);
    pwin = win;
    pthread_mutex_unlock(&pmu);
}

/* Where the window is on the Surface, following the fullscreen fit of the Windows windows. pmu held. */
static void place_layer(struct player *p, void *t)
{
    const struct youri_present_msg *g = &p->geo;
    int visible = g->visible && g->w > 0 && g->h > 0 && p->bw > 0 && p->bh > 0;

    if (visible)
    {
        float sx = (float)ANativeWindow_getWidth(pwin) / (fb->width ? fb->width : 1);
        float sy = (float)ANativeWindow_getHeight(pwin) / (fb->height ? fb->height : 1);
        float x = g->x * fit_k[0] + fit_o[0], y = g->y * fit_k[1] + fit_o[1];
        ARect src = { 0, 0, p->bw, p->bh };
        ARect dst = { (int32_t)(x * sx + 0.5f), (int32_t)(y * sy + 0.5f),
                      (int32_t)((x + g->w * fit_k[0]) * sx + 0.5f), (int32_t)((y + g->h * fit_k[1]) * sy + 0.5f) };
        ST_SETGEO(t, p->sc, &src, &dst, 0);
        ST_SETZ(t, p->sc, GAME_Z);
    }
    ST_SETVIS(t, p->sc, (int8_t)visible);
}

/* Shows one buffer. Takes the fence. */
static void show_frame(struct player *p, const struct youri_present_msg *msg, AHardwareBuffer *ahb, int fence)
{
    AHardwareBuffer_Desc desc;
    struct pdone *d;
    void *t;
    int i;

    AHardwareBuffer_describe(ahb, &desc);

    pthread_mutex_lock(&pmu);
    p->geo = *msg;
    for (i = 0; i < NUNACKED; i++) if (!p->unacked[i]) { p->unacked[i] = msg->id; break; }

    if (pwin && !p->sc) p->sc = SC_CREATE(pwin, "youri-game");
    d = pwin && p->sc ? malloc(sizeof(*d)) : NULL;
    t = d ? ST_CREATE() : NULL;
    if (!t)   /* no Surface (the app is in the background): nothing to show it on */
    {
        free(d);
        if (fence >= 0) close(fence);
        give_back(p, msg->id, -1);
        pthread_mutex_unlock(&pmu);
        usleep(15000);
        return;
    }
    if (p->bw != (int)desc.width || p->bh != (int)desc.height) SLOG("game picture %ux%u", desc.width, desc.height);
    p->bw = desc.width;
    p->bh = desc.height;
    ST_SETBUF(t, p->sc, ahb, fence);
    ST_SETTRANSP(t, p->sc, 2);
    place_layer(p, t);
    d->p = p; d->serial = p->serial; d->prev = p->last; d->sc = p->sc;
    ST_ONCOMPLETE(t, d, on_present_complete);
    ST_APPLY(t);
    ST_DELETE(t);
    p->last = msg->id;
    frames++;
    pthread_mutex_unlock(&pmu);
}

static void limit_frames(struct player *p)
{
    struct timespec t;
    long long now;

    if (fps_limit <= 0) return;
    clock_gettime(CLOCK_MONOTONIC, &t);
    now = t.tv_sec * 1000000000LL + t.tv_nsec;
    if (p->next_ns > now)
    {
        struct timespec nap = { 0, (long)(p->next_ns - now) };
        nanosleep(&nap, NULL);
        now = p->next_ns;
    }
    p->next_ns = now + 1000000000LL / fps_limit;
}

static void *player_thread(void *arg)
{
    struct player *p = arg;

    for (;;)
    {
        struct youri_present_msg msg;
        struct iovec iov = { &msg, sizeof(msg) };
        union { struct cmsghdr align; char buf[CMSG_SPACE(sizeof(int))]; } control;
        struct msghdr hdr;
        struct cmsghdr *c;
        int fence = -1;
        ssize_t n;

        memset(&hdr, 0, sizeof(hdr));
        hdr.msg_iov = &iov;
        hdr.msg_iovlen = 1;
        hdr.msg_control = control.buf;
        hdr.msg_controllen = sizeof(control.buf);
        do n = recvmsg(p->sock, &hdr, MSG_CMSG_CLOEXEC); while (n < 0 && errno == EINTR);
        if (n <= 0) break;
        for (c = CMSG_FIRSTHDR(&hdr); c; c = CMSG_NXTHDR(&hdr, c))
            if (c->cmsg_level == SOL_SOCKET && c->cmsg_type == SCM_RIGHTS) memcpy(&fence, CMSG_DATA(c), sizeof(int));
        if (n != sizeof(msg) || msg.magic != YOURI_PRESENT_MAGIC)
        {
            if (fence >= 0) close(fence);
            break;
        }
        if (msg.type == YOURI_PRESENT_FRAME)
        {
            AHardwareBuffer *ahb = NULL;

            if (AHardwareBuffer_recvHandleFromUnixSocket(p->sock, &ahb) != 0 || !ahb)
            {
                SLOG("a game picture did not arrive");
                if (fence >= 0) close(fence);
                break;
            }
            limit_frames(p);
            show_frame(p, &msg, ahb, fence);
            AHardwareBuffer_release(ahb);   /* the transaction holds its own reference */
        }
        else
        {
            void *t;
            if (fence >= 0) close(fence);
            pthread_mutex_lock(&pmu);
            p->geo = msg;
            if (pwin && p->sc && (t = ST_CREATE()))
            {
                place_layer(p, t);
                ST_APPLY(t);
                ST_DELETE(t);
            }
            pthread_mutex_unlock(&pmu);
        }
    }

    pthread_mutex_lock(&pmu);
    drop_layer(p);
    close(p->sock);
    p->used = 0;
    p->serial++;
    pthread_mutex_unlock(&pmu);
    return NULL;
}

static void *listen_thread(void *arg)
{
    int server = (int)(intptr_t)arg;

    for (;;)
    {
        struct player *p = NULL;
        pthread_t th;
        int i, sock = accept4(server, NULL, NULL, SOCK_CLOEXEC);

        if (sock < 0)
        {
            if (errno == EINTR || errno == ECONNABORTED) continue;
            SLOG("game pictures: accept: %s", strerror(errno));
            return NULL;
        }
        pthread_mutex_lock(&pmu);
        for (i = 0; i < NPRESENT; i++)
            if (!players[i].used)
            {
                uint32_t serial = players[i].serial;
                p = &players[i];
                memset(p, 0, sizeof(*p));
                p->serial = serial + 1;
                p->used = 1;
                p->sock = sock;
                break;
            }
        pthread_mutex_unlock(&pmu);
        if (p && !pthread_create(&th, NULL, player_thread, p)) { pthread_detach(th); continue; }
        SLOG("game pictures: no room for another one");
        if (p) { pthread_mutex_lock(&pmu); p->used = 0; pthread_mutex_unlock(&pmu); }
        close(sock);
    }
}

int sc_present_start(const char *path)
{
    static int started;
    struct sockaddr_un addr;
    pthread_t th;
    int server;

    if (started) return 0;
    if (!sc_load() || strlen(path) >= sizeof(addr.sun_path)) return -1;
    memset(&addr, 0, sizeof(addr));
    addr.sun_family = AF_UNIX;
    strcpy(addr.sun_path, path);
    unlink(path);
    server = socket(AF_UNIX, SOCK_SEQPACKET | SOCK_CLOEXEC, 0);
    if (server < 0 || bind(server, (struct sockaddr *)&addr, sizeof(addr)) || listen(server, 4) ||
        pthread_create(&th, NULL, listen_thread, (void *)(intptr_t)server))
    {
        SLOG("game pictures: %s: %s", path, strerror(errno));
        if (server >= 0) close(server);
        return -1;
    }
    pthread_detach(th);
    started = 1;
    return 0;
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
            sc_present_window(NULL);
            if (cur) ANativeWindow_release(cur);
            cur = next_window;
            next_window = NULL;
            sc_present_window(cur);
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
            sc_present_window(NULL);
            pthread_mutex_lock(&mu);
            if (next_window) ANativeWindow_release(next_window);
            next_window = cur;        /* handed back, the OpenGL loop takes it from here */
            pthread_mutex_unlock(&mu);
            SLOG("falling back to the OpenGL compositor");
            return 1;
        }
    }
}
