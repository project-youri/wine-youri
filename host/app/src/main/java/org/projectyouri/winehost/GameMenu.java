package org.projectyouri.winehost;

import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.materialswitch.MaterialSwitch;

/**
 * The menu over the Wine screen: swipe in from the left edge (or tap the small handle, or press Back) and pick a
 * section on the rail: Screen, Input, Debug or Exit. Touches on the menu never reach Wine.
 */
final class GameMenu {
    private static final int CARD = 0xf2111318, RAIL = 0xff0b0c10, ROW = 0xff1c1f26, SELECTED = 0xff2d313b,
            TEXT = 0xffffffff, DIM = 0xffa0a4ae, RED = 0xffc42b1c;
    private static final String[] NAMES = {"Screen", "Input", "Debug", "Exit"};

    private final WineActivity a;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final FrameLayout root;     // scrim + card, hidden until opened
    private final LinearLayout card;
    private final FrameLayout content;
    private final TextView[] tabs = new TextView[NAMES.length];
    private int cardWidth;
    private long lastFrames, lastTime;
    private TextView hz;
    private int page;
    private boolean open;
    private TextView logText, frames, size;
    private ScrollView logScroll;

    // edge swipe on the Wine surface
    private boolean edge, swallow;
    private float startX;

    GameMenu(WineActivity activity, FrameLayout screen, boolean showHandle) {
        a = activity;
        root = new FrameLayout(a);
        root.setBackgroundColor(0x66000000);
        root.setClickable(true);
        root.setOnClickListener(v -> close());
        root.setVisibility(View.GONE);

        card = new LinearLayout(a);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setClickable(true);
        card.setBackground(round(CARD, 24));
        card.setClipToOutline(true);
        card.setElevation(Ui.dp(a, 12));
        card.addView(rail(), new LinearLayout.LayoutParams(Ui.dp(a, 84), -1));
        content = new FrameLayout(a);
        content.setPadding(Ui.dp(a, 16), Ui.dp(a, 12), Ui.dp(a, 16), Ui.dp(a, 12));
        card.addView(content, new LinearLayout.LayoutParams(0, -1, 1));
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(Ui.dp(a, 360), -1, Gravity.LEFT);
        clp.setMargins(Ui.dp(a, 8), Ui.dp(a, 8), 0, Ui.dp(a, 8));
        root.addView(card, clp);
        screen.addView(root, new FrameLayout.LayoutParams(-1, -1));

        if (showHandle) screen.addView(handle(), new FrameLayout.LayoutParams(Ui.dp(a, 14), Ui.dp(a, 80), Gravity.LEFT | Gravity.CENTER_VERTICAL));
        select(0);
    }

    boolean isOpen() { return open; }

    void toggle() { if (open) close(); else open(); }

    void open() {
        if (open) return;
        open = true;
        // measured now, not when the Activity was created: it may still have been portrait then
        cardWidth = Math.min(Ui.dp(a, 420), Math.round(a.getResources().getDisplayMetrics().widthPixels * 0.5f));
        card.getLayoutParams().width = cardWidth;
        lastFrames = lastTime = 0;
        select(page);
        root.setVisibility(View.VISIBLE);
        card.setTranslationX(-cardWidth);
        card.animate().translationX(0).setDuration(180).start();
        root.setAlpha(0f);
        root.animate().alpha(1f).setDuration(180).start();
        ui.post(refresh);
    }

    void close() {
        if (!open) return;
        open = false;
        ui.removeCallbacks(refresh);
        card.animate().translationX(-cardWidth).setDuration(150).withEndAction(() -> root.setVisibility(View.GONE)).start();
        root.animate().alpha(0f).setDuration(150).start();
    }

