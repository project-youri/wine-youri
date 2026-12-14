package org.projectyouri.winehost;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.CircularProgressIndicator;

import java.io.File;
import java.util.concurrent.Callable;

public class MainActivity extends Activity {
    private TextView log, runLog, busyText, status;
    private CircularProgressIndicator ring;
    private View busy;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);

        // --- طلب صلاحية التخزين الكاملة ---
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            }
        }

        MaterialToolbar bar = new MaterialToolbar(this);
        bar.setTitle("Winehost");
        bar.getMenu().add("Settings").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        bar.setOnMenuItemClickListener(i -> { startActivity(new Intent(this, SettingsActivity.class)); return true; });

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        status = Ui.text(this, "", com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        content.addView(Ui.card(this, "Winedroid", status,
                Ui.row(this, Ui.button(this, Ui.FILLED, "Download / update", v -> installWinedroid()),
                        Ui.button(this, Ui.TONAL, "FEX, Zink, DXVK", v -> installComponents()))));
        
        content.addView(Ui.card(this, "Run",
                Ui.row(this, Ui.button(this, Ui.FILLED, "notepad", v -> launch("notepad", "")),
                        Ui.button(this, Ui.TONAL, "winemine", v -> launch("winemine", ""))),
                Ui.row(this, Ui.button(this, Ui.OUTLINED, "Custom", v -> { Prefs p = new Prefs(this); launch(p.program(), p.args()); }),
                        // --- الزر الجديد لاختيار لعبة من مجلد التنزيلات ---
                        Ui.button(this, Ui.FILLED, "Games (Downloads)", v -> showDownloadedGames())), 
                Ui.row(this, Ui.button(this, Ui.TEXT, "Stop Wine", v -> { Dev.stopWine(this); say("Wine stopped"); }))));

        log = Ui.text(this, "", com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        runLog = Ui.text(this, "", com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        log.setTextIsSelectable(true);
        runLog.setTextIsSelectable(true);
        log.setTypeface(Typeface.MONOSPACE);
        runLog.setTypeface(Typeface.MONOSPACE);
        content.addView(Ui.card(this, "Log",
                Ui.row(this, Ui.button(this, Ui.TEXT, "Show", v -> showRunLog()), Ui.button(this, Ui.TEXT, "Copy", v -> copyAll()),
                        Ui.button(this, Ui.TEXT, "Clear", v -> { Logs.clear(this); log.setText(""); runLog.setText(""); })),
                log, runLog));

        ScrollView sv = new ScrollView(this);
        sv.addView(content);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(bar);
        page.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        FrameLayout screen = new FrameLayout(this);
        screen.addView(page);
        screen.addView(busy = busyScreen());
        setContentView(screen);
        say("ABI: " + Installer.abi() + "\nFiles: " + getFilesDir());
    }

    // --- الدالة المسؤولة عن البحث عن الألعاب في مجلد التنزيلات ---
    private void showDownloadedGames() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            say("Please grant 'All files access' permission first from Settings.");
            return;
        }

        File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (!downloads.exists() || !downloads.isDirectory()) {
            say("Downloads folder not found.");
            return;
        }

        // البحث عن ملفات exe فقط
        File[] files = downloads.listFiles((dir, name) -> name.toLowerCase().endsWith(".exe"));
        
        if (files == null || files.length == 0) {
            say("No .exe files found in Downloads folder.");
            return;
        }

        String[] fileNames = new String[files.length];
        for (int i = 0; i < files.length; i++) {
            fileNames[i] = files[i].getName();
        }

        // عرض قائمة بالألعاب التي تم العثور عليها
        new MaterialAlertDialogBuilder(this)
                .setTitle("Select Game from Downloads")
                .setItems(fileNames, (dialog, which) -> {
                    String selectedPath = files[which].getAbsolutePath();
                    say("Launching: " + fileNames[which]);
                    // تشغيل اللعبة بإستخدام المسار الكامل
                    launch(selectedPath, "");
                })
                .setNegativeButton("Cancel", null)
                .show();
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

    private void launch(String exe, String args) {
        File root = new File(getFilesDir(), "winedroid-" + Installer.abi());
        if (!root.exists()) { say("install first"); return; }
        Logs.clear(this);
        runLog.setText("");
        new File(Logs.tmp(this), "window-shown").delete();
        Logs.write(new File(Logs.tmp(this), "launched"), exe);
        Prefs p = new Prefs(this);
        startActivity(new Intent(this, WineActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("exe", exe).putExtra("args", args)
                .putExtra("env", p.envBlock()).putExtra("scale", p.scale()).putExtra("orientation", p.orientation()).putExtra("fps", p.fps()).putExtra("bubble", p.bubble()));
    }

    @Override protected void onResume() {
        super.onResume();
        status.setText(Dev.status(this));
        File launched = new File(Logs.tmp(this), "launched");
        if (!launched.exists()) return;
        launched.delete();
        showRunLog();
        if (!new File(Logs.tmp(this), "window-shown").exists()) new Thread(() -> {
            String all = Logs.all(this);
            runOnUiThread(() -> error("Wine stopped before any window appeared", all));
        }).start();
    }

    private void showRunLog() {
        new Thread(() -> {
            String all = Logs.all(this);
            runOnUiThread(() -> runLog.setText(all));
        }).start();
    }

    private View busyScreen() {
        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(0xcc000000);
        scrim.setClickable(true);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Ui.dp(this, 24);
        l.setPadding(pad, pad, pad, pad);
        ring = new CircularProgressIndicator(this);
        ring.setIndeterminate(true);
        l.addView(ring);
        busyText = Ui.text(this, "", com.google.android.material.R.style.TextAppearance_Material3_BodyLarge);
        busyText.setGravity(Gravity.CENTER);
        busyText.setPadding(0, pad, 0, 0);
        l.addView(busyText);
        MaterialCardView card = new MaterialCardView(this, null, com.google.android.material.R.attr.materialCardViewElevatedStyle);
        card.addView(l);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
        lp.setMargins(pad, pad, pad, pad);
        scrim.addView(card, lp);
        scrim.setVisibility(View.GONE);
        return scrim;
    }

    private void work(Callable<String> job) {
        busy.setVisibility(View.VISIBLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(() -> {
            String error;
            try { error = job.call(); }
            catch (Throwable t) { error = Log.getStackTraceString(t); }
            Installer.progress = null;
            Installer.unpack = null;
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
        runOnUiThread(() -> ring.setIndeterminate(true));
        Installer.progress = (mb, total) -> runOnUiThread(() ->
                busyText.setText(text + "\nDownloading: " + mb + (total > 0 ? " / " + total : "") + " MB"));
        Installer.unpack = (percent, file) -> runOnUiThread(() -> {
            if (ring.isIndeterminate()) { ring.setVisibility(View.INVISIBLE); ring.setIndeterminate(false); ring.setVisibility(View.VISIBLE); }
            ring.setProgress(percent);
            String name = file.length() > 48 ? "..." + file.substring(file.length() - 45) : file;
            busyText.setText(text + "\nUnpacking: " + percent + "%\n" + name);
        });
    }

    private void error(String title, String details) {
        if (isFinishing()) return;
        new MaterialAlertDialogBuilder(this).setTitle(title).setMessage(details)
                .setPositiveButton("Copy error", (d, w) -> Logs.copy(this, title + "\n" + details))
                .setNegativeButton("Close", null).show();
    }

    private void say(String s) { runOnUiThread(() -> log.append(s + "\n")); }
}
