package org.projectyouri.winehost;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.nio.file.Files;

/** Launcher settings. Read in the main process and handed to the Wine process as Intent extras. */
final class Prefs {
    final SharedPreferences sp;
    private final Context ctx;

    Prefs(Context c) { ctx = c; sp = c.getSharedPreferences("host", Context.MODE_PRIVATE); }

    String program() { return sp.getString("program", "notepad"); }
    String args() { return sp.getString("args", ""); }
    /** Quiet by default: only errors. (The old default with warn+androiddrv and +pid made the log very long.) */
    String debug() {
        String v = sp.getString("debug", "err+all,fixme-all").trim();
        return v.isEmpty() || v.equals("err+all,fixme-all,warn+androiddrv,+pid") ? "err+all,fixme-all" : v;
    }
    String env() { return sp.getString("env", ""); }
    boolean fps() { return sp.getBoolean("fps", true); }
    boolean bubble() { return sp.getBoolean("bubble", true); }
    /** Wine's screen as a percentage of the real one: lower is faster and makes the Windows UI look bigger. */
    int scale() {
        try { return Math.max(25, Math.min(100, Integer.parseInt(sp.getString("scale", "100").trim()))); }
        catch (NumberFormatException e) { return 100; }
    }
    /** "landscape", "portrait" or "auto" */
    String orientation() { return sp.getString("orientation", "landscape"); }
    /** Game window on the whole screen: 0 off, 1 keep the aspect ratio (black bars), 2 stretch. */
    int fit() { return Math.max(0, Math.min(2, sp.getInt("fit", 1))); }
    boolean trace() { return sp.getBoolean("trace", false); }

    /** Adds +aaudio to WINEDEBUG so the sound driver explains itself in the log. */
    boolean audioTrace() { return sp.getBoolean("audio_trace", false); }
    /** DXVK's own overlay: "" (off), "fps" or "full". */
    String dxvkHud() { return sp.getString("dxvk_hud", ""); }
    /** DXVK frame limit, 0 = off. */
    int dxvkFrameRate() { return sp.getInt("dxvk_fps", 0); }
    /** Show an estimated GPU load when the real one cannot be read. */
    boolean gpuEstimate() { return sp.getBoolean("gpu_estimate", true); }
    /** Show the GPU clock (MHz) instead of the load. */
    boolean gpuClock() { return sp.getBoolean("gpu_clock", true); }
    /** Top GPU clock of the phone, used by the clock estimate. Mali-G57 MP1 in the Unisoc T606 is listed at 650 MHz. */
    int gpuMaxMhz() { return sp.getInt("gpu_max_mhz", 650); }
    boolean dxvkLog() { return sp.getBoolean("dxvk_log", false); }
    /** "windows" game arguments, saved per program. */
    String gameArgs(String exe) { return sp.getString("args:" + exe, ""); }
    void gameArgs(String exe, String a) { sp.edit().putString("args:" + exe, a).apply(); }

    /** KEY=VALUE lines for Wine's process: WINEDEBUG first, then the settings, then the user's own lines (they win). */
    String envBlock() {
        StringBuilder b = new StringBuilder("WINEDEBUG=" + debug() + (trace() ? ",trace+androiddrv" : "") + (audioTrace() ? ",+aaudio" : "") + "\n");
        if (!dxvkHud().isEmpty()) b.append("DXVK_HUD=").append(dxvkHud()).append('\n');
        if (dxvkFrameRate() > 0) b.append("DXVK_FRAME_RATE=").append(dxvkFrameRate()).append('\n');
        if (dxvkLog()) b.append("DXVK_LOG_LEVEL=info\n");
        try {
            File f = new File(new File(ctx.getFilesDir(), "components/drivers"), "active.env");
            if (f.exists()) {
                String drv = new String(Files.readAllBytes(f.toPath()), "UTF-8").trim();
                if (!drv.isEmpty()) b.append(drv).append('\n');
            }
        } catch (Exception ignored) { }
        return b + env();
    }
}
