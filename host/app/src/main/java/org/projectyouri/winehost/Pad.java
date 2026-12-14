package org.projectyouri.winehost;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

/**
 * On-screen controls drawn like the ones in GameHub: dark keys with a grey outline, a four-petal direction pad and
 * analog sticks. Three layouts send keyboard keys; the fourth is an Xbox gamepad that Windows sees as a real controller.
 * A touch that lands on no control is not taken, so it goes on to Wine as mouse.
 */
final class Pad extends View {
    static final String[] PRESETS = { "Arrows + Z X C", "Arrows + Enter Esc", "WASD + Space E", "Xbox gamepad" };
    private static final int GAMEPAD = 3;

    // gamepad bits (see HOST_API)
    private static final int A = 1, B = 2, X = 4, Y = 8, LB = 16, RB = 32, BACK = 64, START = 128, L3 = 256, R3 = 512,
            UP = 1024, RIGHT = 2048, DOWN = 4096, LEFT = 8192;

    private static final int[][] KEYS = {   // up, down, left, right, 4 buttons (top, left, right, bottom)
        { KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
          KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_Z, KeyEvent.KEYCODE_X },
        { KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
          KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_ESCAPE },
        { KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_D,
          KeyEvent.KEYCODE_Q, KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_E },
    };
    private static final String[][] LABELS = {
        { "C", "SHIFT", "Z", "X" }, { "SPACE", "SHIFT", "ENTER", "ESC" }, { "Q", "SHIFT", "SPACE", "E" } };

    private static final int KEY_RECT = 0, CIRCLE = 1, PETAL = 2, STICK = 3, PILL = 4, TRIGGER = 5;

    private static final class Ctl {
        int kind, dir;            // petal: 0 up 1 down 2 left 3 right; pill: 0 back 1 menu; stick/trigger: 0 left, 1 right
        float x, y, w, h;         // centre and size, in screen pixels
        String label = "";
        int key = -1, bit;        // a keyboard key, or a gamepad bit (0 when none)
        float sx, sy;             // stick deflection -1..1
        int pointer = -1;
        boolean down;
    }

    private final java.util.ArrayList<Ctl> ctls = new java.util.ArrayList<>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final Ctl[] byPointer = new Ctl[16];
    private int preset, sizePercent = 100;

    Pad(Context c) { super(c); }

