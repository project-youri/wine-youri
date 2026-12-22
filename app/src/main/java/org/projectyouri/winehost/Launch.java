package org.projectyouri.winehost;

import android.app.Activity;
import android.content.Intent;
import android.widget.Toast;

import java.io.File;

/** Starts a Windows program (or the desktop) on Winedroid. */
public final class Launch {
    private Launch() { }

    /** Program part of a shortcut Exec line: what follows the wine command, without quotes. */
    public static String programOf(String execLine) {
        if (execLine == null) return "";
        String s = execLine.trim();
        if (s.startsWith("Exec=")) s = s.substring(5).trim();
        int w = s.indexOf(" wine ");
        if (w >= 0) s = s.substring(w + 6).trim();
        else if (s.startsWith("wine ")) s = s.substring(5).trim();
        if (s.startsWith("\"")) {
            int e = s.indexOf('"', 1);
            if (e > 0) return s.substring(1, e);
        }
        int sp = s.indexOf(' ');
        return sp > 0 ? s.substring(0, sp) : s;
    }

    /** Arguments following the program in an Exec line, or "". */
    public static String argsOf(String execLine) {
        if (execLine == null) return "";
        String s = execLine.trim();
        if (s.startsWith("Exec=")) s = s.substring(5).trim();
        int w = s.indexOf(" wine ");
        if (w >= 0) s = s.substring(w + 6).trim();
        else if (s.startsWith("wine ")) s = s.substring(5).trim();
        if (s.startsWith("\"")) {
            int e = s.indexOf('"', 1);
            return e > 0 ? s.substring(e + 1).trim() : "";
        }
        int sp = s.indexOf(' ');
        return sp > 0 ? s.substring(sp + 1).trim() : "";
    }

    public static String argumentsForShortcut(String execLine, String configuredArgs) {
        return configuredArgs != null && !configuredArgs.trim().isEmpty() ? configuredArgs : argsOf(execLine);
    }

    public static boolean ready(Activity a) {
        File root = new File(a.getFilesDir(), "winedroid-" + Installer.abi() + "/" + Installer.abi());
        return new File(root, "bin/wine").exists();
    }

    public static void run(Activity a, String exe, String args) { run(a, exe, args, -1); }

    public static void run(Activity a, String exe, String args, int controlsProfile) { run(a, exe, args, controlsProfile, null, null); }

    public static void run(Activity a, String exe, String args, int controlsProfile, String name, String path) {
        if (!ready(a)) {
            Toast.makeText(a, "Winedroid is not installed yet. Open Components to install it.", Toast.LENGTH_LONG).show();
            return;
        }
        Logs.clear(a);
        new File(Logs.tmp(a), "window-shown").delete();
        Logs.write(new File(Logs.tmp(a), "launched"), exe);
        Prefs p = new Prefs(a);
        a.startActivity(new Intent(a, WineActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("controls_profile", controlsProfile).putExtra("shortcut_name", name).putExtra("shortcut_path", path).putExtra("exe", exe).putExtra("args", args == null ? "" : args)
                .putExtra("env", p.envBlock()).putExtra("scale", p.scale()).putExtra("fit", p.fit())
                .putExtra("orientation", p.orientation()).putExtra("fps", p.fps()).putExtra("bubble", p.bubble()));
    }

    /** Picks and installs the GPU driver matching this device from the Project Youri drivers release. */
    public static String installDrivers(File files) throws Exception { return Drivers.install(files).trim(); }

    /** Installed driver summary, or null. */
    public static String driversInstalled(File files) {
        try { String s = Drivers.installed(files); return s == null || s.trim().isEmpty() ? null : s.trim(); } catch (Exception e) { return null; }
    }

    public static void desktop(Activity a) { run(a, "explorer", "/desktop=shell,AUTO"); }
}
