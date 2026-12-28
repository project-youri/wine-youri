package org.projectyouri.winehost;

import android.content.Context;
import android.system.Os;
import android.util.Log;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.contentdialog.DXVKConfigDialog;
import com.winlator.cmod.contentdialog.WineD3DConfigDialog;
import com.winlator.cmod.contents.ContentProfile;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.core.DefaultVersion;
import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.KeyValueSet;
import com.winlator.cmod.core.TarCompressorUtils;
import com.winlator.cmod.fexcore.FEXCorePreset;
import com.winlator.cmod.fexcore.FEXCorePresetManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The container's (and the game's) compatibility settings, applied to Winedroid before a start: driver options of the
 * Vulkan wrapper, DXVK and FEXCore versions, Windows components, drive letters and processor affinity.
 * A game's own value wins over the container's.
 */
final class Compat {
    private static final String TAG = "winehost";

    private final Context ctx;
    private final Container container;
    private final Shortcut shortcut;

    private Compat(Context c, Container container, Shortcut shortcut) {
        ctx = c;
        this.container = container;
        this.shortcut = shortcut;
    }

    static Compat of(Context c, int containerId, String shortcutPath) {
        if (containerId <= 0) return null;
        Container container = new ContainerManager(c).getContainerById(containerId);
        if (container == null) return null;
        Shortcut s = shortcutPath != null && new File(shortcutPath).isFile() ? new Shortcut(container, new File(shortcutPath)) : null;
        return new Compat(c, container, s);
    }

    private String pick(String key, String containerValue) {
        String v = shortcut == null ? "" : shortcut.getExtra(key);
        return v.isEmpty() ? (containerValue == null ? "" : containerValue) : v;
    }

    /** "gamenative" for GameNative's Vulkan wrapper, otherwise Youri's. */
    String vulkanWrapper() {
        return pick("vulkanWrapper", container.getExtra("vulkanWrapper"));
    }

    private static void line(StringBuilder env, String full, String key, String value) {
        // what the user typed as a variable wins over the setting
        if (value != null && !value.isEmpty() && !("\n" + full).contains("\n" + key + "=")) env.append('\n').append(key).append('=').append(value);
    }

    /** Where the settings were read from and which FEXCore preset each place holds, for the run log. */
    String source() {
        String box = "container " + container.id + " (preset " + container.getFEXCorePreset() + ")";
        if (shortcut == null) return "no game shortcut, " + box;
        return "game \"" + shortcut.name + "\" (preset " + shortcut.getExtra("fexcorePreset", "unset") + "), " + box;
    }

    /** KEY=VALUE lines to add to {@code env}. Only values changed from the defaults are passed on. */
    String env(String env) {
        StringBuilder b = new StringBuilder();
        try {
            KeyValueSet g = new KeyValueSet(pick("graphicsDriverConfig", container.getGraphicsDriverConfig()).replace(';', '\u0001').replace(",", "\u0002").replace('\u0001', ','));
            String vk = value(g, "vulkanVersion");
            if (!vk.isEmpty() && !vk.equals("1.3")) line(b, env, "WRAPPER_VK_VERSION", vk + ".0");
            line(b, env, "WRAPPER_EXTENSION_BLACKLIST", value(g, "blacklistedExtensions"));
            String gpu = value(g, "gpuName");
            if (!gpu.isEmpty() && !gpu.equals("Device")) {
                line(b, env, "WRAPPER_DEVICE_NAME", gpu);
                line(b, env, "WRAPPER_DEVICE_ID", WineD3DConfigDialog.getDeviceIdFromGPUName(ctx, gpu));
                line(b, env, "WRAPPER_VENDOR_ID", WineD3DConfigDialog.getVendorIdFromGPUName(ctx, gpu));
            }
            String mem = value(g, "maxDeviceMemory");
            if (!mem.isEmpty() && !mem.equals("0")) line(b, env, "WRAPPER_VMEM_MAX_SIZE", mem);
            String res = value(g, "resourceType");
            if (!res.isEmpty() && !res.equals("auto")) line(b, env, "WRAPPER_RESOURCE_TYPE", res);
            if ("1".equals(value(g, "disablePresentWait"))) line(b, env, "WRAPPER_DISABLE_PRESENT_WAIT", "1");
            String bcn = value(g, "bcnEmulation");
            if (bcn.equals("none")) line(b, env, "WRAPPER_EMULATE_BCN", "0");
            else if (bcn.equals("partial")) line(b, env, "WRAPPER_EMULATE_BCN", "1");
            else if (bcn.equals("full")) line(b, env, "WRAPPER_EMULATE_BCN", "2");
            if ("1".equals(value(g, "bcnEmulationCache"))) line(b, env, "WRAPPER_USE_BCN_CACHE", "1");

            String dx = pick("dxwrapperConfig", container.getDXWrapperConfig());
            if (!dx.isEmpty()) {
                EnvVars v = new EnvVars();
                DXVKConfigDialog.setEnvVars(ctx, DXVKConfigDialog.parseConfig(dx), v);
                for (String key : new String[] { "DXVK_FRAME_RATE", "DXVK_CONFIG", "DXVK_ASYNC", "DXVK_GPLASYNCCACHE" })
                    if (v.has(key)) line(b, env, key, v.get(key));
            }

            String preset = pick("fexcorePreset", container.getFEXCorePreset());
            if (!preset.isEmpty() && !preset.equals(FEXCorePreset.INTERMEDIATE)) {
                EnvVars v = FEXCorePresetManager.getEnvVars(ctx, preset);
                for (String key : v) line(b, env, key, v.get(key));
            }

            String cpus = pick("cpuList", container.getCPUList(false));
            if (!cpus.isEmpty()) line(b, env, "WINEHOST_CPUS", cpus);
        } catch (Throwable t) { Log.w(TAG, "settings not applied: " + t); }
        return b.toString();
    }

