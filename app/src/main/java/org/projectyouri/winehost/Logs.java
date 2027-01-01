package org.projectyouri.winehost;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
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

    /** Folder DXVK writes its log files to. */
    static File dxvk(Context c) {
        File d = new File(tmp(c), "dxvk");
        d.mkdirs();
        return d;
    }

    private static String dxvkDigest(Context c) {
        StringBuilder out = new StringBuilder();
        File[] files = dxvk(c).listFiles();
        if (files == null || files.length == 0) return "(no DXVK log files)\n";
        for (File f : files) {
            try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
                byte[] b = new byte[(int) Math.min(4000, r.length())];
                r.readFully(b);   // the start: device, swap chain and mode messages
                out.append("== ").append(f.getName()).append(" ==\n").append(new String(b));
                if (r.length() > 8000) r.seek(r.length() - 4000);
                if (r.length() > b.length) {
                    byte[] end = new byte[(int) (r.length() - r.getFilePointer())];
                    r.readFully(end);
                    out.append("\n[...]\n").append(new String(end));
                }
                out.append('\n');
            } catch (Throwable ignored) { }
        }
        return out.toString();
    }

    /** Two things wine.log never says: how the Wine process ended last, and what an Unreal game wrote as it died. */
    private static String ending(Context c) {
        StringBuilder sb = new StringBuilder();
        if (Build.VERSION.SDK_INT >= 30) try {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            for (ActivityManager.RunningAppProcessInfo p : am.getRunningAppProcesses())
                if (p.processName.endsWith(":wine")) sb.append("Wine is still running; the end below is an older one.\n");
            for (ApplicationExitInfo e : am.getHistoricalProcessExitReasons(c.getPackageName(), 0, 16)) {
                if (!e.getProcessName().endsWith(":wine")) continue;
                String why = CrashWatch.why(e);
                sb.append(when(e.getTimestamp())).append(": ").append(why == null ? "closed by the user" : why)
                        .append(" [reason ").append(e.getReason()).append(", status ").append(e.getStatus())
                        .append(", ").append(e.getRss() / 1024).append(" MB in use]\n");
                break;
            }
        } catch (Throwable t) { sb.append("exit reasons: ").append(t).append('\n'); }

        File crash = newestUnreal(c, true), log = newestUnreal(c, false);
        if (crash != null) {
            String message = errorIn(crash);
            sb.append("Unreal crash report, ").append(when(crash.lastModified())).append(": ")
                    .append(message.length() > 800 ? message.substring(0, 800) : message).append('\n');
        }
        if (log != null) sb.append("Unreal log ").append(log.getName()).append(", ").append(when(log.lastModified()))
                .append(", end:\n").append(part(log, 1500, true)).append('\n');
        return sb.length() == 0 ? "(nothing recorded)\n" : sb.toString();
    }

    /** The newest crash report, or else the newest log, that any Unreal game left in the prefix. */
    private static File newestUnreal(Context c, boolean report) {
        File best = null;
        for (File user : in(new File(c.getFilesDir(), "prefix/drive_c/users")))
            for (File game : in(new File(user, "AppData/Local"))) {
                if (report)
                    for (File d : in(new File(game, "Saved/Crashes"))) best = newer(best, new File(d, "CrashContext.runtime-xml"));
                else
                    for (File f : in(new File(game, "Saved/Logs"))) if (f.getName().endsWith(".log")) best = newer(best, f);
            }
        return best;
    }

    /** The error text of an Unreal crash report. */
    private static String errorIn(File report) {
        String xml = part(report, 60000, false);
        int from = xml.indexOf("<ErrorMessage>"), to = xml.indexOf("</ErrorMessage>");
        if (from < 0 || to < from) return "(no error message)";
        return xml.substring(from + 14, to).replace("&apos;", "'").replace("&quot;", "\"")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").trim();
    }

    /** What an Unreal game said was wrong, if it wrote a report after {@code since}; null otherwise. */
    static String gameError(Context c, long since) {
        File report = newestUnreal(c, true);
        if (report == null || report.lastModified() < since) return null;
        String message = errorIn(report);
        int line = message.indexOf('\n');
        // the first line only says where in the engine's source it gave up
        if (line >= 0 && message.substring(0, line).contains("[File:")) message = message.substring(line + 1).trim();
        return message.length() > 300 ? message.substring(0, 300) : message;
    }

    private static String when(long time) { return new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date(time)); }

    private static File[] in(File dir) {
        File[] files = dir.listFiles();
        return files == null ? new File[0] : files;
    }

    private static File newer(File best, File f) {
        return f.isFile() && (best == null || f.lastModified() > best.lastModified()) ? f : best;
    }

    /** The first or the last bytes of a file. */
    private static String part(File f, int max, boolean end) {
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            byte[] b = new byte[(int) Math.min(max, r.length())];
            if (end) r.seek(r.length() - b.length);
            r.readFully(b);
            return new String(b);
        } catch (Throwable t) { return ""; }
    }

    /**
     * Which threads of this app's processes used the processor during one second. A game whose picture stands still
     * is either busy (compiling, decoding) or every thread of it is asleep, and the log alone cannot tell.
     */
    private static String threads() {
        java.util.Map<String, Long> before = new java.util.HashMap<>();
        for (File task : tasks()) {
            String stat = proc(new File(task, "stat"));
            if (!stat.isEmpty()) before.put(task.getPath(), ticks(stat));
        }
        try { Thread.sleep(1000); } catch (InterruptedException e) { return ""; }
        long hz = Math.max(1, android.system.Os.sysconf(android.system.OsConstants._SC_CLK_TCK));
        java.util.Map<File, java.util.List<String[]>> processes = new java.util.LinkedHashMap<>();
        for (File task : tasks()) {
            String stat = proc(new File(task, "stat"));
            Long was = before.get(task.getPath());
            int open = stat.indexOf('('), close = stat.lastIndexOf(')');
            if (was == null || open < 0 || close < open) continue;
            long percent = (ticks(stat) - was) * 100 / hz;
            File process = task.getParentFile().getParentFile();
            if (!processes.containsKey(process)) processes.put(process, new java.util.ArrayList<>());
            processes.get(process).add(new String[] {
                    String.valueOf(percent), stat.substring(open + 1, close), stat.substring(close + 2, close + 3) });
        }
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<File, java.util.List<String[]>> p : processes.entrySet()) {
            java.util.List<String[]> all = p.getValue();
            all.sort((a, b) -> Integer.parseInt(b[0]) - Integer.parseInt(a[0]));
            int total = 0;
            for (String[] t : all) total += Integer.parseInt(t[0]);
            String name = proc(new File(p.getKey(), "cmdline")).replace('\0', ' ').trim();
            sb.append(p.getKey().getName()).append(' ').append(name).append(": ").append(all.size())
                    .append(" threads, ").append(total).append("% of one core\n");
            // the busiest ones; state R is running, S asleep, D waiting on the system
            for (int i = 0; i < all.size() && i < 8 && !all.get(i)[0].equals("0"); i++)
                sb.append("   ").append(all.get(i)[1]).append(' ').append(all.get(i)[0]).append("% ")
                        .append(all.get(i)[2]).append('\n');
        }
        return sb.toString();
    }

    /** A file of /proc: they all say they are empty, so they can only be read to their end. */
    private static String proc(File f) {
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            byte[] b = new byte[600];
            int n = 0;
            for (int got; n < b.length && (got = in.read(b, n, b.length - n)) > 0; ) n += got;
            return new String(b, 0, n);
        } catch (Throwable t) { return ""; }
    }

    /** utime + stime of a /proc stat line; the name before them may itself hold spaces. */
    private static long ticks(String stat) {
        String[] f = stat.substring(stat.lastIndexOf(')') + 2).split(" ");
        return f.length > 12 ? Long.parseLong(f[11]) + Long.parseLong(f[12]) : 0;
    }

    private static java.util.List<File> tasks() {
        java.util.List<File> out = new java.util.ArrayList<>();
        File[] all = new File("/proc").listFiles();
        if (all != null) for (File process : all) {
            if (!Character.isDigit(process.getName().charAt(0))) continue;
            try {
                if (android.system.Os.stat(process.getPath()).st_uid != android.os.Process.myUid()) continue;
            } catch (Throwable gone) { continue; }
            java.util.Collections.addAll(out, in(new File(process, "task")));
        }
        return out;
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

    /**
     * The whole of wine.log made short: runs of the same line (the thread id and addresses ignored) become one line
     * with a count, then the start and the end are kept, so a flood of trace lines cannot hide the first errors.
     */
    static String digest(Context c) {
        StringBuilder out = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new java.io.FileInputStream(new File(tmp(c), "wine.log"))))) {
            String line, lastKey = null, last = null;
            int n = 0;
            while ((line = r.readLine()) != null) {
                String key = line.replaceFirst("^[0-9a-f]{4}:", "").replaceAll("[0-9a-fA-F]{6,}", "#");
                if (key.equals(lastKey)) { n++; continue; }
                if (n > 0) out.append("   (same line ").append(n).append(" more times)\n");
                out.append(line).append('\n');
                lastKey = key; last = line; n = 0;
            }
            if (n > 0) out.append("   (same line ").append(n).append(" more times)\n");
        } catch (Throwable t) { return ""; }
        String all = out.toString();
        return all.length() <= 24000 ? all : all.substring(0, 8000) + "\n[... middle cut ...]\n" + all.substring(all.length() - 16000);
    }

    /** Runs logcat: call from a background thread. */
    static String all(Context c) {
        StringBuilder sb = new StringBuilder("---- wine.log (start and end, repeats folded) ----\n").append(digest(c))
                .append("\n---- how it ended ----\n").append(ending(c))
                .append("\n---- busy threads (one second) ----\n").append(threads())
                .append("\n---- DXVK ----\n").append(dxvkDigest(c)).append("\n---- logcat ----\n");
        try {
            String since = read(new File(tmp(c), "log-since"));
            Process p = new ProcessBuilder("logcat", "-d", since.isEmpty() ? "-t" : "-T", since.isEmpty() ? "150" : since,
                    "winehost:V", "DEBUG:V", "AndroidRuntime:E", "*:S").redirectErrorStream(true).start();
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
        File[] old = dxvk(c).listFiles();
        if (old != null) for (File f : old) f.delete();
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
