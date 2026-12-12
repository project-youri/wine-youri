package org.projectyouri.winehost;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ArrayAdapter;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

/** Launcher and developer settings. Saved when the screen is left. */
public class SettingsActivity extends Activity {
    private EditText program, args, debug, env, scale;
    private Spinner orientation;
    private static final String[] ORIENTATIONS = {"landscape", "portrait", "auto"};
    private CheckBox fps, bubble, trace;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Prefs p = new Prefs(this);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        l.setPadding(pad, pad, pad, pad);

        l.addView(header("Custom program (the Custom button on the main screen)"));
        program = field(l, "Program: name (notepad), Windows path (C:\\game\\game.exe) or Unix path", p.program(), false);
        args = field(l, "Arguments (use \"double quotes\" around spaces)", p.args(), false);

        l.addView(header("Display"));
        scale = field(l, "Display scale, 25 to 100 (percent of the real screen: lower is faster and makes the Windows UI bigger)", String.valueOf(p.scale()), false);
        scale.setInputType(InputType.TYPE_CLASS_NUMBER);
        TextView ol = new TextView(this);
        ol.setText("Orientation");
        ol.setTextSize(12);
        orientation = new Spinner(this);
        orientation.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, ORIENTATIONS));
        orientation.setSelection(Math.max(0, java.util.Arrays.asList(ORIENTATIONS).indexOf(p.orientation())));
        l.addView(ol);
        l.addView(orientation);

        l.addView(header("Developer"));
        debug = field(l, "WINEDEBUG", p.debug(), false);
        env = field(l, "Extra environment, one KEY=VALUE per line (overrides everything)", p.env(), true);
        trace = check(l, "Driver trace (verbose, slows the log down)", p.trace());
        fps = check(l, "FPS counter (software and OpenGL frames; Vulkan is not counted yet)", p.fps());
        bubble = check(l, "Log bubble over the Wine screen", p.bubble());

        l.addView(header("Tools"));
        l.addView(button("Stop Wine", v -> { Dev.stopWine(this); toast("Wine stopped"); }));
        l.addView(button("Share log", v -> share()));
        l.addView(button("Reset prefix (deletes files/prefix)", v -> confirmReset()));

        l.addView(header("Device"));
        TextView info = new TextView(this);
        info.setTextIsSelectable(true);
        info.setText(Dev.device(this) + "\n" + Dev.status(this));
        l.addView(info);

        ScrollView sv = new ScrollView(this);
        sv.addView(l);
        setContentView(sv);
    }

    @Override protected void onPause() {
        super.onPause();
        new Prefs(this).sp.edit()
                .putString("program", program.getText().toString().trim())
                .putString("args", args.getText().toString().trim())
                .putString("debug", debug.getText().toString().trim())
                .putString("scale", scale.getText().toString().trim())
                .putString("orientation", ORIENTATIONS[orientation.getSelectedItemPosition()])
                .putString("env", env.getText().toString())
                .putBoolean("trace", trace.isChecked())
                .putBoolean("fps", fps.isChecked())
                .putBoolean("bubble", bubble.isChecked())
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
        new AlertDialog.Builder(this).setTitle("Reset prefix?")
                .setMessage("Deletes the Wine prefix (registry, installed programs, the saved display size). Winedroid itself stays.")
                .setPositiveButton("Delete", (d, w) -> {
                    Dev.stopWine(this);
                    Dev.deleteTree(new File(getFilesDir(), "prefix"));
                    toast("Prefix deleted");
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private TextView header(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(16);
        t.setPadding(0, 32, 0, 8);
        return t;
    }

    private EditText field(LinearLayout parent, String hint, String value, boolean multiline) {
        TextView label = new TextView(this);
        label.setText(hint);
        label.setTextSize(12);
        EditText e = new EditText(this);
        e.setText(value);
        e.setSingleLine(!multiline);
        e.setHorizontallyScrolling(!multiline);
        if (multiline) { e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE); e.setMinLines(3); }
        parent.addView(label);
        parent.addView(e);
        return e;
    }

    private CheckBox check(LinearLayout parent, String text, boolean on) {
        CheckBox c = new CheckBox(this);
        c.setText(text);
        c.setChecked(on);
        parent.addView(c);
        return c;
    }

    private Button button(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(l);
        return b;
    }
}
