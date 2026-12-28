package org.projectyouri.winehost;

import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Iterator;
import java.util.Locale;

/** Reads manifest.json from youri-drivers and installs the GPU driver that matches this device. */
final class Drivers {
    static final String RAW = "https://raw.githubusercontent.com/project-youri/youri-drivers/main/manifest.json";
    static final String RELEASES = "https://github.com/project-youri/youri-drivers/releases/download/";

    static File dir(File files) { return new File(files, "components/drivers"); }

    /** Detects the GPU, picks the manifest driver for it, downloads, checks sha256 and unpacks it. */
    static String install(File files) throws Exception {
        StringBuilder log = new StringBuilder();
        String renderer = DeviceGpu.renderer(), vendor = DeviceGpu.vendor(), family = DeviceGpu.family();
        log.append("GPU: ").append(renderer).append(" [").append(vendor.isEmpty() ? "unknown" : vendor)
                .append(family.isEmpty() ? "" : "/" + family).append("]\n");
        JSONObject manifest = manifest(files);
        JSONObject driver = choose(manifest, vendor, family);
        if (driver == null) {
            log.append("No driver in the manifest matches this GPU; the system Vulkan driver is used.");
            return log.toString();
        }
        StringBuilder env = new StringBuilder();
        StringBuilder active = new StringBuilder();
        JSONObject b = installOne(files, driver, env, log);
        active.append(b.optString("id")).append(' ').append(b.optString("version")).append(' ')
                .append(b.optString("channel")).append(' ').append(b.optString("variant")).append('\n');
        JSONArray req = driver.optJSONArray("requires");
        if (req != null) for (int i = 0; i < req.length(); i++) {
            String id = req.getString(i);
            if ("wrapper".equals(id)) {
                log.append("wrapper: installed separately from Components\n");
                continue;
            }
            JSONObject d = find(manifest, id);
            if (d == null) { log.append("Required component missing from the manifest: ").append(id).append('\n'); continue; }
            if (channel(d, "stable") == null && channel(d, "nightly") == null) {
                log.append(id).append(": no build published yet, skipped\n");
                continue;
            }
            try {
                JSONObject rb = installOne(files, d, env, log);
                active.append(rb.optString("id")).append(' ').append(rb.optString("version")).append(' ')
                        .append(rb.optString("channel")).append(' ').append(rb.optString("variant")).append('\n');
            } catch (Exception e) {
                log.append(id).append(": failed (").append(e.getMessage()).append("), skipped\n");
            }
        }
        File d = dir(files);
        d.mkdirs();
        Files.write(new File(d, "active.txt").toPath(), active.toString().getBytes("UTF-8"));
        Files.write(new File(d, "active.env").toPath(), env.toString().getBytes("UTF-8"));
        return log.toString();
    }

