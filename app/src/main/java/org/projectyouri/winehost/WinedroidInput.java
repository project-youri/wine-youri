package org.projectyouri.winehost;

import android.view.KeyEvent;

import com.winlator.cmod.inputcontrols.ControlsProfile;
import com.winlator.cmod.inputcontrols.ExternalController;
import com.winlator.cmod.inputcontrols.GamepadState;
import com.winlator.cmod.widget.InputControlsView;
import com.winlator.cmod.widget.InputTarget;
import com.winlator.cmod.winhandler.MouseEventFlags;
import com.winlator.cmod.xserver.Pointer;
import com.winlator.cmod.xserver.XKeycode;

import java.util.EnumMap;

/** Feeds the touch and on-screen control views into Wine running on Winedroid. */
public final class WinedroidInput implements InputTarget {
    private static final EnumMap<XKeycode, Integer> KEYS = new EnumMap<>(XKeycode.class);
    static {
        for (char c = 'A'; c <= 'Z'; c++) KEYS.put(XKeycode.valueOf("KEY_" + c), KeyEvent.KEYCODE_A + (c - 'A'));
        for (int d = 0; d <= 9; d++) {
            KEYS.put(XKeycode.valueOf("KEY_" + d), KeyEvent.KEYCODE_0 + d);
            KEYS.put(XKeycode.valueOf("KEY_KP_" + d), KeyEvent.KEYCODE_NUMPAD_0 + d);
        }
        for (int f = 1; f <= 12; f++) KEYS.put(XKeycode.valueOf("KEY_F" + f), KeyEvent.KEYCODE_F1 + (f - 1));
        KEYS.put(XKeycode.KEY_ESC, KeyEvent.KEYCODE_ESCAPE);
        KEYS.put(XKeycode.KEY_MINUS, KeyEvent.KEYCODE_MINUS);
        KEYS.put(XKeycode.KEY_EQUAL, KeyEvent.KEYCODE_EQUALS);
        KEYS.put(XKeycode.KEY_BKSP, KeyEvent.KEYCODE_DEL);
        KEYS.put(XKeycode.KEY_TAB, KeyEvent.KEYCODE_TAB);
        KEYS.put(XKeycode.KEY_BRACKET_LEFT, KeyEvent.KEYCODE_LEFT_BRACKET);
        KEYS.put(XKeycode.KEY_BRACKET_RIGHT, KeyEvent.KEYCODE_RIGHT_BRACKET);
        KEYS.put(XKeycode.KEY_ENTER, KeyEvent.KEYCODE_ENTER);
        KEYS.put(XKeycode.KEY_KP_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER);
        KEYS.put(XKeycode.KEY_CTRL_L, KeyEvent.KEYCODE_CTRL_LEFT);
        KEYS.put(XKeycode.KEY_CTRL_R, KeyEvent.KEYCODE_CTRL_RIGHT);
        KEYS.put(XKeycode.KEY_SHIFT_L, KeyEvent.KEYCODE_SHIFT_LEFT);
        KEYS.put(XKeycode.KEY_SHIFT_R, KeyEvent.KEYCODE_SHIFT_RIGHT);
        KEYS.put(XKeycode.KEY_ALT_L, KeyEvent.KEYCODE_ALT_LEFT);
        KEYS.put(XKeycode.KEY_ALT_R, KeyEvent.KEYCODE_ALT_RIGHT);
        KEYS.put(XKeycode.KEY_SEMICOLON, KeyEvent.KEYCODE_SEMICOLON);
        KEYS.put(XKeycode.KEY_APOSTROPHE, KeyEvent.KEYCODE_APOSTROPHE);
        KEYS.put(XKeycode.KEY_GRAVE, KeyEvent.KEYCODE_GRAVE);
        KEYS.put(XKeycode.KEY_BACKSLASH, KeyEvent.KEYCODE_BACKSLASH);
        KEYS.put(XKeycode.KEY_COMMA, KeyEvent.KEYCODE_COMMA);
        KEYS.put(XKeycode.KEY_PERIOD, KeyEvent.KEYCODE_PERIOD);
        KEYS.put(XKeycode.KEY_SLASH, KeyEvent.KEYCODE_SLASH);
        KEYS.put(XKeycode.KEY_SPACE, KeyEvent.KEYCODE_SPACE);
        KEYS.put(XKeycode.KEY_CAPS_LOCK, KeyEvent.KEYCODE_CAPS_LOCK);
        KEYS.put(XKeycode.KEY_NUM_LOCK, KeyEvent.KEYCODE_NUM_LOCK);
        KEYS.put(XKeycode.KEY_SCROLL_LOCK, KeyEvent.KEYCODE_SCROLL_LOCK);
        KEYS.put(XKeycode.KEY_KP_MULTIPLY, KeyEvent.KEYCODE_NUMPAD_MULTIPLY);
        KEYS.put(XKeycode.KEY_KP_SUBTRACT, KeyEvent.KEYCODE_NUMPAD_SUBTRACT);
        KEYS.put(XKeycode.KEY_KP_ADD, KeyEvent.KEYCODE_NUMPAD_ADD);
        KEYS.put(XKeycode.KEY_KP_DIVIDE, KeyEvent.KEYCODE_NUMPAD_DIVIDE);
        KEYS.put(XKeycode.KEY_KP_DEL, KeyEvent.KEYCODE_NUMPAD_DOT);
        KEYS.put(XKeycode.KEY_HOME, KeyEvent.KEYCODE_MOVE_HOME);
        KEYS.put(XKeycode.KEY_END, KeyEvent.KEYCODE_MOVE_END);
        KEYS.put(XKeycode.KEY_PRIOR, KeyEvent.KEYCODE_PAGE_UP);
        KEYS.put(XKeycode.KEY_NEXT, KeyEvent.KEYCODE_PAGE_DOWN);
        KEYS.put(XKeycode.KEY_INSERT, KeyEvent.KEYCODE_INSERT);
        KEYS.put(XKeycode.KEY_DEL, KeyEvent.KEYCODE_FORWARD_DEL);
        KEYS.put(XKeycode.KEY_UP, KeyEvent.KEYCODE_DPAD_UP);
        KEYS.put(XKeycode.KEY_DOWN, KeyEvent.KEYCODE_DPAD_DOWN);
        KEYS.put(XKeycode.KEY_LEFT, KeyEvent.KEYCODE_DPAD_LEFT);
        KEYS.put(XKeycode.KEY_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT);
    }

