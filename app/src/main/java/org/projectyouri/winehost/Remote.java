package org.projectyouri.winehost;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.security.MessageDigest;

/** Large files that are not in the app: downloaded the first time they are needed, checked, and kept. */
public final class Remote {
    /** Blocks: call from a background thread. */
    public static File download(Context c, String url, String sha256) throws Exception {
        File files = c.getFilesDir();
        File to = new File(files, "components/remote/" + sha256.substring(0, 12) + "-" + url.substring(url.lastIndexOf('/') + 1));
        if (to.isFile() && sha256.equals(sha256(to))) return to;
        File part = Installer.fetch(files, url);
        if (!sha256.equals(sha256(part))) {
            part.delete();
            throw new IOException("Downloaded file is damaged: " + to.getName());
        }
        to.getParentFile().mkdirs();
        if (!part.renameTo(to)) throw new IOException("Cannot save " + to);
        return to;
    }

    private static String sha256(File f) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[1 << 16];
            for (int n; (n = in.read(b)) > 0; ) d.update(b, 0, n);
        }
        StringBuilder s = new StringBuilder();
        for (byte x : d.digest()) s.append(String.format("%02x", x));
        return s.toString();
    }

    private Remote() { }
}
