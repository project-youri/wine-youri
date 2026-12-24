#ifndef COMPOSITOR_PRIV_H
#define COMPOSITOR_PRIV_H
/* State shared by the two compositor back ends: compositor.c (OpenGL ES on the Surface) and sc_compositor.c
 * (one SurfaceControl per window, composed by the system). */
#include <android/native_window.h>
#include <pthread.h>
#include <stdint.h>

#include "youri_fb.h"

#define ARENA_BYTES (256u << 20)   /* address space only: pages exist once a window writes them */

extern struct youri_fb_header *fb;
extern uint8_t *arena;
extern int event_fd;

extern pthread_mutex_t mu;         /* guards next_window, window_gen, acked_gen */
extern pthread_cond_t acked;
extern ANativeWindow *next_window; /* set by comp_set_window, one reference owned by whoever takes it */
extern int window_gen, acked_gen;
extern volatile long frames;
extern volatile int fps_limit;   /* 0 = no limit, else the most frames per second sent to the system */

/* Fullscreen fit: 0 off, 1 keep the aspect ratio (black bars), 2 stretch. When the biggest visible window is smaller
 * than the screen (a game running at its own resolution) every window is drawn through X' = X * fit_k[0] + fit_o[0],
 * Y' = Y * fit_k[1] + fit_o[1] (in Wine screen pixels). fit_gen grows whenever the transform changes. */
extern volatile int fit_mode, fit_gen;
extern volatile float fit_k[2], fit_o[2];
void fit_update(const struct youri_window *snap);

/* Desktop wallpaper (BGRA, like the Wine windows): drawn in place of the desktop window, the one with z = 0.
 * wp_mu guards all of it; wp_gen grows with every new picture. */
extern pthread_mutex_t wp_mu;
extern uint8_t *wp_pix;
extern int wp_w, wp_h;
extern volatile int wp_gen;

void lock_fb(void);
void unlock_fb(void);

/* sc_compositor.c: 1 when the SurfaceControl API is there and may be used */
int sc_load(void);
/* The SurfaceControl compositor loop. Returns 1 only when it cannot work on this device (the Surface is handed back
 * through next_window and the OpenGL path takes over); it never returns otherwise. */
int sc_thread(void);
#endif
