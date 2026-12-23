package org.projectyouri.winehost;

import android.app.Activity;
import android.content.Intent;
import android.widget.Toast;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;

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
        run(a, exe, args, controlsProfile, name, path, null, null, "");
    }

    /** {@code c}: the container whose settings apply (may be null); {@code extraEnv}: the shortcut's own variables. */
    public static void run(Activity a, String exe, String args, int controlsProfile, String name, String path,
                           Container c, String extraEnv, String stretched) {
        if (!ready(a)) {
            Toast.makeText(a, "Winedroid is not installed yet. Open Components to install it.", Toast.LENGTH_LONG).show();
            return;
        }
        Logs.clear(a);
        new File(Logs.tmp(a), "window-shown").delete();
        Logs.write(new File(Logs.tmp(a), "launched"), exe);
        Prefs p = new Prefs(a);
        StringBuilder env = new StringBuilder(p.envBlock());
        String screen = "";
        int hz = 0, fit = p.fit();
        if (c != null) {
            if (!c.getLC_ALL().isEmpty()) env.append("\nLC_ALL=").append(c.getLC_ALL());
            appendEnv(env, c.getEnvVars());
            if ("0".equals(c.getExtra("nativeScreen", "1"))) screen = c.getScreenSize();
            try { hz = Integer.parseInt(c.getExtra("refreshRate", "0")); } catch (NumberFormatException ignored) { }
        }
        // the shortcut's own switch wins over the container's
        if ("1".equals(stretched) || (stretched.isEmpty() && c != null && c.isFullscreenStretched())) fit = 2;
        appendEnv(env, extraEnv);
        a.startActivity(new Intent(a, WineActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("controls_profile", controlsProfile).putExtra("shortcut_name", name).putExtra("shortcut_path", path).putExtra("exe", exe).putExtra("args", args == null ? "" : args)
                .putExtra("env", env.toString()).putExtra("scale", p.scale()).putExtra("fit", fit)
                .putExtra("screen", screen).putExtra("hz", hz)
                .putExtra("compat_container", c == null ? 0 : c.id)
                .putExtra("orientation", p.orientation()).putExtra("fps", p.fps()).putExtra("bubble", p.bubble()));
    }

    /** Picks and installs the GPU driver matching this device from the Project Youri drivers release. */
    public static String installDrivers(File files) throws Exception { return Drivers.install(files).trim(); }

    /** Installed driver summary, or null. */
    public static String driversInstalled(File files) {
        try { String s = Drivers.installed(files); return s == null || s.trim().isEmpty() ? null : s.trim(); } catch (Exception e) { return null; }
    }

    public static void desktop(Activity a) { desktop(a, (Container) null); }

    public static void desktop(Activity a, Container c) {
        run(a, "explorer", "/desktop=shell,AUTO", -1, null, null, c, null, "");
    }

    public static void desktop(Activity a, int containerId) { desktop(a, new ContainerManager(a).getContainerById(containerId)); }

    private static void appendEnv(StringBuilder env, String vars) {
        if (vars == null) return;
        String user = Container.userEnvVars(vars);
        if (!user.isEmpty()) env.append('\n').append(user.replace(' ', '\n'));
    }
}