    static String installed(File files) {
        File f = new File(dir(files), "active.txt");
        if (!f.exists()) return null;
        try {
            StringBuilder sb = new StringBuilder();
            for (String l : new String(Files.readAllBytes(f.toPath()), "UTF-8").split("\n")) {
                String[] p = l.trim().split(" ");
                if (p.length == 0 || p[0].isEmpty()) continue;
                if (sb.length() > 0) sb.append(", ");
                sb.append(p[0]).append(' ').append(p.length > 1 ? p[1] : "");
            }

            return sb.length() == 0 ? null : sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    /** The game's or container's "vulkanWrapper" setting, set before each start: "gamenative" or anything else. */
    static String wrapperChoice = "";

    private static boolean complete(File d) {
        return new File(d, "libvulkan_wrapper.so").isFile() && new File(d, "libadrenotools.so").isFile();
    }

    static File wrapperDir(File files) {
        if ("gamenative".equals(wrapperChoice)) {
            File other = new File(files, "components/wrapper-gamenative");
            if (complete(other)) return other;
        }
        File separate = new File(files, "components/wrapper");
        if (new File(separate, "libvulkan_wrapper.so").isFile()
                && new File(separate, "libadrenotools.so").isFile()) return separate;
        return new File(dir(files), "wrapper");
    }

    static JSONObject manifest(File files) throws Exception {
        File cache = new File(dir(files), "manifest.json");
        File part = Installer.fetch(files, RAW);
        try {
            String s = new String(Files.readAllBytes(part.toPath()), "UTF-8");
            JSONObject m = new JSONObject(s);
            cache.getParentFile().mkdirs();
            Files.write(cache.toPath(), s.getBytes("UTF-8"));
            return m;
        } catch (Exception e) {
            if (cache.exists()) return new JSONObject(new String(Files.readAllBytes(cache.toPath()), "UTF-8"));
            throw e;
        } finally {
            part.delete();
        }
    }

    static JSONObject choose(JSONObject manifest, String vendor, String family) {
        JSONArray arr = manifest.optJSONArray("drivers");
        if (arr == null) return null;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject d = arr.optJSONObject(i);
            if (d == null) continue;
            if (!"vulkan-icd".equals(d.optString("kind"))) continue;
            if ("reserved".equals(d.optString("status"))) continue;
            String v = d.optString("gpu_vendor");
            if (!v.equals(vendor)) continue;
            JSONArray fams = d.optJSONArray("gpu_families");
            if (fams == null || fams.length() == 0 || !contains(fams, family)) continue;
            if (channel(d, "stable") == null && channel(d, "nightly") == null) continue;
            return d;
        }
        return null;
    }

    static String pickVariant(JSONObject builds, String family, boolean samsung) {
        if (builds.has("default")) return "default";
        String[] prefs;
        if (family.startsWith("adreno-7xx")) {
            prefs = samsung ? new String[]{"a7xx-oneui", "a7xx", "unified"} : new String[]{"a7xx", "unified"};
        } else if (family.startsWith("adreno-8xx")) {
            prefs = new String[]{"a8xx-patched", "a8xx", "unified"};
        } else {
            prefs = new String[]{"unified"};
        }
        for (String p : prefs) if (builds.has(p)) return p;
        return builds.keys().next();
    }

    private static JSONObject installOne(File files, JSONObject d, StringBuilder env, StringBuilder log) throws Exception {
        String id = d.getString("id");
        boolean stable = channel(d, "stable") != null;
        String channelName = stable ? "stable" : "nightly";
        JSONObject ch = channel(d, channelName);
        JSONObject builds = ch.getJSONObject("builds");
        boolean samsung = Build.MANUFACTURER != null && Build.MANUFACTURER.toLowerCase(Locale.ROOT).contains("samsung");
        String variant = "vulkan-layer".equals(d.optString("kind")) ? (builds.has("default") ? "default" : builds.keys().next())
                : pickVariant(builds, DeviceGpu.family(), samsung);
        JSONObject b = builds.getJSONObject(variant);
        String tag = ch.getString("tag");
        String asset = b.getString("asset");
        String sha = b.optString("sha256", "");
        String version = b.optString("version", "");
        log.append(d.optString("name", id)).append(": ").append(channelName).append('/').append(variant)
                .append(' ').append(version).append('\n');

        File zip = Installer.fetch(files, RELEASES + tag + "/" + asset);
        try {
            String got = sha256(zip);
            if (!sha.isEmpty() && !sha.equalsIgnoreCase(got))
                throw new IOException("sha256 mismatch for " + asset + ": expected " + sha + ", got " + got);
            File target = new File(dir(files), id);
            Dev.deleteTree(target);
            target.mkdirs();
            Installer.unzip(zip, target);
            Files.write(new File(target, "installed.txt").toPath(),
                    (id + " " + version + " " + channelName + " " + variant + " " + asset + "\n").getBytes("UTF-8"));
        } finally {
            zip.delete();
        }

        JSONObject e = d.optJSONObject("env");
        if (e != null) {
            Iterator<String> it = e.keys();
            while (it.hasNext()) {
                String k = it.next();
                env.append(k).append('=').append(e.optString(k)).append('\n');
            }
        }
        JSONObject out = new JSONObject();
        out.put("id", id);
        out.put("version", version);
        out.put("channel", channelName);
        out.put("variant", variant);
        return out;
    }

    private static JSONObject channel(JSONObject d, String name) {
        JSONObject ch = d.optJSONObject("channels");
        if (ch == null) return null;
        JSONObject c = ch.optJSONObject(name);
        if (c == null) return null;
        JSONObject builds = c.optJSONObject("builds");
        return builds == null || builds.length() == 0 ? null : c;
    }

    private static JSONObject find(JSONObject manifest, String id) {
        JSONArray arr = manifest.optJSONArray("drivers");
        if (arr == null) return null;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject d = arr.optJSONObject(i);
            if (d != null && id.equals(d.optString("id"))) return d;
        }
        return null;
    }

