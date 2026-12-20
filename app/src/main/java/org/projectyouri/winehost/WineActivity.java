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

public class WineActivity extends com.winlator.cmod.XServerDisplayActivity implements SurfaceHolder.Callback {
    private boolean started, ready;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private SurfaceView view;
    private View preparing;
    private TextView status;
    private Button copyError;
    private WinedroidInput input;
    private boolean autoKbd = true;
    private int waited;

    private android.content.SharedPreferences hudPrefs;
    private long lastFrames, lastTime;
    boolean haptic;

    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(base);
        final android.content.Context c = base;
        final Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                java.io.StringWriter w = new java.io.StringWriter();
                e.printStackTrace(new java.io.PrintWriter(w));
                String report = new java.util.Date() + " thread=" + t.getName() + "\n" + w;
                File dir = c.getExternalFilesDir(null);
                if (dir != null) Logs.write(new File(dir, "crash-game.txt"), report);
                if (Build.VERSION.SDK_INT >= 29) {
                    android.content.ContentValues v = new android.content.ContentValues();
                    v.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, "Tono-Youri-crash.txt");
                    v.put(android.provider.MediaStore.Downloads.MIME_TYPE, "text/plain");
                    v.put(android.provider.MediaStore.Downloads.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS);
                    android.net.Uri u = c.getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (u != null) try (java.io.OutputStream os = c.getContentResolver().openOutputStream(u)) { os.write(report.getBytes()); }
                }
            } catch (Throwable ignored) { }
            if (old != null) old.uncaughtException(t, e);
        });
    }

    @Override public void onCreate(Bundle b) {
        hudPrefs = getSharedPreferences("hud", MODE_PRIVATE);
        String o = getIntent().getStringExtra("orientation");
        setRequestedOrientation("portrait".equals(o) ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                : "auto".equals(o) ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        immersive();
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        addPreparing(getDisplayRoot());
        preloaderDialog.setLaunchCancel(() -> {
            new File(Logs.tmp(this), "launched").delete();
            android.os.Process.killProcess(android.os.Process.myPid());
        });
        preloaderDialog.show(com.winlator.cmod.R.string.starting_up);
    }

    @Override protected com.winlator.cmod.widget.InputTarget createInputTarget() {
        input = new WinedroidInput();
        return input;
    }

    @Override protected com.winlator.cmod.widget.XServerRendererView createRendererView() {
        WinedroidView v = new WinedroidView(this);
        v.getHolder().addCallback(this);
        view = v;
        return v;
    }

    @Override protected java.io.File getEngineLogFile() { return new java.io.File(Logs.tmp(this), "wine.log"); }

    /** Adds this app's own warnings and errors (the driver wrapper, the compositor) to the log page. */
    private void startLogcatFeed() {
        Thread t = new Thread(() -> {
            try {
                Process p = new ProcessBuilder("logcat", "-v", "brief", "-T", "1", "*:W", "winehost:I", "compositor:I", "sc_compositor:I", "wrapper:I")
                        .redirectErrorStream(true).start();
                java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()));
                String line;
                while ((line = r.readLine()) != null) {
                    // SELinux audit lines and Mesa property probes are noise that buries the real errors
                    if (line.contains("avc: ") || line.contains("Access denied finding property")
                            || line.contains("OpenGLRenderer") || line.contains("E/Dialog")) continue;
                    final String l = "[logcat] " + line;
                    runOnUiThread(() -> engineLog.append(l));
                }
            } catch (Throwable ignored) { }
        }, "logcat-feed");
        t.setDaemon(true);
        t.start();
    }

    /** A switch on the Rendering page: the downloaded GPU driver through the wrapper, or the phone's own driver. Applies at the next start. */
    private void addGpuDriverSwitch() {
        try {
            android.view.View panel = findViewById(com.winlator.cmod.R.id.LLSubGraphics);
            if (!(panel instanceof android.widget.ScrollView)) return;
            android.view.View inner = ((android.widget.ScrollView) panel).getChildAt(0);
            if (!(inner instanceof android.widget.LinearLayout)) return;
            android.widget.Switch sw = new android.widget.Switch(this);
            sw.setText("Downloaded GPU driver (applies on next start)");
            sw.setTextColor(0xFFFFFFFF);
            sw.setChecked(hudPrefs.getBoolean("gpu_driver_on", true));
            sw.setOnCheckedChangeListener((b, on) -> hudPrefs.edit().putBoolean("gpu_driver_on", on).apply());
            ((android.widget.LinearLayout) inner).addView(sw, 1);
        } catch (Throwable t) { android.util.Log.w("winehost", "GPU driver switch failed: " + t); }
    }

    private CursorOverlay cursor;
    private boolean cursorCentered;
    private static final int PICK_CURSOR = 7311;

    private java.io.File cursorFile() { return new java.io.File(getFilesDir(), "cursor/custom.bin"); }

    private void loadSavedCursor() {
        java.io.File f = cursorFile();
        if (!f.isFile()) return;
        try (java.io.InputStream in = new java.io.FileInputStream(f)) {
            cursor.setImage(CursorImage.load(in));
        } catch (Throwable t) {
            android.util.Log.w("winehost", "saved cursor not readable: " + t);
        }
    }

    private void toast(String s) { android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show(); }

    /** The mouse cursor drawn over the game, with its switches on the Controls page of the sidebar. */
    private void addCursor() {
        try {
            cursor = new CursorOverlay(this);
            cursor.setShown(hudPrefs.getBoolean("cursor_show", true));
            getDisplayRoot().addView(cursor, new android.widget.FrameLayout.LayoutParams(-1, -1));
            input.onMoved(cursor::setPosition);
            loadSavedCursor();

            android.view.View panel = findViewById(com.winlator.cmod.R.id.LLSubInput);
            android.view.View inner = panel instanceof android.widget.ScrollView ? ((android.widget.ScrollView) panel).getChildAt(0) : panel;
            if (!(inner instanceof android.widget.LinearLayout)) return;
            android.widget.LinearLayout box = (android.widget.LinearLayout) inner;

            android.widget.Switch sw = new android.widget.Switch(this);
            sw.setText("Show mouse cursor");
            sw.setTextColor(0xFFFFFFFF);
            sw.setChecked(hudPrefs.getBoolean("cursor_show", true));
            sw.setOnCheckedChangeListener((b, on) -> { hudPrefs.edit().putBoolean("cursor_show", on).apply(); cursor.setShown(on); });
            box.addView(sw, Math.min(1, box.getChildCount()));

            android.widget.Button pick = new android.widget.Button(this);
            pick.setText("Custom cursor (.ani .cur .png .zip)");
            pick.setOnClickListener(v -> {
                android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                try { startActivityForResult(i, PICK_CURSOR); } catch (Throwable t) { toast("No file picker available"); }
            });
            box.addView(pick, Math.min(2, box.getChildCount()));

            android.widget.Button reset = new android.widget.Button(this);
            reset.setText("Default cursor");
            reset.setOnClickListener(v -> { cursorFile().delete(); cursor.setImage(null); toast("Default cursor"); });
            box.addView(reset, Math.min(3, box.getChildCount()));
        } catch (Throwable t) { android.util.Log.w("winehost", "cursor setup failed: " + t); }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_CURSOR || resultCode != RESULT_OK || data == null || data.getData() == null || cursor == null) return;
        try {
            CursorImage img;
            try (java.io.InputStream in = getContentResolver().openInputStream(data.getData())) { img = CursorImage.load(in); }
            java.io.File f = cursorFile();
            f.getParentFile().mkdirs();
            try (java.io.InputStream in = getContentResolver().openInputStream(data.getData());
                 java.io.OutputStream out = new java.io.FileOutputStream(f)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            cursor.setImage(img);
            toast("Cursor changed");
        } catch (Throwable t) {
            toast("Cursor not loaded: " + t.getMessage());
        }
    }

    @Override protected void onSidebarReady() {
        startLogcatFeed();
        addGpuDriverSwitch();
        addCursor();
        input.attach(getInputControlsView());
        getWinHandler().setBackend(new com.winlator.cmod.winhandler.WinHandler.Backend() {
            @Override public com.winlator.cmod.widget.InputTarget input() { return input; }
            @Override public java.util.List<com.winlator.cmod.winhandler.ProcessInfo> processes() {
                java.util.List<com.winlator.cmod.winhandler.ProcessInfo> out = new java.util.ArrayList<>();
                for (Procs.P p : Procs.list()) out.add(new com.winlator.cmod.winhandler.ProcessInfo(p.pid, p.name, p.rssKb * 1024L, 0, false));
                return out;
            }
            @Override public void killProcess(String name) {
                for (Procs.P p : Procs.list()) if (p.name.equals(name)) android.os.Process.killProcess(p.pid);
            }
            @Override public void exec(String command) { android.util.Log.i("winehost", "exec is not available yet: " + command); }
            @Override public void setAffinity(int pid, int mask) {
                new Thread(() -> {
                    try {
                        String hex = Integer.toHexString(mask);
                        java.io.File[] tasks = new java.io.File("/proc/" + pid + "/task").listFiles();
                        if (tasks == null) return;
                        for (java.io.File t : tasks) {
                            Process pr = new ProcessBuilder("taskset", hex, "-p", t.getName()).redirectErrorStream(true).start();
                            while (pr.getInputStream().read() >= 0) { }
                            pr.waitFor();
                        }
                    } catch (Throwable e) { android.util.Log.w("winehost", "affinity failed for " + pid + ": " + e); }
                }, "affinity").start();
            }
        });
        ui.post(frameTick);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        boolean r = super.dispatchTouchEvent(e);
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) checkKeyboardSoon();
        return r;
    }

    private final Runnable frameTick = new Runnable() {
        @Override public void run() {
            long f = Native.frames(), now = SystemClock.elapsedRealtime();
            if (f > 0 && !cursorCentered) { cursorCentered = true; input.center(); }
            if (f >= 0) {
                if (lastTime != 0 && now > lastTime) {
                    Gpu.setFps((f - lastFrames) * 1000f / (now - lastTime));
                    onGameFrames(Math.max(0, f - lastFrames), now - lastTime);
                }
                lastFrames = f;
                lastTime = now;
            }
            ui.postDelayed(this, 250);
        }
    };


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
            final String probeEnv = env;
            new Thread(() -> {
                try {
                    Thread.sleep(5000);
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^WINE_VULKAN_LIBRARY=(.*)$").matcher(probeEnv);
                    if (m.find()) Native.vkProbe(m.group(1).trim());
                    Native.vkProbe("libvulkan.so");
                } catch (Throwable ignored) { }
            }, "vk-probe").start();
        } catch (Throwable t) {
            fail(android.util.Log.getStackTraceString(t));
            return;
        }
        Native.setFpsLimit(fpsLimit());
        ui.postDelayed(this::checkWindow, 1000);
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

    public boolean dxvkOn() { return hudPrefs.getBoolean("dxvk_on", true); }
    public void setDxvkOn(boolean on) { hudPrefs.edit().putBoolean("dxvk_on", on).apply(); }

    public boolean zinkOn() { return hudPrefs.getBoolean("zink_on", true); }
    public void setZinkOn(boolean on) { hudPrefs.edit().putBoolean("zink_on", on).apply(); }


    public int fpsLimit() { return hudPrefs.getInt("fps_limit", 0); }
    public void setFpsLimit(int n) { hudPrefs.edit().putInt("fps_limit", n).apply(); Native.setFpsLimit(n); }

    /** A swipe from the left edge opens the sidebar and keeps that gesture away from Wine. */
    /** Small handle on the left edge: tap opens the sidebar, drag moves it up and down. */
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

    @Override protected void stopEngineAndFinish() {
        finishAndRemoveTask();
        Dev.stopWine(this);
    }

    public void exitWine() { exit(); }


    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (super.dispatchKeyEvent(e)) return true;
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) return true;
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
        preloaderDialog.close();
    }

    /** Something went wrong: replace the loading screen with the message and the log buttons. */
    private void showProblem() {
        preloaderDialog.close();
        preparing.setVisibility(View.VISIBLE);
        copyError.setVisibility(View.VISIBLE);
    }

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
            onGameRenderer(dxvkOn() ? "DXVK" : "OpenGL", Gpu.text(this));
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
