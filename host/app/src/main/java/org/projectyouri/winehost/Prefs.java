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
    boolean trace() { return sp.getBoolean("trace", false); }

    /** KEY=VALUE lines for Wine's process: WINEDEBUG first, then the user's own lines (they win). */
    String envBlock() {
        return "WINEDEBUG=" + debug() + (trace() ? ",trace+androiddrv" : "") + "\n" + env();
    }
}
