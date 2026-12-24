package org.projectyouri.winehost;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shown when a Windows program or the Wine process crashed: says so and copies the log. */
public final class CrashActivity extends Activity {
    public static void show(Context c, String reason) {
        c.startActivity(new Intent(c, CrashActivity.class).putExtra("reason", reason)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        l.setBackgroundColor(0xff101014);
        int pad = (int) (24 * dp);
        l.setPadding(pad, pad, pad, pad);
        l.addView(text("Crashed", 24, 0xffffffff, (int) (8 * dp)));
        String reason = getIntent().getStringExtra("reason");
        l.addView(text(reason == null ? "" : reason, 14, 0xffb0b0b8, (int) (20 * dp)));
        l.addView(Ui.button(this, Ui.TONAL, "Copy log", v -> new Thread(() -> {
            String all = Logs.all(this);
            runOnUiThread(() -> Logs.copy(this, all));
        }).start()), new LinearLayout.LayoutParams(-2, -2));
        l.addView(Ui.button(this, Ui.TONAL, "Close", v -> finish()), new LinearLayout.LayoutParams(-2, -2));
        setContentView(l);
    }

    private TextView text(String s, int sp, int color, int bottom) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 0, 0, bottom);
        return t;
    }
}
