#ifndef COMPOSITOR_H
#define COMPOSITOR_H
#include <android/native_window.h>

/* Creates the shared screen (width x height, window slots and pixel arena) and the compositor thread; the thread owns the
 * window's EGL surface. env_out gets "fd,eventfd,size" for WINEANDROID_FB. Returns 0 on success. */
int comp_start(ANativeWindow *window, int width, int height, char *env_out, int env_size);
/* A new Surface (or NULL when the old one is going away: returns after the compositor let go of it). */
void comp_set_window(ANativeWindow *window);
/* Frames swapped so far. */
long comp_frames(void);
/* A wallpaper frame in RGBA, or NULL to remove it. */
void comp_wallpaper(const uint8_t *rgba, int w, int h);
int comp_cursor(void);  /* pointer shape Wine asks for (YOURI_CURSOR_*) */
int comp_kbd(void);   /* 1 when a text caret exists in Wine, 0 not, -1 unknown */
#endif
