package com.winlator.cmod.youri;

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
import java.security.MessageDigest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class YouriInstaller {
    static final String ORG = "https://github.com/project-youri/";
    static final String API = "https://api.github.com/repos/project-youri/";

    /** Tag and direct asset URL of the current release of a Project Youri repository (API /releases/latest). */
    public static String[] latest(String repo, String asset) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(API + repo + "/releases/latest").openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestProperty("Accept", "application/vnd.github+json");
            c.setRequestProperty("User-Agent", "Youri-Hub");
            if (c.getResponseCode() == 200) {
                StringBuilder sb = new StringBuilder();
                try (InputStream in = c.getInputStream()) {
                    byte[] buf = new byte[8192]; int n;
                    while ((n = in.read(buf)) > 0) sb.append(new String(buf, 0, n, "UTF-8"));
                }
                org.json.JSONObject r = new org.json.JSONObject(sb.toString());
                org.json.JSONArray assets = r.getJSONArray("assets");
                for (int i = 0; i < assets.length(); i++) {
                    org.json.JSONObject a = assets.getJSONObject(i);
                    if (asset.equals(a.getString("name")))
                        return new String[] {
                                r.getString("tag_name"),
                                a.getString("browser_download_url"),
                                String.valueOf(a.optLong("size")),
                                a.optString("digest", "")
                        };
                }
            }
        } catch (Exception ignored) {
        }
        return new String[] { "latest", ORG + repo + "/releases/latest/download/" + asset, "0", "" };
    }

    /**
     * Every release of a repository that carries the asset, newest first, each as
     * {tag, asset url, size, digest, date, "pre" or ""}.
     */
    public static java.util.List<String[]> releases(String repo, String asset) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(API + repo + "/releases?per_page=30").openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "Youri-Hub");
        int code = c.getResponseCode();
        if (code == 403 || code == 429) throw new java.io.IOException("GitHub limit reached, try again later");
        if (code != 200) throw new java.io.IOException("HTTP " + code);
        java.io.ByteArrayOutputStream body = new java.io.ByteArrayOutputStream();
        try (InputStream in = c.getInputStream()) {
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) body.write(buf, 0, n);
        }
        org.json.JSONArray all = new org.json.JSONArray(body.toString("UTF-8"));
        java.util.List<String[]> out = new java.util.ArrayList<>();
        for (int i = 0; i < all.length(); i++) {
            org.json.JSONObject r = all.getJSONObject(i);
            if (r.optBoolean("draft")) continue;
            org.json.JSONArray assets = r.getJSONArray("assets");
            for (int k = 0; k < assets.length(); k++) {
                org.json.JSONObject a = assets.getJSONObject(k);
                if (!asset.equals(a.getString("name"))) continue;
                String date = r.optString("published_at", "");
                out.add(new String[] { r.getString("tag_name"), a.getString("browser_download_url"),
                        String.valueOf(a.optLong("size")), a.optString("digest", ""),
                        date.length() >= 10 ? date.substring(0, 10) : date,
                        r.optBoolean("prerelease") ? "pre" : "" });
            }
        }
        return out;
    }

    /** The version a release is remembered by once installed. */
    public static String versionOf(String repo, String[] rel) {
        if ("youri-wrapper".equals(repo) && rel[3].startsWith("sha256:") && rel[3].length() >= 15)
            return rel[0] + "-" + rel[3].substring(7, 15);
        return rel[0];
    }

    /** Release tag installed for a component, or null. */
    public static String installedTag(File files, String component) {
        try {
            File f = new File(files, "components/" + component + ".tag");
            return f.exists() ? new String(java.nio.file.Files.readAllBytes(f.toPath())).trim() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static void saveTag(File files, String component, String tag) throws Exception {
        File f = new File(files, "components/" + component + ".tag");
        f.getParentFile().mkdirs();
        java.nio.file.Files.write(f.toPath(), tag.getBytes());
    }

    static void deleteTree(File f) {
        File[] children = f.isDirectory() ? f.listFiles() : null;
        if (children != null) for (File x : children) deleteTree(x);
        f.delete();
    }

    public static boolean installed(File files) {
        return new File(root(files), "bin/wine").exists();
    }

    public static String abi() { return Build.SUPPORTED_ABIS[0].startsWith("arm64") ? "arm64-v8a" : "x86_64"; }
    public static boolean arm64() { return abi().equals("arm64-v8a"); }
    public static File root(File files) { return new File(files, "winedroid-" + abi() + "/" + abi()); }

    public static void installWinedroid(File files) throws Exception {
        installWinedroid(files, latest("youri-winedroid", "winedroid-" + abi() + ".tar.xz"));
    }

    public static void installWinedroid(File files, String[] rel) throws Exception {
        File archive = fetch(files, rel[1]);
        deleteTree(new File(files, "winedroid-" + abi()));
        extractTarXz(archive, files, null);
        saveTag(files, "winedroid", rel[0]);
        if (arm64() && new File(files, "components/fex").exists()) applyFex(files);
        applyDxvk(files);
    }

    public static void installFex(File files) throws Exception {
        installFex(files, latest("youri-FEX", "fex-arm64.tar.xz"));
    }

    public static void installFex(File files, String[] rel) throws Exception {
        if (!arm64()) throw new IllegalStateException("FEX is arm64 only");
        final File keep = new File(files, "components/fex");
        File archive = fetch(files, rel[1]);
        deleteTree(keep);
        extractTarXz(archive, files, name -> (name.startsWith("pe/") || name.startsWith("unix/")) ? new File(keep, name) : null);
        applyFex(files);
        saveTag(files, "fex", rel[0]);
    }

    public static void applyFex(File files) throws Exception {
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

    public static void installDxvk(File files) throws Exception {
        installDxvk(files, latest("youri-dxvk", "dxvk-android.tar.xz"));
    }

    public static void installDxvk(File files, String[] rel) throws Exception {
        final File d = new File(files, "components/dxvk");
        File archive = fetch(files, rel[1]);
        deleteTree(d);
        extractTarXz(archive, files, name -> new File(d, name));
        applyDxvk(files);
        saveTag(files, "dxvk", rel[0]);
    }

    /* a fixed release of youri-dxvk, not its latest one */
    public static void installVkd3d(File files) throws Exception {
        installVkd3d(files, new String[] { "vkd3d", ORG + "youri-dxvk/releases/download/vkd3d/vkd3d-android.tar.xz", "0", "" });
    }

    /** Only unpacks: the launch puts the DLLs in place, according to the DXVK setting. */
    public static void installVkd3d(File files, String[] rel) throws Exception {
        final File d = new File(files, "components/vkd3d");
        File archive = fetch(files, rel[1]);
        deleteTree(d);
        extractTarXz(archive, files, name -> new File(d, name));
        saveTag(files, "vkd3d", rel[0]);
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

    public static void applyDxvk(File files) throws Exception {
        File keep = new File(files, "components/dxvk"), r = root(files);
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

        // ✅ ALSO copy into prefix/system32 and prefix/syswow64 so Wine finds them as native
        File prefix = new File(files, "prefix");
        File system32 = new File(prefix, "drive_c/windows/system32");
        File syswow64 = new File(prefix, "drive_c/windows/syswow64");
        if (arm64x != null && system32.isDirectory()) {
            copyDir(arm64x, system32);
        }
        if (x32 != null && syswow64.isDirectory()) {
            copyDir(x32, syswow64);
        }
        if (x64 != null && system32.isDirectory()) {
            copyDir(x64, system32);
        }
    }

    static void restoreD3d(File files) throws Exception {
        File save = new File(files, "components/wine-d3d"), r = root(files);
        File[] dirs = save.listFiles();
        if (dirs != null) for (File d : dirs) copyDir(d, new File(r, "lib/wine/" + d.getName()));
    }

    static boolean dxvkApplied(File files) {
        File from = findDir(new File(files, "components/dxvk"), "arm64x", 2);
        if (from == null) return true;
        File a = new File(from, "d3d11.dll"), b = new File(root(files), "lib/wine/aarch64-windows/d3d11.dll");
        return a.exists() && b.exists() && a.length() == b.length();
    }

    public static void installZink(File files) throws Exception {
        installZink(files, latest("youri-zink", "zink-android-arm64.zip"));
    }

    public static void installZink(File files, String[] rel) throws Exception {
        File d = new File(files, "components/zink");
        File zip = fetch(files, rel[1]);
        deleteTree(d);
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
        saveTag(files, "zink", rel[0]);
    }

    /** The wrapper release keeps the same tag for every build, so its version is taken from the zip's digest. */
    public static String latestVersion(String repo, String asset) {
        String[] rel = latest(repo, asset);
        if ("youri-wrapper".equals(repo) && rel[3].startsWith("sha256:") && rel[3].length() >= 15)
            return rel[0] + "-" + rel[3].substring(7, 15);
        return rel[0];
    }

    public static void installWrapper(File files) throws Exception {
        installWrapper(files, latest("youri-wrapper", "youri-wrapper.zip"));
    }

    public static void installWrapper(File files, String[] rel) throws Exception {
        installWrapper(files, rel, "wrapper");
    }

    public static void installGameNativeWrapper(File files) throws Exception {
        installGameNativeWrapper(files, latest("youri-wrapper", "youri-wrapper-gamenative.zip"));
    }

    public static void installGameNativeWrapper(File files, String[] rel) throws Exception {
        installWrapper(files, rel, "wrapper-gamenative");
    }

    private static void installWrapper(File files, String[] rel, String component) throws Exception {
        String expectedDigest = rel.length > 3 ? rel[3] : "";
        if (!expectedDigest.matches("(?i)sha256:[0-9a-f]{64}"))
            throw new java.io.IOException("Latest Youri wrapper release has no SHA-256 digest");

        File archive = fetch(files, rel[1]);
        try {
            String actualDigest = "sha256:" + sha256(archive);
            if (!expectedDigest.equalsIgnoreCase(actualDigest))
                throw new java.io.IOException("SHA-256 mismatch for the Vulkan wrapper download");

            File target = new File(files, "components/" + component);
            java.nio.file.Files.deleteIfExists(new File(files, "components/" + component + ".tag").toPath());
            deleteTree(target);
            target.mkdirs();
            unzip(archive, target);
            for (String required : new String[] {
                    "libvulkan_wrapper.so", "libadrenotools.so", "libhook_impl.so", "libmain_hook.so",
                    "libfile_redirect_hook.so", "libgsl_alloc_hook.so", "libdrm.so",
                    "appns/libcutils.so", "appns/libhardware.so"
            }) {
                if (!new File(target, required).isFile()) {
                    deleteTree(target);
                    throw new java.io.IOException("Youri wrapper archive is missing " + required);
                }
            }
            saveTag(files, component, rel[0] + "-" + expectedDigest.substring(7, 15));
        } finally {
            archive.delete();
        }
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new java.io.FileInputStream(file)) {
            byte[] buffer = new byte[1 << 16];
            int count;
            while ((count = input.read(buffer)) > 0) digest.update(buffer, 0, count);
        }
        StringBuilder result = new StringBuilder(64);
        for (byte value : digest.digest()) result.append(String.format("%02x", value & 0xff));
        return result.toString();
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

    public interface Progress { void downloaded(long megabytes, long totalMegabytes); }
    public static volatile Progress progress;

    public interface Unpack { void unpacked(int percent, String file); }
    public static volatile Unpack unpack;

    private static final class Counting extends java.io.FilterInputStream {
        long read;
        Counting(InputStream in) { super(in); }
        @Override public int read() throws java.io.IOException { int b = super.read(); if (b >= 0) read++; return b; }
        @Override public int read(byte[] b, int o, int l) throws java.io.IOException { int n = super.read(b, o, l); if (n > 0) read += n; return n; }
    }

    public static File fetch(File files, String url) throws Exception {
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
        String root = dir.getCanonicalPath();
        String path = f.getCanonicalPath();
        return path.equals(root) || path.startsWith(root + File.separator);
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
    private YouriInstaller() {}

    public static String installDrivers(File files) throws Exception { return org.projectyouri.winehost.Launch.installDrivers(files); }

    public static String driversInstalled(File files) { return org.projectyouri.winehost.Launch.driversInstalled(files); }
}
