package org.projectyouri.winehost;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.graphics.Typeface;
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
    private TextView log, runLog, busyText, status;
    private View busy;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(32, 48, 32, 32);

        TextView title = new TextView(this);
        title.setText("Winehost");
        title.setTextSize(22);
        title.setTypeface(null, Typeface.BOLD);
        status = new TextView(this);
        status.setTextSize(12);
        l.addView(title);
        l.addView(status);

        l.addView(header("Install"));
        l.addView(row(button("Download / update Winedroid", v -> installWinedroid()),
                button("Install FEX + Zink + DXVK", v -> installComponents())));
        l.addView(header("Run"));
        l.addView(row(button("notepad", v -> launch("notepad", "")), button("winemine", v -> launch("winemine", "")),
                button("Custom", v -> { Prefs p = new Prefs(this); launch(p.program(), p.args()); })));
        l.addView(header("Log"));
        l.addView(row(button("Show", v -> showRunLog()), button("Copy", v -> copyAll()), button("Clear", v -> {
            Logs.clear(this);
            log.setText("");
            runLog.setText("");
        })));
        l.addView(row(button("Settings", v -> startActivity(new Intent(this, SettingsActivity.class))),
                button("Stop Wine", v -> { Dev.stopWine(this); say("Wine stopped"); })));

        log = new TextView(this);
        log.setTextIsSelectable(true);
        runLog = new TextView(this);
        runLog.setTextIsSelectable(true);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(log);
        texts.addView(runLog);
        ScrollView sv = new ScrollView(this);
        sv.addView(texts);
        l.addView(sv);
        FrameLayout screen = new FrameLayout(this);
        screen.addView(l);
        screen.addView(busy = busyScreen());
        setContentView(screen);
        say("ABI: " + Installer.abi() + "\nFiles: " + getFilesDir());
    }

    private void installWinedroid() {
        work(() -> {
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
        });
    }

    // every component is a separate release; one failing does not stop the others
    private void installComponents() {
        work(() -> {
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
        });
    }

    private void copyAll() {
        new Thread(() -> {
            String all = Logs.all(this);
            runOnUiThread(() -> Logs.copy(this, all));
        }).start();
    }

    private TextView header(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(14);
        t.setPadding(0, 24, 0, 4);
        return t;
    }

    private Button button(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout row(Button... buttons) {
        LinearLayout r = new LinearLayout(this);
        for (Button x : buttons) r.addView(x, new LinearLayout.LayoutParams(0, -2, 1));
        return r;
    }

    private void launch(String exe, String args) {
        File root = new File(getFilesDir(), "winedroid-" + Installer.abi());
        if (!root.exists()) { say("install first"); return; }
        Logs.clear(this);   // each run starts with its own log
        runLog.setText("");
        new File(Logs.tmp(this), "window-shown").delete();
        Logs.write(new File(Logs.tmp(this), "launched"), exe);
        Prefs p = new Prefs(this);
        startActivity(new Intent(this, WineActivity.class).putExtra("exe", exe).putExtra("args", args)
                .putExtra("env", p.envBlock()).putExtra("scale", p.scale()).putExtra("orientation", p.orientation()).putExtra("fps", p.fps()).putExtra("bubble", p.bubble()));
    }

    @Override protected void onResume() {
        super.onResume();
        status.setText(Dev.status(this));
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