    private static String value(KeyValueSet set, String key) {
        String v = set.get(key);
        return v == null ? "" : v.replace('\u0002', ',');
    }

    String dxvkVersion() {
        try {
            return DXVKConfigDialog.parseConfig(pick("dxwrapperConfig", container.getDXWrapperConfig())).get("version");
        } catch (Throwable t) { return null; }
    }

    /** The files: versions, components and drives. Returns DLL overrides for the native components, or "". */
    String apply(File files, File root, File prefix) {
        StringBuilder log = new StringBuilder();
        File windows = new File(prefix, "drive_c/windows");
        String overrides = "";
        try { drives(prefix); } catch (Throwable t) { Log.w(TAG, "drives: " + t); }
        if (!new File(windows, "system32").isDirectory()) return "";   // the first start only creates the prefix
        try { overrides = components(root, prefix, windows); } catch (Throwable t) { Log.w(TAG, "components: " + t); }
        try {
            String dxvk = DXVKConfigDialog.parseConfig(pick("dxwrapperConfig", container.getDXWrapperConfig())).get("version");
            if (dxvk != null && !dxvk.isEmpty() && !dxvk.equals("1.10.3") && !dxvk.equals("latest"))
                content(ContentProfile.ContentType.CONTENT_TYPE_DXVK, dxvk, windows, null);
        } catch (Throwable t) { Log.w(TAG, "DXVK version: " + t); }
        try { fex(files, root, prefix, windows); } catch (Throwable t) { Log.w(TAG, "FEXCore version: " + t); }
        return overrides;
    }

    /** Copies an installed component's DLLs into the prefix (and {@code also}, Wine's own folder). */
    private boolean content(ContentProfile.ContentType type, String version, File windows, File also) throws Exception {
        ContentsManager m = new ContentsManager(ctx);
        m.syncContents();
        List<ContentProfile> all = m.getInstalledProfiles(type);
        for (ContentProfile p : all) {
            if (!version.equals(p.verName) && !version.equals(p.verName + "-" + p.verCode)) continue;
            for (ContentProfile.ContentFile f : p.fileList) {
                String dir = f.target.contains("${system32}") ? "system32" : f.target.contains("${syswow64}") ? "syswow64" : null;
                File from = ContentsManager.getSourceFile(ctx, p, f.source);
                if (dir == null || !from.isFile()) continue;
                File into = new File(windows, dir);
                if (into.isDirectory()) copy(from, new File(into, from.getName()));
                if (also != null && dir.equals("system32")) copy(from, new File(also, from.getName()));
            }
            Log.i(TAG, "using " + type + " " + version);
            return true;
        }
        Log.w(TAG, type + " " + version + " is not installed: the built-in one is used");
        return false;
    }

    private void fex(File files, File root, File prefix, File windows) throws Exception {
        String version = pick("fexcoreVersion", container.getFEXCoreVersion());
        File marker = new File(prefix, ".youri-fex");
        File builtin = new File(root, "lib/wine/aarch64-windows");
        if (!version.isEmpty() && !version.equalsIgnoreCase(DefaultVersion.FEXCORE) && !version.equals("2611")
                && content(ContentProfile.ContentType.CONTENT_TYPE_FEXCORE, version, windows, builtin)) {
            Logs.write(marker, version);
        } else if (marker.exists()) {
            Installer.applyFex(files);   // back to the built-in FEX
            for (String dll : new String[] { "libarm64ecfex.dll", "libwow64fex.dll" }) {
                File from = new File(builtin, dll);
                if (from.isFile()) copy(from, new File(windows, "system32/" + dll));
            }
            marker.delete();
        }
    }

