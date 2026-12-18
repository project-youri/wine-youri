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
    private MaterialButtonToggleGroup fit;
    private final int[] fitIds = new int[3];
    private MaterialSwitch fps, bubble, trace;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.style(this);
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
        fit = new MaterialButtonToggleGroup(this);
        fit.setSingleSelection(true);
        fit.setSelectionRequired(true);
        String[] fitNames = {"Original size", "Fit screen", "Stretch"};
        for (int i = 0; i < 3; i++) {
            MaterialButton mb = Ui.button(this, Ui.OUTLINED, fitNames[i], null);
            mb.setId(fitIds[i] = View.generateViewId());
            fit.addView(mb, new LinearLayout.LayoutParams(0, -2, 1));
            if (i == p.fit()) fit.check(fitIds[i]);
        }
        LinearLayout.LayoutParams fg = new LinearLayout.LayoutParams(-1, -2);
        fg.setMargins(0, Ui.dp(this, 12), 0, 0);
        fit.setLayoutParams(fg);
        TextView fitHint = Ui.text(this, "Game window on the whole screen: Fit keeps the picture shape (black bars), Stretch fills it. Applies to a window bigger than 30% of the screen.",
                com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        content.addView(Ui.card(this, "Display", scale, hint, orientation, fitHint, fit));

        // Graphics: DXVK overlay, DXVK frame limit and log
        MaterialButtonToggleGroup hud = new MaterialButtonToggleGroup(this);
        hud.setSingleSelection(true);
        hud.setSelectionRequired(true);
        String[] hudValues = {"", "fps", "full"}, hudNames = {"Overlay off", "FPS", "Full"};
        int[] hudIds = new int[3];
        for (int i = 0; i < 3; i++) {
            MaterialButton mb = Ui.button(this, Ui.OUTLINED, hudNames[i], null);
            mb.setId(hudIds[i] = View.generateViewId());
            hud.addView(mb, new LinearLayout.LayoutParams(0, -2, 1));
            if (hudValues[i].equals(p.dxvkHud())) hud.check(hudIds[i]);
        }
        hud.addOnButtonCheckedListener((g, id, on) -> {
            if (!on) return;
            for (int i = 0; i < 3; i++) if (id == hudIds[i]) p.sp.edit().putString("dxvk_hud", hudValues[i]).apply();
        });
        TextView limitText = Ui.text(this, "DXVK frame limit: " + (p.dxvkFrameRate() == 0 ? "Off" : p.dxvkFrameRate() + " FPS"),
                com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
        com.google.android.material.slider.Slider limit = Ui.slider(this, 0, 120, 5, p.dxvkFrameRate(), v -> {
            p.sp.edit().putInt("dxvk_fps", v.intValue()).apply();
            limitText.setText("DXVK frame limit: " + (v.intValue() == 0 ? "Off" : v.intValue() + " FPS"));
        });
        TextView maxText = Ui.text(this, "GPU top clock (for the estimate): " + p.gpuMaxMhz() + " MHz",
                com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
        com.google.android.material.slider.Slider maxSlider = Ui.slider(this, 200, 1200, 10, p.gpuMaxMhz(), v -> {
            p.sp.edit().putInt("gpu_max_mhz", v.intValue()).apply();
            maxText.setText("GPU top clock (for the estimate): " + v.intValue() + " MHz");
        });
        content.addView(Ui.card(this, "Graphics", Ui.dim(this, "DXVK settings apply the next time a game starts."), hud, limitText, limit,
                Ui.toggle(this, "Show GPU clock (MHz) instead of load (%)", p.gpuClock(), (bt, on) -> p.sp.edit().putBoolean("gpu_clock", on).apply()),
                maxText, maxSlider,
                Ui.toggle(this, "Estimate GPU load when it cannot be read", p.gpuEstimate(), (bt, on) -> p.sp.edit().putBoolean("gpu_estimate", on).apply()),
                Ui.dim(this, "Android blocks reading the GPU on most phones. When that happens the GPU figure is only arithmetic, not a measurement: "
                        + "frames per second divided by the screen refresh rate, scaled by the display scale. The clock estimate then assumes it rises linearly from 30% of the top clock to the top clock. It is shown as \"~N% est.\" or \"~N MHz est.\". "
                        + "If the real load can be read, it is used instead and this switch does nothing."),
                Ui.toggle(this, "DXVK log (info level)", p.dxvkLog(), (bt, on) -> p.sp.edit().putBoolean("dxvk_log", on).apply())));

        // Audio
        content.addView(Ui.card(this, "Audio",
                Ui.dim(this, "Turn the audio log on, start a game for a few seconds, then copy the log from the main screen. "
                        + "\"Test tone\" plays a beep from the app itself, outside Wine: if you hear it, the phone's sound works and the problem is inside Wine."),
                Ui.toggle(this, "Audio driver log (+aaudio)", p.audioTrace(), (bt, on) -> p.sp.edit().putBoolean("audio_trace", on).apply()),
                Ui.row(this, Ui.button(this, Ui.TONAL, "Test tone", v -> testTone()))));

        debug = Ui.field(this, "WINEDEBUG", p.debug(), false);
        env = Ui.field(this, "Extra environment, one KEY=VALUE per line", p.env(), true);
        trace = toggle("Driver trace (verbose)", p.trace());
        fps = toggle("FPS counter", p.fps());
        bubble = toggle("Menu handle on the left edge (swiping in from the edge always works)", p.bubble());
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
        int fitSel = 1;
        for (int i = 0; i < 3; i++) if (fit.getCheckedButtonId() == fitIds[i]) fitSel = i;
        new Prefs(this).sp.edit()
                .putInt("fit", fitSel)
                .putString("program", Ui.value(program).trim())
                .putString("args", Ui.value(args).trim())
                .putString("debug", Ui.value(debug).trim())
                .putString("scale", Ui.value(scale).trim())
                .putString("orientation", ORIENTATIONS[sel])
                .putString("env", Ui.value(env))
                .putBoolean("trace", trace.isChecked())
                .putBoolean("fps", fps.isChecked())
                .putBoolean("bubble", bubble.isChecked())
                .apply();
    }

    private void testTone() {
        new Thread(() -> {
            try {
                int rate = 48000, n = rate / 2;
                short[] pcm = new short[n * 2];
                for (int i = 0; i < n; i++) {
                    short v = (short) (Math.sin(2 * Math.PI * 440 * i / rate) * 12000);
                    pcm[i * 2] = v; pcm[i * 2 + 1] = v;
                }
                android.media.AudioTrack t = new android.media.AudioTrack(android.media.AudioManager.STREAM_MUSIC, rate,
                        android.media.AudioFormat.CHANNEL_OUT_STEREO, android.media.AudioFormat.ENCODING_PCM_16BIT,
                        pcm.length * 2, android.media.AudioTrack.MODE_STATIC);
                t.write(pcm, 0, pcm.length);
                t.play();
                Thread.sleep(700);
                t.release();
            } catch (Throwable e) { runOnUiThread(() -> toast("Tone failed: " + e)); }
        }).start();
        toast("Playing a 440 Hz tone");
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
