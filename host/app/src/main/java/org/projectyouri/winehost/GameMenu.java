package org.projectyouri.winehost;

import android.graphics.Color;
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

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.materialswitch.MaterialSwitch;

/**
 * A Material 3 redesigned overlay menu for Wine.
 */
final class GameMenu {
    // Material You Dark Palette
    private static final int CARD_BG = 0xFF282A31;
    private static final int RAIL_BG = 0xFF1E1E24;
    private static final int SURFACE_LIGHT = 0xFF353740;
    private static final int TEXT_PRIMARY = 0xFFE2E2E9;
    private static final int TEXT_SECONDARY = 0xFFA0A4AE;
    private static final int ACCENT_BLUE = 0xFFA8C7FA;
    private static final int RED = 0xFFFFB4AB;
    
    private static final String[] NAMES = {"Screen", "Input", "Debug", "Exit"};
    private static final int[] ICONS = {
            android.R.drawable.ic_menu_view,      // Screen
            android.R.drawable.ic_menu_edit,      // Input
            android.R.drawable.ic_menu_manage,    // Debug (Tools)
            android.R.drawable.ic_menu_close_clear_cancel // Exit
    };

    private final WineActivity a;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final FrameLayout root;
    private final LinearLayout card;
    private final FrameLayout content;
    private final LinearLayout[] tabs = new LinearLayout[NAMES.length];
    private int cardWidth;
    private long lastFrames, lastTime;
    private int page;
    private boolean open;
    private TextView logText, frames, size;
    private ScrollView logScroll;

    private boolean edge, swallow;
    private float startX;

    GameMenu(WineActivity activity, FrameLayout screen, boolean showHandle) {
        a = activity;
        root = new FrameLayout(a);
        root.setBackgroundColor(0x99000000); // Dim background
        root.setClickable(true);
        root.setOnClickListener(v -> close());
        root.setVisibility(View.GONE);

        // Main Card
        card = new LinearLayout(a);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setClickable(true);
        card.setBackground(createRoundDrawable(CARD_BG, 24));
        card.setClipToOutline(true);
        card.setElevation(Ui.dp(a, 16));

        // Navigation Rail
        card.addView(createRail(), new LinearLayout.LayoutParams(Ui.dp(a, 88), -1));

        // Content Area
        content = new FrameLayout(a);
        content.setPadding(Ui.dp(a, 20), Ui.dp(a, 16), Ui.dp(a, 20), Ui.dp(a, 16));
        card.addView(content, new LinearLayout.LayoutParams(0, -1, 1));

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(Ui.dp(a, 380), -1, Gravity.LEFT);
        clp.setMargins(Ui.dp(a, 12), Ui.dp(a, 12), 0, Ui.dp(a, 12));
        root.addView(card, clp);
        screen.addView(root, new FrameLayout.LayoutParams(-1, -1));

        if (showHandle) {
            screen.addView(handle(), new FrameLayout.LayoutParams(Ui.dp(a, 12), Ui.dp(a, 80), Gravity.LEFT | Gravity.CENTER_VERTICAL));
        }
        select(0);
    }

    boolean isOpen() { return open; }
    void toggle() { if (open) close(); else open(); }

    void open() {
        if (open) return;
        open = true;
        cardWidth = Math.min(Ui.dp(a, 440), Math.round(a.getResources().getDisplayMetrics().widthPixels * 0.6f));
        card.getLayoutParams().width = cardWidth;
        lastFrames = lastTime = 0;
        select(page);
        root.setVisibility(View.VISIBLE);
        card.setTranslationX(-cardWidth);
        card.animate().translationX(0).setDuration(250).start();
        root.setAlpha(0f);
        root.animate().alpha(1f).setDuration(250).start();
        ui.post(refresh);
    }

    void close() {
        if (!open) return;
        open = false;
        ui.removeCallbacks(refresh);
        card.animate().translationX(-cardWidth).setDuration(200).withEndAction(() -> root.setVisibility(View.GONE)).start();
        root.animate().alpha(0f).setDuration(200).start();
    }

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

    // ---- UI Building Blocks

    private GradientDrawable createRoundDrawable(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(Ui.dp(a, radiusDp));
        return g;
    }

