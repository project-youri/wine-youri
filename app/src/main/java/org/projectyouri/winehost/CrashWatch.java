package org.projectyouri.winehost;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;

import java.io.File;
import java.io.RandomAccessFile;

/**
 * The two crashes the app cannot catch where they happen: a Windows program dying (Wine only writes it to its log)
 * and the whole Wine process being killed by a native fault or for memory (seen after the fact, from the system).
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

    private static void check(Activity a) {
        try {
            SharedPreferences p = a.getSharedPreferences("crash", Context.MODE_PRIVATE);
            long seen = p.getLong("seen", -1), now = System.currentTimeMillis();
            p.edit().putLong("seen", now).apply();
            if (seen < 0) return;
            ActivityManager am = (ActivityManager) a.getSystemService(Context.ACTIVITY_SERVICE);
            for (ApplicationExitInfo e : am.getHistoricalProcessExitReasons(a.getPackageName(), 0, 8)) {
                if (e.getTimestamp() <= seen || !e.getProcessName().endsWith(":wine")) continue;
                String why = e.getReason() == ApplicationExitInfo.REASON_CRASH_NATIVE ? "Wine crashed (native fault, signal " + e.getStatus() + ")"
                        : e.getReason() == ApplicationExitInfo.REASON_LOW_MEMORY ? "Android closed Wine: out of memory" : null;
                if (why != null) { CrashActivity.show(a, why); return; }
            }
        } catch (Throwable t) { android.util.Log.w("winehost", "exit reasons: " + t); }
    }

    private CrashWatch() { }
}
