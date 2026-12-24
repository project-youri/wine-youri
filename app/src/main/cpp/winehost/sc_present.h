/* Zero-copy game pictures: see youri_present.h. Part of sc_compositor.c. */
#ifndef SC_PRESENT_H
#define SC_PRESENT_H

#include <android/native_window.h>

/* Listens on the unix socket at path. Returns 0 on success, -1 when this device cannot do it. */
int sc_present_start(const char *path);
/* The Surface the game layers belong on (NULL: gone). Called by the compositor thread, which keeps its reference
 * until the next call. */
void sc_present_window(ANativeWindow *win);

#endif
