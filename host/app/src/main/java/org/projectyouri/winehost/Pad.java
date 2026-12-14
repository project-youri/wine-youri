package org.projectyouri.winehost;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

/**
 * On-screen controls: a direction pad on the left and four buttons on the right, sent to Wine as keyboard keys.
 * Touches that land on no control are not taken, so they go on to Wine's own touch handling.
 */
final class Pad extends View {
    /** Key sets: directions first (up, down, left, right), then the four buttons (A, B, X, Y). */
    static final String[] PRESETS = { "Arrows + Z X C", "Arrows + Enter Esc", "WASD + Space E" };
    private static final int[][] KEYS = {
        { KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
          KeyEvent.KEYCODE_Z, KeyEvent.KEYCODE_X, KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_SHIFT_LEFT },
        { KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
          KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_SHIFT_LEFT },
        { KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_D,
          KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_E, KeyEvent.KEYCODE_Q, KeyEvent.KEYCODE_SHIFT_LEFT },
    };
    private static final String[][] LABELS = {
        { "Z", "X", "C", "Sft" }, { "Ent", "Esc", "Spc", "Sft" }, { "Spc", "E", "Q", "Sft" } };

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float[] cx = new float[8], cy = new float[8], cr = new float[8];
    private final int[] pointerKey = new int[16];   // key index held by each pointer id, -1 none
    private final boolean[] down = new boolean[8];
    private int preset;
    private float scale = 1f;

    Pad(Context c) {
        super(c);
        java.util.Arrays.fill(pointerKey, -1);
    }

    void configure(int preset, int sizePercent, int opacityPercent) {
        this.preset = Math.max(0, Math.min(PRESETS.length - 1, preset));
        scale = sizePercent / 100f;
        setAlpha(opacityPercent / 100f);
        releaseAll();
        layoutKeys();
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { layoutKeys(); }

    private void layoutKeys() {
        float u = Ui.dp(getContext(), 34) * scale, w = getWidth(), h = getHeight(), m = Ui.dp(getContext(), 28);
        // direction pad: centre bottom-left
        float dx = m + u * 2.6f, dy = h - m - u * 2.6f, d = u * 1.9f;
        cx[0] = dx; cy[0] = dy - d;
        cx[1] = dx; cy[1] = dy + d;
        cx[2] = dx - d; cy[2] = dy;
        cx[3] = dx + d; cy[3] = dy;
        // buttons: a diamond bottom-right
        float bx = w - m - u * 2.6f, by = h - m - u * 2.6f, b = u * 1.9f;
        cx[4] = bx + b; cy[4] = by;       // A right
        cx[5] = bx; cy[5] = by + b;       // B bottom
        cx[6] = bx; cy[6] = by - b;       // X top
        cx[7] = bx - b; cy[7] = by;       // Y left
        for (int i = 0; i < 8; i++) cr[i] = u * 0.95f;
    }

    private int hit(float x, float y) {
        int best = -1;
        float bestD = Float.MAX_VALUE;
        for (int i = 0; i < 8; i++) {
            float dx = x - cx[i], dy = y - cy[i], dd = dx * dx + dy * dy, lim = cr[i] * 1.25f;
            if (dd < lim * lim && dd < bestD) { best = i; bestD = dd; }
        }
        return best;
    }

    private void press(int k, boolean on) {
        if (down[k] == on) return;
        down[k] = on;
        Native.key(KEYS[preset][k], on ? 1 : 0);
        if (on) performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        invalidate();
    }

    void releaseAll() {
        java.util.Arrays.fill(pointerKey, -1);
        for (int i = 0; i < 8; i++) press(i, false);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN && hit(e.getX(), e.getY()) < 0) return false;   // not ours: Wine gets it
        if (a == MotionEvent.ACTION_CANCEL) { releaseAll(); return true; }
        if (a == MotionEvent.ACTION_UP) { releaseAll(); return true; }
        // every pointer picks the key under it, and a finger that slides to a neighbour key moves with it
        boolean[] want = new boolean[8];
        for (int i = 0; i < e.getPointerCount(); i++) {
            if (a == MotionEvent.ACTION_POINTER_UP && i == e.getActionIndex()) { pointerKey[e.getPointerId(i) & 15] = -1; continue; }
            int id = e.getPointerId(i) & 15;
            int k = hit(e.getX(i), e.getY(i));
            if (k >= 0) {
                pointerKey[id] = k;
                want[k] = true;
                // a diagonal: a finger between two direction keys holds both
                if (k < 4) for (int j = 0; j < 4; j++) if (j != k && sameAxis(j, k) == false) {
                    float dx = e.getX(i) - cx[j], dy = e.getY(i) - cy[j], lim = cr[j] * 1.6f;
                    if (dx * dx + dy * dy < lim * lim) want[j] = true;
                }
            } else pointerKey[id] = -1;
        }
        for (int i = 0; i < 8; i++) press(i, want[i]);
        return true;
    }

    private static boolean sameAxis(int a, int b) { return (a < 2) == (b < 2); }

    @Override protected void onDraw(Canvas canvas) {
        for (int i = 0; i < 8; i++) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(down[i] ? 0xccffffff : 0x66000000);
            canvas.drawCircle(cx[i], cy[i], cr[i], paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Ui.dp(getContext(), 2));
            paint.setColor(0xaaffffff);
            canvas.drawCircle(cx[i], cy[i], cr[i], paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(down[i] ? 0xff000000 : 0xffffffff);
            if (i < 4) {
                // an arrow pointing up, down, left or right
                float s = cr[i] * 0.42f;
                android.graphics.Path p = new android.graphics.Path();
                if (i == 0) { p.moveTo(cx[i], cy[i] - s); p.lineTo(cx[i] - s, cy[i] + s * 0.7f); p.lineTo(cx[i] + s, cy[i] + s * 0.7f); }
                else if (i == 1) { p.moveTo(cx[i], cy[i] + s); p.lineTo(cx[i] - s, cy[i] - s * 0.7f); p.lineTo(cx[i] + s, cy[i] - s * 0.7f); }
                else if (i == 2) { p.moveTo(cx[i] - s, cy[i]); p.lineTo(cx[i] + s * 0.7f, cy[i] - s); p.lineTo(cx[i] + s * 0.7f, cy[i] + s); }
                else { p.moveTo(cx[i] + s, cy[i]); p.lineTo(cx[i] - s * 0.7f, cy[i] - s); p.lineTo(cx[i] - s * 0.7f, cy[i] + s); }
                p.close();
                canvas.drawPath(p, paint);
            } else {
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTextSize(cr[i] * 0.62f);
                paint.setFakeBoldText(true);
                canvas.drawText(LABELS[preset][i - 4], cx[i], cy[i] + cr[i] * 0.22f, paint);
            }
        }
    }
}
