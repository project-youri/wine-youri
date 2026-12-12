package org.projectyouri.winehost;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputLayout;

import java.io.File;

/** Launcher and developer settings. Saved when the screen is left. */
public class SettingsActivity extends Activity {
    private static final String[] ORIENTATIONS = {"landscape", "portrait", "auto"};
    private static final String[] ORIENTATION_NAMES = {"Landscape", "Portrait", "Auto"};
    private TextInputLayout program, args, debug, env, scale;
    private MaterialButtonToggleGroup orientation;
    private final int[] orientationIds = new int[3];
    private MaterialSwitch fps, bubble, trace, frames, keepOn;

    @Override protected void onCreate(Bundle b) {
        DynamicColors.applyToActivityIfAvailable(this);
        super.onCreate(b);
        Prefs p = new Prefs(this);

        MaterialToolbar bar = new MaterialToolbar(this);
        bar.setTitle("Settings");
        bar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material);
        bar.setNavigationOnClickListener(v -> finish());

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);

        program = Ui.field(this, "Program: name, Windows path or Unix path", p.program(), false);
        args = Ui.field(this, "Arguments (\"double quotes\" keep spaces)", p.args(), false);
        content.addView(Ui.card(this, "Custom program", program, args));

        scale = Ui.field(this, "Display scale, 25 to 100 (%)", String.valueOf(p.scale()), false);
        scale.getEditText().setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        TextView hint = Ui.text(this, "Lower is faster and makes the Windows UI look bigger.",
                com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        orientation = new MaterialButtonToggleGroup(this);
        orientation.setSingleSelection(true);
        orientation.setSelectionRequired(true);
        for (int i = 0; i < 3; i++) {
            MaterialButton mb = Ui.button(this, Ui.OUTLINED, ORIENTATION_NAMES[i], null);
            mb.setId(orientationIds[i] = View.generateViewId());
            orientation.addView(mb, new LinearLayout.LayoutParams(0, -2, 1));
            if (ORIENTATIONS[i].equals(p.orientation())) orientation.check(orientationIds[i]);
        }
        LinearLayout.LayoutParams og = new LinearLayout.LayoutParams(-1, -2);
        og.setMargins(0, Ui.dp(this, 12), 0, 0);
        orientation.setLayoutParams(og);
        frames = toggle("Windows window frames (title bar and borders)", p.frames());
        keepOn = toggle("Keep the screen on while Wine runs", p.keepOn());
        content.addView(Ui.card(this, "Display", scale, hint, orientation, frames, keepOn));

        debug = Ui.field(this, "WINEDEBUG", p.debug(), false);
        env = Ui.field(this, "Extra environment, one KEY=VALUE per line", p.env(), true);
        trace = toggle("Driver trace (verbose)", p.trace());
        fps = toggle("FPS counter", p.fps());
        bubble = toggle("Log bubble over the Wine screen", p.bubble());
        content.addView(Ui.card(this, "Developer", debug, env, trace, fps, bubble));

        content.addView(Ui.card(this, "Tools",
                Ui.row(this, Ui.button(this, Ui.TONAL, "Stop Wine", v -> { Dev.stopWine(this); toast("Wine stopped"); }),
                        Ui.button(this, Ui.TONAL, "Share log", v -> share())),
                Ui.row(this, Ui.button(this, Ui.OUTLINED, "Reset prefix", v -> confirmReset()))));

        TextView info = Ui.text(this, Dev.device(this) + "\n" + Dev.status(this),
                com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        info.setTextIsSelectable(true);
        content.addView(Ui.card(this, "Device", info));

        ScrollView sv = new ScrollView(this);
        sv.addView(content);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(bar);
        page.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(page);
    }

    private MaterialSwitch toggle(String text, boolean on) {
        MaterialSwitch s = new MaterialSwitch(this);
        s.setText(text);
        s.setChecked(on);
        s.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        return s;
    }

    @Override protected void onPause() {
        super.onPause();
        int sel = 0;
        for (int i = 0; i < 3; i++) if (orientation.getCheckedButtonId() == orientationIds[i]) sel = i;
        new Prefs(this).sp.edit()
                .putString("program", Ui.value(program).trim())
                .putString("args", Ui.value(args).trim())
                .putString("debug", Ui.value(debug).trim())
                .putString("scale", Ui.value(scale).trim())
                .putString("orientation", ORIENTATIONS[sel])
                .putString("env", Ui.value(env))
                .putBoolean("trace", trace.isChecked())
                .putBoolean("fps", fps.isChecked())
                .putBoolean("bubble", bubble.isChecked())
                .putBoolean("frames", frames.isChecked())
                .putBoolean("keepon", keepOn.isChecked())
                .apply();
    }

    private void share() {
        new Thread(() -> {
            String all = Logs.all(this);
            runOnUiThread(() -> startActivity(Intent.createChooser(
                    new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, all), "Share log")));
        }).start();
    }

    private void confirmReset() {
        new MaterialAlertDialogBuilder(this).setTitle("Reset prefix?")
                .setMessage("Deletes the Wine prefix (registry, installed programs, the saved display size). Winedroid itself stays.")
                .setPositiveButton("Delete", (d, w) -> {
                    Dev.stopWine(this);
                    Dev.deleteTree(new File(getFilesDir(), "prefix"));
                    toast("Prefix deleted");
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