    void configure(int preset, int sizePercent, int opacityPercent) {
        boolean wasPad = this.preset == GAMEPAD;
        this.preset = Math.max(0, Math.min(PRESETS.length - 1, preset));
        this.sizePercent = sizePercent;
        setAlpha(opacityPercent / 100f);
        releaseAll();
        if (wasPad && this.preset != GAMEPAD) Native.padOff();
        build();
        if (this.preset == GAMEPAD) sendPad();
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { build(); }

    // ---- layout (coordinates of a 1612 x 720 screen, scaled to the real one)

    private Ctl add(int kind, float x, float y, float w, float h, String label, int key, int bit, int dir) {
        float s = getHeight() / 720f, k = sizePercent / 100f;
        Ctl c = new Ctl();
        c.kind = kind; c.x = x * getWidth() / 1612f; c.y = y * s; c.w = w * s * k; c.h = h * s * k;
        c.label = label; c.key = key; c.bit = bit; c.dir = dir;
        ctls.add(c);
        return c;
    }

    private void build() {
        ctls.clear();
        if (getWidth() == 0 || getHeight() == 0) return;
        if (preset == GAMEPAD) {
            add(TRIGGER, 160, 128, 130, 66, "LT", -1, 0, 0);
            add(KEY_RECT, 160, 224, 130, 66, "LB", -1, LB, 0);
            add(TRIGGER, 1422, 128, 130, 66, "RT", -1, 0, 1);
            add(KEY_RECT, 1422, 224, 130, 66, "RB", -1, RB, 0);
            add(CIRCLE, 127, 368, 78, 78, "L3", -1, L3, 0);
            add(CIRCLE, 1503, 368, 78, 78, "R3", -1, R3, 0);
            add(STICK, 240, 528, 195, 195, "", -1, 0, 0);
            add(STICK, 1103, 528, 195, 195, "", -1, 0, 1);
            petals(496, 528, -1, UP, DOWN, LEFT, RIGHT);
            add(CIRCLE, 1393, 432, 98, 98, "Y", -1, Y, 0);
            add(CIRCLE, 1301, 528, 98, 98, "X", -1, X, 0);
            add(CIRCLE, 1489, 528, 98, 98, "B", -1, B, 0);
            add(CIRCLE, 1393, 624, 98, 98, "A", -1, A, 0);
            add(PILL, 750, 655, 90, 46, "", -1, BACK, 0);
            add(PILL, 860, 655, 90, 46, "", -1, START, 1);
        } else {
            int[] k = KEYS[preset];
            String[] l = LABELS[preset];
            petals(255, 128, 0, k[0], k[1], k[2], k[3]);
            // four keys in a diamond, wide enough for a word
            add(KEY_RECT, 1440, 430, 150, 84, l[0], k[4], 0, 0);
            add(KEY_RECT, 1300, 540, 150, 84, l[1], k[5], 0, 0);
            add(KEY_RECT, 1580, 540, 150, 84, l[2], k[6], 0, 0);
            add(KEY_RECT, 1440, 650, 150, 84, l[3], k[7], 0, 0);
            add(KEY_RECT, 750, 680, 82, 80, "ESC", KeyEvent.KEYCODE_ESCAPE, 0, 0);
            add(KEY_RECT, 864, 680, 82, 80, "ENTER", KeyEvent.KEYCODE_ENTER, 0, 0);
        }
    }

    /** The four petals of a direction pad around (cx, cy): keys when preset != gamepad, otherwise gamepad bits. */
    private void petals(float cx, float cy, int mode, int up, int down, int left, int right) {
        float d = 78;
        if (mode < 0) {
            add(PETAL, cx, cy - d, 56, 100, "", -1, up, 0);
            add(PETAL, cx, cy + d, 56, 100, "", -1, down, 1);
            add(PETAL, cx - d, cy, 100, 56, "", -1, left, 2);
            add(PETAL, cx + d, cy, 100, 56, "", -1, right, 3);
        } else {
            add(PETAL, cx, cy - d, 90, 100, "", up, 0, 0);
            add(PETAL, cx, cy + d, 90, 100, "", down, 0, 1);
            add(PETAL, cx - d, cy, 100, 90, "", left, 0, 2);
            add(PETAL, cx + d, cy, 100, 90, "", right, 0, 3);
        }
    }

    // ---- input

    private Ctl hit(float px, float py) {
        for (int i = ctls.size() - 1; i >= 0; i--) {
            Ctl c = ctls.get(i);
            float hw = c.w / 2 + Ui.dp(getContext(), 4), hh = c.h / 2 + Ui.dp(getContext(), 4);
            if (c.kind == CIRCLE || c.kind == STICK) { hw = hh = Math.max(hw, hh); float dx = px - c.x, dy = py - c.y; if (dx * dx + dy * dy <= hw * hw) return c; }
            else if (Math.abs(px - c.x) <= hw && Math.abs(py - c.y) <= hh) return c;
        }
        return null;
    }

    private void releaseAll() {
        java.util.Arrays.fill(byPointer, null);
        for (Ctl c : ctls) { c.pointer = -1; c.sx = c.sy = 0; if (c.down) press(c, false); }
        if (preset == GAMEPAD) sendPad();
    }

    private void press(Ctl c, boolean on) {
        if (c.down == on) return;
        c.down = on;
        if (c.key >= 0) Native.key(c.key, on ? 1 : 0);
        if (on) performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
    }

    private void sendPad() {
        int bits = 0, lx = 0, ly = 0, rx = 0, ry = 0, lt = 0, rt = 0;
        for (Ctl c : ctls) {
            if (c.kind == STICK) {
                int vx = Math.round(c.sx * 32767), vy = Math.round(c.sy * 32767);
                if (c.dir == 0) { lx = vx; ly = vy; } else { rx = vx; ry = vy; }
            } else if (c.down) {
                if (c.kind == TRIGGER) { if (c.dir == 0) lt = 32767; else rt = 32767; }
                else bits |= c.bit;
            }
        }
        Native.padState(bits, lx, ly, rx, ry, lt, rt);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked(), ai = e.getActionIndex();
        if (a == MotionEvent.ACTION_DOWN && hit(e.getX(), e.getY()) == null) return false;   // not ours: Wine gets it
        if (a == MotionEvent.ACTION_CANCEL || a == MotionEvent.ACTION_UP) { releaseAll(); return true; }
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_POINTER_DOWN) {
            Ctl c = hit(e.getX(ai), e.getY(ai));
            int id = e.getPointerId(ai) & 15;
            if (c != null && c.pointer < 0 || (c != null && c.kind != STICK)) { byPointer[id] = c; c.pointer = id; }
        }
        if (a == MotionEvent.ACTION_POINTER_UP) {
            int id = e.getPointerId(ai) & 15;
            Ctl c = byPointer[id];
            byPointer[id] = null;
            if (c != null) { c.pointer = -1; c.sx = c.sy = 0; }
        }
        // every pointer: sticks follow the finger, keys slide to the neighbour under it
        boolean[] want = new boolean[ctls.size()];
        for (int i = 0; i < e.getPointerCount(); i++) {
            if (a == MotionEvent.ACTION_POINTER_UP && i == ai) continue;
            int id = e.getPointerId(i) & 15;
            Ctl c = byPointer[id];
            if (c == null) continue;
            if (c.kind == STICK) {
                float r = c.w / 2, dx = (e.getX(i) - c.x) / r, dy = (e.getY(i) - c.y) / r, len = (float) Math.hypot(dx, dy);
                if (len > 1) { dx /= len; dy /= len; }
                c.sx = dx; c.sy = dy;
            } else {
                Ctl n = hit(e.getX(i), e.getY(i));
                if (n != null && n.kind != STICK && n != c) { c.pointer = -1; byPointer[id] = n; n.pointer = id; c = n; }
            }
            want[ctls.indexOf(c)] = c.kind != STICK;
        }
        for (int i = 0; i < ctls.size(); i++) press(ctls.get(i), want[i]);
        if (preset == GAMEPAD) sendPad();
        invalidate();
        return true;
    }

