package org.projectyouri.winehost;

import android.content.Context;
import android.content.SharedPreferences;

/** Launcher settings. Read in the main process and handed to the Wine process as Intent extras. */
final class Prefs {
    final SharedPreferences sp;

    Prefs(Context c) { sp = c.getSharedPreferences("host", Context.MODE_PRIVATE); }

    String program() { return sp.getString("program", "notepad"); }
    String args() { return sp.getString("args", ""); }
    String debug() { return sp.getString("debug", "err+all,fixme-all,warn+androiddrv,+pid"); }
    String env() { return sp.getString("env", ""); }
    boolean fps() { return sp.getBoolean("fps", true); }
    boolean bubble() { return sp.getBoolean("bubble", true); }
    /** Keep the screen awake while Wine runs. */
    boolean keepOn() { return sp.getBoolean("keepon", true); }
    /** Wine's screen as a percentage of the real one: lower is faster and makes the Windows UI look bigger. */
    int scale() {
        try { return Math.max(25, Math.min(100, Integer.parseInt(sp.getString("scale", "100").trim()))); }
        catch (NumberFormatException e) { return 100; }
    }
    /** "landscape", "portrait" or "auto" */
    String orientation() { return sp.getString("orientation", "landscape"); }
    /** Windows title bars and borders: off by default, the Android app has its own bar. */
    boolean frames() { return sp.getBoolean("frames", false); }
    boolean trace() { return sp.getBoolean("trace", false); }

    /** KEY=VALUE lines for Wine's process: WINEDEBUG first, then the user's own lines (they win). */
    String envBlock() {
        return "WINEDEBUG=" + debug() + (trace() ? ",trace+androiddrv" : "") + "\nWINEANDROID_FRAMES=" + (frames() ? "1" : "0") + "\n" + env();
    }
}
