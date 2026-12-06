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

/** Downloads the newest Winedroid release (and FEX/DXVK/Zink the same way later) and unpacks it. */
final class Installer {
    static String abi() { return Build.SUPPORTED_ABIS[0].startsWith("arm64") ? "arm64-v8a" : "x86_64"; }

    static void install(File filesDir, Runnable progress) throws Exception {
        String abi = abi();
        String url = "https://github.com/project-youri/youri-winedroid/releases/latest/download/winedroid-" + abi + ".tar.xz";
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(true);
        try (InputStream in = new BufferedInputStream(c.getInputStream(), 1 << 16);
             TarArchiveInputStream tar = new TarArchiveInputStream(new XZCompressorInputStream(in))) {
            TarArchiveEntry e;
            while ((e = tar.getNextTarEntry()) != null) {
                File out = new File(filesDir, e.getName());
                if (!out.getCanonicalPath().startsWith(filesDir.getCanonicalPath())) continue;
                if (e.isDirectory()) { out.mkdirs(); continue; }
                out.getParentFile().mkdirs();
                if (e.isSymbolicLink()) {
                    out.delete();
                    Os.symlink(e.getLinkName(), out.getPath());
                    continue;
                }
                try (FileOutputStream fo = new FileOutputStream(out)) {
                    byte[] buf = new byte[1 << 16]; int n;
                    while ((n = tar.read(buf)) > 0) fo.write(buf, 0, n);
                }
                out.setExecutable(true, false);
                out.setReadable(true, false);
            }
        }
    }
    private Installer() {}
}