    /**
     * Called first for every touch on the Wine surface. A swipe that starts at the left edge opens the menu and is
     * kept away from Wine, including everything up to its finger-up.
     */
    boolean edgeSwipe(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                swallow = false;
                edge = e.getX() < Ui.dp(a, 24);
                startX = e.getX();
                return edge;
            case MotionEvent.ACTION_MOVE:
                if (edge && e.getX() - startX > Ui.dp(a, 36)) { edge = false; swallow = true; open(); }
                return edge || swallow;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                boolean was = edge || swallow;
                edge = swallow = false;
                return was;
            default:
                return edge || swallow;
        }
    }

    // ---- building blocks

    private GradientDrawable round(int color, int dp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(Ui.dp(a, dp));
        return g;
    }

    /** Small tab on the left edge: tap or drag it to open the menu. */
    private View handle() {
        View h = new View(a);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x66ffffff);
        g.setCornerRadii(new float[] {0, 0, Ui.dp(a, 7), Ui.dp(a, 7), Ui.dp(a, 7), Ui.dp(a, 7), 0, 0});
        h.setBackground(g);
        h.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) startX = e.getRawX();
            else if (e.getActionMasked() == MotionEvent.ACTION_UP || (e.getActionMasked() == MotionEvent.ACTION_MOVE && e.getRawX() - startX > Ui.dp(a, 24)))
                open();
            return true;
        });
        return h;
    }

    private View rail() {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setBackgroundColor(RAIL);
        r.setGravity(Gravity.CENTER_HORIZONTAL);
        r.setPadding(0, Ui.dp(a, 12), 0, Ui.dp(a, 12));
        for (int i = 0; i < NAMES.length; i++) {
            final int n = i;
            if (i == NAMES.length - 1) r.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1));
            TextView t = new TextView(a);
            t.setText(NAMES[i]);
            t.setTextSize(12);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setGravity(Gravity.CENTER);
            t.setOnClickListener(v -> select(n));
            tabs[i] = t;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(a, 68), Ui.dp(a, 56));
            lp.setMargins(0, Ui.dp(a, 4), 0, Ui.dp(a, 4));
            r.addView(t, lp);
        }
        return r;
    }

    private void select(int n) {
        page = n;
        for (int i = 0; i < tabs.length; i++) {
            boolean exit = i == tabs.length - 1;
            tabs[i].setTextColor(exit ? 0xffff7a6e : TEXT);
            tabs[i].setBackground(i == n ? round(exit ? 0x55c42b1c : SELECTED, 16) : null);
        }
        content.removeAllViews();
        logText = null;
        View v = n == 0 ? screenPage() : n == 1 ? inputPage() : n == 2 ? debugPage() : exitPage();
        content.addView(v, new FrameLayout.LayoutParams(-1, -1));
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private TextView title(String s) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextColor(TEXT);
        t.setTextSize(24);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(Ui.dp(a, 4), 0, 0, Ui.dp(a, 12));
        return t;
    }

    private TextView note(String s) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextColor(DIM);
        t.setTextSize(13);
        t.setPadding(Ui.dp(a, 4), Ui.dp(a, 4), Ui.dp(a, 4), Ui.dp(a, 8));
        return t;
    }

    private View switchRow(String label, boolean on, java.util.function.Consumer<Boolean> change) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(round(ROW, 16));
        row.setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 12), Ui.dp(a, 10));
        TextView t = new TextView(a);
        t.setText(label);
        t.setTextColor(TEXT);
        t.setTextSize(15);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        MaterialSwitch s = new MaterialSwitch(a);
        s.setChecked(on);
        s.setOnCheckedChangeListener((b, c) -> change.accept(c));
        row.addView(s);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, Ui.dp(a, 4), 0, Ui.dp(a, 4));
        row.setLayoutParams(lp);
        return row;
    }

    private View infoRow(String label, TextView value) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(a, 16), Ui.dp(a, 6), Ui.dp(a, 16), Ui.dp(a, 6));
        TextView t = new TextView(a);
        t.setText(label);
        t.setTextColor(DIM);
        t.setTextSize(14);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        value.setSingleLine(true);
        value.setPadding(Ui.dp(a, 8), 0, 0, 0);
        value.setTextColor(TEXT);
        value.setTextSize(14);
        row.addView(value);
        return row;
    }

    private View button(int style, String text, Runnable r) {
        View b = Ui.button(a, style, text, v -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, Ui.dp(a, 4), 0, Ui.dp(a, 4));
        b.setLayoutParams(lp);
        return b;
    }

    private View scroll(View inner) {
        ScrollView s = new ScrollView(a);
        s.addView(inner);
        return s;
    }

    // ---- pages

    private View screenPage() {
        LinearLayout l = column();
        l.addView(title("Screen"));
        size = new TextView(a);
        frames = new TextView(a);
        hz = new TextView(a);
        hz.setText(String.format(java.util.Locale.US, "%.0f Hz", a.getWindowManager().getDefaultDisplay().getRefreshRate()));
        LinearLayout info = column();
        info.setBackground(round(ROW, 16));
        info.addView(infoRow("Wine display", size));
        info.addView(infoRow("Frames drawn per second", frames));
        info.addView(infoRow("Screen refresh rate (maximum)", hz));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, Ui.dp(a, 4), 0, Ui.dp(a, 4));
        l.addView(info, lp);
        l.addView(switchRow("FPS counter", a.fpsShown(), a::showFps));
        l.addView(note("The display scale is set in Settings (it applies when Wine starts)."));
        refreshInfo();
        return scroll(l);
    }

    private View inputPage() {
        LinearLayout l = column();
        l.addView(title("Input"));
        l.addView(switchRow("Keyboard opens when a text field is tapped", a.autoKeyboard(), a::setAutoKeyboard));
        l.addView(button(Ui.OUTLINED, "Show / hide keyboard", () -> { close(); a.toggleKeyboard(); }));
        l.addView(note("Touch is sent to Wine as it is: tap to click, drag to move or select."));
        return scroll(l);
    }

    private View debugPage() {
        LinearLayout l = column();
        l.addView(title("Debug"));
        l.addView(Ui.row(a, Ui.button(a, Ui.TONAL, "Copy", v -> a.copyLog()),
                Ui.button(a, Ui.TONAL, "Clear", v -> { Logs.clear(a); if (logText != null) logText.setText(""); })));
        TextView st = note(Dev.status(a));
        l.addView(st);
        logText = new TextView(a);
        logText.setTextColor(0xffdddddd);
        logText.setTextSize(10);
        logText.setTypeface(Typeface.MONOSPACE);
        logText.setPadding(Ui.dp(a, 10), Ui.dp(a, 8), Ui.dp(a, 10), Ui.dp(a, 8));
        logScroll = new ScrollView(a);
        logScroll.setBackground(round(0xff08090c, 12));
        logScroll.addView(logText);
        l.addView(logScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        return l;
    }

    private View exitPage() {
        LinearLayout l = column();
        l.addView(title("Exit"));
        l.addView(note("Stops Wine and closes this screen. Unsaved work in Windows programs is lost."));
        View stop = button(Ui.FILLED, "Stop Wine and exit", a::exitWine);
        ((com.google.android.material.button.MaterialButton) stop).setBackgroundTintList(android.content.res.ColorStateList.valueOf(RED));
        l.addView(stop);
        l.addView(button(Ui.OUTLINED, "Cancel", () -> select(0)));
        return l;
    }

    // ---- live values while the menu is open

    private void refreshInfo() {
        if (size != null) {
            long d = Native.displaySize();
            size.setText(d == 0 ? "-" : (d >> 32) + " x " + (d & 0xffffffffL));
        }
        if (frames != null) {
            // a rate, like the FPS counter: frames Wine drew since the last tick (an idle window draws almost none)
            long f = Native.frames(), now = android.os.SystemClock.elapsedRealtime();
            frames.setText(lastTime == 0 || now <= lastTime ? "-" : String.format(java.util.Locale.US, "%.0f", (f - lastFrames) * 1000f / (now - lastTime)));
            lastFrames = f;
            lastTime = now;
        }
    }

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (!open) return;
            refreshInfo();
            if (logText != null) {
                String now = Logs.wine(a);
                if (!now.contentEquals(logText.getText())) {
                    logText.setText(now);
                    logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
                }
            }
            ui.postDelayed(this, 1000);
        }
    };
}
