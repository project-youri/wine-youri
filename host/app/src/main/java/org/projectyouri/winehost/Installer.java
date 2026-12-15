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

/**
 * Each component is its own release in its own repository and is installed on its own:
 * Winedroid (Wine only), FEX, Zink, DXVK. See android/HOST_API.md "Components" in youri-winedroid.
 */
final class Installer {
    static final String ORG = "https://github.com/project-youri/";

    static String abi() { return Build.SUPPORTED_ABIS[0].startsWith("arm64") ? "arm64-v8a" : "x86_64"; }
    static boolean arm64() { return abi().equals("arm64-v8a"); }
    static File root(File files) { return new File(files, "winedroid-" + abi() + "/" + abi()); }

    /** Wine itself: extracted as is into files/winedroid-<abi>/. */
    static void installWinedroid(File files) throws Exception {
        File archive = fetch(files, ORG + "youri-winedroid/releases/latest/download/winedroid-" + abi() + ".tar.xz");
        // the download is complete: remove the previous version so no stale files survive (the prefix is elsewhere)
        Dev.deleteTree(new File(files, "winedroid-" + abi()));
        extractTarXz(archive, files, null);
        // the tree was replaced: put FEX back from its own copy, so updating Wine never loses it
        if (arm64() && new File(files, "components/fex").exists()) applyFex(files);
        applyDxvk(files);
    }

    /** FEX (arm64 only): pe/*.dll and unix/*.so go next to Wine's own modules. */
    static void installFex(File files) throws Exception {
        if (!arm64()) throw new IllegalStateException("FEX is arm64 only");
        final File keep = new File(files, "components/fex");
        File archive = fetch(files, ORG + "youri-FEX/releases/latest/download/fex-arm64.tar.xz");
        Dev.deleteTree(keep);
        extractTarXz(archive, files, name -> (name.startsWith("pe/") || name.startsWith("unix/")) ? new File(keep, name) : null);
        applyFex(files);
    }

    /** Copies the kept FEX files (components/fex/pe and unix) into Wine's module folders. */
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

    /** DXVK: kept in files/components/dxvk/, copied into a prefix when it is created. */
    static void installDxvk(File files) throws Exception {
        final File d = new File(files, "components/dxvk");
        File archive = fetch(files, ORG + "youri-dxvk/releases/latest/download/dxvk-android.tar.xz");
        Dev.deleteTree(d);
        extractTarXz(archive, files, name -> new File(d, name));
        applyDxvk(files);
    }

    /** First file called name under dir (a few levels deep at most), or null. */
    static File findFile(File dir, String name, int depth) {
        File[] l = dir.listFiles();
        if (l == null) return null;
        for (File f : l) if (f.isFile() && f.getName().equals(name)) return f;
        if (depth > 0) for (File f : l) if (f.isDirectory()) { File r = findFile(f, name, depth - 1); if (r != null) return r; }
        return null;
    }

    /** First folder called name under dir (two levels deep at most), or null. */
    private static File findDir(File dir, String name, int depth) {
        File[] l = dir.listFiles();
        if (l == null) return null;
        for (File f : l) if (f.isDirectory() && f.getName().equals(name)) return f;
        if (depth > 0) for (File f : l) if (f.isDirectory()) { File r = findDir(f, name, depth - 1); if (r != null) return r; }
        return null;
    }

    /**
     * DXVK replaces Wine's own Direct3D modules (d3d8, d3d9, d3d10core, d3d11, dxgi) in Wine's module folders, the way
     * FEX is put there: Wine then loads them as its builtin Direct3D, in every prefix, with nothing to copy into a prefix.
     * arm64x goes with the ARM64 modules, x32 with the 32-bit ones, x64 with the 64-bit ones when Wine has those.
     */
    static void applyDxvk(File files) throws Exception {
        File keep = new File(files, "components/dxvk"), r = root(files);
        if (!keep.exists()) return;
        String[][] map = { { "arm64x", "aarch64-windows" }, { "x32", "i386-windows" }, { "x64", "x86_64-windows" } };
        for (String[] m : map) {
            File from = findDir(keep, m[0], 2), to = new File(r, "lib/wine/" + m[1]);
            if (from == null || !to.isDirectory()) continue;
            // Wine's own modules are kept once, so DXVK can be switched off again
            File save = new File(files, "components/wine-d3d/" + m[1]);
            File[] mine = from.listFiles();
            if (mine != null) for (File f : mine) {
                File orig = new File(to, f.getName()), copy = new File(save, f.getName());
                if (f.isFile() && orig.exists() && !copy.exists() && orig.length() != f.length()) {   // equal size: it is already DXVK
                    save.mkdirs();
                    try (InputStream in = new java.io.FileInputStream(orig)) { copy(in, copy); }
                }
            }
            copyDir(from, to);
        }
    }

    /** Puts Wine's own Direct3D modules back (what DXVK replaced). */
    static void restoreD3d(File files) throws Exception {
        File save = new File(files, "components/wine-d3d"), r = root(files);
        File[] dirs = save.listFiles();
        if (dirs != null) for (File d : dirs) copyDir(d, new File(r, "lib/wine/" + d.getName()));
    }

    /** True when Wine's d3d11 is already DXVK's (same size as the kept one). */
    static boolean dxvkApplied(File files) {
        File from = findDir(new File(files, "components/dxvk"), "arm64x", 2);
        if (from == null) return true;   // nothing to apply
        File a = new File(from, "d3d11.dll"), b = new File(root(files), "lib/wine/aarch64-windows/d3d11.dll");
        return a.exists() && b.exists() && a.length() == b.length();
    }

    /** Zink: files/components/zink/, outside the Wine tree. */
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

    interface Mapper { File map(String name); }

    interface Progress { void downloaded(long megabytes, long totalMegabytes); }
    static volatile Progress progress;

    /** Unpacking: percent of the archive read so far (0..100) and the file being written. */
    interface Unpack { void unpacked(int percent, String file); }
    static volatile Unpack unpack;

    /** Counts the bytes read from the archive, to know how far unpacking is. */
    private static final class Counting extends java.io.FilterInputStream {
        long read;
        Counting(InputStream in) { super(in); }
        @Override public int read() throws java.io.IOException { int b = super.read(); if (b >= 0) read++; return b; }
        @Override public int read(byte[] b, int o, int l) throws java.io.IOException { int n = super.read(b, o, l); if (n > 0) read += n; return n; }
    }

    /**
     * Downloads to files/downloads/<name>.part and resumes where it stopped (Range + If-Range with the ETag, so a
     * newer release never gets glued to an older half). Retries with a pause: a phone's network drops now and then.
     */
    private static File fetch(File files, String url) throws Exception {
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
            archive.delete();   // extracted (or broken): never keep hundreds of MB around
        }
    }
    private Installer() {}
}
