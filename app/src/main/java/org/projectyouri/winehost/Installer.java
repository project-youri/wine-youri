package org.projectyouri.winehost;

import android.os.Build;
import android.system.Os;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

final class Installer {
    static final String ORG = "https://github.com/project-youri/";

    static String abi() { return Build.SUPPORTED_ABIS[0].startsWith("arm64") ? "arm64-v8a" : "x86_64"; }
    static boolean arm64() { return abi().equals("arm64-v8a"); }
    static File root(File files) { return new File(files, "winedroid-" + abi() + "/" + abi()); }

    static void installWinedroid(File files) throws Exception {
        File archive = fetch(files, ORG + "youri-winedroid/releases/latest/download/winedroid-" + abi() + ".tar.xz");
        Dev.deleteTree(new File(files, "winedroid-" + abi()));
        extractTarXz(archive, files, null);
        if (arm64() && new File(files, "components/fex").exists()) applyFex(files);
        applyDxvk(files);
    }

    static void installFex(File files) throws Exception {
        if (!arm64()) throw new IllegalStateException("FEX is arm64 only");
        final File keep = new File(files, "components/fex");
        File archive = fetch(files, ORG + "youri-FEX/releases/latest/download/fex-arm64.tar.xz");
        Dev.deleteTree(keep);
        extractTarXz(archive, files, name -> (name.startsWith("pe/") || name.startsWith("unix/")) ? new File(keep, name) : null);
        applyFex(files);
    }

    static void applyFex(File files) throws Exception {
        File keep = new File(files, "components/fex"), r = root(files);
        copyDir(new File(keep, "pe"), new File(r, "lib/wine/aarch64-windows"));
        copyDir(new File(keep, "unix"), new File(r, "lib/wine/aarch64-unix"));
    }

    private static void copyDir(File from, File to) throws Exception {
        File[] l = from.listFiles();
        if (l == null) return;
        to.mkdirs();
        for (File f : l) if (f.isFile()) try (InputStream in = new java.io.FileInputStream(f)) { copy(in, new File(to, f.getName())); }
    }

    /* The newest DXVK refuses drivers below Vulkan 1.3 (the phone's own Mali driver is 1.1), so the last 1.10.3 build
     * is kept beside it and is what the "1.10.3" setting means; "latest" in the settings picks the newest. */
    private static final String LEGACY_DXVK = ORG + "youri-dxvk/releases/download/dxvk-20261215-e4fd5e9/dxvk-android.tar.xz";
    private static final String LEGACY_DXVK_SHA256 = "4eb6f049ab47e43ac3947fe12c073264ba2c0d2c28c64d3f021f00873eb3cc62";
    static volatile boolean latestDxvk;

    private static File legacyDir(File files) { return new File(files, "components/dxvk-1.10.3"); }

    /** The build that the current setting uses. */
    static File dxvkDir(File files) {
        File legacy = legacyDir(files);
        return !latestDxvk && findDir(legacy, "arm64x", 2) != null ? legacy : new File(files, "components/dxvk");
    }

    static boolean legacyDxvkMissing(File files) {
        return !latestDxvk && new File(files, "components/dxvk").isDirectory() && findDir(legacyDir(files), "arm64x", 2) == null;
    }

    /** Blocks: call from a background thread. */
    static void installLegacyDxvk(android.content.Context c) throws Exception {
        final File files = c.getFilesDir(), part = new File(files, "components/dxvk-1.10.3.new");
        File archive = Remote.download(c, LEGACY_DXVK, LEGACY_DXVK_SHA256);
        Dev.deleteTree(part);
        extractTarXz(archive, files, name -> new File(part, name));
        Dev.deleteTree(legacyDir(files));
        if (!part.renameTo(legacyDir(files))) throw new java.io.IOException("Cannot save DXVK 1.10.3");
    }

    static void installDxvk(File files) throws Exception {
        final File d = new File(files, "components/dxvk");
        File archive = fetch(files, ORG + "youri-dxvk/releases/latest/download/dxvk-android.tar.xz");
        Dev.deleteTree(d);
        extractTarXz(archive, files, name -> new File(d, name));
        applyDxvk(files);
    }

    static File findFile(File dir, String name, int depth) {
        File[] l = dir.listFiles();
        if (l == null) return null;
        for (File f : l) if (f.isFile() && f.getName().equals(name)) return f;
        if (depth > 0) for (File f : l) if (f.isDirectory()) { File r = findFile(f, name, depth - 1); if (r != null) return r; }
        return null;
    }

    private static File findDir(File dir, String name, int depth) {
        File[] l = dir.listFiles();
        if (l == null) return null;
        for (File f : l) if (f.isDirectory() && f.getName().equals(name)) return f;
        if (depth > 0) for (File f : l) if (f.isDirectory()) { File r = findDir(f, name, depth - 1); if (r != null) return r; }
        return null;
    }

