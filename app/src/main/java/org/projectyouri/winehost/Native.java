package org.projectyouri.winehost;

import android.view.Surface;

final class Native {
    static { System.loadLibrary("winehost"); }
    static native void start(Surface surface, String root, String prefix, String tmp, String exe, int hz, String env, int scale,
                             int screenW, int screenH);
    static native long frames();
    /** Writes what the Vulkan library offers (extensions, features DXVK needs) to Wine's log. */
    static native void vkProbe(String library);
    /** Wine presents into this surface instead of the screen; call before start (effects path). */
    static native void setGameSurface(Surface surface);
    /** Starts another program inside the running session. */
    static native boolean exec(String command);
    static native void setFit(int mode);
    static native void setFpsLimit(int perSecond);
    static native int kbd();
    /** The pointer shape Windows asks for (youri_fb.h). */
    static native int cursor();
    static native long displaySize();
    static native void setSurface(Surface surface);
    static native void touch(int action, int id, float x, float y);
    static native void key(int code, int down);
    static native void padState(int buttons, int lx, int ly, int rx, int ry, int lt, int rt);
    static native void padOff();
    static native void mouseButton(int button, int down);
    static native void text(int codepoint);
    static native void mouseMove(float x, float y);
    /** A desktop wallpaper frame, RGBA in a direct buffer of the Wine screen's size. */
    static native void wallpaper(java.nio.ByteBuffer pixels, int w, int h);
    /** Creates the Windows folders of a new prefix and returns when that is done. */
    static native void initPrefix(String root, String prefix, String tmp);
    static native void scroll(float dx, float dy);
    private Native() {}
}