    // ---- drawing

    private void outline(Ctl c, boolean fill) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(c.down ? 0xee5a5a5a : 0xcc151515);
        if (fill) drawShape(c);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2, getHeight() / 300f));
        paint.setColor(c.down ? 0xffd0d0d0 : 0xff6a6a6a);
        drawShape(c);
    }

    private void drawShape(Ctl c) {
        Canvas cv = canvasRef;
        if (c.kind == CIRCLE) cv.drawCircle(c.x, c.y, c.w / 2, paint);
        else {
            rect.set(c.x - c.w / 2, c.y - c.h / 2, c.x + c.w / 2, c.y + c.h / 2);
            float r = c.kind == PILL ? c.h / 2 : getHeight() / 70f;
            cv.drawRoundRect(rect, r, r, paint);
        }
    }

    private Canvas canvasRef;

    private void text(Ctl c) {
        if (c.label.isEmpty()) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(c.down ? 0xffffffff : 0xffa8a8a8);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setFakeBoldText(false);
        float size = Math.min(c.h * 0.42f, c.w * 0.6f);
        paint.setTextSize(size);
        while (paint.measureText(c.label) > c.w * 0.86f && size > 8) paint.setTextSize(size -= 2);
        canvasRef.drawText(c.label, c.x, c.y + size * 0.35f, paint);
    }

    private void petal(Ctl c) {
        float hw = c.dir < 2 ? c.w / 2 : c.h / 2, len = c.dir < 2 ? c.h / 2 : c.w / 2;   // half the width across, half the length along
        float notch = len * 0.55f;
        // drawn pointing up, around (0,0), then turned
        path.reset();
        path.moveTo(-hw, -len);
        path.lineTo(hw, -len);
        path.lineTo(hw, len - notch);
        path.lineTo(0, len);
        path.lineTo(-hw, len - notch);
        path.close();
        android.graphics.Matrix m = new android.graphics.Matrix();
        float rot = c.dir == 0 ? 0 : c.dir == 1 ? 180 : c.dir == 2 ? -90 : 90;
        m.postRotate(rot);
        m.postTranslate(c.x, c.y);
        path.transform(m);
        paint.setPathEffect(new CornerPathEffect(getHeight() / 60f));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(c.down ? 0xee5a5a5a : 0xcc151515);
        canvasRef.drawPath(path, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2, getHeight() / 300f));
        paint.setColor(c.down ? 0xffd0d0d0 : 0xff6a6a6a);
        canvasRef.drawPath(path, paint);
        paint.setPathEffect(null);
    }

    private void stick(Ctl c) {
        float r = c.w / 2;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x66101010);
        canvasRef.drawCircle(c.x, c.y, r, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2, getHeight() / 300f));
        paint.setColor(0xff6a6a6a);
        canvasRef.drawCircle(c.x, c.y, r, paint);
        float kx = c.x + c.sx * r * 0.45f, ky = c.y + c.sy * r * 0.45f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(c.pointer >= 0 ? 0xee3a3a3a : 0xcc151515);
        canvasRef.drawCircle(kx, ky, r * 0.52f, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(0xff7a7a7a);
        canvasRef.drawCircle(kx, ky, r * 0.52f, paint);
    }

    private void pillGlyph(Ctl c) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(c.down ? 0xffffffff : 0xffb0b0b0);
        paint.setStrokeWidth(Math.max(2, getHeight() / 300f));
        float u = c.h * 0.22f;
        if (c.dir == 1) for (int i = -1; i <= 1; i++) canvasRef.drawLine(c.x - u * 1.2f, c.y + i * u * 0.8f, c.x + u * 1.2f, c.y + i * u * 0.8f, paint);
        else {
            canvasRef.drawRect(c.x - u * 1.3f, c.y - u * 0.4f, c.x + u * 0.4f, c.y + u * 1.1f, paint);
            canvasRef.drawRect(c.x - u * 0.4f, c.y - u * 1.1f, c.x + u * 1.3f, c.y + u * 0.4f, paint);
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        canvasRef = canvas;
        for (Ctl c : ctls) {
            switch (c.kind) {
                case PETAL: petal(c); break;
                case STICK: stick(c); break;
                case PILL: outline(c, true); pillGlyph(c); break;
                default: outline(c, true); text(c); break;
            }
        }
    }
}