    static void applyDxvk(File files) throws Exception {
        File keep = dxvkDir(files), r = root(files);
        if (!keep.exists()) return;

        // ✅ Copy ARM64X -> lib/wine/aarch64-windows (builtin)
        File arm64x = findDir(keep, "arm64x", 2);
        if (arm64x != null) {
            copyDir(arm64x, new File(r, "lib/wine/aarch64-windows"));
        }

        // ✅ Copy x32 -> lib/wine/i386-windows (builtin, for 32-bit apps)
        File x32 = findDir(keep, "x32", 2);
        if (x32 != null) {
            copyDir(x32, new File(r, "lib/wine/i386-windows"));
        }

        // ✅ Copy x64 -> lib/wine/x86_64-windows (builtin, for 64-bit x64 apps)
        File x64 = findDir(keep, "x64", 2);
        if (x64 != null) {
            copyDir(x64, new File(r, "lib/wine/x86_64-windows"));
        }

        copyDxvkToPrefix(files);
    }

    /**
     * DXVK as native DLLs in the prefix, one build per Windows folder. Taking another build's folder is not harmless:
     * a 64-bit program cannot load 32-bit files, and x64 files on ARM64 run translated instead of natively.
     */
    static void copyDxvkToPrefix(File files) throws Exception {
        File keep = dxvkDir(files), windows = new File(files, "prefix/drive_c/windows");
        String[][] sets = { { arm64() ? "arm64x" : "x64", "system32" }, { "x32", "syswow64" } };
        for (String[] set : sets) {
            File from = findDir(keep, set[0], 2), to = new File(windows, set[1]);
            if (from != null && to.isDirectory()) copyDir(from, to);
        }
    }

    /**
     * Direct3D 12: vkd3d-proton's d3d12 in place of Wine's own, or Wine's own put back. It presents through DXVK's
     * dxgi and needs the one from current DXVK, so it is only used with the DXVK setting "latest". Returns true
     * when vkd3d-proton is in place.
     */
    static boolean applyVkd3d(File files, File prefix, boolean on) throws Exception {
        File keep = new File(files, "components/vkd3d"), r = root(files), save = new File(files, "components/wine-d3d12");
        String[][] sets = {
                arm64() ? new String[] { "arm64x", "aarch64-windows", "system32" } : new String[] { "x64", "x86_64-windows", "system32" },
                { "x32", "i386-windows", "syswow64" } };
        boolean used = false;
        for (String[] set : sets) {
            File from = findDir(keep, set[0], 2);
            File windows = new File(prefix, "drive_c/windows/" + set[2]);
            for (String name : new String[] { "d3d12.dll", "d3d12core.dll" }) {
                File ours = from == null ? null : new File(from, name);
                File builtin = new File(r, "lib/wine/" + set[1] + "/" + name);
                File saved = new File(save, set[1] + "/" + name);
                if (!builtin.isFile()) continue;
                boolean replaced = ours != null && ours.isFile() && ours.length() == builtin.length();
                File source;
                if (on && ours != null && ours.isFile()) {
                    if (!replaced) { saved.getParentFile().mkdirs(); copyFile(builtin, saved); }
                    copyFile(ours, builtin);
                    source = ours;
                    used = true;
                } else {
                    if (!saved.isFile()) continue;   // never replaced
                    if (replaced) copyFile(saved, builtin);
                    source = builtin;
                }
                if (windows.isDirectory()) copyFile(source, new File(windows, name));
            }
        }
        return used;
    }

    private static void copyFile(File from, File to) throws Exception {
        try (InputStream in = new java.io.FileInputStream(from)) { copy(in, to); }
    }

    static void restoreD3d(File files) throws Exception {
        File save = new File(files, "components/wine-d3d"), r = root(files);
        File[] dirs = save.listFiles();
        if (dirs != null) for (File d : dirs) copyDir(d, new File(r, "lib/wine/" + d.getName()));
    }

    static boolean dxvkApplied(File files) {
        File from = findDir(dxvkDir(files), "arm64x", 2);
        if (from == null) return true;
        File a = new File(from, "d3d11.dll"), b = new File(root(files), "lib/wine/aarch64-windows/d3d11.dll");
        return a.exists() && b.exists() && a.length() == b.length();
    }

