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
        extractTarXz(open(ORG + "youri-winedroid/releases/latest/download/winedroid-" + abi() + ".tar.xz"), files, null);
    }

    /** FEX (arm64 only): pe/*.dll and unix/*.so go next to Wine's own modules. */
    static void installFex(File files) throws Exception {
        if (!arm64()) throw new IllegalStateException("FEX is arm64 only");
        final File pe = new File(root(files), "lib/wine/aarch64-windows"), unix = new File(root(files), "lib/wine/aarch64-unix");
        extractTarXz(open(ORG + "youri-FEX/releases/latest/download/fex-arm64.tar.xz"), files, name -> {
            if (name.startsWith("pe/")) return new File(pe, name.substring(3));
            if (name.startsWith("unix/")) return new File(unix, name.substring(5));
            return null;
        });
    }

    /** DXVK: kept in files/components/dxvk/, copied into a prefix when it is created. */
    static void installDxvk(File files) throws Exception {
        final File d = new File(files, "components/dxvk");
        extractTarXz(open(ORG + "yuri-dxvk/releases/latest/download/dxvk-android.tar.xz"), files, name -> new File(d, name));
    }

    /** Zink: files/components/zink/, outside the Wine tree. */
    static void installZink(File files) throws Exception {
        File d = new File(files, "components/zink"); d.mkdirs();
        try (ZipInputStream z = new ZipInputStream(new BufferedInputStream(open(ORG + "youri-zink/releases/latest/download/zink-android-arm64.zip")))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                File out = new File(d, e.getName());
                if (!inside(out, d)) continue;
                if (e.isDirectory()) { out.mkdirs(); continue; }
                out.getParentFile().mkdirs();
                copy(z, out);
            }
        }
    }

    interface Mapper { File map(String name); }

    interface Progress { void downloaded(long megabytes, long totalMegabytes); }
    static volatile Progress progress;

    private static InputStream open(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(true);
        InputStream in = c.getInputStream();
        final long total = c.getContentLengthLong() >> 20;
        return new BufferedInputStream(new java.io.FilterInputStream(in) {
            private long done, shown = -1;
            @Override public int read(byte[] b, int off, int len) throws java.io.IOException {
                int n = super.read(b, off, len);
                if (n > 0) done += n;
                Progress p = progress;
                if (p != null && done >> 20 != shown) p.downloaded(shown = done >> 20, total);
                return n;
            }
        }, 1 << 16);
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

    private static void extractTarXz(InputStream raw, File base, Mapper mapper) throws Exception {
        try (InputStream in = raw; TarArchiveInputStream tar = new TarArchiveInputStream(new XZCompressorInputStream(in))) {
            TarArchiveEntry e;
            while ((e = tar.getNextTarEntry()) != null) {
                File out = mapper == null ? new File(base, e.getName()) : mapper.map(e.getName());
                if (out == null || !inside(out, base)) continue;
                if (e.isDirectory()) { out.mkdirs(); continue; }
                out.getParentFile().mkdirs();
                if (e.isSymbolicLink()) { out.delete(); Os.symlink(e.getLinkName(), out.getPath()); continue; }
                copy(tar, out);
            }
        }
    }
    private Installer() {}
}
