package org.projectyouri.winehost;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

/** GPU load in percent, read from the driver's sysfs files. Which file exists depends on the phone; -1 when none can be read. */
final class Gpu {
    private static String found;   // the file that worked last time

    private static String line(String path) {
        try (BufferedReader r = new BufferedReader(new FileReader(path))) { return r.readLine(); } catch (Exception e) { return null; }
    }

    /** The first number in "37", "37@500000000Hz", "busy 37 total 100", or "load 37%"; -1 when there is none. */
    private static int parse(String s) {
        if (s == null) return -1;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+").matcher(s);
        if (!m.find()) return -1;
        int v = Integer.parseInt(m.group());
        return v >= 0 && v <= 100 ? v : -1;
    }

    static int percent() {
        if (found != null) { int v = parse(line(found)); if (v >= 0) return v; found = null; }
        java.util.List<String> paths = new java.util.ArrayList<>();
        paths.add("/sys/class/misc/mali0/device/utilisation");
        paths.add("/sys/kernel/gpu/gpu_busy");
        paths.add("/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage");
        paths.add("/sys/devices/platform/mali/utilization");
        paths.add("/proc/mali/utilization");
        paths.add("/sys/kernel/ged/hal/gpu_utilization");   // MediaTek
        paths.add("/sys/module/ged/parameters/gpu_loading");
        paths.add("/sys/module/ged/parameters/gpu_cust_boost_freq");
        paths.add("/sys/devices/platform/soc/soc:mali/utilization");
        File[] plat = new File("/sys/devices/platform").listFiles();
        if (plat != null) for (File f : plat) {
            String n = f.getName().toLowerCase();
            if (n.contains("mali") || n.contains("gpu")) { paths.add(f + "/utilisation"); paths.add(f + "/gpu_utilization"); paths.add(f + "/load"); }
        }
        File[] dev = new File("/sys/class/devfreq").listFiles();
        if (dev != null) for (File f : dev) {
            String n = f.getName().toLowerCase();
            if (n.contains("mali") || n.contains("gpu")) { paths.add(f + "/load"); paths.add(f + "/device/utilisation"); }
        }
        for (String p : paths) {
            int v = parse(line(p));
            if (v >= 0) { found = p; return v; }
        }
        return -1;
    }

    /** Clock in MHz when the load itself cannot be read; -1 when nothing can. */
    static int mhz() {
        java.util.List<String> paths = new java.util.ArrayList<>();
        paths.add("/sys/kernel/ged/hal/current_freqency");   // MediaTek spells it like this
        paths.add("/sys/class/kgsl/kgsl-3d0/gpuclk");
        File[] dev = new File("/sys/class/devfreq").listFiles();
        if (dev != null) for (File f : dev) {
            String n = f.getName().toLowerCase();
            if (n.contains("mali") || n.contains("gpu")) paths.add(f + "/cur_freq");
        }
        for (String p : paths) {
            String l = line(p);
            if (l == null) continue;
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+").matcher(l);
            if (!m.find()) continue;
            long v = Long.parseLong(m.group());
            if (v > 1000000) v /= 1000000; else if (v > 1000) v /= 1000;
            if (v > 0 && v < 5000) return (int) v;
        }
        return -1;
    }

    private static volatile float fps = -1;

    /** The HUD hands over the frames per second it measures, for the estimate below. */
    static void setFps(float f) { fps = f; }

    /**
     * Arithmetic, not a measurement: used only when Android does not let us read the GPU.
     * load = frames per second / screen refresh rate x (Wine display scale)^2, at most 100 %.
     * -1 when there is no frame rate yet.
     */
    static int estimate(android.content.Context c) {
        float f = fps;
        if (f < 0) return -1;
        float hz = ((android.view.WindowManager) c.getSystemService(android.content.Context.WINDOW_SERVICE)).getDefaultDisplay().getRefreshRate();
        float scale = new Prefs(c).scale() / 100f;
        return Math.max(0, Math.min(100, Math.round(f / Math.max(1f, hz) * scale * scale * 100f)));
    }

    /**
     * Clock estimate: assumes the governor scales the clock linearly from 30 % of the top clock (idle) to the
     * top clock (full load). A guess, the real table cannot be read.
     */
    static int estimateMhz(android.content.Context c) {
        int e = estimate(c);
        if (e < 0) return -1;
        int max = new Prefs(c).gpuMaxMhz();
        return Math.round(max * (0.30f + 0.70f * e / 100f));
    }

    /** What the HUD and the panel show: the real value when readable, otherwise an estimate marked "est.". */
    static String text(android.content.Context c) {
        Prefs p = new Prefs(c);
        boolean clock = p.gpuClock();
        if (clock) { int f = mhz(); if (f >= 0) return f + " MHz"; }
        else { int v = percent(); if (v >= 0) return v + "%"; }
        if (p.gpuEstimate()) {
            if (clock) { int m = estimateMhz(c); if (m >= 0) return "~" + m + " MHz est."; }
            else { int e = estimate(c); if (e >= 0) return "~" + e + "% est."; }
        }
        return "N/A";
    }

    static String text() {
        int v = percent();
        if (v >= 0) return v + "%";
        int f = mhz();
        return f >= 0 ? f + " MHz" : "N/A";
    }
}
