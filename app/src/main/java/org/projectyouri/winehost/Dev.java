package org.projectyouri.winehost;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

/** Developer helpers. */
final class Dev {
    /** Kills the ":wine" process (Wine lives there). */
    static void stopWine(Context c) {
        CrashWatch.expected(c);
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> list = am.getRunningAppProcesses();
        if (list == null) return;
        for (ActivityManager.RunningAppProcessInfo p : list)
            if (p.processName.equals(c.getPackageName() + ":wine")) android.os.Process.killProcess(p.pid);
    }

    /** Deletes a tree WITHOUT following symlinks: the prefix holds dosdevices/z: -> / */
    static void deleteTree(File f) {
        if (!Files.isSymbolicLink(f.toPath()) && f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) for (File x : children) deleteTree(x);
        }
        f.delete();
    }

    /** Identifies the installed Winedroid build: a prefix made by another build fails to load (c0000135). */
    static String wineSig(File root) {
        String[] probes = {"lib/wine/aarch64-windows/kernel32.dll", "lib/wine/aarch64-unix/ntdll.so"};
        StringBuilder sb = new StringBuilder();
        for (String p : probes) {
            File f = new File(root, p);
            if (f.exists()) sb.append(p).append(':').append(f.length()).append(':').append(f.lastModified() / 1000).append(';');
        }
        return sb.toString();
    }

    /**
     * Gives back a prefix that matches the installed Winedroid. A prefix made by an older build is deleted and
     * recreated; the user profile folders (game saves live there) are kept and put back before Wine starts.
     */
    static void matchPrefix(File files, File root, File prefix) {
        String sig = wineSig(root);
        if (sig.isEmpty()) return;
        File marker = new File(prefix, ".youri_wine");
        try {
            if (marker.exists()) {
                String old = new String(Files.readAllBytes(marker.toPath()));
                if (!old.equals(sig)) {
                    android.util.Log.i("winehost", "prefix belongs to another Winedroid build, recreating it");
                    File users = new File(prefix, "drive_c/users"), keep = new File(files, "users-backup");
                    deleteTree(keep);
                    boolean kept = users.isDirectory() && users.renameTo(keep);
                    deleteTree(prefix);
                    prefix.mkdirs();
                    if (kept) {
                        new File(prefix, "drive_c").mkdirs();
                        if (!keep.renameTo(new File(prefix, "drive_c/users")))
                            android.util.Log.w("winehost", "could not put the user folders back, they are in " + keep);
                    }
                }
            }
            prefix.mkdirs();
            Files.write(marker.toPath(), sig.getBytes());
        } catch (Exception e) {
            android.util.Log.w("winehost", "prefix check failed: " + e);
        }
    }

    static String status(Context c) {
        File files = c.getFilesDir();
        File root = Installer.root(files);
        StringBuilder sb = new StringBuilder();
        sb.append(root.exists() ? "Winedroid: installed" : "Winedroid: NOT installed");
        sb.append("   FEX: ").append(hasFex(root) ? "yes" : "no");
        sb.append("   DXVK: ").append(new File(files, "components/dxvk").exists() ? "yes" : "no");
        sb.append("   Zink: ").append(Installer.findFile(new File(files, "components/zink"), "libEGL_zink.so", 3) != null ? "yes" : "no");
        sb.append("   prefix: ").append(new File(files, "prefix").exists() ? "yes" : "no");
        String drv = Drivers.installed(files);
        sb.append("\nGPU driver: ").append(drv == null ? "none" : drv);
        sb.append("   Wrapper: ").append(new File(Drivers.wrapperDir(files), "libvulkan_wrapper.so").isFile() ? "yes" : "no");
        return sb.toString();
    }

    private static boolean hasFex(File root) {
        File[] l = new File(root, "lib/wine/aarch64-unix").listFiles();
        if (l != null) for (File f : l) if (f.getName().toLowerCase().contains("fex")) return true;
        return false;
    }

    static String device(Context c) {
        String v = DeviceGpu.vendor(), f = DeviceGpu.family();
        return Build.MANUFACTURER + " " + Build.MODEL + "\nAndroid " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT
                + ")\nABI " + Installer.abi()
                + "\nGPU: " + DeviceGpu.renderer() + " [" + (v.isEmpty() ? "unknown" : v) + (f.isEmpty() ? "" : "/" + f) + "]"
                + "\nFiles: " + c.getFilesDir();
    }

    private Dev() { }
}
