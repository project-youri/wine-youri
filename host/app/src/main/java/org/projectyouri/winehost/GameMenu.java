package org.projectyouri.winehost;

import android.content.res.ColorStateList;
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
import com.google.android.material.color.MaterialColors;
import com.google.android.material.materialswitch.MaterialSwitch;

final class GameMenu {
    private static final String[] NAMES = {"Screen", "Input", "Debug", "Exit"};

    private final WineActivity a;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final FrameLayout root;
    private final LinearLayout card;
    private final FrameLayout content;
    private final TextView[] tabs = new TextView[NAMES.length];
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
        card.setBackground(createRoundDrawable(MaterialColors.getColor(a, com.google.android.material.R.attr.colorSurfaceContainer, Color.DKGRAY), 24));
        card.setClipToOutline(true);
        card.setElevation(Ui.dp(a, 16));

        // Navigation Rail (بدون أيقونات)
        card.addView(createRail(), new LinearLayout.LayoutParams(Ui.dp(a, 90), -1));

        // Content Area
        content = new FrameLayout(a);
        content.setPadding(Ui.dp(a, 20), Ui.dp(a, 20), Ui.dp(a, 20), Ui.dp(a, 20));
        card.addView(content, new LinearLayout.LayoutParams(0, -1, 1));

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(Ui.dp(a, 400), -1, Gravity.LEFT);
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
        cardWidth = Math.min(Ui.dp(a, 420), Math.round(a.getResources().getDisplayMetrics().widthPixels * 0.6f));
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
        rail.setBackgroundColor(MaterialColors.getColor(a, com.google.android.material.R.attr.colorSurface, Color.BLACK));
        rail.setGravity(Gravity.CENTER_HORIZONTAL);
        rail.setPadding(0, Ui.dp(a, 16), 0, Ui.dp(a, 16));

        for (int i = 0; i < NAMES.length; i++) {
            final int index = i;
            TextView tab = new TextView(a);
            tab.setText(NAMES[i]);
            tab.setTextSize(13);
            tab.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            tab.setGravity(Gravity.CENTER);
            
            tab.setOnClickListener(v -> select(index));
            tabs[i] = tab;

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(a, 72), Ui.dp(a, 44));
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
        
        int activeBg = MaterialColors.getColor(a, com.google.android.material.R.attr.colorSecondaryContainer, Color.DKGRAY);
        int activeText = MaterialColors.getColor(a, com.google.android.material.R.attr.colorOnSecondaryContainer, Color.WHITE);
        int inactiveText = MaterialColors.getColor(a, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY);
        int errorText = MaterialColors.getColor(a, com.google.android.material.R.attr.colorError, Color.RED);

        for (int i = 0; i < tabs.length; i++) {
            boolean isSelected = (i == n);
            boolean isExit = (i == tabs.length - 1);
            
            TextView tab = tabs[i];

            if (isSelected) {
                tab.setBackground(createRoundDrawable(activeBg, 16));
                tab.setTextColor(isExit ? errorText : activeText);
            } else {
                tab.setBackground(null);
                tab.setTextColor(isExit ? errorText : inactiveText);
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
        t.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(0, 0, 0, Ui.dp(a, 16));
        return t;
    }

    private TextView note(String s) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
        t.setTextColor(MaterialColors.getColor(a, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY));
        t.setPadding(Ui.dp(a, 4), Ui.dp(a, 4), Ui.dp(a, 4), Ui.dp(a, 12));
        t.setLineSpacing(0, 1.2f);
        return t;
    }

    private View switchRow(String label, boolean on, java.util.function.Consumer<Boolean> change) {
        MaterialCardView card = new MaterialCardView(a, null, com.google.android.material.R.attr.materialCardViewFilledStyle);
        card.setCardBackgroundColor(MaterialColors.getColor(a, com.google.android.material.R.attr.colorSurfaceVariant, Color.GRAY));
        card.setRadius(Ui.dp(a, 16));

        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(a, 16), Ui.dp(a, 12), Ui.dp(a, 16), Ui.dp(a, 12));
        
