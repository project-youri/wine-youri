package org.projectyouri.winehost;

import android.widget.ImageView;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shown when a Windows program or the Wine process crashed: says so and copies the log. */
public final class CrashActivity extends Activity {
    public static void show(Context c, String reason) {
        c.startActivity(new Intent(c, CrashActivity.class).putExtra("reason", reason)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
    }

    /* the look of the in-game Logs panel: title and outlined buttons in a row, the text in a box below */
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout page = new LinearLayout(this);
        page.setGravity(Gravity.CENTER);
        page.setBackgroundColor(0xff07080c);
        page.setPadding(dp(16), dp(16), dp(16), dp(16));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(18), dp(18), dp(18));
        card.setBackground(box(0xff0f1015, 0xff2b2d35, 18));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("Crashed", 22, 0xffffffff);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(button("Copy log", v -> new Thread(() -> {
            String all = Logs.all(this);
            runOnUiThread(() -> Logs.copy(this, all));
        }).start()));
        head.addView(button("Close", v -> finish()));
        card.addView(head);

        ImageView sad = new ImageView(this);
        sad.setImageResource(com.winlator.cmod.R.drawable.youri_crash);
        LinearLayout.LayoutParams face = new LinearLayout.LayoutParams(dp(96), dp(96));
        face.gravity = Gravity.CENTER_HORIZONTAL;
        face.topMargin = dp(12);
        card.addView(sad, face);

        String reason = getIntent().getStringExtra("reason");
        TextView what = text(reason == null ? "" : reason, 13, 0xffa9abb4);
        what.setTypeface(Typeface.MONOSPACE);
        what.setPadding(dp(14), dp(12), dp(14), dp(12));
        what.setBackground(box(0xff1c1d23, 0, 14));
        LinearLayout.LayoutParams below = new LinearLayout.LayoutParams(-1, -2);
        below.topMargin = dp(14);
        card.addView(what, below);

        page.addView(card, new LinearLayout.LayoutParams(Math.min(dp(480), getResources().getDisplayMetrics().widthPixels - dp(32)), -2));
        setContentView(page);
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private GradientDrawable box(int fill, int line, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radius));
        if (line != 0) d.setStroke(dp(1), line);
        return d;
    }

    private TextView button(String label, View.OnClickListener action) {
        TextView t = text(label, 15, 0xffffffff);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(18), dp(11), dp(18), dp(11));
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff), box(0, 0xff3c3e47, 12), box(0xffffffff, 0, 12)));
        t.setOnClickListener(action);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.leftMargin = dp(8);
        t.setLayoutParams(p);
        return t;
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }
}
