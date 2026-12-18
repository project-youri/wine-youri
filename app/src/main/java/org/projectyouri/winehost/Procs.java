package org.projectyouri.winehost;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** The processes of this app (Wine's processes run under the app's own user id), read from /proc. */
final class Procs {
    static final class P {
        int pid;
        String name;
        long rssKb, ticks;
    }

    private static String read(String path) {
        try (FileInputStream in = new FileInputStream(path)) {
            byte[] buf = new byte[4096];
            StringBuilder sb = new StringBuilder();
            int n;
            while ((n = in.read(buf)) > 0) sb.append(new String(buf, 0, n));
            return sb.toString();
        } catch (IOException | SecurityException e) {
            return null;
        }
    }

    static List<P> list() {
        List<P> out = new ArrayList<>();
        File[] dirs = new File("/proc").listFiles();
        if (dirs == null) return out;
        int uid = android.os.Process.myUid();
        for (File d : dirs) {
            String n = d.getName();
            if (n.isEmpty() || !Character.isDigit(n.charAt(0))) continue;
            String status = read("/proc/" + n + "/status");
            if (status == null) continue;
            P p = new P();
            try { p.pid = Integer.parseInt(n); } catch (NumberFormatException e) { continue; }
            boolean mine = false;
            for (String line : status.split("\n")) {
                if (line.startsWith("Uid:")) mine = line.substring(4).trim().split("\\s+")[0].equals(String.valueOf(uid));
                else if (line.startsWith("VmRSS:")) {
                    try { p.rssKb = Long.parseLong(line.substring(6).trim().split("\\s+")[0]); } catch (NumberFormatException e) { /* none */ }
                }
            }
            if (!mine) continue;
            String comm = read("/proc/" + n + "/comm");
            p.name = comm == null ? n : comm.trim();
            String stat = read("/proc/" + n + "/stat");
            if (stat != null) {
                int rp = stat.lastIndexOf(')');
                if (rp > 0) {
                    String[] f = stat.substring(rp + 2).split(" ");
                    try { p.ticks = Long.parseLong(f[11]) + Long.parseLong(f[12]); } catch (RuntimeException e) { /* none */ }
                }
            }
            out.add(p);
        }
        return out;
    }

    static long totalTicks(List<P> l) {
        long t = 0;
        for (P p : l) t += p.ticks;
        return t;
    }

    private Procs() { }
}
