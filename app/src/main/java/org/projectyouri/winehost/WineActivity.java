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
    private WinedroidView view;
    private View preparing;
    private TextView status;
    private Button copyError;
    private WinedroidInput input;
    private boolean autoKbd = true;
    private int waited;
    private CursorOverlay cursor;
    private boolean cursorCentered;
    private android.content.SharedPreferences cursorPreferences;
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener cursorPreferenceListener =
            (preferences, key) -> {
                if ("cursor_show".equals(key)) {
                    boolean shown = preferences.getBoolean("cursor_show", true);
                    ui.post(() -> {
                        if (cursor != null) cursor.setShown(shown);
                    });
                }
            };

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
                    v.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, "Youri-Hub-crash.txt");
                    v.put(android.provider.MediaStore.Downloads.MIME_TYPE, "text/plain");
                    v.put(android.provider.MediaStore.Downloads.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS);
                    android.net.Uri u = c.getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (u != null) try (java.io.OutputStream os = c.getContentResolver().openOutputStream(u)) { os.write(report.getBytes()); }
                }
                CrashWatch.expected(c);
                CrashActivity.show(c, e.toString());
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
        CrashWatch.started(this);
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
            CrashWatch.expected(this);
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

    @Override protected void onStart() {
        super.onStart();
        cursorPreferences = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this);
        cursorPreferences.registerOnSharedPreferenceChangeListener(cursorPreferenceListener);
        if (cursor != null) cursor.setShown(cursorPreferences.getBoolean("cursor_show", true));
    }

    @Override protected void onStop() {
        if (cursorPreferences != null) {
            cursorPreferences.unregisterOnSharedPreferenceChangeListener(cursorPreferenceListener);
            cursorPreferences = null;
        }
        super.onStop();
    }

    /** Adds this app's own warnings and errors (the driver wrapper, the compositor) to the log page. */
    private void startLogcatFeed() {
        Thread t = new Thread(() -> {
            try {
                Process p = new ProcessBuilder("logcat", "-v", "brief", "-T", "1", "*:I")
                        .redirectErrorStream(true).start();
                java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()));
                String line;
                while ((line = r.readLine()) != null) {
                    // SELinux audit lines and Mesa property probes are noise that buries the real errors
                    // Information lines only from the graphics side; warnings and errors from everything
                    if (!(line.startsWith("W/") || line.startsWith("E/") || line.startsWith("F/"))) {
                        String low = line.toLowerCase();
                        if (!(low.contains("winehost") || low.contains("compositor") || low.contains("wrapper") || low.contains("vulkan")
                                || low.contains("adreno") || low.contains("panvk") || low.contains("panfrost") || low.contains("mesa")
                                || low.contains("zink") || low.contains("mali") || low.contains("dxvk"))) continue;
                    }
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

    /** The Player.log each Unity game keeps under the user's AppData, if written since the given time. */
    private java.util.List<java.io.File> unityLogs(long since) {
        java.util.List<java.io.File> out = new java.util.ArrayList<>();
        for (java.io.File user : children(new java.io.File(getFilesDir(), "prefix/drive_c/users")))
            for (java.io.File company : children(new java.io.File(user, "AppData/LocalLow")))
                for (java.io.File game : children(company)) {
                    java.io.File log = new java.io.File(game, "Player.log");
                    if (log.lastModified() >= since) out.add(log);
                }
        return out;
    }

    private static java.io.File[] children(java.io.File dir) {
        java.io.File[] list = dir.listFiles();
        return list == null ? new java.io.File[0] : list;
    }

    /** DXVK writes its messages (display modes, swap chain) to files, Unity games theirs: show both on the log page. */
    private void startDxvkFeed() {
        Thread t = new Thread(() -> {
            java.util.Map<String, Long> seen = new java.util.HashMap<>();
            int lines = 0, unity = 0;
            // file times can be a little coarser than the clock
            final long started = System.currentTimeMillis() - 2000;
            while (lines < 300 || unity < 300) {
                try {
                    Thread.sleep(2000);
                    java.util.List<java.io.File> files = new java.util.ArrayList<>(java.util.Arrays.asList(children(Logs.dxvk(this))));
                    files.addAll(unityLogs(started));
                    for (java.io.File f : files) {
                        boolean player = f.getName().equals("Player.log");
                        String key = f.getPath();
                        long from = seen.containsKey(key) ? seen.get(key) : 0;
                        if (f.length() < from) from = 0;
                        try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "r")) {
                            r.seek(from);
                            for (String line; (player ? unity : lines) < 300 && (line = r.readLine()) != null; ) {
                                // Unity starts with a long list of memory settings and pads with blank lines
                                if (player && (line.trim().isEmpty() || line.contains("memorysetup-"))) continue;
                                if (player) unity++; else lines++;
                                final String l = (player ? "[unity] " : "[dxvk " + f.getName() + "] ") + line;
                                runOnUiThread(() -> engineLog.append(l));
                            }
                            seen.put(key, r.getFilePointer());
                        }
                    }
                } catch (InterruptedException e) {
                    return;
                } catch (Throwable ignored) { }
            }
        }, "dxvk-feed");
        t.setDaemon(true);
        t.start();
    }

    /** The mouse cursor drawn over the game. Its settings are in the app's Settings. */
    private void addCursor() {
        try {
            cursor = new CursorOverlay(this);
            cursor.setShown(androidx.preference.PreferenceManager.getDefaultSharedPreferences(this).getBoolean("cursor_show", true));
            getDisplayRoot().addView(cursor, new android.widget.FrameLayout.LayoutParams(-1, -1));
            input.onMoved(cursor::setPosition);
            cursorShapes = CursorStore.loadShapes(this);
            cursor.setImage(cursorShapes[CursorImage.ARROW]);
            ui.postDelayed(cursorTick, 500);
        } catch (Throwable t) { android.util.Log.w("winehost", "cursor setup failed: " + t); }
    }

    @Override protected void onSidebarReady() {
        startLogcatFeed();
        startDxvkFeed();
        CrashWatch.watchWineLog(getApplicationContext());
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
            @Override public void exec(String command) {
                if (!started || !Native.exec(command))
                    android.widget.Toast.makeText(WineActivity.this, "Could not start " + command, android.widget.Toast.LENGTH_LONG).show();
            }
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

    private CursorImage[] cursorShapes;
    private int cursorShape;
    private final Runnable cursorTick = new Runnable() {
        @Override public void run() {
            int shape = Native.cursor();
            if (shape != cursorShape && shape >= 0 && shape < CursorImage.SHAPES && cursor != null) {
                cursorShape = shape;
                boolean shown = androidx.preference.PreferenceManager.getDefaultSharedPreferences(WineActivity.this)
                        .getBoolean("cursor_show", true);
                cursor.setShown(shown && shape != CursorImage.NONE);
                if (shape != CursorImage.NONE) cursor.setImage(cursorShapes[shape]);
            }
            ui.postDelayed(this, 100);
        }
    };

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


    /** Switches the phone's screen to the display mode with this refresh rate; false when there is none. */
    private boolean useRefreshRate(int hz) {
        android.view.Display display = getWindowManager().getDefaultDisplay();
        android.view.Display.Mode now = display.getMode();
        for (android.view.Display.Mode m : display.getSupportedModes()) {
            if (m.getPhysicalWidth() != now.getPhysicalWidth() || m.getPhysicalHeight() != now.getPhysicalHeight()
                    || Math.round(m.getRefreshRate()) != hz) continue;
            android.view.WindowManager.LayoutParams p = getWindow().getAttributes();
            p.preferredDisplayModeId = m.getModeId();
            getWindow().setAttributes(p);
            return true;
        }
        return false;
    }

    /** True when the surface already has the shape of the requested orientation (Wine takes its display size from it). */
    private boolean shapeMatches(SurfaceHolder h) {
        android.graphics.Rect r = h.getSurfaceFrame();
        String o = getIntent().getStringExtra("orientation");
        if ("auto".equals(o)) return true;
        return "portrait".equals(o) ? r.height() >= r.width() : r.width() >= r.height();
    }

    @Override public void surfaceCreated(SurfaceHolder h) {
        if (started) { Native.setSurface(h.getSurface()); view.screenCreated(h.getSurface()); return; }
        if (shapeMatches(h)) begin(h);
    }

    private boolean booting, booted;
    private final Wallpaper wallpaper = new Wallpaper();

    private void toast(String text) {
        android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show();
    }

    /** "latest" needs Vulkan 1.3: a downloaded driver may have it, the phone's own is asked. */
    private void chooseDxvk() {
        Compat c = Compat.of(this, getIntent().getIntExtra("compat_container", 0), getIntent().getStringExtra("shortcut_path"));
        Drivers.wrapperChoice = c == null ? "" : c.vulkanWrapper();
        boolean latest = c != null && "latest".equals(c.dxvkVersion());
        if (latest) {
            boolean custom = !Drivers.vulkanEnv(getFilesDir(), new StringBuilder()).isEmpty();
            if (!custom && !getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, 0x403000)) {
                android.util.Log.w("winehost", "latest DXVK needs Vulkan 1.3, this driver is older: using 1.10.3");
                toast("Latest DXVK needs the downloaded GPU driver. Using 1.10.3.");
                latest = false;
            }
        }
        Installer.latestDxvk = latest;
        android.util.Log.i("winehost", "DXVK build: " + (latest ? "latest" : "1.10.3"));
    }

    private void begin(SurfaceHolder h) {
        if (started || booting) return;
        String abi = Installer.abi();
        File root = new File(getFilesDir(), "winedroid-" + abi + "/" + abi);
        File prefix = new File(getFilesDir(), "prefix");
        File tmp = new File(getFilesDir(), "tmp");
        Dev.matchPrefix(getFilesDir(), root, prefix);
        prefix.mkdirs(); tmp.mkdirs();
        chooseDxvk();
        // Done in the background before the start: a new prefix is created (DXVK and the Windows components are
        // copied into it, so it has to exist) and missing components are downloaded
        if (!booted) {
            boolean fresh = !new File(prefix, "drive_c/windows/system32/kernel32.dll").isFile();
            Compat early = Compat.of(this, getIntent().getIntExtra("compat_container", 0), getIntent().getStringExtra("shortcut_path"));
            java.util.List<String> need = early == null ? new java.util.ArrayList<>() : early.missing(getFilesDir(), root, prefix);
            boolean oldDxvk = dxvkOn() && Installer.legacyDxvkMissing(getFilesDir());
            if (fresh || !need.isEmpty() || oldDxvk) {
                booting = true;
                toast(fresh ? "Setting up Windows for the first time..." : need.isEmpty() ? "Downloading DXVK 1.10.3..." : "Downloading Windows components...");
                new Thread(() -> {
                    if (fresh) Native.initPrefix(root.getPath(), prefix.getPath(), tmp.getPath());
                    boolean got = Compat.download(getFilesDir(), need);
                    if (oldDxvk) try {
                        Installer.installLegacyDxvk(getApplicationContext());
                    } catch (Exception e) {
                        android.util.Log.w("winehost", "DXVK 1.10.3 not downloaded: " + e);
                        got = false;
                    }
                    boolean all = got;
                    runOnUiThread(() -> {
                        booting = false;
                        booted = true;
                        if (!all) toast("Some components were not downloaded. Check your connection.");
                        if (!isFinishing() && h.getSurface().isValid()) begin(h);
                    });
                }, "prepare").start();
                return;
            }
        }
        started = true;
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
            File dxvkKeep = Installer.dxvkDir(getFilesDir());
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

        // Direct3D 12
        boolean vkd3d = false;
        try {
            vkd3d = Installer.applyVkd3d(getFilesDir(), prefix, dxvkOn() && Installer.latestDxvk
                    && Installer.findFile(new File(getFilesDir(), "components/dxvk"), "dxgi.dll", 3) != null);
        } catch (Exception e) {
            android.util.Log.w("winehost", "vkd3d-proton not applied: " + e);
        }

        // GPU driver: the downloaded driver through the wrapper whenever it is installed
        String driverNote = "set by the environment";
        if (!env.contains("WINE_VULKAN_LIBRARY=")) {
            StringBuilder why = new StringBuilder();
            String vk = Drivers.vulkanEnv(getFilesDir(), why);
            if (!vk.isEmpty()) {
                env += "\n" + vk.trim();
                // Wine's child processes are started fresh by the system linker: they find the wrapper's own
                // libadrenotools.so and libdrm.so only through this path (the System.load above covers this process only)
                String wdir = Drivers.wrapperDir(getFilesDir()).getAbsolutePath();
                if (env.contains("LD_LIBRARY_PATH=")) env = env.replaceAll("(?m)^LD_LIBRARY_PATH=(.*)$", "LD_LIBRARY_PATH=$1:" + java.util.regex.Matcher.quoteReplacement(wdir));
                else env += "\nLD_LIBRARY_PATH=" + wdir;
            }
            driverNote = (vk.isEmpty() ? "system. " : "custom. ") + why.toString().trim().replace('\n', ' ');
            android.util.Log.i("winehost", "GPU driver: " + driverNote);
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
            env += "\nWINEDLLOVERRIDES=d3d8,d3d9,d3d10core,d3d11,dxgi" + (vkd3d ? ",d3d12,d3d12core" : "") + "=n,b";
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

        // the desktop's windows live on the desktop named in "/desktop=name,WxH": the driver sends input there
        if (args != null && args.startsWith("/desktop=")) env += "\nWINEANDROID_DESKTOP=" + args.substring(9).split("[, ]", 2)[0];

        env += "\nWINEHOST_NOTE=vkd3d-proton " + (vkd3d ? "on" : "off") + ", dxvk " + (dxvkOn() ? "on" : "off") + ", zink switch " + (zinkOn() ? "on" : "off")
                + ", DXVK build " + (Installer.latestDxvk ? "latest" : "1.10.3") + ", GPU driver " + driverNote
                + ", applied " + Installer.dxvkApplied(getFilesDir())
                + ", zink " + (zink == null ? "NOT FOUND in components/zink" : zink.getPath());

        // the container's and the game's compatibility settings: driver options, versions, components, drives
        Compat compat = Compat.of(this, getIntent().getIntExtra("compat_container", 0), getIntent().getStringExtra("shortcut_path"));
        if (compat != null) {
            env += compat.env(env);
            String dlls = compat.apply(getFilesDir(), root, prefix);
            if (!dlls.isEmpty()) {
                if (env.contains("WINEDLLOVERRIDES=")) env = env.replaceAll("(?m)^WINEDLLOVERRIDES=(.*)$", "WINEDLLOVERRIDES=$1;" + java.util.regex.Matcher.quoteReplacement(dlls));
                else env += "\nWINEDLLOVERRIDES=winemenubuilder.exe=d;" + dlls;
            }
        }

        // PanVK reads BC textures itself. The wrapper only trusts Qualcomm and Turnip with that and would decode them
        // on its own, which loses pictures in games. "BCN Emulation: auto" therefore means off on PanVK.
        if ((driverNote.contains("panvk") || driverNote.contains("panfrost")) && !("\n" + env).contains("\nWRAPPER_EMULATE_BCN="))
            env += "\nWRAPPER_EMULATE_BCN=0";

        float refreshRate = getWindowManager().getDefaultDisplay().getRefreshRate();
        int hz = refreshRate > 1f ? Math.round(refreshRate) : 60;
        int wantHz = getIntent().getIntExtra("hz", 0);
        if (wantHz > 0 && useRefreshRate(wantHz)) {
            hz = wantHz;
            if (!env.contains("DXVK_FRAME_RATE=")) env += "\nDXVK_FRAME_RATE=" + wantHz;
        }
        // DXVK writes its own log files: they are added to the run log
        File dxvkLogs = Logs.dxvk(this);
        if (!env.contains("DXVK_LOG_PATH=")) env += "\nDXVK_LOG_PATH=Z:" + dxvkLogs.getAbsolutePath();
        // the run log says which settings reached the game: a crash can come from any one of them
        StringBuilder used = new StringBuilder();
        for (String l : env.split("\n"))
            if (l.matches("(WRAPPER|DXVK|FEX|MESA|PANVK|TU|MALI|ZINK|VKD3D)_[A-Z0-9_]*=.*|WINEHOST_CPUS=.*") && !l.startsWith("DXVK_LOG_PATH="))
                used.append(' ').append(l);
        env += "\nWINEHOST_SETTINGS=" + (used.length() == 0 ? " (all default)" : used.toString())
                + " | from " + (compat == null ? "app settings only (no container)" : compat.source());
        try {
            String path = exe;
            if (!exe.contains(":") && !exe.contains("\\") && !exe.contains("/"))
                path = "C:\\windows\\system32\\" + (exe.toLowerCase().endsWith(".exe") ? exe : exe + ".exe");

            String cmd = (path.contains(" ") ? "\"" + path + "\"" : path) + (args == null || args.isEmpty() ? "" : " " + args);

            Native.setFit(getIntent().getIntExtra("fit", 1));
            int scale = getIntent().getIntExtra("scale", 100);
            int percent = Math.max(25, Math.min(100, scale));
            android.graphics.Rect size = h.getSurfaceFrame();
            int screenW = 0, screenH = 0;
            String screen = getIntent().getStringExtra("screen");
            if (screen != null && screen.matches("\\d{3,4}x\\d{3,4}")) {
                screenW = Integer.parseInt(screen.substring(0, screen.indexOf('x')));
                screenH = Integer.parseInt(screen.substring(screen.indexOf('x') + 1));
            }
            view.startEffects(h.getSurface(),
                    screenW > 0 ? screenW : Math.max(320, (size.width() * percent / 100) & ~1),
                    screenH > 0 ? screenH : Math.max(240, (size.height() * percent / 100) & ~1));
            Native.start(h.getSurface(), root.getPath(), prefix.getPath(), tmp.getPath(), cmd, hz, env, scale, screenW, screenH);
            if (args != null && args.startsWith("/desktop")) wallpaper.start(this, getIntent().getIntExtra("compat_container", 0));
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

    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) {
        if (started) view.screenChanged(w, hh);
        else if (shapeMatches(h)) begin(h);
    }
    @Override public void surfaceDestroyed(SurfaceHolder h) {
        if (started) { view.screenDestroyed(); Native.setSurface(null); }
    }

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
        CrashWatch.expected(this);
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
            CrashWatch.expected(this);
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
        if (Native.frames() > 0 || view.effectsInputFrames() > 0) {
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
        if (view.effectsActive()) { ui.postDelayed(this::checkWindow, 1000); return; }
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
