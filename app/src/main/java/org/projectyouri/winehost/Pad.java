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
    static final String[] PRESETS = { "Keyboard + stick", "Keyboard list", "Xbox gamepad" };
    private static final int GAMEPAD = 2;

    // gamepad bits (see HOST_API)
    private static final int A = 1, B = 2, X = 4, Y = 8, LB = 16, RB = 32, BACK = 64, START = 128, L3 = 256, R3 = 512,
            UP = 1024, RIGHT = 2048, DOWN = 4096, LEFT = 8192;

    // Movement is sent three ways at once (WASD, arrow keys and the gamepad), so whatever a game listens to works.
    private static final int[][] DIR_KEYS = {
        { KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_W }, { KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_S },
        { KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_A }, { KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_D } };
    private static final int[] DIR_BITS = { UP, DOWN, LEFT, RIGHT };

    private static final int KEY_RECT = 0, CIRCLE = 1, PETAL = 2, STICK = 3, PILL = 4, TRIGGER = 5;

    private static final class Ctl {
        int kind, dir;            // petal: 0 up 1 down 2 left 3 right; pill: 0 back 1 menu; stick/trigger: 0 left, 1 right
        float x, y, w, h;         // centre and size, in screen pixels
        String label = "";
        int[] keys = {};          // keyboard keys sent while it is held
        int bit;                  // a gamepad bit (0 when none)
        int mouse = -1;           // a mouse button: 0 left, 1 right, 2 middle
        boolean[] stickDir = new boolean[4];   // a stick holding up, down, left, right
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
        this.preset = Math.max(0, Math.min(PRESETS.length - 1, preset));
        this.sizePercent = sizePercent;
        setAlpha(opacityPercent / 100f);
        releaseAll();
        build();
        sendPad();
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { build(); }

    // ---- layout (coordinates of a 1612 x 720 screen, scaled to the real one)

    private Ctl add(int kind, float x, float y, float w, float h, String label, int key, int bit, int dir) {
        float s = getHeight() / 720f, k = sizePercent / 100f;
        Ctl c = new Ctl();
        c.kind = kind; c.x = x * getWidth() / 1612f; c.y = y * s; c.w = w * s * k; c.h = h * s * k;
        c.label = label; c.bit = bit; c.dir = dir;
        if (key >= 0) c.keys = new int[] { key };
        ctls.add(c);
        return c;
    }

    private void key(float x, float y, String label, int code) { add(KEY_RECT, x, y, 82, 82, label, code, 0, 0); }

    private void mouse(float x, float y, String label, int button) { add(KEY_RECT, x, y, 82, 82, label, -1, 0, 0).mouse = button; }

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
            petals(496, 528);
            add(CIRCLE, 1393, 432, 98, 98, "Y", -1, Y, 0);
            add(CIRCLE, 1301, 528, 98, 98, "X", -1, X, 0);
            add(CIRCLE, 1489, 528, 98, 98, "B", -1, B, 0);
            add(CIRCLE, 1393, 624, 98, 98, "A", -1, A, 0);
            add(PILL, 750, 655, 90, 46, "", -1, BACK, 0);
            add(PILL, 860, 655, 90, 46, "", -1, START, 1);
        } else if (preset == 0) {
            petals(255, 128);
            add(STICK, 335, 464, 195, 195, "", -1, 0, 0);
            key(47, 192, "TAB", KeyEvent.KEYCODE_TAB);
            key(47, 288, "DEL", KeyEvent.KEYCODE_FORWARD_DEL);
            for (int i = 0; i < 4; i++) key(47, 384 + 96 * i, "F" + (i + 1), KeyEvent.KEYCODE_F1 + i);
            mouse(221, 680, "MRB", 1);
            mouse(317, 680, "MMB", 2);
            mouse(411, 680, "MLB", 0);
            key(750, 680, "ESC", KeyEvent.KEYCODE_ESCAPE);
            key(864, 680, "ENTER", KeyEvent.KEYCODE_ENTER);
            key(1392, 48, "L ALT", KeyEvent.KEYCODE_ALT_LEFT);
            key(1310, 128, "L SHIFT", KeyEvent.KEYCODE_SHIFT_LEFT);
            key(1472, 128, "L CTRL", KeyEvent.KEYCODE_CTRL_LEFT);
            key(1392, 208, "SPACE", KeyEvent.KEYCODE_SPACE);
            for (int i = 0; i < 3; i++) key(1552, 496 - 96 * i, String.valueOf(i + 1), KeyEvent.KEYCODE_1 + i);
            String top = "RQMTV", bottom = "EFGHC";
            for (int i = 0; i < 5; i++) {
                key(1168 + 96 * i, 592, String.valueOf(top.charAt(i)), KeyEvent.KEYCODE_A + top.charAt(i) - 'A');
                key(1168 + 96 * i, 680, String.valueOf(bottom.charAt(i)), KeyEvent.KEYCODE_A + bottom.charAt(i) - 'A');
            }
        } else {
            for (int i = 0; i < 6; i++) {
                add(KEY_RECT, 90 + 64 * i, 64, 64, 64, String.valueOf(i + 1), KeyEvent.KEYCODE_1 + i, 0, 0);
                add(KEY_RECT, 1189 + 64 * i, 64, 64, 64, String.valueOf((char) ('A' + i)), KeyEvent.KEYCODE_A + i, 0, 0);
            }
            key(109, 256, "ESC", KeyEvent.KEYCODE_ESCAPE);
            key(203, 256, "DEL", KeyEvent.KEYCODE_FORWARD_DEL);
            key(109, 352, "TAB", KeyEvent.KEYCODE_TAB);
            dirKey(203, 352, "\u2191", 0);
            dirKey(109, 448, "\u2190", 2);
            dirKey(203, 448, "\u2192", 3);
            key(109, 544, "L SHIFT", KeyEvent.KEYCODE_SHIFT_LEFT);
            dirKey(203, 544, "\u2193", 1);
            key(109, 640, "L CTRL", KeyEvent.KEYCODE_CTRL_LEFT);
            key(203, 640, "L ALT", KeyEvent.KEYCODE_ALT_LEFT);
            mouse(1395, 544, "MRB", 1);
            key(1489, 544, "BKSP", KeyEvent.KEYCODE_DEL);
            key(1395, 640, "SPACE", KeyEvent.KEYCODE_SPACE);
            key(1489, 640, "ENTER", KeyEvent.KEYCODE_ENTER);
        }
    }

    /** An arrow key of the list layout: it sends the arrow, W A S D and the gamepad's direction together. */
    private void dirKey(float x, float y, String label, int dir) {
        Ctl c = add(KEY_RECT, x, y, 82, 82, label, -1, DIR_BITS[dir], 0);
        c.keys = DIR_KEYS[dir];
    }

    /** The four petals of a direction pad around (cx, cy). */
    private void petals(float cx, float cy) {
        float d = 78;
        Ctl u = add(PETAL, cx, cy - d, 90, 100, "", -1, UP, 0);
        Ctl dn = add(PETAL, cx, cy + d, 90, 100, "", -1, DOWN, 1);
        Ctl l = add(PETAL, cx - d, cy, 100, 90, "", -1, LEFT, 2);
        Ctl r = add(PETAL, cx + d, cy, 100, 90, "", -1, RIGHT, 3);
        u.keys = DIR_KEYS[0]; dn.keys = DIR_KEYS[1]; l.keys = DIR_KEYS[2]; r.keys = DIR_KEYS[3];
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
        for (Ctl c : ctls) { c.pointer = -1; c.sx = c.sy = 0; stickKeys(c); if (c.down) press(c, false); }
        sendPad();
        invalidate();   // the keys and stick thumbs are drawn pressed until they are repainted
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) releaseAll();
    }

    @Override protected void onVisibilityChanged(View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        if (visibility != VISIBLE) releaseAll();
    }

    private void press(Ctl c, boolean on) {
        if (c.down == on) return;
        c.down = on;
        for (int k : c.keys) Native.key(k, on ? 1 : 0);
        if (c.mouse >= 0) Native.mouseButton(c.mouse, on ? 1 : 0);
        if (on) performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
    }

    /** A stick also holds the four direction keys while it is pushed past a third of its travel. */
    private void stickKeys(Ctl c) {
        if (c.dir != 0) return;   // only the left stick moves
        boolean[] now = { c.sy < -0.35f, c.sy > 0.35f, c.sx < -0.35f, c.sx > 0.35f };
        for (int d = 0; d < 4; d++) {
            if (now[d] == c.stickDir[d]) continue;
            c.stickDir[d] = now[d];
            for (int k : DIR_KEYS[d]) Native.key(k, now[d] ? 1 : 0);
        }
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
            if (c != null) { c.pointer = -1; c.sx = c.sy = 0; stickKeys(c); }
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
                stickKeys(c);
            } else {
                Ctl n = hit(e.getX(i), e.getY(i));
                if (n != null && n.kind != STICK && n != c) { c.pointer = -1; byPointer[id] = n; n.pointer = id; c = n; }
            }
            want[ctls.indexOf(c)] = c.kind != STICK;
        }
        for (int i = 0; i < ctls.size(); i++) press(ctls.get(i), want[i]);
        sendPad();   // every layout also drives the virtual gamepad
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
