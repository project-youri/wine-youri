package org.projectyouri.winehost;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.DocumentsContract;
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
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.CircularProgressIndicator;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

public class MainActivity extends Activity {
    private TextView log, runLog, busyText, status;
    private CircularProgressIndicator ring;
    private View busy;
    private LinearLayout gamesListContainer;
    private static final int PICK_FOLDER_REQUEST_CODE = 1001;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);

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
        content.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 24));
        
        status = Ui.text(this, "", com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        status.setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFFA0A4AE));
        
        // قسم Winedroid
        content.addView(Ui.card(this, "Winedroid", status,
                Ui.row(this, 
                        Ui.button(this, Ui.FILLED, "Download / update", v -> installWinedroid()),
                        Ui.button(this, Ui.TONAL, "Components", v -> installComponents())
                )));
        
        // قسم التشغيل
        content.addView(Ui.card(this, "Run",
                Ui.row(this, 
                        Ui.button(this, Ui.FILLED, "notepad", v -> launch("notepad", "")),
                        Ui.button(this, Ui.TONAL, "winemine", v -> launch("winemine", ""))
                ),
                Ui.row(this, 
                        Ui.button(this, Ui.OUTLINED, "Custom", v -> { Prefs p = new Prefs(this); launch(p.program(), p.args()); }),
                        Ui.button(this, Ui.FILLED, "Select Game Folder", v -> pickGameFolder())
                ), 
                Ui.row(this, 
                        Ui.button(this, Ui.TEXT, "Stop Wine", v -> { Dev.stopWine(this); say("Wine stopped"); })
                )));

        // قسم قائمة الألعاب
        gamesListContainer = new LinearLayout(this);
        gamesListContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(Ui.card(this, "My Games", gamesListContainer));
        refreshGamesList();

        // قسم السجلات
        log = Ui.text(this, "", com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        runLog = Ui.text(this, "", com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        log.setTextIsSelectable(true);
        runLog.setTextIsSelectable(true);
        log.setTypeface(Typeface.MONOSPACE);
        runLog.setTypeface(Typeface.MONOSPACE);
        log.setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFFA0A4AE));
        
        content.addView(Ui.card(this, "Log",
                Ui.row(this, 
                        Ui.button(this, Ui.TEXT, "Show", v -> showRunLog()), 
                        Ui.button(this, Ui.TEXT, "Copy", v -> copyAll()),
                        Ui.button(this, Ui.TEXT, "Clear", v -> { Logs.clear(this); log.setText(""); runLog.setText(""); })
                ),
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

    private void addGameToPrefs(String path) {
        SharedPreferences prefs = getSharedPreferences("games", MODE_PRIVATE);
        String json = prefs.getString("list", "[]");
        try {
            JSONArray array = new JSONArray(json);
            boolean exists = false;
            for (int i = 0; i < array.length(); i++) {
                if (array.getString(i).equals(path)) { exists = true; break; }
            }
            if (!exists) {
                array.put(path);
                prefs.edit().putString("list", array.toString()).apply();
                say("Game added to list.");
                refreshGamesList();
            } else {
                say("Game is already in the list.");
            }
        } catch (JSONException e) { e.printStackTrace(); }
    }

    private void refreshGamesList() {
        gamesListContainer.removeAllViews();
        SharedPreferences prefs = getSharedPreferences("games", MODE_PRIVATE);
        String json = prefs.getString("list", "[]");
        try {
            JSONArray array = new JSONArray(json);
            if (array.length() == 0) {
                TextView empty = Ui.text(this, "No games added yet.", com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
                empty.setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFFA0A4AE));
                gamesListContainer.addView(empty);
                return;
            }
            for (int i = 0; i < array.length(); i++) {
                String path = array.getString(i);
                File f = new File(path);
                String name = f.getName();
                
                MaterialButton btn = Ui.button(this, Ui.TONAL, name, v -> launch(path, ""));
                btn.setSingleLine(true);
                
                btn.setOnLongClickListener(v -> {
                    new MaterialAlertDialogBuilder(this)
                        .setTitle("Remove Game")
                        .setMessage("Do you want to remove " + name + " from the list?")
                        .setPositiveButton("Yes", (d, w) -> removeGame(path))
                        .setNegativeButton("No", null)
                        .show();
                    return true;
                });
                
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.setMargins(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
                gamesListContainer.addView(btn, lp);
            }
        } catch (JSONException e) { e.printStackTrace(); }
    }

    private void removeGame(String path) {
        SharedPreferences prefs = getSharedPreferences("games", MODE_PRIVATE);
        String json = prefs.getString("list", "[]");
        try {
            JSONArray array = new JSONArray(json);
            JSONArray newArray = new JSONArray();
            for (int i = 0; i < array.length(); i++) {
                if (!array.getString(i).equals(path)) {
                    newArray.put(array.getString(i));
                }
            }
            prefs.edit().putString("list", newArray.toString()).apply();
            refreshGamesList();
        } catch (JSONException e) { e.printStackTrace(); }
    }

    private void pickGameFolder() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            say("Please grant 'All files access' permission first.");
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        startActivityForResult(intent, PICK_FOLDER_REQUEST_CODE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_FOLDER_REQUEST_CODE && resultCode == RESULT_OK) {
            if (data != null && data.getData() != null) {
                Uri uri = data.getData();
                String path = getPathFromUri(this, uri);
                if (path != null) {
                    File folder = new File(path);
                    say("Selected folder: " + folder.getAbsolutePath());
                    scanFolderForExe(folder);
                } else {
                    say("Failed to resolve folder path.");
                }
            }
        }
    }

    private String getPathFromUri(Context context, Uri uri) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && DocumentsContract.isTreeUri(uri)) {
            String documentId = DocumentsContract.getTreeDocumentId(uri);
            String[] split = documentId.split(":");
            if (split.length >= 2) {
                String type = split[0];
                String path = split[1];
                if ("primary".equalsIgnoreCase(type)) {
                    return Environment.getExternalStorageDirectory() + "/" + path;
                } else {
                    return "/storage/" + type + "/" + path;
                }
            }
        }
        return null;
    }

    private void scanFolderForExe(File folder) {
        List<File> exeFiles = new ArrayList<>();
        findExeFiles(folder, exeFiles);
        
        if (exeFiles.isEmpty()) {
            say("No .exe files found in the selected folder.");
            return;
        }
        
        if (exeFiles.size() == 1) {
            addGameToPrefs(exeFiles.get(0).getAbsolutePath());
        } else {
            String[] fileNames = new String[exeFiles.size()];
            String folderPath = folder.getAbsolutePath() + "/";
            for (int i = 0; i < exeFiles.size(); i++) {
                fileNames[i] = exeFiles.get(i).getAbsolutePath().replace(folderPath, "");
            }
            
            new MaterialAlertDialogBuilder(this)
                .setTitle("Select Game Executable to Add")
                .setItems(fileNames, (dialog, which) -> {
                    addGameToPrefs(exeFiles.get(which).getAbsolutePath());
                })
                .setNegativeButton("Cancel", null)
                .show();
        }
    }

    private void findExeFiles(File dir, List<File> foundFiles) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.isDirectory()) {
                findExeFiles(file, foundFiles);
            } else if (file.getName().toLowerCase().endsWith(".exe")) {
                foundFiles.add(file);
            }
        }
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
        card.setCardBackgroundColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainer, 0xFF282A31));
        card.setRadius(Ui.dp(this, 16));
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
