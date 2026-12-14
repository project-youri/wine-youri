package org.projectyouri.winehost;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/**
 * A slider made of two pieces, like the quick settings of the desktop app: the filled piece (round at its start, softly
 * square where it meets the gap) and the empty piece (a round pill). Drag anywhere to change the value.
 */
final class PillSlider extends View {
    interface Listener { void onValue(int v); }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final float gap, soft;
    private int min, max = 100, value;
    private int fill = 0xffffffff, track = 0xff2a2d34;
    private Listener listener;

    PillSlider(Context c) {
        super(c);
        gap = Ui.dp(c, 4);
        soft = Ui.dp(c, 6);
    }

    PillSlider range(int min, int max) { this.min = min; this.max = Math.max(min + 1, max); invalidate(); return this; }
    PillSlider colors(int fill, int track) { this.fill = fill; this.track = track; invalidate(); return this; }
    PillSlider listen(Listener l) { listener = l; return this; }
    int value() { return value; }

    PillSlider set(int v) { value = Math.max(min, Math.min(max, v)); invalidate(); return this; }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(View.getDefaultSize(0, w), Ui.dp(getContext(), 44));
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight(), r = h / 2f;
        float x = r + (w - 2 * r) * (value - min) / (float) (max - min);   // where the fill ends
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(track);
        rect.set(Math.min(w - h, x + gap / 2), 0, w, h);                  // the empty pill, keeps its shape
        if (x + gap / 2 < w - h) rect.left = x + gap / 2;
        canvas.drawRoundRect(rect, r, r, paint);
        paint.setColor(fill);
        path.reset();
        rect.set(0, 0, Math.max(h, x - gap / 2), h);
        float[] radii = { r, r, soft, soft, soft, soft, r, r };
        path.addRoundRect(rect, radii, Path.Direction.CW);
        canvas.drawPath(path, paint);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                // fall through
            case MotionEvent.ACTION_MOVE:
                float r = getHeight() / 2f;
                float f = (e.getX() - r) / Math.max(1f, getWidth() - 2 * r);
                int v = min + Math.round(Math.max(0f, Math.min(1f, f)) * (max - min));
                if (v != value) {
                    value = v;
                    invalidate();
                    if (listener != null) listener.onValue(v);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
        }
        return true;
    }
}
