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

public class WineActivity extends androidx.activity.ComponentActivity implements SurfaceHolder.Callback, com.winlator.cmod.youri.SidebarHost {
    private boolean started, ready;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private SurfaceView view;
    private View preparing;
    private com.winlator.cmod.core.PreloaderDialog loader;
    private TextView status;
    private Button copyError;
    private com.winlator.cmod.youri.WinedroidSidebar menu;
    private com.winlator.cmod.widget.InputControlsView icvView;
    private float edgeStartX;
    private boolean edge, swallow;
    private boolean autoKbd = true;
    private int waited;

    private LinearLayout hudContainer;
    private TextView fpsText, ramText, cpuText, gpuText, batText, pwrText;
    private FpsGraph graph;
    private long graphFrames = -1;
    private android.content.SharedPreferences hudPrefs;
    private long lastFrames, lastTime, lastTicks, lastTicksTime;
    boolean haptic;
    private boolean isHudVertical = true;
    private float dX, dY;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        hudPrefs = getSharedPreferences("hud", MODE_PRIVATE);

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
        android.os.Handler th = new android.os.Handler(android.os.Looper.getMainLooper());
        Runnable keep = () -> { };
        WinedroidInput input = new WinedroidInput();
        com.winlator.cmod.widget.TouchpadView tp = new com.winlator.cmod.widget.TouchpadView(this, input, th, keep);
        tp.setFocusable(true);
        tp.setFocusableInTouchMode(true);
        tp.setFourFingersTapCallback(() -> { if (menu != null) menu.open(); });
        screen.addView(tp, new FrameLayout.LayoutParams(-1, -1));
        com.winlator.cmod.widget.InputControlsView icv = new com.winlator.cmod.widget.InputControlsView(this, th, keep);
        icv.setTouchpadView(tp);
        icv.setXServer(input);
        input.attach(icv);
        icv.setVisibility(View.GONE);
        icvView = icv;
        screen.addView(icv, new FrameLayout.LayoutParams(-1, -1));
        int profileId = getIntent().getIntExtra("controls_profile", -1);
        if (profileId > 0) {
            com.winlator.cmod.inputcontrols.ControlsProfile prof = new com.winlator.cmod.inputcontrols.InputControlsManager(this).getProfile(profileId);
            if (prof != null) {
                icv.setProfile(prof);
                icv.setVisibility(View.VISIBLE);
                tp.setSensitivity(prof.getCursorSpeed());
            }
        }
        addHud(screen);
        menu = com.winlator.cmod.youri.WinedroidSidebar.attach(screen, this);
        if (getIntent().getBooleanExtra("bubble", true)) screen.addView(handle(), new FrameLayout.LayoutParams(Ui.dp(this, 12), Ui.dp(this, 52), Gravity.LEFT | Gravity.CENTER_VERTICAL));
        setContentView(screen);
        loader = new com.winlator.cmod.core.PreloaderDialog(this);
        loader.setLaunchCancel(() -> {
            new File(Logs.tmp(this), "launched").delete();
            android.os.Process.killProcess(android.os.Process.myPid());
        });
        loader.show(com.winlator.cmod.R.string.starting_up);
        v.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    /** True when the surface already has the shape of the requested orientation (Wine takes its display size from it). */
    private boolean shapeMatches(SurfaceHolder h) {
        android.graphics.Rect r = h.getSurfaceFrame();
        String o = getIntent().getStringExtra("orientation");
        if ("auto".equals(o)) return true;
        return "portrait".equals(o) ? r.height() >= r.width() : r.width() >= r.height();
    }

    @Override public void surfaceCreated(SurfaceHolder h) {
        if (started) { Native.setSurface(h.getSurface()); return; }
        if (shapeMatches(h)) begin(h);
    }

