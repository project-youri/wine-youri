package org.projectyouri.winehost;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;

/** Runs in the ":wine" process: Wine lives (and dies) here. */
public class WineActivity extends Activity implements SurfaceHolder.Callback {
    private boolean started, ready;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private SurfaceView view;
    private View preparing;
    private TextView status, logText;
    private Button copyError;
    private View panel;
    private int waited;
    private TextView fps;
    private long lastFrames, lastTime;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String o = getIntent().getStringExtra("orientation");
        setRequestedOrientation("portrait".equals(o) ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                : "auto".equals(o) ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        immersive();
        SurfaceView v = new SurfaceView(this) {
            @Override public boolean onCheckIsTextEditor() { return true; }
            @Override public android.view.inputmethod.InputConnection onCreateInputConnection(android.view.inputmethod.EditorInfo out) {
                // plain text, no suggestions or composing: every typed character goes straight to Wine
                out.inputType = android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                        | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
                out.imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI;
                return new android.view.inputmethod.BaseInputConnection(this, false) {
                    @Override public boolean commitText(CharSequence text, int newCursor) { type(text); return true; }
                    @Override public boolean setComposingText(CharSequence text, int newCursor) { type(text); return true; }
                    @Override public boolean deleteSurroundingText(int before, int after) {
                        for (int k = 0; k < before; k++) tap(KeyEvent.KEYCODE_DEL);
                        for (int k = 0; k < after; k++) tap(KeyEvent.KEYCODE_FORWARD_DEL);
                        return true;
                    }
                    @Override public boolean sendKeyEvent(KeyEvent e) {
                        if (e.getRepeatCount() == 0 || e.getAction() == KeyEvent.ACTION_UP)
                            Native.key(e.getKeyCode(), e.getAction() == KeyEvent.ACTION_DOWN ? 1 : 0);
                        return true;
                    }
                    private void type(CharSequence text) {
                        for (int k = 0; k < text.length(); ) { int cp = Character.codePointAt(text, k); Native.text(cp); k += Character.charCount(cp); }
                    }
                    private void tap(int code) { Native.key(code, 1); Native.key(code, 0); }
                };
            }
        };
        v.setFocusable(true);
        v.setFocusableInTouchMode(true);
        v.getHolder().addCallback(this);
        v.setOnTouchListener((view, e) -> touch(e));
        if (android.os.Build.VERSION.SDK_INT >= 28) {   // draw under the camera cutout: the Surface fills the screen
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        FrameLayout screen = new FrameLayout(this);
        screen.addView(v);
        view = v;
        addPreparing(screen);
        if (getIntent().getBooleanExtra("bubble", true)) addLogBubble(screen);
        addFps(screen);
        addKeyboardButton(screen);
        addExitButton(screen);
        setContentView(screen);
        v.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    @Override public void surfaceCreated(SurfaceHolder h) {
        if (started) { Native.setSurface(h.getSurface()); return; }   // replaced Surface: hand it to Wine
        started = true;
        String abi = Installer.abi();
        File root = new File(getFilesDir(), "winedroid-" + abi + "/" + abi);
        File prefix = new File(getFilesDir(), "prefix");
        File tmp = new File(getFilesDir(), "tmp");
        prefix.mkdirs(); tmp.mkdirs();
        String exe = getIntent().getStringExtra("exe");
        if (exe == null || exe.isEmpty()) exe = "notepad";
        String args = getIntent().getStringExtra("args");
        String env = getIntent().getStringExtra("env");
        int hz = (int) getWindowManager().getDefaultDisplay().getRefreshRate();
        try {
            // a full path: a bare "notepad" is not found by Wine's loader, which then runs it through
            // start.exe as a child process, and only this process has the Surface
            String path = exe;
            if (!exe.contains(":") && !exe.contains("\\") && !exe.contains("/"))
                path = "C:\\windows\\system32\\" + (exe.toLowerCase().endsWith(".exe") ? exe : exe + ".exe");
            String cmd = (path.contains(" ") ? "\"" + path + "\"" : path) + (args == null || args.isEmpty() ? "" : " " + args);
            Native.start(h.getSurface(), root.getPath(), prefix.getPath(), tmp.getPath(), cmd, hz, env, getIntent().getIntExtra("scale", 100));
        } catch (Throwable t) {
            fail(android.util.Log.getStackTraceString(t));
            return;
        }
        ui.postDelayed(this::checkWindow, 1000);
        ui.post(fpsTick);
    }

    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) {}
    @Override public void surfaceDestroyed(SurfaceHolder h) { if (started) Native.setSurface(null); }

    /** Fullscreen like a game: no status or navigation bar until the user swipes from the edge. */
    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) immersive();
    }

    /** Touch on the SurfaceView itself: its coordinates are Surface pixels (the window has insets, e.g. a camera cutout). */
    private boolean touch(MotionEvent e) {
        int a = e.getActionMasked(), i = e.getActionIndex();
        int act = (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_POINTER_DOWN) ? 0
                : (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_POINTER_UP) ? 1
                : a == MotionEvent.ACTION_CANCEL ? 3 : 2;
        // Wine's screen can be smaller than the view (Display scale): map view pixels to Wine pixels
        long size = Native.displaySize();
        float sx = view.getWidth() > 0 && size != 0 ? (float) (size >> 32) / view.getWidth() : 1f;
        float sy = view.getHeight() > 0 && size != 0 ? (float) (size & 0xffffffffL) / view.getHeight() : 1f;
        if (act == 2) { for (int p = 0; p < e.getPointerCount(); p++) Native.touch(2, e.getPointerId(p), e.getX(p) * sx, e.getY(p) * sy); }
        else Native.touch(act, e.getPointerId(i), e.getX(i) * sx, e.getY(i) * sy);
        if (act == 1 || act == 3) checkKeyboardSoon();
        return true;
    }

    private int lastKbd = 0;

    /** After a tap Wine may have focused a text field (it then has a caret): ask the driver, then show or hide the keyboard. */
    private void checkKeyboardSoon() {
        for (int delay : new int[] { 120, 400, 900 })
            ui.postDelayed(() -> {
                Native.text(-1);   // no character: only makes the driver look at the caret
                ui.postDelayed(this::applyKeyboard, 60);
            }, delay);
    }

    private void applyKeyboard() {
        int want = Native.kbd();
        if (want < 0 || want == lastKbd) return;
        lastKbd = want;
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (want == 1) { view.requestFocus(); imm.showSoftInput(view, 0); }
        else imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getRepeatCount() == 0 || e.getAction() == KeyEvent.ACTION_UP)
            Native.key(e.getKeyCode(), e.getAction() == KeyEvent.ACTION_DOWN ? 1 : 0);
        return true;
    }

    /** Light screen over the black Surface until Wine posts its first frame. */
    private void addPreparing(FrameLayout screen) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        l.setBackgroundColor(0xee101014);
        l.setClickable(true);
        status = new TextView(this);
        status.setTextColor(0xffffffff);
        status.setGravity(Gravity.CENTER);
        status.setPadding(32, 32, 32, 32);
        status.setText("Preparing files...\nThe first run takes a while, this is not an error");
        copyError = button("Copy error", this::copyLog);
        copyError.setVisibility(View.GONE);
        l.addView(status);
        l.addView(copyError, new LinearLayout.LayoutParams(-2, -2));
        l.addView(button("Back", () -> {
            new File(Logs.tmp(this), "launched").delete();
            android.os.Process.killProcess(android.os.Process.myPid());
        }), new LinearLayout.LayoutParams(-2, -2));
        l.addView(button("Hide this screen", () -> preparing.setVisibility(View.GONE)), new LinearLayout.LayoutParams(-2, -2));
        screen.addView(preparing = l);
    }

    /** PixelCopy succeeds only once something was posted to the Surface. */
    private void checkWindow() {
        if (ready) return;
        String log = Logs.wine(this);
        if (log.contains("dlopen failed") || log.contains("winehost: ntdll.so:") || log.contains("no __wine_main")) {
            fail(log);
            return;
        }
        /* The SurfaceControl compositor draws in child surfaces, so PixelCopy of the view stays empty: a delivered frame is the sign */
        if (Native.frames() > 0) {
            ready = true;
            preparing.setVisibility(View.GONE);
            Logs.write(new File(Logs.tmp(this), "window-shown"), "");
            return;
        }
        if (++waited == 90) {
            status.setText("Taking longer than usual and no window yet\nCheck or copy the log");
            copyError.setVisibility(View.VISIBLE);
        }
        try {
            PixelCopy.request(view, Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888), result -> {
                if (result != PixelCopy.SUCCESS) { ui.postDelayed(this::checkWindow, 1000); return; }
                ready = true;
                preparing.setVisibility(View.GONE);
                Logs.write(new File(Logs.tmp(this), "window-shown"), "");
            }, ui);
        } catch (IllegalArgumentException e) { ui.postDelayed(this::checkWindow, 1000); }
    }

    private void fail(String error) {
        status.setText("Failed to start\n" + (error.length() > 600 ? error.substring(error.length() - 600) : error));
        copyError.setVisibility(View.VISIBLE);
    }

    /** Draggable bubble on the side; tapping it opens the live log. */
    /** Small round button that shows or hides the Android keyboard for Wine. */
    private void addKeyboardButton(FrameLayout screen) {
        int dp = (int) getResources().getDisplayMetrics().density;
        TextView kb = new TextView(this);
        kb.setText("KB");
        kb.setTextColor(0xffffffff);
        kb.setGravity(Gravity.CENTER);
        GradientDrawable round = new GradientDrawable();
        round.setShape(GradientDrawable.OVAL);
        round.setColor(0xcc2d4b7b);
        kb.setBackground(round);
        kb.setOnClickListener(x -> {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            view.requestFocus();
            imm.toggleSoftInput(android.view.inputmethod.InputMethodManager.SHOW_FORCED, 0);
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(48 * dp, 48 * dp, Gravity.BOTTOM | Gravity.LEFT);
        lp.setMargins(8 * dp, 0, 0, 8 * dp);
        screen.addView(kb, lp);
    }

    /** Round red button above the keyboard button: stops Wine and closes this screen. */
    private void addExitButton(FrameLayout screen) {
        int dp = (int) getResources().getDisplayMetrics().density;
        TextView x = new TextView(this);
        x.setText("\u2715");
        x.setTextColor(0xffffffff);
        x.setTextSize(18);
        x.setGravity(Gravity.CENTER);
        GradientDrawable round = new GradientDrawable();
        round.setShape(GradientDrawable.OVAL);
        round.setColor(0xccc42b1c);
        x.setBackground(round);
        x.setOnClickListener(v -> {
            finishAndRemoveTask();
            Dev.stopWine(this);
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(48 * dp, 48 * dp, Gravity.BOTTOM | Gravity.LEFT);
        lp.setMargins(8 * dp, 0, 0, 64 * dp);
        screen.addView(x, lp);
    }

    private void addLogBubble(FrameLayout screen) {
        int dp = (int) getResources().getDisplayMetrics().density;
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable pbg = new GradientDrawable();
        pbg.setColor(0xe6101014);
        pbg.setCornerRadii(new float[] {16 * dp, 16 * dp, 0, 0, 0, 0, 16 * dp, 16 * dp});
        p.setBackground(pbg);
        p.setClickable(true);   // touches on the panel do not reach Wine
        LinearLayout buttons = new LinearLayout(this);
        // equal width, small insets: "Close" no longer wraps into "Clos e"
        View[] bs = {button("Copy", this::copyLog),
                button("Clear", () -> { Logs.clear(this); logText.setText(""); }),
                button("FPS", () -> fps.setVisibility(fps.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE)),
                button("Close", () -> panel.setVisibility(View.GONE))};
        for (View v : bs) {
            ((com.google.android.material.button.MaterialButton) v).setInsetTop(0);
            ((com.google.android.material.button.MaterialButton) v).setInsetBottom(0);
            ((com.google.android.material.button.MaterialButton) v).setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 40), 1);
            lp.setMargins(Ui.dp(this, 2), Ui.dp(this, 4), Ui.dp(this, 2), Ui.dp(this, 4));
            buttons.addView(v, lp);
        }
        p.addView(buttons);
        logText = new TextView(this);
        logText.setTextColor(0xffdddddd);
        logText.setTextSize(10);
        ScrollView sv = new ScrollView(this);
        sv.addView(logText);
        p.addView(sv);
        p.setVisibility(View.GONE);
        screen.addView(panel = p, new FrameLayout.LayoutParams(
                getResources().getDisplayMetrics().widthPixels / 2, -1, Gravity.RIGHT));

        TextView bubble = new TextView(this);
        bubble.setText("LOG");
        bubble.setTextColor(0xffffffff);
        bubble.setGravity(Gravity.CENTER);
        GradientDrawable round = new GradientDrawable();
        round.setShape(GradientDrawable.OVAL);
        round.setColor(0xcc7b2d3b);
        bubble.setBackground(round);
        bubble.setOnTouchListener(new View.OnTouchListener() {
            float dx, dy, downX, downY;
            boolean moved;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    downX = e.getRawX(); downY = e.getRawY();
                    dx = v.getX() - downX; dy = v.getY() - downY;
                    moved = false;
                } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    moved |= Math.hypot(e.getRawX() - downX, e.getRawY() - downY) > 8 * dp;
                    if (moved) { v.setX(e.getRawX() + dx); v.setY(e.getRawY() + dy); }
                } else if (e.getActionMasked() == MotionEvent.ACTION_UP && !moved) {
                    boolean open = panel.getVisibility() != View.VISIBLE;
                    panel.setVisibility(open ? View.VISIBLE : View.GONE);
                    ui.removeCallbacks(refresh);
                    if (open) refresh.run();
                }
                return true;
            }
        });
        screen.addView(bubble, new FrameLayout.LayoutParams(52 * dp, 52 * dp, Gravity.LEFT | Gravity.CENTER_VERTICAL));
    }

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (panel.getVisibility() != View.VISIBLE) return;
            String now = Logs.wine(WineActivity.this);
            if (!now.contentEquals(logText.getText())) logText.setText(now);
            ui.postDelayed(this, 1000);
        }
    };

    private void copyLog() {
        new Thread(() -> {
            String all = Logs.all(this);
            runOnUiThread(() -> Logs.copy(this, all));
        }).start();
    }

    private android.widget.Button button(String text, Runnable action) {
        com.google.android.material.button.MaterialButton b =
                Ui.button(this, Ui.TONAL, text, v -> action.run());
        b.setSingleLine(true);
        return b;
    }

    /** Frames shown per second, counted by the display driver (software and OpenGL; Vulkan is not counted yet). */
    private void addFps(FrameLayout screen) {
        fps = new TextView(this);
        fps.setTextColor(0xff00ff66);
        fps.setTextSize(12);
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(0xaa000000);
        pill.setCornerRadius(Ui.dp(this, 12));
        fps.setBackground(pill);
        fps.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4));
        fps.setText("-- FPS");
        fps.setVisibility(getIntent().getBooleanExtra("fps", true) ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.LEFT);
        flp.setMargins(Ui.dp(this, 8), Ui.dp(this, 8), 0, 0);
        screen.addView(fps, flp);
    }

    private final Runnable fpsTick = new Runnable() {
        @Override public void run() {
            long f = Native.frames(), now = SystemClock.elapsedRealtime();
            if (f < 0) fps.setText("FPS n/a (update Winedroid)");
            else {
                if (lastTime != 0 && now > lastTime)
                    fps.setText(String.format(java.util.Locale.US, "%.0f FPS", (f - lastFrames) * 1000f / (now - lastTime)));
                lastFrames = f;
                lastTime = now;
            }
            ui.postDelayed(this, 500);
        }
    };
}
