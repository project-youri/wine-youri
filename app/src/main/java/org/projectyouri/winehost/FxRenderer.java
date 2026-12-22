package org.projectyouri.winehost;

import android.view.Surface;

/** Natives of the effects path (fx_bridge.cpp): upscaler, post effects and frame generation. */
final class FxRenderer {
    static { System.loadLibrary("vulkan_renderer"); }
    static native long create(Surface screen, int width, int height);
    static native Surface inputSurface(long handle);
    static native void destroy(long handle);
    static native void detach(long handle);
    static native void attach(long handle, Surface screen);
    static native void resize(long handle, int width, int height);
    static native void effects(long handle, int filter, int postFx, float sharpness);
    /** @return true when frame generation is now running; engine 0 = LSFG, 1 = WFG. */
    static native boolean frameGeneration(long handle, int engine, boolean enabled, String cache,
                                          int multiplier, int targetRate, int flowScale, float refreshRate);
    static native long generatedFrames(long handle);
    static native long inputFrames(long handle);
}
