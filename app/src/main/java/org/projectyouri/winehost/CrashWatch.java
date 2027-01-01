package org.projectyouri.winehost;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.RandomAccessFile;

/**
 * The two crashes the app cannot catch where they happen: a Windows program dying (Wine only writes it to its log)
 * and the whole Wine process ending without the user asking (seen after the fact, from the system).
 */
public final class CrashWatch {
    /** In the Wine process: watches the log for Wine's "Unhandled ..." report and shows the crash screen once. */
    static void watchWineLog(Context c) {
        Thread t = new Thread(() -> {
            File log = new File(Logs.tmp(c), "wine.log");
            long from = 0;
            while (true) {
                try {
                    Thread.sleep(2000);
                    if (log.length() < from) from = 0;
                    try (RandomAccessFile r = new RandomAccessFile(log, "r")) {
                        r.seek(from);
                        for (String line; (line = r.readLine()) != null; )
                            if (line.contains("Unhandled page fault") || line.contains("Unhandled exception")
                                    || line.contains("wine: Unhandled")) {
                                expected(c);
                                CrashActivity.show(c, line.length() > 200 ? line.substring(0, 200) : line);
                                return;
                            }
                        from = r.getFilePointer();
                    }
                } catch (InterruptedException e) {
                    return;
                } catch (Throwable ignored) { }
            }
        }, "crash-watch");
        t.setDaemon(true);
        t.start();
    }

    /** In the app process: when a screen comes up, reports a Wine process death that happened since the last look. */
    public static void install(Application app) {
        if (Build.VERSION.SDK_INT < 30 || Application.getProcessName().endsWith(":wine")) return;
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityResumed(Activity a) { if (!(a instanceof CrashActivity)) check(a); }
            @Override public void onActivityCreated(Activity a, Bundle b) { }
            @Override public void onActivityStarted(Activity a) { }
            @Override public void onActivityPaused(Activity a) { }
            @Override public void onActivityStopped(Activity a) { }
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
            @Override public void onActivityDestroyed(Activity a) { }
        });
    }

    /** Marks that the Wine process is up. A death while the mark is still there was not asked for. */
    static void started(Context c) { Logs.write(mark(c), ""); }

    /** The user is closing Wine, or the crash is already on screen. */
    static void expected(Context c) { mark(c).delete(); }

    private static File mark(Context c) { return new File(Logs.tmp(c), "running"); }

    private static void check(Activity a) { check(a, 5); }

    private static void check(Activity a, int tries) {
        try {
            File mark = mark(a);
            if (!mark.exists()) return;
            ActivityManager am = (ActivityManager) a.getSystemService(Context.ACTIVITY_SERVICE);
            boolean alive = false;
            for (ActivityManager.RunningAppProcessInfo p : am.getRunningAppProcesses())
                if (p.processName.endsWith(":wine")) alive = true;
            ApplicationExitInfo dead = null;
            for (ApplicationExitInfo e : am.getHistoricalProcessExitReasons(a.getPackageName(), 0, 8))
                if (e.getProcessName().endsWith(":wine") && e.getTimestamp() >= mark.lastModified()) { dead = e; break; }
            // a record just written can still say "unknown": the signal or exit code is filled in a moment later
            if (alive || dead == null || dead.getReason() == ApplicationExitInfo.REASON_UNKNOWN && tries > 0) {
                // the system may still be tearing the process down or writing its record
                if (tries > 0) new Handler(Looper.getMainLooper()).postDelayed(() -> check(a, tries - 1), 1000);
                return;
            }
            long since = mark.lastModified();
            expected(a);
            String why = why(dead);
            if (why == null) return;
            String said = Logs.gameError(a, since);
            CrashActivity.show(a, said == null ? why : said + "\n\n" + why);
        } catch (Throwable t) { android.util.Log.w("winehost", "exit reasons: " + t); }
    }

    /** What to tell the user, or null when the user ended the process (swiped the app away, force stop). */
    static String why(ApplicationExitInfo e) {
        String detail = e.getDescription() == null ? "" : "\n" + e.getDescription();
        switch (e.getReason()) {
            case ApplicationExitInfo.REASON_USER_REQUESTED:
            case ApplicationExitInfo.REASON_USER_STOPPED: return null;
            case ApplicationExitInfo.REASON_CRASH_NATIVE: return "Wine crashed (native fault, signal " + e.getStatus() + ")" + detail;
            case ApplicationExitInfo.REASON_LOW_MEMORY: return "Android closed Wine: out of memory" + detail;
            case ApplicationExitInfo.REASON_EXIT_SELF: return "Wine closed by itself (exit code " + e.getStatus() + ")" + detail;
            case ApplicationExitInfo.REASON_SIGNALED: return "Wine was killed (signal " + e.getStatus() + ")" + detail;
            default: return "Wine stopped (reason " + e.getReason() + ", status " + e.getStatus() + ")" + detail;
        }
    }

    private CrashWatch() { }
}
