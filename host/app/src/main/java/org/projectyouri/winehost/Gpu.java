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

    static String text() { int v = percent(); return v < 0 ? "N/A" : v + "%"; }
}