    private InputControlsView controls;
    private float px, py;
    private final boolean[] down = new boolean[3];

    void attach(InputControlsView v) { controls = v; }

    private static int width() { long s = Native.displaySize(); return s == 0 ? 1280 : (int) (s >> 32); }
    private static int height() { long s = Native.displaySize(); return s == 0 ? 720 : (int) (s & 0xffffffffL); }

    interface Moved { void at(float x, float y); }
    private Moved moved;
    void onMoved(Moved m) { moved = m; if (m != null) m.at(px, py); }

    /** Puts the pointer in the middle of the screen. */
    void center() { moveTo(width() / 2f, height() / 2f); }

    private void moveTo(float x, float y) {
        px = Math.max(0, Math.min(width() - 1, x));
        py = Math.max(0, Math.min(height() - 1, y));
        Native.mouseMove(px, py);
        if (moved != null) moved.at(px, py);
    }

    private void button(int idx, boolean pressed) {
        if (idx < 0 || idx > 2) return;
        down[idx] = pressed;
        Native.mouseButton(idx, pressed ? 1 : 0);
    }

    private static int buttonIndex(Pointer.Button b) {
        switch (b) {
            case BUTTON_LEFT: return 0;
            case BUTTON_RIGHT: return 1;
            case BUTTON_MIDDLE: return 2;
            default: return -1;
        }
    }

    private boolean relative;
    @Override public boolean isRelativeMouseMovement() { return relative; }
    @Override public void setRelativeMouseMovement(boolean on) { relative = on; }
    @Override public void setSimulateTouchScreen(boolean simulate) { }

    @Override public void mouseEvent(int flags, int dx, int dy, int wheelDelta) {
        if ((flags & MouseEventFlags.MOVE) != 0) moveTo(px + dx, py + dy);
        if ((flags & MouseEventFlags.LEFTDOWN) != 0) button(0, true);
        if ((flags & MouseEventFlags.LEFTUP) != 0) button(0, false);
        if ((flags & MouseEventFlags.RIGHTDOWN) != 0) button(1, true);
        if ((flags & MouseEventFlags.RIGHTUP) != 0) button(1, false);
        if ((flags & MouseEventFlags.MIDDLEDOWN) != 0) button(2, true);
        if ((flags & MouseEventFlags.MIDDLEUP) != 0) button(2, false);
        if ((flags & MouseEventFlags.WHEEL) != 0 && wheelDelta != 0) Native.scroll(0, wheelDelta > 0 ? 1 : -1);
    }

    @Override public void injectPointerMove(int x, int y) { moveTo(x, y); }
    @Override public void injectPointerWarp(int x, int y) { moveTo(x, y); }
    @Override public void injectPointerMoveDelta(int dx, int dy) { moveTo(px + dx, py + dy); }

    @Override public void injectPointerButtonPress(Pointer.Button b) {
        if (b == Pointer.Button.BUTTON_SCROLL_UP) Native.scroll(0, 1);
        else if (b == Pointer.Button.BUTTON_SCROLL_DOWN) Native.scroll(0, -1);
        else button(buttonIndex(b), true);
    }

    @Override public void injectPointerButtonRelease(Pointer.Button b) { button(buttonIndex(b), false); }

    @Override public boolean isButtonPressed(Pointer.Button b) {
        int i = buttonIndex(b);
        return i >= 0 && down[i];
    }

    @Override public void injectKeyPress(XKeycode k) { Integer c = KEYS.get(k); if (c != null) Native.key(c, 1); }
    @Override public void injectKeyRelease(XKeycode k) { Integer c = KEYS.get(k); if (c != null) Native.key(c, 0); }

    @Override public int screenWidth() { return width(); }
    @Override public int screenHeight() { return height(); }
    @Override public boolean isIntegerScaling() { return false; }
    @Override public boolean isFullscreen() { return true; }

    @Override public void sendGamepadState(ExternalController controller) {
        GamepadState g;
        if (controller != null) g = controller.state;
        else {
            ControlsProfile p = controls == null ? null : controls.getProfile();
            if (p == null || !p.isVirtualGamepad()) { Native.padOff(); return; }
            g = p.getGamepadState();
        }
        int bits = g.buttons & 0x3ff;
        for (int i = 0; i < 4; i++) if (g.dpad[i]) bits |= 1 << (10 + i);
        Native.padState(bits, Math.round(g.thumbLX * 32767), Math.round(g.thumbLY * 32767),
                Math.round(g.thumbRX * 32767), Math.round(g.thumbRY * 32767),
                Math.round(g.triggerL * 32767), Math.round(g.triggerR * 32767));
    }
}
