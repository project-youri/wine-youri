package org.projectyouri.winehost;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

/** Draws the mouse cursor over the game. Wine on Winedroid draws none itself. It never takes touches. */
final class CursorOverlay extends View {
    private CursorImage image = CursorImage.arrow();
    private int frame;
    private float x, y;
    private boolean shown = true;
    private float userScale = 1.5f;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable next = new Runnable() {
        @Override public void run() {
            if (image.frames.length < 2) return;
            frame = (frame + 1) % image.frames.length;
            invalidate();
            handler.postDelayed(this, image.delayMs[frame]);
        }
    };

    CursorOverlay(Context c) {
        super(c);
        setClickable(false);
        setFocusable(false);
        setWillNotDraw(false);
    }

    void setImage(CursorImage img) {
        handler.removeCallbacks(next);
        image = img == null ? CursorImage.arrow() : img;
        frame = 0;
        if (image.frames.length > 1) handler.postDelayed(next, image.delayMs[0]);
        postInvalidateOnAnimation();
    }

    void setShown(boolean on) { shown = on; postInvalidateOnAnimation(); }

    /** Where the pointer is, in the coordinates of Wine's screen. */
    void setPosition(float wineX, float wineY) { x = wineX; y = wineY; postInvalidateOnAnimation(); }

    @Override protected void onDraw(Canvas canvas) {
        if (!shown) return;
        long size = Native.displaySize();
        int dw = size == 0 ? 1280 : (int) (size >> 32), dh = size == 0 ? 720 : (int) (size & 0xffffffffL);
        float sx = getWidth() / (float) dw, sy = getHeight() / (float) dh;
        float s = Math.min(sx, sy) * userScale;
        android.graphics.Bitmap b = image.frames[Math.min(frame, image.frames.length - 1)];
        float left = x * sx - image.hotX * s, top = y * sy - image.hotY * s;
        canvas.drawBitmap(b, null, new RectF(left, top, left + b.getWidth() * s, top + b.getHeight() * s), paint);
    }

    @Override protected void onDetachedFromWindow() {
        handler.removeCallbacks(next);
        super.onDetachedFromWindow();
    }
}