    static void installZink(File files) throws Exception {
        File d = new File(files, "components/zink");
        File zip = fetch(files, ORG + "youri-zink/releases/latest/download/zink-android-arm64.zip");
        Dev.deleteTree(d);
        d.mkdirs();
        try (ZipInputStream z = new ZipInputStream(new BufferedInputStream(new java.io.FileInputStream(zip)))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                File out = new File(d, e.getName());
                if (!inside(out, d)) continue;
                if (e.isDirectory()) { out.mkdirs(); continue; }
                out.getParentFile().mkdirs();
                copy(z, out);
            }
        } finally {
            zip.delete();
        }
    }

    /** Unpacks a zip into dir (no path escape), then deletes the zip. */
    static void unzip(File zip, File dir) throws Exception {
        try (ZipInputStream z = new ZipInputStream(new BufferedInputStream(new java.io.FileInputStream(zip)))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                File out = new File(dir, e.getName());
                if (!inside(out, dir)) continue;
                if (e.isDirectory()) { out.mkdirs(); continue; }
                out.getParentFile().mkdirs();
                copy(z, out);
            }
        } finally {
            zip.delete();
        }
    }

    interface Mapper { File map(String name); }

    interface Progress { void downloaded(long megabytes, long totalMegabytes); }
    static volatile Progress progress;

    interface Unpack { void unpacked(int percent, String file); }
    static volatile Unpack unpack;

    private static final class Counting extends java.io.FilterInputStream {
        long read;
        Counting(InputStream in) { super(in); }
        @Override public int read() throws java.io.IOException { int b = super.read(); if (b >= 0) read++; return b; }
        @Override public int read(byte[] b, int o, int l) throws java.io.IOException { int n = super.read(b, o, l); if (n > 0) read += n; return n; }
    }

    static File fetch(File files, String url) throws Exception {
        File dir = new File(files, "downloads");
        dir.mkdirs();
        String name = url.substring(url.lastIndexOf('/') + 1);
        File part = new File(dir, name + ".part"), etagFile = new File(dir, name + ".etag");
        java.io.IOException last = null;
        for (int attempt = 1; attempt <= 8; attempt++) {
            try {
                long have = part.length();
                String etag = have > 0 && etagFile.exists() ? new String(java.nio.file.Files.readAllBytes(etagFile.toPath())) : null;
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setInstanceFollowRedirects(true);
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                if (have > 0 && etag != null) {
                    c.setRequestProperty("Range", "bytes=" + have + "-");
                    c.setRequestProperty("If-Range", etag);
                } else have = 0;
                int code = c.getResponseCode();
                if (code != 200 && code != 206) throw new java.io.IOException("HTTP " + code + " for " + url);
                boolean resumed = code == 206;
                if (!resumed) have = 0;
                String newTag = c.getHeaderField("ETag");
                if (newTag != null) java.nio.file.Files.write(etagFile.toPath(), newTag.getBytes());
                long total = c.getContentLengthLong() < 0 ? -1 : have + c.getContentLengthLong();
                long done = have, shown = -1;
                try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(part, resumed)) {
                    byte[] buf = new byte[1 << 16];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        done += n;
                        Progress p = progress;
                        if (p != null && done >> 20 != shown) p.downloaded(shown = done >> 20, total >> 20);
                    }
                }
                if (total >= 0 && done < total) throw new java.io.IOException("download cut short at " + done + " of " + total);
                etagFile.delete();
                return part;
            } catch (java.io.IOException e) {
                last = e;
                if (attempt < 8) Thread.sleep(Math.min(20000L, 2000L * attempt));
            }
        }
        throw last;
    }

    private static boolean inside(File f, File dir) throws Exception {
        return f.getCanonicalPath().startsWith(dir.getCanonicalPath());
    }

    private static void copy(InputStream in, File out) throws Exception {
        try (FileOutputStream fo = new FileOutputStream(out)) {
            byte[] buf = new byte[1 << 16]; int n;
            while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
        }
        out.setExecutable(true, false);
        out.setReadable(true, false);
    }

    private static void extractTarXz(File archive, File base, Mapper mapper) throws Exception {
        final long total = Math.max(1, archive.length());
        long lastReport = 0;
        try (Counting in = new Counting(new BufferedInputStream(new java.io.FileInputStream(archive), 1 << 16)); TarArchiveInputStream tar = new TarArchiveInputStream(new XZCompressorInputStream(in))) {
            TarArchiveEntry e;
            while ((e = tar.getNextTarEntry()) != null) {
                long now = System.currentTimeMillis();
                Unpack u = unpack;
                if (u != null && now - lastReport > 250) {
                    lastReport = now;
                    u.unpacked((int) Math.min(100, in.read * 100 / total), e.getName());
                }
                File out = mapper == null ? new File(base, e.getName()) : mapper.map(e.getName());
                if (out == null || !inside(out, base)) continue;
                if (e.isDirectory()) { out.mkdirs(); continue; }
                out.getParentFile().mkdirs();
                if (e.isSymbolicLink()) { out.delete(); Os.symlink(e.getLinkName(), out.getPath()); continue; }
                copy(tar, out);
            }
        } finally {
            archive.delete();
        }
    }
    private Installer() {}
}