    private void begin(SurfaceHolder h) {
        if (started) return;
        started = true;
        String abi = Installer.abi();
        File root = new File(getFilesDir(), "winedroid-" + abi + "/" + abi);
        File prefix = new File(getFilesDir(), "prefix");
        File tmp = new File(getFilesDir(), "tmp");
        Dev.matchPrefix(getFilesDir(), root, prefix);
        prefix.mkdirs(); tmp.mkdirs();
        String exe = getIntent().getStringExtra("exe");
        if (exe == null || exe.isEmpty()) exe = "notepad";
        String args = getIntent().getStringExtra("args");

        String env = getIntent().getStringExtra("env");
        if (env == null) env = "";

        // DXVK: restore or apply
        try {
            if (!dxvkOn()) Installer.restoreD3d(getFilesDir());
            else if (!Installer.dxvkApplied(getFilesDir())) Installer.applyDxvk(getFilesDir());
        } catch (Exception e) {
            android.util.Log.w("winehost", "DXVK not applied: " + e);
        }

        // ✅ Copy DXVK arm64x into prefix/system32 (in case reset prefix cleared it)
        try {
            File dxvkKeep = new File(getFilesDir(), "components/dxvk");
            File arm64x = Installer.findFile(dxvkKeep, "dxgi.dll", 3);
            if (arm64x != null && arm64x.getParentFile() != null) {
                File system32 = new File(prefix, "drive_c/windows/system32");
                if (system32.isDirectory()) {
                    File[] files = arm64x.getParentFile().listFiles();
                    if (files != null) for (File f : files) {
                        if (f.isFile() && f.getName().endsWith(".dll")) {
                            try (java.io.InputStream in = new java.io.FileInputStream(f)) {
                                java.io.File out = new java.io.File(system32, f.getName());
                                try (java.io.FileOutputStream fo = new java.io.FileOutputStream(out)) {
                                    byte[] buf = new byte[1 << 16]; int n;
                                    while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
                                }
                                out.setReadable(true, false);
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            android.util.Log.w("winehost", "DXVK -> system32 copy failed: " + e);
        }

        // GPU driver: the downloaded driver through the wrapper, unless the user turned it off
        if (hudPrefs.getBoolean("gpu_driver_on", true) && !env.contains("WINE_VULKAN_LIBRARY=")) {
            StringBuilder why = new StringBuilder();
            String vk = Drivers.vulkanEnv(getFilesDir(), why);
            if (!vk.isEmpty()) {
                env += "\n" + vk.trim();
                // Wine's child processes are started fresh by the system linker: they find the wrapper's own
                // libadrenotools.so and libdrm.so only through this path (the System.load above covers this process only)
                String wdir = new File(Drivers.dir(getFilesDir()), "wrapper").getAbsolutePath();
                if (env.contains("LD_LIBRARY_PATH=")) env = env.replaceAll("(?m)^LD_LIBRARY_PATH=(.*)$", "LD_LIBRARY_PATH=$1:" + java.util.regex.Matcher.quoteReplacement(wdir));
                else env += "\nLD_LIBRARY_PATH=" + wdir;
            }
            android.util.Log.i("winehost", "GPU driver: " + (vk.isEmpty() ? "system driver. " : "custom. ") + why.toString().replace('\n', ' '));
            env += "\nWINEHOST_VULKAN=" + (vk.isEmpty() ? "system" : "custom") + " " + why.toString().replace('\n', ';');
        }

        // Zink
        File zink = Installer.findFile(new File(getFilesDir(), "components/zink"), "libEGL_zink.so", 3);
        if (zink != null && zinkOn() && !env.contains("WINE_EGL_LIBRARY=")) {
            String zinkDir = zink.getParentFile().getAbsolutePath();
            env += "\nWINE_EGL_LIBRARY=" + zink.getPath();
            if (!env.contains("MESA_LOADER_DRIVER_OVERRIDE="))
                env += "\nMESA_LOADER_DRIVER_OVERRIDE=zink";
            if (env.contains("LD_LIBRARY_PATH=")) {
                env = env.replaceAll("(?m)^LD_LIBRARY_PATH=(.*)$", "LD_LIBRARY_PATH=$1:" + zinkDir);
            } else {
                env += "\nLD_LIBRARY_PATH=" + zinkDir;
            }
        }

        // ✅ WINEDLLOVERRIDES: native first, then builtin
        if (dxvkOn() && !env.contains("WINEDLLOVERRIDES=")) {
            env += "\nWINEDLLOVERRIDES=d3d8,d3d9,d3d10core,d3d11,dxgi=n,b";
        }

        // Debug
        File dxgi = new File(prefix, "drive_c/windows/system32/dxgi.dll");
        android.util.Log.d("WINEPREFIX_CHECK", "prefix=" + prefix.getAbsolutePath()
                + " dxgi.exists=" + dxgi.exists()
                + " dxgi.length=" + dxgi.length()
                + " env=" + env);

        for (String dir : new String[] { "system32", "syswow64" })
            for (String dll : new String[] { "dxgi.dll", "d3d11.dll", "d3d10core.dll", "d3d9.dll" })
                android.util.Log.i("winehost", "dxvk check " + dir + "/" + dll + ": " + peInfo(new File(prefix, "drive_c/windows/" + dir + "/" + dll)));
        android.util.Log.i("winehost", "dxvk env: " + (env.contains("WINEDLLOVERRIDES=") ? env.replaceAll("(?s).*(WINEDLLOVERRIDES=[^\\n]*).*", "$1") : "no overrides"));

        env += "\nWINEHOST_NOTE=dxvk " + (dxvkOn() ? "on" : "off") + ", zink switch " + (zinkOn() ? "on" : "off")
                + ", applied " + Installer.dxvkApplied(getFilesDir())
                + ", zink " + (zink == null ? "NOT FOUND in components/zink" : zink.getPath());

        int hz = (int) getWindowManager().getDefaultDisplay().getRefreshRate();
        try {
            String path = exe;
            if (!exe.contains(":") && !exe.contains("\\") && !exe.contains("/"))
                path = "C:\\windows\\system32\\" + (exe.toLowerCase().endsWith(".exe") ? exe : exe + ".exe");

            String cmd = (path.contains(" ") ? "\"" + path + "\"" : path) + (args == null || args.isEmpty() ? "" : " " + args);

            Native.setFit(getIntent().getIntExtra("fit", 1));
            Native.start(h.getSurface(), root.getPath(), prefix.getPath(), tmp.getPath(), cmd, hz, env, getIntent().getIntExtra("scale", 100));
        } catch (Throwable t) {
            fail(android.util.Log.getStackTraceString(t));
            return;
        }
        Native.setFpsLimit(fpsLimit());
        ui.postDelayed(this::checkWindow, 1000);
        ui.post(hudTick);
        ui.post(graphTick);
    }

    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) { if (!started && shapeMatches(h)) begin(h); }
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
        if (edgeSwipe(e)) return true;
        int a = e.getActionMasked(), i = e.getActionIndex();
        int act = (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_POINTER_DOWN) ? 0
                : (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_POINTER_UP) ? 1
                : a == MotionEvent.ACTION_CANCEL ? 3 : 2;
        long size = Native.displaySize();
        float sx = view.getWidth() > 0 && size != 0 ? (float) (size >> 32) / view.getWidth() : 1f;
        float sy = view.getHeight() > 0 && size != 0 ? (float) (size & 0xffffffffL) / view.getHeight() : 1f;
        if (act == 2) { for (int p = 0; p < e.getPointerCount(); p++) Native.touch(2, e.getPointerId(p), e.getX(p) * sx, e.getY(p) * sy); }
        else Native.touch(act, e.getPointerId(i), e.getX(i) * sx, e.getY(i) * sy);
        if (haptic && act == 0) view.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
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

    public boolean autoKeyboard() { return autoKbd; }
    public void setAutoKeyboard(boolean on) { autoKbd = on; }
    public boolean hudShown() { return hudContainer.getVisibility() == View.VISIBLE; }
    public void showHud(boolean on) { hudPrefs.edit().putBoolean("on", on).apply(); hudContainer.setVisibility(on ? View.VISIBLE : View.GONE); }

    public boolean hudOpt(String k, boolean def) { return hudPrefs.getBoolean("hud_" + k, def); }
    public void setHudOpt(String k, boolean v) { hudPrefs.edit().putBoolean("hud_" + k, v).apply(); applyHud(); }
    public int hudInt(String k, int def) { return hudPrefs.getInt("hud_" + k, def); }
    public void setHudInt(String k, int v) { hudPrefs.edit().putInt("hud_" + k, v).apply(); applyHud(); }
    public void resetHud() {
        hudPrefs.edit().remove("hud_fps").remove("hud_ram").remove("hud_cpu").remove("hud_gpu").remove("hud_bat").remove("hud_graph").remove("hud_pwr").remove("hud_size").remove("hud_opacity").apply();
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) hudContainer.getLayoutParams();
        lp.leftMargin = lp.topMargin = Ui.dp(this, 16);
        hudContainer.setLayoutParams(lp);
        applyHud();
    }

    public boolean dxvkOn() { return hudPrefs.getBoolean("dxvk_on", true); }
    public void setDxvkOn(boolean on) { hudPrefs.edit().putBoolean("dxvk_on", on).apply(); }

    public boolean zinkOn() { return hudPrefs.getBoolean("zink_on", true); }
    public void setZinkOn(boolean on) { hudPrefs.edit().putBoolean("zink_on", on).apply(); }


    public int fpsLimit() { return hudPrefs.getInt("fps_limit", 0); }
    public void setFpsLimit(int n) { hudPrefs.edit().putInt("fps_limit", n).apply(); Native.setFpsLimit(n); }

    @Override public boolean touchControlsShown() { return icvView != null && icvView.getVisibility() == View.VISIBLE; }
    @Override public void showTouchControls(boolean on) { if (icvView != null) icvView.setVisibility(on ? View.VISIBLE : View.GONE); }
    @Override public boolean touchControlsAvailable() { return icvView != null && getIntent().getIntExtra("controls_profile", -1) > 0; }
    @Override public boolean hapticOn() { return haptic; }
    @Override public void setHapticOn(boolean on) { haptic = on; }
    @Override public String[][] runtimeRows() {
        String env = getIntent().getStringExtra("env");
        String renderer = env != null && env.toLowerCase(java.util.Locale.US).contains("renderer=vulkan") ? "Vulkan"
                : env != null && env.toLowerCase(java.util.Locale.US).contains("renderer=gl") ? "OpenGL" : "Default";
        String st = Dev.status(this);
        return new String[][] {
            { "Renderer", renderer, "active" },
            { "FEXCore", st.contains("FEX: yes") ? "Installed" : "Not installed", st.contains("FEX: yes") ? "active" : "off" },
            { "DXVK", st.contains("DXVK: yes") ? "Installed" : "Not installed", st.contains("DXVK: yes") ? "active" : "off" },
            { "Zink", st.contains("Zink: yes") ? "Installed" : "Not installed", st.contains("Zink: yes") ? "active" : "off" },
        };
    }

    /** A swipe from the left edge opens the sidebar and keeps that gesture away from Wine. */
    private boolean edgeSwipe(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                swallow = false;
                edge = e.getX() < Ui.dp(this, 24);
                edgeStartX = e.getX();
                return edge;
            case MotionEvent.ACTION_MOVE:
                if (edge && e.getX() - edgeStartX > Ui.dp(this, 36)) { edge = false; swallow = true; menu.open(); }
                return edge || swallow;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                boolean was = edge || swallow;
                edge = swallow = false;
                return was;
            default:
                return edge || swallow;
        }
    }

    /** Small handle on the left edge: tap opens the sidebar, drag moves it up and down. */
    private View handle() {
        View h = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x99ffffff);
        g.setCornerRadius(Ui.dp(this, 6));
        h.setBackground(g);
        final float[] st = new float[2];
        final boolean[] moved = { false };
        h.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: st[0] = e.getRawY(); st[1] = v.getTranslationY(); moved[0] = false; return true;
                case MotionEvent.ACTION_MOVE:
                    if (Math.abs(e.getRawY() - st[0]) > Ui.dp(this, 6)) moved[0] = true;
                    if (moved[0]) v.setTranslationY(st[1] + e.getRawY() - st[0]);
                    return true;
                case MotionEvent.ACTION_UP: if (!moved[0]) menu.open(); return true;
                default: return true;
            }
        });
        return h;
    }

    public void setOrientationMode(int mode) {
        setRequestedOrientation(mode == 0 ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : mode == 1 ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR);
    }

    private void applyHud() {
        fpsText.setVisibility(hudOpt("fps", true) ? View.VISIBLE : View.GONE);
        ramText.setVisibility(hudOpt("ram", true) ? View.VISIBLE : View.GONE);
        cpuText.setVisibility(hudOpt("cpu", false) ? View.VISIBLE : View.GONE);
        gpuText.setVisibility(hudOpt("gpu", false) ? View.VISIBLE : View.GONE);
        batText.setVisibility(hudOpt("bat", false) ? View.VISIBLE : View.GONE);
        pwrText.setVisibility(hudOpt("pwr", false) ? View.VISIBLE : View.GONE);
        graph.setVisibility(hudOpt("graph", true) ? View.VISIBLE : View.GONE);
        float size = hudInt("size", 11);
        for (TextView t : new TextView[] { fpsText, ramText, cpuText, gpuText, batText, pwrText }) t.setTextSize(size);
        hudContainer.setAlpha(hudInt("opacity", 100) / 100f);
    }

    public void toggleKeyboard() {
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        view.requestFocus();
        imm.toggleSoftInput(android.view.inputmethod.InputMethodManager.SHOW_FORCED, 0);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        android.os.Process.killProcess(android.os.Process.myPid());
    }

    public void exitWine() {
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

    /** Size and CPU type of a DLL in the prefix, so the log shows which DXVK build is really in use. */
    private static String peInfo(File f) {
        if (!f.exists()) return "missing";
        try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "r")) {
            r.seek(0x3c);
            int lfanew = Integer.reverseBytes(r.readInt());
            r.seek(lfanew + 4);
            int machine = Short.reverseBytes(r.readShort()) & 0xffff;
            String kind = machine == 0xAA64 ? "arm64" : machine == 0x8664 ? "x64" : machine == 0x14c ? "x86" : String.format("0x%x", machine);
            return f.length() + " bytes, " + kind;
        } catch (Exception e) { return f.length() + " bytes, unreadable"; }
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
        status.setText("");
        copyError = button("Copy error", this::copyLog);
        copyError.setVisibility(View.GONE);
        l.addView(status);
        l.addView(copyError, new LinearLayout.LayoutParams(-2, -2));
        l.addView(button("Back", () -> {
            new File(Logs.tmp(this), "launched").delete();
            android.os.Process.killProcess(android.os.Process.myPid());
        }), new LinearLayout.LayoutParams(-2, -2));
        l.addView(button("Hide this screen", () -> preparing.setVisibility(View.GONE)), new LinearLayout.LayoutParams(-2, -2));
        l.setVisibility(View.GONE);
        screen.addView(preparing = l);
    }

    /** The game window is up (or startup was given up on): remove the loading screen. */
    private void hidePreparing() {
        preparing.setVisibility(View.GONE);
        if (loader != null) loader.close();
    }

    /** Something went wrong: replace the loading screen with the message and the log buttons. */
    private void showProblem() {
        if (loader != null) loader.close();
        preparing.setVisibility(View.VISIBLE);
        copyError.setVisibility(View.VISIBLE);
    }

    private TextView hudLine(int color) {
        TextView t = new TextView(this);
        t.setTextColor(color);
        t.setTextSize(11);
        t.setTypeface(android.graphics.Typeface.MONOSPACE);
        t.setPadding(0, Ui.dp(this, 1), Ui.dp(this, 10), Ui.dp(this, 1));
        return t;
    }

    private void addHud(FrameLayout screen) {
        if (hudPrefs == null) hudPrefs = getSharedPreferences("hud", MODE_PRIVATE);
        hudContainer = new LinearLayout(this);
        hudContainer.setOrientation(LinearLayout.VERTICAL);
        hudContainer.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 6));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xCC000000);
        bg.setCornerRadius(Ui.dp(this, 8));
        hudContainer.setBackground(bg);

        fpsText = hudLine(0xFF00FF66);
        fpsText.setText("FPS: --");
        ramText = hudLine(0xFFFFFFFF);
        ramText.setText("RAM: --");
        cpuText = hudLine(0xFFFFD866);
        cpuText.setText("CPU: --");
        gpuText = hudLine(0xFF8AB4FF);
        gpuText.setText("GPU: --");
        batText = hudLine(0xFFFF9E66);
        batText.setText("BAT: --");
        hudContainer.addView(fpsText);
        graph = new FpsGraph(this);
        hudContainer.addView(graph);
        hudContainer.addView(ramText);
        hudContainer.addView(cpuText);
        hudContainer.addView(gpuText);
        hudContainer.addView(batText);
        pwrText = hudLine(0xFFFF6E9E);
        pwrText.setText("PWR: --");
        hudContainer.addView(pwrText);

        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.LEFT);
        flp.setMargins(Ui.dp(this, 16), Ui.dp(this, 16), 0, 0);
        screen.addView(hudContainer, flp);

        hudContainer.setVisibility(hudPrefs.getBoolean("on", getIntent().getBooleanExtra("fps", true)) ? View.VISIBLE : View.GONE);
        applyHud();

        hudContainer.setOnTouchListener(new View.OnTouchListener() {
            private long lastClickTime = 0;
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) v.getLayoutParams();
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        dX = params.leftMargin - event.getRawX();
                        dY = params.topMargin - event.getRawY();
                        long clickTime = System.currentTimeMillis();
                        if (clickTime - lastClickTime < 300) {
                            hudContainer.setOrientation(isHudVertical ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
                            isHudVertical = !isHudVertical;
                        }
                        lastClickTime = clickTime;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        params.leftMargin = (int) (event.getRawX() + dX);
                        params.topMargin = (int) (event.getRawY() + dY);
                        params.leftMargin = Math.max(0, Math.min(params.leftMargin, screen.getWidth() - v.getWidth()));
                        params.topMargin = Math.max(0, Math.min(params.topMargin, screen.getHeight() - v.getHeight()));
                        v.setLayoutParams(params);
                        return true;
                }
                return false;
            }
        });
    }

    private final Runnable graphTick = new Runnable() {
        @Override public void run() {
            if (graph.getVisibility() == View.VISIBLE && hudContainer.getVisibility() == View.VISIBLE) {
                long f = Native.frames();
                if (f >= 0 && graphFrames >= 0) graph.push(Math.max(0, f - graphFrames) * 10f);
                graphFrames = f;
            } else graphFrames = -1;
            ui.postDelayed(this, 100);
        }
    };

    private final Runnable hudTick = new Runnable() {
        @Override public void run() {
            long f = Native.frames(), now = SystemClock.elapsedRealtime();
            if (f < 0) fpsText.setText("FPS: N/A");
            else {
                if (lastTime != 0 && now > lastTime) {
                    float fpsNow = (f - lastFrames) * 1000f / (now - lastTime);
                    Gpu.setFps(fpsNow);
                    fpsText.setText("FPS: " + (long) fpsNow);
                }
                lastFrames = f;
                lastTime = now;
            }
            if (hudContainer.getVisibility() == View.VISIBLE) {
                if (ramText.getVisibility() == View.VISIBLE) {
                    ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                    ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
                    if (am != null) {
                        am.getMemoryInfo(mi);
                        ramText.setText("RAM: " + (int) ((mi.totalMem - mi.availMem) * 100 / mi.totalMem) + "%");
                    }
                }
                if (cpuText.getVisibility() == View.VISIBLE) {
                    long ticks = Procs.totalTicks(Procs.list());
                    if (lastTicksTime != 0 && now > lastTicksTime) {
                        float pct = (ticks - lastTicks) * 10f / (now - lastTicksTime) * 100f / Runtime.getRuntime().availableProcessors();
                        cpuText.setText("CPU: " + Math.max(0, Math.min(100, Math.round(pct))) + "%");
                    }
                    lastTicks = ticks;
                    lastTicksTime = now;
                } else lastTicksTime = 0;
                if (gpuText.getVisibility() == View.VISIBLE) gpuText.setText("GPU: " + Gpu.text(WineActivity.this));
                if (pwrText.getVisibility() == View.VISIBLE) pwrText.setText(Power.text(WineActivity.this));
                if (batText.getVisibility() == View.VISIBLE) {
                    android.content.Intent bi = registerReceiver(null, new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
                    int t = bi == null ? -1 : bi.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, -1);
                    batText.setText(t < 0 ? "BAT: --" : String.format(java.util.Locale.US, "BAT: %.1f C", t / 10f));
                }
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
            hidePreparing();
            Logs.write(new File(Logs.tmp(this), "window-shown"), "");
            return;
        }
        if (++waited == 90) {
            status.setText("Taking longer than usual and no window yet\nCheck or copy the log");
            showProblem();
        }
        try {
            PixelCopy.request(view, Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888), result -> {
                if (result != PixelCopy.SUCCESS) { ui.postDelayed(this::checkWindow, 1000); return; }
                ready = true;
                hidePreparing();
                Logs.write(new File(Logs.tmp(this), "window-shown"), "");
            }, ui);
        } catch (IllegalArgumentException e) { ui.postDelayed(this::checkWindow, 1000); }
    }

    private void fail(String error) {
        status.setText("Failed to start\n" + (error.length() > 600 ? error.substring(error.length() - 600) : error));
        showProblem();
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
