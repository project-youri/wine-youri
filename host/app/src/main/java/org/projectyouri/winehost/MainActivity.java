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
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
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
    private SharedPreferences hudPrefs;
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

        Ui.style(this);
        hudPrefs = getSharedPreferences("hud", MODE_PRIVATE);
        Prefs prefs = new Prefs(this);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, 0, 0, Ui.dp(this, 24));

        // header: title and the settings button
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(this, 20), Ui.dp(this, 18), Ui.dp(this, 12), Ui.dp(this, 6));
        TextView title = Ui.text(this, "Winehost", com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        ImageButton gear = new ImageButton(this);
        gear.setImageResource(R.drawable.ic_gear);
        gear.setColorFilter(Ui.COLOR_TEXT);
        gear.setBackground(null);
        gear.setContentDescription("Settings");
        gear.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        head.addView(gear, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
        content.addView(head);

        status = Ui.dim(this, "");
        content.addView(Ui.card(this, "Winedroid", status,
                Ui.row(this,
                        Ui.button(this, Ui.FILLED, "Download / update", v -> installWinedroid()),
                        Ui.button(this, Ui.TONAL, "Components", v -> installComponents())),
                Ui.row(this, Ui.button(this, Ui.TONAL, "GPU driver for this device", v -> installDriver()),
                        Ui.button(this, Ui.TONAL, "Desktop mode", v -> launchDesktop()))));

        // games: icon grid
        gamesListContainer = new LinearLayout(this);
        gamesListContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(Ui.card(this, "Games",
                Ui.row(this, Ui.button(this, Ui.FILLED, "Add game folder", v -> pickGameFolder())),
                gamesListContainer,
                Ui.dim(this, "Tap to play. Hold a game for launch options or to remove it.")));
        refreshGamesList();

        // quick settings: the same switches as the in-game panel, plus finer controls
        TextView scaleText = Ui.text(this, "Display scale: " + prefs.scale() + "%", com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
        View scale = Ui.slider(this, 25, 100, 5, prefs.scale(), v -> {
            prefs.sp.edit().putString("scale", String.valueOf(v.intValue())).apply();
            scaleText.setText("Display scale: " + v.intValue() + "%");
        });
        int fl = hudPrefs.getInt("fps_limit", 0);
        TextView limitText = Ui.text(this, "FPS limit: " + (fl == 0 ? "Off" : fl), com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
        View limit = Ui.slider(this, 0, 120, 5, fl, v -> {
            hudPrefs.edit().putInt("fps_limit", v.intValue()).apply();
            limitText.setText("FPS limit: " + (v.intValue() == 0 ? "Off" : v.intValue()));
        });
        MaterialButtonToggleGroup orient = new MaterialButtonToggleGroup(this);
        orient.setSingleSelection(true);
        orient.setSelectionRequired(true);
        String[] ov = {"landscape", "portrait", "auto"}, on = {"Landscape", "Portrait", "Auto"};
        int[] oid = new int[3];
        for (int i = 0; i < 3; i++) {
            MaterialButton mb = Ui.button(this, Ui.OUTLINED, on[i], null);
            mb.setId(oid[i] = View.generateViewId());
            orient.addView(mb, new LinearLayout.LayoutParams(0, -2, 1));
            if (ov[i].equals(prefs.orientation())) orient.check(oid[i]);
        }
        orient.addOnButtonCheckedListener((g, id, isOn) -> {
            if (!isOn) return;
            for (int i = 0; i < 3; i++) if (id == oid[i]) prefs.sp.edit().putString("orientation", ov[i]).apply();
        });
        content.addView(Ui.card(this, "Quick settings",
                Ui.toggle(this, "DXVK (Direct3D on Vulkan)", hudPrefs.getBoolean("dxvk_on", true), (b2, v) -> hudPrefs.edit().putBoolean("dxvk_on", v).apply()),
                Ui.toggle(this, "Zink (OpenGL on Vulkan)", hudPrefs.getBoolean("zink_on", true), (b2, v) -> hudPrefs.edit().putBoolean("zink_on", v).apply()),
                Ui.toggle(this, "FPS counter", prefs.fps(), (b2, v) -> prefs.sp.edit().putBoolean("fps", v).apply()),
                Ui.toggle(this, "Audio driver log (for finding why there is no sound)", prefs.audioTrace(), (b2, v) -> prefs.sp.edit().putBoolean("audio_trace", v).apply()),
                scaleText, scale, limitText, limit, orient,
                Ui.dim(this, "Changes apply the next time a game starts. More options are in Settings.")));

        content.addView(Ui.card(this, "Run",
                Ui.row(this,
                        Ui.button(this, Ui.TONAL, "notepad", v -> launch("notepad", "")),
                        Ui.button(this, Ui.TONAL, "winemine", v -> launch("winemine", ""))),
                Ui.row(this,
                        Ui.button(this, Ui.OUTLINED, "Custom", v -> { Prefs p = new Prefs(this); launch(p.program(), p.args()); }),
                        Ui.button(this, Ui.OUTLINED, "Stop Wine", v -> { Dev.stopWine(this); say("Wine stopped"); }))));

        log = Ui.dim(this, "");
        runLog = Ui.dim(this, "");
        log.setTextIsSelectable(true);
        runLog.setTextIsSelectable(true);
        log.setTypeface(Typeface.MONOSPACE);
        runLog.setTypeface(Typeface.MONOSPACE);
        content.addView(Ui.card(this, "Log",
                Ui.row(this,
                        Ui.button(this, Ui.TEXT, "Show", v -> showRunLog()),
                        Ui.button(this, Ui.TEXT, "Copy", v -> copyAll()),
                        Ui.button(this, Ui.TEXT, "Clear", v -> { Logs.clear(this); log.setText(""); runLog.setText(""); })),
                log, runLog));

        ScrollView sv = new ScrollView(this);
        sv.addView(content);
        FrameLayout screen = new FrameLayout(this);
        screen.addView(sv);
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
        try {
            JSONArray array = new JSONArray(prefs.getString("list", "[]"));
            if (array.length() == 0) {
                gamesListContainer.addView(Ui.dim(this, "No games yet. Add the folder that holds a game's .exe."));
                return;
            }
            float widthDp = getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density;
            int cols = Math.max(3, Math.min(6, (int) ((widthDp - 72) / 96)));
            LinearLayout row = null;
            for (int i = 0; i < array.length(); i++) {
                if (i % cols == 0) {
                    row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    gamesListContainer.addView(row, new LinearLayout.LayoutParams(-1, -2));
                }
                row.addView(tile(array.getString(i)), new LinearLayout.LayoutParams(0, -2, 1));
            }
            while (row != null && row.getChildCount() < cols) row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        } catch (JSONException e) { e.printStackTrace(); }
    }

    private View tile(String path) {
        String name = new File(path).getName().replaceAll("(?i)\\.exe$", "");
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Ui.dp(this, 6);
        cell.setPadding(pad, pad + 2, pad, pad + 2);

        int size = Ui.dp(this, 68);
        FrameLayout box = new FrameLayout(this);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        int[] palette = {0xFF3B4A6B, 0xFF5B3F6B, 0xFF3F6B5B, 0xFF6B4F3F, 0xFF3F5B6B, 0xFF6B3F4F};
        bg.setColor(palette[Math.abs(path.hashCode()) % palette.length]);
        bg.setCornerRadius(Ui.dp(this, 16));
        box.setBackground(bg);
        box.setClipToOutline(true);
        box.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Ui.dp(MainActivity.this, 16)); }
        });
        TextView letter = Ui.text(this, name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(), com.google.android.material.R.style.TextAppearance_Material3_HeadlineMedium);
        letter.setGravity(Gravity.CENTER);
        box.addView(letter, new FrameLayout.LayoutParams(-1, -1));
        ImageView icon = new ImageView(this);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
        box.addView(icon, new FrameLayout.LayoutParams(-1, -1));
        cell.addView(box, new LinearLayout.LayoutParams(size, size));
        new Thread(() -> {
            android.graphics.Bitmap bmp = Icons.forExe(this, path);
            if (bmp != null) runOnUiThread(() -> { icon.setImageBitmap(bmp); letter.setVisibility(View.GONE); });
        }).start();

        TextView label = Ui.text(this, name, com.google.android.material.R.style.TextAppearance_Material3_LabelMedium);
        label.setMaxLines(2);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setGravity(Gravity.CENTER);
        label.setPadding(0, Ui.dp(this, 6), 0, 0);
        cell.addView(label, new LinearLayout.LayoutParams(-1, -2));

        cell.setOnClickListener(v -> launch(path, new Prefs(this).gameArgs(path)));
        cell.setOnLongClickListener(v -> {
            new MaterialAlertDialogBuilder(this).setTitle(name)
                    .setItems(new String[] {"Launch options", "Remove from list"}, (d, which) -> {
                        if (which == 0) launchOptions(path, name); else removeGame(path);
                    }).show();
            return true;
        });
        return cell;
    }

    private void launchOptions(String path, String name) {
        com.google.android.material.textfield.TextInputLayout field =
                Ui.field(this, "Arguments for " + name + " (\"double quotes\" keep spaces)", new Prefs(this).gameArgs(path), false);
        LinearLayout holder = new LinearLayout(this);
        int pad = Ui.dp(this, 20);
        holder.setPadding(pad, pad / 2, pad, 0);
        holder.addView(field, new LinearLayout.LayoutParams(-1, -2));
        new MaterialAlertDialogBuilder(this).setTitle("Launch options").setView(holder)
                .setPositiveButton("Save", (d, w) -> new Prefs(this).gameArgs(path, Ui.value(field).trim()))
                .setNegativeButton("Cancel", null).show();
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

    // picks the manifest driver for this GPU and downloads it with the wrapper it requires
    private void installDriver() {
        work(() -> {
            step("Reading the GPU and downloading the matching driver");
            say(Drivers.install(getFilesDir()).trim());
            runOnUiThread(() -> status.setText(Dev.status(this)));
            return null;
        });
    }

    private void copyAll() {
        new Thread(() -> {
            String all = Logs.all(this);
            runOnUiThread(() -> Logs.copy(this, all));
        }).start();
    }

    /** Runs explorer.exe as a full Windows desktop (taskbar, windows, file browsing) instead of one program. */
    private void launchDesktop() {
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        int pct = new Prefs(this).scale();
        int w = Math.max(m.widthPixels, m.heightPixels) * pct / 100, h = Math.min(m.widthPixels, m.heightPixels) * pct / 100;
        launch("explorer", "/desktop=shell," + (w & ~1) + "x" + (h & ~1));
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
        // the draw at rest (nothing running), for the HUD's "above idle" figure
        double idle = Power.charging(this) ? -1 : Power.watts(this);
        if (idle > 0) getSharedPreferences("hud", MODE_PRIVATE).edit().putFloat("idle_watts", (float) idle).apply();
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
