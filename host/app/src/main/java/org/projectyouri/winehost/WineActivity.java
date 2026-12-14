package org.projectyouri.winehost;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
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
import android.widget.TextView;

import java.io.File;

/** Runs in the ":wine" process: Wine lives (and dies) here. */
public class WineActivity extends Activity implements SurfaceHolder.Callback {
    private boolean started, ready;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private SurfaceView view;
    private View preparing;
    private TextView status;
    private Button copyError;
    private GameMenu menu;
    private boolean autoKbd = true;
    private int waited;
    
    // --- HUD Variables ---
    private LinearLayout hudContainer;
    private TextView fpsText, ramText;
    private long lastFrames, lastTime;
    private boolean isHudVertical = true;
    private float dX, dY;
    // ---------------------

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
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        if (Build.VERSION.SDK_INT >= 29)
            v.addOnLayoutChangeListener((x, l, t, r, bt, ol, ot, or, ob) -> {
                int h = bt - t, strip = Math.min(h, Ui.dp(this, 200));
                v.setSystemGestureExclusionRects(java.util.Collections.singletonList(
                        new android.graphics.Rect(0, (h - strip) / 2, Ui.dp(this, 32), (h + strip) / 2)));
            });
        FrameLayout screen = new FrameLayout(this);
        screen.addView(v);
        view = v;
        addPreparing(screen);
        addHud(screen); // إضافة شاشة المعلومات الجديدة
        menu = new GameMenu(this, screen, getIntent().getBooleanExtra("bubble", true));
        setContentView(screen);
        v.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    @Override public void surfaceCreated(SurfaceHolder h) {
        if (started) { Native.setSurface(h.getSurface()); return; }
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
        String audioEnv = "WINE_AUDIO_DRIVER=aaudio\nWINE_DEFAULT_VOLUME=1.0";
        if (env == null || env.isEmpty()) {
            env = audioEnv;
        } else {
            env = env + "\n" + audioEnv;
        }

        int hz = (int) getWindowManager().getDefaultDisplay().getRefreshRate();
        try {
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
        ui.post(hudTick);
    }

    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) {}
    @Override public void surfaceDestroyed(SurfaceHolder h) { if (started) Native.setSurface(null); }

    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) immersive();
    }

    private boolean touch(MotionEvent e) {
        if (menu.edgeSwipe(e)) return true;
        int a = e.getActionMasked(), i = e.getActionIndex();
        int act = (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_POINTER_DOWN) ? 0
                : (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_POINTER_UP) ? 1
                : a == MotionEvent.ACTION_CANCEL ? 3 : 2;
        long size = Native.displaySize();
        float sx = view.getWidth() > 0 && size != 0 ? (float) (size >> 32) / view.getWidth() : 1f;
        float sy = view.getHeight() > 0 && size != 0 ? (float) (size & 0xffffffffL) / view.getHeight() : 1f;
        if (act == 2) { for (int p = 0; p < e.getPointerCount(); p++) Native.touch(2, e.getPointerId(p), e.getX(p) * sx, e.getY(p) * sy); }
        else Native.touch(act, e.getPointerId(i), e.getX(i) * sx, e.getY(i) * sy);
        if (act == 1 || act == 3) checkKeyboardSoon();
        return true;
    }

    private int lastKbd = 0;

    private void checkKeyboardSoon() {
        for (int delay : new int[] { 120, 400, 900 })
            ui.postDelayed(() -> {
                Native.text(-1);
                ui.postDelayed(this::applyKeyboard, 60);
            }, delay);
    }

    private void applyKeyboard() {
        int want = Native.kbd();
        if (!autoKbd || want < 0 || want == lastKbd) return;
        lastKbd = want;
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (want == 1) { view.requestFocus(); imm.showSoftInput(view, 0); }
        else imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
    }

    boolean autoKeyboard() { return autoKbd; }
    void setAutoKeyboard(boolean on) { autoKbd = on; }
    boolean hudShown() { return hudContainer.getVisibility() == View.VISIBLE; }
    void showHud(boolean on) { hudContainer.setVisibility(on ? View.VISIBLE : View.GONE); }

    void toggleKeyboard() {
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        view.requestFocus();
        imm.toggleSoftInput(android.view.inputmethod.InputMethodManager.SHOW_FORCED, 0);
    }

    void exitWine() {
        finishAndRemoveTask();
        Dev.stopWine(this);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) menu.toggle();
            return true;
        }
        if (e.getRepeatCount() == 0 || e.getAction() == KeyEvent.ACTION_UP)
            Native.key(e.getKeyCode(), e.getAction() == KeyEvent.ACTION_DOWN ? 1 : 0);
        return true;
    }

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

    // --- إضافة وتصميم شاشة المعلومات (HUD) ---
    private void addHud(FrameLayout screen) {
        hudContainer = new LinearLayout(this);
        hudContainer.setOrientation(LinearLayout.VERTICAL); // يبدأ عمودياً
        hudContainer.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        
        // تصميم الخلفية (مستطيل داكن بحواف دائرية)
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xAA000000); // أسود بشفافية
        bg.setCornerRadius(Ui.dp(this, 8));
        hudContainer.setBackground(bg);

        // نص الفريمات
        fpsText = new TextView(this);
        fpsText.setTextColor(0xFF00FF66); // أخضر
        fpsText.setTextSize(11);
        fpsText.setTypeface(android.graphics.Typeface.MONOSPACE);
        fpsText.setText("FPS: --");
        
        // نص الرام
        ramText = new TextView(this);
        ramText.setTextColor(0xFFFFFFFF); // أبيض
        ramText.setTextSize(11);
        ramText.setTypeface(android.graphics.Typeface.MONOSPACE);
        ramText.setText("RAM: --");
        ramText.setPadding(0, Ui.dp(this, 2), 0, 0); // مسافة بين النصين

        hudContainer.addView(fpsText);
        hudContainer.addView(ramText);

        // تحديد الموقع الافتراضي (أعلى اليسار)
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.LEFT);
        flp.setMargins(Ui.dp(this, 16), Ui.dp(this, 16), 0, 0);
        screen.addView(hudContainer, flp);

        // إخفاء أو إظهار بناءً على الإعدادات
        hudContainer.setVisibility(getIntent().getBooleanExtra("fps", true) ? View.VISIBLE : View.GONE);

        // --- إضافة ميزة السحب (Drag & Drop) والضغط المطول ---
        hudContainer.setOnTouchListener(new View.OnTouchListener() {
            private long lastClickTime = 0;
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) v.getLayoutParams();
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        dX = params.leftMargin - event.getRawX();
                        dY = params.topMargin - event.getRawY();
                        
                        // كشف الضغطة المطولة لتغيير الاتجاه
                        long clickTime = System.currentTimeMillis();
                        if (clickTime - lastClickTime < 300) { // Double tap
                            if (isHudVertical) {
                                hudContainer.setOrientation(LinearLayout.HORIZONTAL);
                                ramText.setPadding(Ui.dp(WineActivity.this, 12), 0, 0, 0);
                            } else {
                                hudContainer.setOrientation(LinearLayout.VERTICAL);
                                ramText.setPadding(0, Ui.dp(WineActivity.this, 2), 0, 0);
                            }
                            isHudVertical = !isHudVertical;
                        }
                        lastClickTime = clickTime;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        params.leftMargin = (int) (event.getRawX() + dX);
                        params.topMargin = (int) (event.getRawY() + dY);
                        // منع الخروج عن الشاشة
                        params.leftMargin = Math.max(0, Math.min(params.leftMargin, screen.getWidth() - v.getWidth()));
                        params.topMargin = Math.max(0, Math.min(params.topMargin, screen.getHeight() - v.getHeight()));
                        v.setLayoutParams(params);
                        return true;
                }
                return false;
            }
        });
    }

    // تحديث الأرقام كل نصف ثانية
    private final Runnable hudTick = new Runnable() {
        @Override public void run() {
            long f = Native.frames(), now = SystemClock.elapsedRealtime();
            if (f < 0) fpsText.setText("FPS: N/A");
            else {
                if (lastTime != 0 && now > lastTime) {
                    long currentFps = (long) ((f - lastFrames) * 1000f / (now - lastTime));
                    fpsText.setText("FPS: " + currentFps);
                }
                lastFrames = f;
                lastTime = now;
            }
            
            // حساب استهلاك الرام
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            ActivityManager activityManager = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (activityManager != null) {
                activityManager.getMemoryInfo(mi);
                long usedMemInMB = (mi.totalMem - mi.availMem) / 1048576L;
                long totalMemInMB = mi.totalMem / 1048576L;
                int percent = (int) ((usedMemInMB * 100) / totalMemInMB);
                ramText.setText("RAM: " + percent + "% (" + usedMemInMB + "MB)");
            }
            
            ui.postDelayed(this, 500);
        }
    };

    private void checkWindow() {
        if (ready) return;
        String log = Logs.wine(this);
        if (log.contains("dlopen failed") || log.contains("winehost: ntdll.so:") || log.contains("no __wine_main")) {
            fail(log);
            return;
        }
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

    void copyLog() {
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
}
