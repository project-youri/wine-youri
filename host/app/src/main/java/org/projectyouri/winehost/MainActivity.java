package org.projectyouri.winehost;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;

public class MainActivity extends Activity {
    private TextView log;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(32, 48, 32, 32);
        Button install = new Button(this); install.setText("1. Download / update Winedroid");
        Button run = new Button(this); run.setText("2. Run notepad");
        Button runWinemine = new Button(this); runWinemine.setText("   Run winemine");
        log = new TextView(this);
        l.addView(install); l.addView(run); l.addView(runWinemine);
        ScrollView sv = new ScrollView(this); sv.addView(log); l.addView(sv);
        setContentView(l);
        say("ABI: " + Installer.abi() + "\nFiles: " + getFilesDir());

        install.setOnClickListener(v -> new Thread(() -> {
            try {
                say("downloading (hundreds of MB, be patient)...");
                Installer.install(getFilesDir(), null);
                say("installed.");
            } catch (Throwable t) { say("install failed: " + t); }
        }).start());
        run.setOnClickListener(v -> launch("notepad"));
        runWinemine.setOnClickListener(v -> launch("winemine"));
    }

    private void launch(String exe) {
        File root = new File(getFilesDir(), "winedroid-" + Installer.abi());
        if (!root.exists()) { say("install first"); return; }
        startActivity(new Intent(this, WineActivity.class).putExtra("exe", exe));
    }

    private void say(String s) { runOnUiThread(() -> log.append(s + "\n")); }
}