    private View handle() {
        View h = new View(a);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x66FFFFFF);
        g.setCornerRadii(new float[] {0, 0, Ui.dp(a, 6), Ui.dp(a, 6), Ui.dp(a, 6), Ui.dp(a, 6), 0, 0});
        h.setBackground(g);
        h.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) startX = e.getRawX();
            else if (e.getActionMasked() == MotionEvent.ACTION_UP || (e.getActionMasked() == MotionEvent.ACTION_MOVE && e.getRawX() - startX > Ui.dp(a, 24)))
                open();
            return true;
        });
        return h;
    }

    private View createRail() {
        LinearLayout rail = new LinearLayout(a);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setBackgroundColor(RAIL_BG);
        rail.setGravity(Gravity.CENTER_HORIZONTAL);
        rail.setPadding(0, Ui.dp(a, 16), 0, Ui.dp(a, 16));

        for (int i = 0; i < NAMES.length; i++) {
            final int index = i;
            LinearLayout tab = new LinearLayout(a);
            tab.setOrientation(LinearLayout.VERTICAL);
            tab.setGravity(Gravity.CENTER);
            
            android.widget.ImageView icon = new android.widget.ImageView(a);
            icon.setImageResource(ICONS[i]);
            icon.setColorFilter(TEXT_SECONDARY); // Default color
            tab.addView(icon, new LinearLayout.LayoutParams(Ui.dp(a, 24), Ui.dp(a, 24)));

            TextView text = new TextView(a);
            text.setText(NAMES[i]);
            text.setTextSize(11);
            text.setTextColor(TEXT_SECONDARY);
            text.setPadding(0, Ui.dp(a, 4), 0, 0);
            tab.addView(text);

            tab.setOnClickListener(v -> select(index));
            tabs[i] = tab;

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(a, 72), Ui.dp(a, 64));
            lp.setMargins(0, Ui.dp(a, 8), 0, Ui.dp(a, 8));
            
            if (i == NAMES.length - 1) {
                LinearLayout.LayoutParams spacer = new LinearLayout.LayoutParams(1, 0, 1);
                rail.addView(new View(a), spacer);
            }
            rail.addView(tab, lp);
        }
        return rail;
    }

    private void select(int n) {
        page = n;
        for (int i = 0; i < tabs.length; i++) {
            boolean isSelected = (i == n);
            int color = (i == tabs.length - 1) ? RED : (isSelected ? ACCENT_BLUE : TEXT_SECONDARY);
            
            LinearLayout tab = tabs[i];
            ((android.widget.ImageView) tab.getChildAt(0)).setColorFilter(color);
            ((TextView) tab.getChildAt(1)).setTextColor(color);

            // Material 3 Pill Indicator
            if (isSelected) {
                tab.setBackground(createRoundDrawable((i == tabs.length - 1) ? 0x33FFB4AB : SURFACE_LIGHT, 16));
            } else {
                tab.setBackground(null);
            }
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
        t.setTextColor(TEXT_PRIMARY);
        t.setTextSize(22);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(Ui.dp(a, 4), 0, 0, Ui.dp(a, 16));
        return t;
    }

    private TextView note(String s) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextColor(TEXT_SECONDARY);
        t.setTextSize(13);
        t.setPadding(Ui.dp(a, 8), Ui.dp(a, 8), Ui.dp(a, 8), Ui.dp(a, 12));
        t.setLineSpacing(0, 1.2f);
        return t;
    }

    // Using a MaterialCardView for rows gives it that elevated look from your screenshots
    private View switchRow(String label, boolean on, java.util.function.Consumer<Boolean> change) {
        MaterialCardView card = new MaterialCardView(a);
        card.setCardBackgroundColor(SURFACE_LIGHT);
        card.setRadius(Ui.dp(a, 16));
        card.setCardElevation(0);
        card.setStrokeWidth(0);

        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(a, 16), Ui.dp(a, 12), Ui.dp(a, 16), Ui.dp(a, 12));
        
        TextView t = new TextView(a);
        t.setText(label);
        t.setTextColor(TEXT_PRIMARY);
        t.setTextSize(15);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        
        MaterialSwitch s = new MaterialSwitch(a);
        s.setChecked(on);
        s.setOnCheckedChangeListener((b, c) -> change.accept(c));
        row.addView(s);
        
        card.addView(row);
        
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, Ui.dp(a, 6), 0, Ui.dp(a, 6));
        card.setLayoutParams(lp);
        return card;
    }

    private View infoRow(String label, TextView value) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 16), Ui.dp(a, 10));
        
        TextView t = new TextView(a);
        t.setText(label);
        t.setTextColor(TEXT_SECONDARY);
        t.setTextSize(14);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        
        value.setSingleLine(true);
        value.setPadding(Ui.dp(a, 8), 0, 0, 0);
        value.setTextColor(TEXT_PRIMARY);
        value.setTextSize(14);
        value.setTypeface(Typeface.MONOSPACE); // Tech look for values
        row.addView(value);
        return row;
    }

    private View button(int style, String text, Runnable r) {
        MaterialButton b = (MaterialButton) Ui.button(a, style, text, v -> r.run());
        b.setCornerRadius(Ui.dp(a, 12));
        b.setPadding(Ui.dp(a, 16), Ui.dp(a, 12), Ui.dp(a, 16), Ui.dp(a, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, Ui.dp(a, 8), 0, Ui.dp(a, 8));
        b.setLayoutParams(lp);
        return b;
    }

    private View scroll(View inner) {
        ScrollView s = new ScrollView(a);
        s.setClipToPadding(false);
        s.addView(inner);
        return s;
    }

    // ---- Pages

    private View screenPage() {
        LinearLayout l = column();
        l.addView(title("Screen"));
        
        size = new TextView(a);
        frames = new TextView(a);
        TextView hz = new TextView(a);
        hz.setText(String.format(java.util.Locale.US, "%.0f Hz", a.getWindowManager().getDefaultDisplay().getRefreshRate()));
        
        MaterialCardView infoCard = new MaterialCardView(a);
        infoCard.setCardBackgroundColor(SURFACE_LIGHT);
        infoCard.setRadius(Ui.dp(a, 16));
        infoCard.setCardElevation(0);
        
        LinearLayout info = column();
        info.addView(infoRow("Wine display", size));
        info.addView(infoRow("FPS (drawn)", frames));
        info.addView(infoRow("Max Refresh Rate", hz));
        infoCard.addView(info);
        
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, Ui.dp(a, 8), 0, Ui.dp(a, 16));
        l.addView(infoCard, lp);
        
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
        
        LinearLayout btnRow = new LinearLayout(a);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        View copyBtn = button(Ui.TONAL, "Copy", () -> a.copyLog());
        View clearBtn = button(Ui.TONAL, "Clear", () -> { Logs.clear(a); if (logText != null) logText.setText(""); });
        
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, -2, 1);
        half.setMargins(0, 0, Ui.dp(a, 8), 0);
        copyBtn.setLayoutParams(half);
        clearBtn.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        btnRow.addView(copyBtn);
        btnRow.addView(clearBtn);
        l.addView(btnRow);

        TextView st = note(Dev.status(a));
        l.addView(st);
        
        logText = new TextView(a);
        logText.setTextColor(0xFFA0A4AE);
        logText.setTextSize(10);
        logText.setTypeface(Typeface.MONOSPACE);
        logText.setPadding(Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12));
        
        logScroll = new ScrollView(a);
        logScroll.setBackground(createRoundDrawable(0xFF1E1E24, 12));
        logScroll.addView(logText);
        l.addView(logScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        return l;
    }

    private View exitPage() {
        LinearLayout l = column();
        l.addView(title("Exit"));
        l.addView(note("Stops Wine and closes this screen. Unsaved work in Windows programs is lost."));
        
        View stop = button(Ui.FILLED, "Stop Wine and exit", a::exitWine);
        ((MaterialButton) stop).setBackgroundTintList(android.content.res.ColorStateList.valueOf(RED));
        ((MaterialButton) stop).setTextColor(Color.BLACK); // Ensure text is readable on red
        l.addView(stop);
        
        l.addView(button(Ui.OUTLINED, "Cancel", () -> select(0)));
        return l;
    }

    // ---- Live values

    private void refreshInfo() {
        if (size != null) {
            long d = Native.displaySize();
            size.setText(d == 0 ? "-" : (d >> 32) + " x " + (d & 0xffffffffL));
        }
        if (frames != null) {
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
