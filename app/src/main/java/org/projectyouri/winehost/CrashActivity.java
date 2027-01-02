package org.projectyouri.winehost;

import android.widget.ImageView;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.Toast;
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

    private static final String ISSUES = "https://github.com/project-youri/wine-youri/issues/new";

    private String reason, log;

    /* three columns in the look of the in-game Logs panel: what happened, the log with what to do with it, Back */
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        reason = getIntent().getStringExtra("reason");
        if (reason == null) reason = "";

        LinearLayout page = new LinearLayout(this);
        page.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        page.setBackgroundColor(0xff07080c);
        page.setPadding(dp(14), dp(14), dp(14), dp(14));

        LinearLayout who = card();
        ImageView sad = new ImageView(this);
        sad.setImageResource(com.winlator.cmod.R.drawable.youri_crash);
        LinearLayout.LayoutParams face = new LinearLayout.LayoutParams(dp(104), dp(104));
        face.gravity = Gravity.CENTER_HORIZONTAL;
        who.addView(sad, face);
        TextView title = text("Crashed", 22, 0xffffffff);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        who.addView(title);
        TextView what = text(reason, 12, 0xffa9abb4);
        what.setTypeface(Typeface.MONOSPACE);
        who.addView(boxed(scroll(what)), below(0, 1));
        page.addView(who, new LinearLayout.LayoutParams(dp(220), -1));

        LinearLayout middle = card();
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = text("Log", 18, 0xffffffff);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(button("Copy log", v -> withLog(() -> Logs.copy(this, log))));
        head.addView(button("Report", v -> withLog(this::report)));
        middle.addView(head);
        TextView lines = text("Reading the log\u2026", 11, 0xffd5d6dc);
        lines.setTypeface(Typeface.MONOSPACE);
        ScrollView scroller = scroll(lines);
        middle.addView(boxed(scroller), below(0, 1));
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(0, -1, 1);
        wide.leftMargin = dp(12);
        page.addView(middle, wide);

        TextView back = button("Back", v -> finish());
        LinearLayout.LayoutParams side = new LinearLayout.LayoutParams(-2, -1);
        side.leftMargin = dp(12);
        page.addView(back, side);
        setContentView(page);

        new Thread(() -> {
            String all = Logs.all(this);
            runOnUiThread(() -> {
                log = all;
                lines.setText(all);
                // open where it says how things ended; the start of wine.log is the same on every run
                int at = all.indexOf("---- how it ended ----");
                if (at >= 0) lines.post(() -> {
                    if (lines.getLayout() != null)
                        scroller.scrollTo(0, lines.getLayout().getLineTop(lines.getLayout().getLineForOffset(at)));
                });
            });
        }).start();
    }

    private void withLog(Runnable action) {
        if (log == null) Toast.makeText(this, "Still reading the log", Toast.LENGTH_SHORT).show();
        else action.run();
    }

    /** A new issue on the project's page: the log is too long for the address, so it goes by the clipboard. */
    private void report() {
        Logs.copy(this, log);
        int end = reason.indexOf('\n');
        String first = end < 0 ? reason : reason.substring(0, end);
        String about = Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE;
        try { about += ", app " + getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (PackageManager.NameNotFoundException ignored) { }
        Uri page = Uri.parse(ISSUES).buildUpon()
                .appendQueryParameter("title", "Crash: " + (first.length() > 80 ? first.substring(0, 80) : first))
                .appendQueryParameter("body", about + "\n\nPaste the copied log here:\n")
                .build();
        try { startActivity(new Intent(Intent.ACTION_VIEW, page)); }
        catch (ActivityNotFoundException e) { Toast.makeText(this, "No browser to open", Toast.LENGTH_SHORT).show(); }
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.setBackground(box(0xff0f1015, 0xff2b2d35, 18));
        return card;
    }

    private ScrollView scroll(TextView t) {
        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        s.addView(t);
        return s;
    }

    private View boxed(View inside) {
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(12), dp(10), dp(12), dp(10));
        f.setBackground(box(0xff1c1d23, 0, 14));
        f.addView(inside, new FrameLayout.LayoutParams(-1, -1));
        return f;
    }

    private LinearLayout.LayoutParams below(int height, int weight) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, height, weight);
        p.topMargin = dp(10);
        return p;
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
