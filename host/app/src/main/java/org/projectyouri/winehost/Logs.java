package org.projectyouri.winehost;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** The log of the current run: wine.log plus this app's logcat lines since the last clear. */
final class Logs {
    static File tmp(Context c) {
        File d = new File(c.getFilesDir(), "tmp");
        d.mkdirs();
        return d;
    }

    static String wine(Context c) { return wine(c, 6000); }

    private static String wine(Context c, int max) {
        try (RandomAccessFile r = new RandomAccessFile(new File(tmp(c), "wine.log"), "r")) {
            byte[] b = new byte[(int) Math.min(max, r.length())];
            r.seek(r.length() - b.length);
            r.readFully(b);
            return new String(b);
        } catch (Throwable t) { return ""; }
    }

    /** Runs logcat: call from a background thread. */
    static String all(Context c) {
        StringBuilder sb = new StringBuilder("---- wine.log (tail) ----\n").append(wine(c, 16000)).append("\n---- logcat ----\n");
        try {
            String since = read(new File(tmp(c), "log-since"));
            Process p = new ProcessBuilder("logcat", "-d", since.isEmpty() ? "-t" : "-T", since.isEmpty() ? "150" : since,
                    "winehost:V", "compositor:V", "sc_compositor:V", "DEBUG:V", "AndroidRuntime:E", "*:S").redirectErrorStream(true).start();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            StringBuilder lc = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) lc.append(line).append('\n');
            sb.append(lc.length() > 4000 ? lc.substring(lc.length() - 4000) : lc);
        } catch (Throwable t) { sb.append("logcat failed: ").append(t); }
        return sb.toString();
    }

    static void clear(Context c) {
        write(new File(tmp(c), "wine.log"), "");
        write(new File(tmp(c), "log-since"), new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(new Date()));
    }

    static void copy(Context c, String text) {
        ((ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE))
                .setPrimaryClip(ClipData.newPlainText("winehost log", text));
        Toast.makeText(c, "Copied", Toast.LENGTH_SHORT).show();
    }

    static void write(File f, String s) {
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(s.getBytes()); } catch (Throwable ignored) { }
    }

    private static String read(File f) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new java.io.FileInputStream(f)))) {
            String s = r.readLine();
            return s == null ? "" : s;
        } catch (Throwable t) { return ""; }
    }

    private Logs() { }
}