        TextView t = new TextView(a);
        t.setText(label);
        t.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        
        MaterialSwitch s = new MaterialSwitch(a);
        s.setChecked(on);
        s.setOnCheckedChangeListener((b, c) -> change.accept(c));
        row.addView(s);
        
        card.addView(row);
        
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, Ui.dp(a, 8), 0, Ui.dp(a, 8));
        card.setLayoutParams(lp);
        return card;
    }

    private View infoRow(String label, TextView value) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(a, 16), Ui.dp(a, 12), Ui.dp(a, 16), Ui.dp(a, 12));
        
        TextView t = new TextView(a);
        t.setText(label);
        t.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
        t.setTextColor(MaterialColors.getColor(a, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY));
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        
        value.setSingleLine(true);
        value.setTextColor(MaterialColors.getColor(a, com.google.android.material.R.attr.colorOnSurface, Color.WHITE));
        row.addView(value);
        return row;
    }

    private View button(int style, String text, Runnable r) {
        MaterialButton b = (MaterialButton) Ui.button(a, style, text, v -> r.run());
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

    private View screenPage() {
        LinearLayout l = column();
        l.addView(title("Screen"));
        
        size = new TextView(a);
        frames = new TextView(a);
        TextView hz = new TextView(a);
        hz.setText(String.format(java.util.Locale.US, "%.0f Hz", a.getWindowManager().getDefaultDisplay().getRefreshRate()));
        
        MaterialCardView infoCard = new MaterialCardView(a, null, com.google.android.material.R.attr.materialCardViewFilledStyle);
        infoCard.setCardBackgroundColor(MaterialColors.getColor(a, com.google.android.material.R.attr.colorSurfaceVariant, Color.GRAY));
        infoCard.setRadius(Ui.dp(a, 16));
        
        LinearLayout info = column();
        info.addView(infoRow("Wine display", size));
        info.addView(infoRow("FPS (drawn)", frames));
        info.addView(infoRow("Max Refresh Rate", hz));
        infoCard.addView(info);
        
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, Ui.dp(a, 8), 0, Ui.dp(a, 16));
        l.addView(infoCard, lp);
        
        // تم التعديل هنا ليتحكم في الـ HUD الجديد (FPS & RAM)
        l.addView(switchRow("Show HUD (FPS & RAM)", a.hudShown(), a::showHud));
        
        l.addView(note("You can drag the HUD anywhere on the screen. Double-tap the HUD to change its orientation (Horizontal/Vertical)."));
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
        logText.setTextColor(MaterialColors.getColor(a, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY));
        logText.setTextSize(10);
        logText.setTypeface(Typeface.MONOSPACE);
        logText.setPadding(Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12));
        
        logScroll = new ScrollView(a);
        logScroll.setBackground(createRoundDrawable(MaterialColors.getColor(a, com.google.android.material.R.attr.colorSurfaceVariant, Color.DKGRAY), 12));
        logScroll.addView(logText);
        l.addView(logScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        return l;
    }

    private View exitPage() {
        LinearLayout l = column();
        l.addView(title("Exit"));
        l.addView(note("Stops Wine and closes this screen. Unsaved work in Windows programs is lost."));
        
        MaterialButton stop = (MaterialButton) button(Ui.FILLED, "Stop Wine and exit", a::exitWine);
        stop.setBackgroundTintList(ColorStateList.valueOf(MaterialColors.getColor(a, com.google.android.material.R.attr.colorErrorContainer, Color.RED)));
        stop.setTextColor(MaterialColors.getColor(a, com.google.android.material.R.attr.colorOnErrorContainer, Color.BLACK));
        l.addView(stop);
        
        l.addView(button(Ui.OUTLINED, "Cancel", () -> select(0)));
        return l;
    }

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
