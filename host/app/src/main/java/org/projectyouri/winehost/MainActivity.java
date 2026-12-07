package org.projectyouri.winehost;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;

public class MainActivity extends Activity {
    private TextView log;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(32, 48, 32, 32);
        Button install = new Button(this); install.setText("1. Download / update Winedroid");
        Button run = new Button(this); run.setText("2. Run notepad");
        Button showLog = new Button(this); showLog.setText("   Show last run log (and copy)");
        Button comps = new Button(this); comps.setText("1b. Install FEX + Zink + DXVK (optional)");
        Button runWinemine = new Button(this); runWinemine.setText("   Run winemine");
        log = new TextView(this);
        l.addView(install); l.addView(comps); l.addView(run); l.addView(runWinemine); l.addView(showLog);
        ScrollView sv = new ScrollView(this); sv.addView(log); l.addView(sv);
        setContentView(l);
        say("ABI: " + Installer.abi() + "\nFiles: " + getFilesDir());

        install.setOnClickListener(v -> new Thread(() -> {
            try {
                for (int i = 1; i <= 3; i++) {
                    try {
                        say("downloading (hundreds of MB, be patient)... try " + i + "/3");
                        Installer.installWinedroid(getFilesDir());
                        say("installed.");
                        return;
                    } catch (java.io.IOException t) { say("install failed: " + t); }
                }
            } catch (Throwable t) { say("install failed: " + t); }
        }).start());
        // every component is a separate release; one failing does not stop the others
        comps.setOnClickListener(v -> new Thread(() -> {
            String[] names = {"FEX", "DXVK", "Zink"};
            for (String n : names) {
                try {
                    say("installing " + n + "...");
                    if (n.equals("FEX")) { if (Installer.arm64()) Installer.installFex(getFilesDir()); else { say("FEX: arm64 only, skipped"); continue; } }
                    else if (n.equals("DXVK")) Installer.installDxvk(getFilesDir());
                    else if (Installer.arm64()) Installer.installZink(getFilesDir()); else { say("Zink: arm64 only, skipped"); continue; }
                    say(n + " installed.");
                } catch (Throwable t) { say(n + " failed: " + t); }
            }
        }).start());
        showLog.setOnClickListener(v -> new Thread(this::dumpLog).start());
        run.setOnClickListener(v -> launch("notepad"));
        runWinemine.setOnClickListener(v -> launch("winemine"));
    }

    private void launch(String exe) {
        File root = new File(getFilesDir(), "winedroid-" + Installer.abi());
        if (!root.exists()) { say("install first"); return; }
        startActivity(new Intent(this, WineActivity.class).putExtra("exe", exe));
    }

    @Override protected void onResume() {
        super.onResume();
        // came back from a Wine run (Wine exit()s its whole process): show why
        if (new File(getFilesDir(), "tmp/wine.log").exists()) new Thread(this::dumpLog).start();
    }

    /** wine.log + this app's logcat lines (native crashes, dlopen errors) -> screen and clipboard. */
    private void dumpLog() {
        StringBuilder sb = new StringBuilder("---- wine.log (tail) ----\n");
        sb.append(tail(new File(getFilesDir(), "tmp/wine.log"), 6000));
        sb.append("\n---- logcat ----\n");
        try {
            Process p = new ProcessBuilder("logcat", "-d", "-t", "400", "winehost:V", "DEBUG:V", "libc:V", "AndroidRuntime:E", "*:S")
                    .redirectErrorStream(true).start();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line; StringBuilder lc = new StringBuilder();
            while ((line = r.readLine()) != null) lc.append(line).append('\n');
            sb.append(lc.length() > 6000 ? lc.substring(lc.length() - 6000) : lc);
        } catch (Throwable t) { sb.append("logcat failed: ").append(t); }
        String out = sb.toString();
        runOnUiThread(() -> {
            log.append("\n" + out + "\n(copied to clipboard)\n");
            ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE))
                    .setPrimaryClip(ClipData.newPlainText("winehost log", out));
        });
    }

    private static String tail(File f, int max) {
        try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "r")) {
            long n = Math.min(max, r.length());
            byte[] b = new byte[(int) n];
            r.seek(r.length() - n); r.readFully(b);
            return new String(b);
        } catch (Throwable t) { return "(no wine.log: " + t + ")"; }
    }

    private void say(String s) { runOnUiThread(() -> log.append(s + "\n")); }
}