    /* The component archives are not in the app: they are downloaded the first time they are needed */
    private static final String COMPONENTS_URL =
            "https://raw.githubusercontent.com/project-youri/wine-youri/4c849ec2db2a03f07fb239dbf5c4333ccab9baca/wincomponents/";

    private static File archive(File files, String component) {
        return new File(files, "components/wincomponents/" + component + ".tzst");
    }

    private String state(File root) {
        return pick("wincomponents", container.getWinComponents()) + "\n" + new File(root, "bin/wine").lastModified();
    }

    /** Components that are about to be copied into the prefix and have not been downloaded yet. */
    List<String> missing(File files, File root, File prefix) {
        List<String> need = new ArrayList<>();
        try {
            File marker = new File(prefix, ".youri-components");
            if (marker.isFile() && new String(java.nio.file.Files.readAllBytes(marker.toPath()), "UTF-8").equals(state(root)))
                return need;
            JSONObject dlls = new JSONObject(text(ctx.getAssets().open("wincomponents/wincomponents.json")));
            for (String[] c : new KeyValueSet(pick("wincomponents", container.getWinComponents())))
                if ("1".equals(c[1]) && dlls.has(c[0]) && !archive(files, c[0]).isFile()) need.add(c[0]);
        } catch (Throwable t) { Log.w(TAG, "components: " + t); }
        return need;
    }

    /** Blocks: call from a background thread. False when something could not be downloaded. */
    static boolean download(File files, List<String> components) {
        for (String c : components) {
            try {
                File part = Installer.fetch(files, COMPONENTS_URL + c + ".tzst"), to = archive(files, c);
                to.getParentFile().mkdirs();
                if (!part.renameTo(to)) throw new java.io.IOException("cannot save " + to);
            } catch (Exception e) {
                Log.w(TAG, "download " + c + ": " + e);
                return false;
            }
        }
        return true;
    }

    private String components(File root, File prefix, File windows) throws Exception {
        String wanted = pick("wincomponents", container.getWinComponents());
        JSONObject dlls = new JSONObject(text(ctx.getAssets().open("wincomponents/wincomponents.json")));
        List<String> names = new ArrayList<>(), on = new ArrayList<>(), off = new ArrayList<>();
        for (String[] c : new KeyValueSet(wanted)) {
            JSONArray list = dlls.optJSONArray(c[0]);
            if (list == null) continue;
            if ("1".equals(c[1])) {
                on.add(c[0]);
                for (int i = 0; i < list.length(); i++) names.add(list.getString(i).replace(".exe", ""));
            } else off.add(c[0]);
        }

        File marker = new File(prefix, ".youri-components");
        String state = state(root);
        String before = marker.isFile() ? new String(java.nio.file.Files.readAllBytes(marker.toPath()), "UTF-8") : "";
        if (!before.equals(state)) {
            // switched off: Wine's own DLLs come back
            for (String c : off) {
                if (!before.contains(c + "=1")) continue;
                JSONArray list = dlls.getJSONArray(c);
                for (int i = 0; i < list.length(); i++) {
                    String n = list.getString(i);
                    if (!n.endsWith(".exe")) n += ".dll";
                    restore(new File(root, "lib/wine/aarch64-windows/" + n), new File(windows, "system32/" + n));
                    restore(new File(root, "lib/wine/i386-windows/" + n), new File(windows, "syswow64/" + n));
                }
            }
            boolean ok = true;
            File files = ctx.getFilesDir();
            for (String c : on) ok &= archive(files, c).isFile()
                    && TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, archive(files, c), windows);
            if (ok) Logs.write(marker, state);
        }

        if (names.isEmpty()) return "";
        StringBuilder b = new StringBuilder();
        for (String n : names) b.append(b.length() == 0 ? "" : ",").append(n);
        return b.append("=n,b").toString();
    }

    private static void restore(File builtin, File target) throws Exception {
        if (builtin.isFile()) copy(builtin, target);
    }

    private void drives(File prefix) throws Exception {
        File dos = new File(prefix, "dosdevices");
        if (!dos.isDirectory()) return;
        for (String[] d : Container.drivesIterator(container.getDrives())) {
            if (d[0] == null || d[0].length() != 1 || d[1] == null || d[1].isEmpty()) continue;
            char letter = Character.toLowerCase(d[0].charAt(0));
            if (letter < 'd' || letter > 'y' || !new File(d[1]).isDirectory()) continue;
            File link = new File(dos, letter + ":");
            link.delete();   // removes only the link
            Os.symlink(d[1], link.getAbsolutePath());
        }
    }

    private static void copy(File from, File to) throws Exception {
        to.delete();
        java.nio.file.Files.copy(from.toPath(), to.toPath());
    }

    private static String text(InputStream in) throws Exception {
        try (InputStream i = in) {
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[4096];
            for (int n; (n = i.read(b)) > 0; ) o.write(b, 0, n);
            return o.toString("UTF-8");
        }
    }
}
