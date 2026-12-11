package org.projectyouri.winehost;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.concurrent.Callable;

public class MainActivity extends Activity {
    private TextView log, runLog, busyText;
    private View busy;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(32, 48, 32, 32);
        Button install = new Button(this); install.setText("1. Download / update Winedroid");
        Button run = new Button(this); run.setText("2. Run notepad");
        Button showLog = new Button(this); showLog.setText("   Show last run log");
        Button copyLog = new Button(this); copyLog.setText("   Copy log");
        Button clearLog = new Button(this); clearLog.setText("   Clear log");
        Button comps = new Button(this); comps.setText("1b. Install FEX + Zink + DXVK (optional)");
        Button runWinemine = new Button(this); runWinemine.setText("   Run winemine");
        log = new TextView(this);
        log.setTextIsSelectable(true);
        runLog = new TextView(this);
        runLog.setTextIsSelectable(true);
        l.addView(install); l.addView(comps); l.addView(run); l.addView(runWinemine); l.addView(showLog); l.addView(copyLog); l.addView(clearLog);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(log); texts.addView(runLog);
        ScrollView sv = new ScrollView(this); sv.addView(texts); l.addView(sv);
        FrameLayout screen = new FrameLayout(this);
        screen.addView(l);
        screen.addView(busy = busyScreen());
        setContentView(screen);
        say("ABI: " + Installer.abi() + "\nFiles: " + getFilesDir());

        install.setOnClickListener(v -> work(() -> {
            for (int i = 1; ; i++) {
                try {
                    step("Downloading and preparing Winedroid (hundreds of MB), try " + i + "/3");
                    Installer.installWinedroid(getFilesDir());
                    say("installed.");
                    return null;
                } catch (java.io.IOException t) {
                    say("install failed: " + t);
                    if (i == 3) return "Winedroid: " + Log.getStackTraceString(t);
                }
            }
        }));
        // every component is a separate release; one failing does not stop the others
        comps.setOnClickListener(v -> work(() -> {
            StringBuilder errors = new StringBuilder();
            for (String n : new String[] {"FEX", "DXVK", "Zink"}) {
                if (!Installer.arm64() && !n.equals("DXVK")) { say(n + ": arm64 only, skipped"); continue; }
                try {
                    step("Downloading and preparing " + n);
                    if (n.equals("FEX")) Installer.installFex(getFilesDir());
                    else if (n.equals("DXVK")) Installer.installDxvk(getFilesDir());
                    else Installer.installZink(getFilesDir());
                    say(n + " installed.");
                } catch (Throwable t) {
                    say(n + " failed: " + t);
                    errors.append(n).append(": ").append(Log.getStackTraceString(t)).append('\n');
                }
            }
            return errors.length() == 0 ? null : errors.toString();
        }));
        showLog.setOnClickListener(v -> showRunLog());
        copyLog.setOnClickListener(v -> new Thread(() -> {
            String all = Logs.all(this);
            runOnUiThread(() -> Logs.copy(this, all));
        }).start());
        clearLog.setOnClickListener(v -> {
            Logs.clear(this);
            log.setText("");
            runLog.setText("");
        });
        run.setOnClickListener(v -> launch("notepad"));
        runWinemine.setOnClickListener(v -> launch("winemine"));
    }

    private void launch(String exe) {
        File root = new File(getFilesDir(), "winedroid-" + Installer.abi());
        if (!root.exists()) { say("install first"); return; }
        Logs.clear(this);   // each run starts with its own log
        runLog.setText("");
        new File(Logs.tmp(this), "window-shown").delete();
        Logs.write(new File(Logs.tmp(this), "launched"), exe);
        startActivity(new Intent(this, WineActivity.class).putExtra("exe", exe));
    }

    @Override protected void onResume() {
        super.onResume();
        // came back from a Wine run (Wine exit()s its whole process): show why
        File launched = new File(Logs.tmp(this), "launched");
        if (!launched.exists()) return;
        launched.delete();
        showRunLog();
        if (!new File(Logs.tmp(this), "window-shown").exists()) new Thread(() -> {
            String all = Logs.all(this);
            runOnUiThread(() -> error("Wine stopped before any window appeared", all));
        }).start();
    }

    /** Replaces (never appends) the shown run log, so it is not repeated. */
    private void showRunLog() {
        new Thread(() -> {
            String all = Logs.all(this);
            runOnUiThread(() -> runLog.setText(all));
        }).start();
    }

    private View busyScreen() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        l.setBackgroundColor(0xee101014);
        l.setClickable(true);   // blocks the buttons underneath
        l.addView(new ProgressBar(this));
        busyText = new TextView(this);
        busyText.setTextColor(0xffffffff);
        busyText.setGravity(Gravity.CENTER);
        busyText.setPadding(32, 32, 32, 32);
        l.addView(busyText);
        l.setVisibility(View.GONE);
        return l;
    }

    /** Runs a job behind the "preparing" screen; a non-null result is the error to show. */
    private void work(Callable<String> job) {
        busy.setVisibility(View.VISIBLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(() -> {
            String error;
            try { error = job.call(); }
            catch (Throwable t) { error = Log.getStackTraceString(t); }
            Installer.progress = null;
            final String e = error;
            runOnUiThread(() -> {
                busy.setVisibility(View.GONE);
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                if (e != null) error("Operation failed", e);
            });
        }).start();
    }

    private void step(String what) {
        String text = what + "\nPlease wait, this is not an error";
        runOnUiThread(() -> busyText.setText(text));
        Installer.progress = (mb, total) -> runOnUiThread(() ->
                busyText.setText(text + "\n" + mb + (total > 0 ? " / " + total : "") + " MB"));
    }

    private void error(String title, String details) {
        if (isFinishing()) return;
        new AlertDialog.Builder(this).setTitle(title).setMessage(details)
                .setPositiveButton("Copy error", (d, w) -> Logs.copy(this, title + "\n" + details))
                .setNegativeButton("Close", null).show();
    }

    private void say(String s) { runOnUiThread(() -> log.append(s + "\n")); }
}