    private static boolean contains(JSONArray a, String s) {
        for (int i = 0; i < a.length(); i++) if (s.equals(a.optString(i))) return true;
        return false;
    }

    static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte x : md.digest()) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    /** Environment lines that make Wine use the installed driver through the wrapper, "" when it cannot be used.
     *  Wine opens libvulkan_wrapper.so (WINE_VULKAN_LIBRARY); the wrapper hands the Mali/Adreno driver to
     *  libadrenotools, which loads it in place of the system one. Any missing piece: system driver, as before. */
    static String vulkanEnv(File files, StringBuilder why) {
        if (Build.VERSION.SDK_INT < 30) { why.append("Android 11 or newer needed for the wrapper\n"); return ""; }
        File wrapperDir = wrapperDir(files);
        File wrapperLib = new File(wrapperDir, "libvulkan_wrapper.so");
        File adreno = new File(wrapperDir, "libadrenotools.so");
        if (!wrapperLib.isFile() || !adreno.isFile()) { why.append("wrapper not installed (or without libadrenotools.so)\n"); return ""; }
        boolean gameNative = "wrapper-gamenative".equals(wrapperDir.getName());
        if ("gamenative".equals(wrapperChoice) && !gameNative)
            why.append("GameNative wrapper not downloaded, using the Youri one\n");
        why.append("wrapper ").append(gameNative ? "GameNative" : "Youri").append('\n');
        // the GameNative wrapper's caches default to another app's folder
        File cache = new File(files, "wrapper-cache");
        cache.mkdirs();
        File[] ds = dir(files).listFiles();
        if (ds == null) return "";
        for (File d : ds) {
            if (!d.isDirectory() || d.getName().equals("wrapper")) continue;
            try {
                JSONObject meta = new JSONObject(new String(Files.readAllBytes(new File(d, "meta.json").toPath()), "UTF-8"));
                String lib = meta.optString("libraryName", "");
                if (lib.isEmpty() || !new File(d, lib).isFile()) continue;
                if (Build.VERSION.SDK_INT < meta.optInt("minApi", 0)) { why.append(d.getName()).append(": needs Android API ").append(meta.optInt("minApi")).append('\n'); continue; }
                // The wrapper's NEEDED libadrenotools.so is found by soname once this copy is loaded.
                // The app's linker namespace cannot see the system libcutils/libhardware: the package carries
                // replacements for this process (Wine's child processes use the system ones)
                for (String n : new String[] { "libcutils.so", "libhardware.so" }) {
                    File shim = new File(wrapperDir, "appns/" + n);
                    if (shim.isFile()) System.load(shim.getAbsolutePath());
                }
                File drm = new File(wrapperDir, "libdrm.so");
                if (drm.isFile()) System.load(drm.getAbsolutePath());
                System.load(adreno.getAbsolutePath());
                why.append("driver ").append(d.getName()).append(' ').append(lib).append('\n');
                return "WINE_VULKAN_LIBRARY=" + wrapperLib.getAbsolutePath() + "\n"
                        + "ADRENOTOOLS_DRIVER_PATH=" + d.getAbsolutePath() + "/\n"
                        + "ADRENOTOOLS_DRIVER_NAME=" + lib + "\n"
                        + "ADRENOTOOLS_HOOKS_PATH=" + wrapperDir.getAbsolutePath() + "\n"
                        + "WRAPPER_LOG_LEVEL=info\n"
                        + (gameNative ? "WRAPPER_CACHE_PATH=" + cache.getAbsolutePath() + "\n" : "");
            } catch (Throwable t) {
                why.append(d.getName()).append(": ").append(t).append('\n');
            }
        }
        why.append("no Vulkan driver installed next to the wrapper\n");
        return "";
    }

    private Drivers() { }
}
