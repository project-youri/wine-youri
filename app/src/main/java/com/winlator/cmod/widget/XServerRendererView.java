package com.winlator.cmod.widget;

import android.content.Context;
import android.view.SurfaceView;

import com.winlator.cmod.renderer.ViewTransformation;

/** The surface that shows the game. The Winedroid screen supplies the real implementation. */
public abstract class XServerRendererView extends SurfaceView {
    public final ViewTransformation viewTransformation = new ViewTransformation();

    protected XServerRendererView(Context context) { super(context); }

    public void onPause() { }
    public void onResume() { }
    public void onDestroy() { }
    public void toggleFullscreen() { }
    public boolean isFullscreen() { return false; }
    public boolean isIntegerScaling() { return false; }
    public void setCursorVisible(boolean visible) { }
    public void setScreenOffsetYRelativeToCursor(boolean relative) { }
    public void setMagnifierZoom(float zoom) { }
    public float getMagnifierZoom() { return 1f; }
    public void setUnviewableWMClasses(String... classes) { }
    public void onPointerMove(short x, short y) { }
    public void requestRender() { }
    public void queueEvent(Runnable action) { post(action); }
    public void onSurfaceChanged(int width, int height) { }
    public void forceCleanup() { }
    public void setFpsWindowId(int windowId) { }
    public void setPipMode(boolean pipMode) { }
    public void setFrameRating(Object frameRating) { }
    public void setFpsLimit(int fps) { }
    public int getFpsLimit() { return 0; }
}
