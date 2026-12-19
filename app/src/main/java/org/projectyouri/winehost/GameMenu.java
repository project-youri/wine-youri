package org.projectyouri.winehost;

import com.winlator.cmod.R;
import android.app.ActivityManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;

import java.util.List;
import java.util.Locale;

/**
 * The control panel over the Wine screen. Swipe in from the left edge (or tap the small handle, or press Back).
 * A rail of icons on the left picks the page: Rendering, Screen, Input, HUD, Task Manager, Debug, and Exit at the bottom.
 * Touches on the panel never reach Wine. Every control does something real.
 */
final class GameMenu {
    private static final int BG = 0xff0f1115, RAIL = 0xff0a0b0e, ROW = 0xff1a1d23, SELECTED = 0xff2a2d34, LINE = 0xff23262c,
            TEXT = 0xffffffff, DIM = 0xff9a9ea8, GREEN = 0xff8be0a4, EXIT = 0xffff8a80, OUTLINE = 0xffd3d6dc;
    private static final int[] ICONS = { R.drawable.ic_desktop, R.drawable.ic_gear, R.drawable.ic_mouse, R.drawable.ic_gamepad, R.drawable.ic_speed,
            R.drawable.ic_pulse, R.drawable.ic_code, R.drawable.ic_power };
    private static final int EXIT_PAGE = 7;

    private final WineActivity a;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final FrameLayout root;     // scrim + panel, hidden until opened
    private final LinearLayout panel;
    private final FrameLayout content;
    private final FrameLayout[] tabs = new FrameLayout[ICONS.length];
    private int panelWidth;
    private int page;
    private boolean open;

    // values refreshed once a second while the panel is open
    private TextView logText, frames, size, cpu, gpu, mem, procCount;
    private ScrollView logScroll, procScroll;
    private LinearLayout procList;
    private long lastFrames, lastTime, lastTicks, lastTicksTime;

    // edge swipe on the Wine surface
    private boolean edge, swallow;
    private float startX;

    GameMenu(WineActivity activity, FrameLayout screen, boolean showHandle) {
        a = activity;
        root = new FrameLayout(a);
        root.setBackgroundColor(0x80000000);
        root.setClickable(true);
        root.setOnClickListener(v -> close());
        root.setVisibility(View.GONE);

        panel = new LinearLayout(a);
        panel.setOrientation(LinearLayout.HORIZONTAL);
        panel.setClickable(true);
        GradientDrawable bg = round(BG, 28);
        bg.setStroke(Ui.dp(a, 1), LINE);
        panel.setBackground(bg);
        panel.setClipToOutline(true);
        panel.setElevation(Ui.dp(a, 16));
        panel.addView(rail(), new LinearLayout.LayoutParams(Ui.dp(a, 84), -1));
        View divider = new View(a);
        divider.setBackgroundColor(LINE);
        panel.addView(divider, new LinearLayout.LayoutParams(Ui.dp(a, 1), -1));
        content = new FrameLayout(a);
        content.setPadding(Ui.dp(a, 18), Ui.dp(a, 14), Ui.dp(a, 18), Ui.dp(a, 8));
        panel.addView(content, new LinearLayout.LayoutParams(0, -1, 1));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(Ui.dp(a, 400), -1, Gravity.LEFT);
        plp.setMargins(Ui.dp(a, 10), Ui.dp(a, 10), 0, Ui.dp(a, 10));
        root.addView(panel, plp);
        screen.addView(root, new FrameLayout.LayoutParams(-1, -1));

        if (showHandle) screen.addView(handle(), new FrameLayout.LayoutParams(Ui.dp(a, 12), Ui.dp(a, 52), Gravity.LEFT | Gravity.CENTER_VERTICAL));
        select(0);
    }

    boolean isOpen() { return open; }

    void toggle() { if (open) close(); else open(); }

    void open() {
        if (open) return;
        open = true;
        // measured now, not when the Activity was created: it may still have been portrait then
        panelWidth = Math.min(Ui.dp(a, 470), Math.round(a.getResources().getDisplayMetrics().widthPixels * 0.66f));
        panel.getLayoutParams().width = panelWidth;
        lastFrames = lastTime = lastTicks = lastTicksTime = 0;
        select(page);
        root.setVisibility(View.VISIBLE);
        panel.setTranslationX(-panelWidth);
        panel.animate().translationX(0).setDuration(200).start();
        root.setAlpha(0f);
        root.animate().alpha(1f).setDuration(200).start();
        ui.post(refresh);
    }

    void close() {
        if (!open) return;
        open = false;
        ui.removeCallbacks(refresh);
        panel.animate().translationX(-panelWidth).setDuration(160).withEndAction(() -> root.setVisibility(View.GONE)).start();
        root.animate().alpha(0f).setDuration(160).start();
    }

    /**
     * Called first for every touch on the Wine surface. A swipe that starts at the left edge opens the panel and is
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

    // ---- frame: handle and rail

    private GradientDrawable round(int color, int dp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(Ui.dp(a, dp));
        return g;
    }

    /** Small tab on the left edge: tap or drag it to open the panel. */
    private View handle() {
        View h = new View(a);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x66ffffff);
        g.setCornerRadii(new float[] { 0, 0, Ui.dp(a, 7), Ui.dp(a, 7), Ui.dp(a, 7), Ui.dp(a, 7), 0, 0 });
        h.setBackground(g);
        // Tap opens the panel. Dragging moves the handle up and down the edge and keeps it where it is let go.
        final float[] st = new float[3];
        final boolean[] moved = new boolean[1];
        h.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    st[0] = e.getRawX(); st[1] = e.getRawY(); st[2] = v.getTranslationY(); moved[0] = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (Math.abs(e.getRawY() - st[1]) > Ui.dp(a, 8)) moved[0] = true;
                    if (moved[0]) {
                        View parent = (View) v.getParent();
                        float limit = parent.getHeight() / 2f - v.getHeight() / 2f;
                        v.setTranslationY(Math.max(-limit, Math.min(limit, st[2] + e.getRawY() - st[1])));
                    } else if (e.getRawX() - st[0] > Ui.dp(a, 24)) open();
                    break;
                case MotionEvent.ACTION_UP:
                    if (!moved[0]) open();
                    break;
            }
            return true;
        });
        return h;
    }

    private View rail() {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setBackgroundColor(RAIL);
        r.setGravity(Gravity.CENTER_HORIZONTAL);
        r.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 6));
        // the icons scroll when the screen is short; Exit stays at the bottom, always reachable
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setGravity(Gravity.CENTER_HORIZONTAL);
        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(list);
        r.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        for (int i = 0; i < ICONS.length; i++) {
            final int n = i;
            FrameLayout cell = new FrameLayout(a);
            ImageView icon = new ImageView(a);
            icon.setImageResource(ICONS[i]);
            icon.setImageTintList(ColorStateList.valueOf(i == EXIT_PAGE ? EXIT : TEXT));
            cell.addView(icon, new FrameLayout.LayoutParams(Ui.dp(a, 24), Ui.dp(a, 24), Gravity.CENTER));
            cell.setOnClickListener(v -> select(n));
            tabs[i] = cell;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(a, 54), Ui.dp(a, 46));
            lp.setMargins(0, Ui.dp(a, 2), 0, Ui.dp(a, 2));
            (i == EXIT_PAGE ? r : list).addView(cell, lp);
        }
        return r;
    }

    private void select(int n) {
        page = n;
        for (int i = 0; i < tabs.length; i++) tabs[i].setBackground(i == n ? round(i == EXIT_PAGE ? 0x55c42b1c : SELECTED, 16) : null);
        content.removeAllViews();
        logText = null;
        frames = size = cpu = gpu = mem = procCount = null;
        procList = null;
        View v;
        switch (n) {
            case 0: v = renderingPage(); break;
            case 1: v = screenPage(); break;
            case 2: v = inputPage(); break;
            case 3: v = controlsPage(); break;
            case 4: v = hudPage(); break;
            case 5: v = tasksPage(); break;
            case 6: v = debugPage(); break;
            default: v = exitPage(); break;
        }
        content.addView(v, new FrameLayout.LayoutParams(-1, -1));
    }

    // ---- building blocks

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout.LayoutParams lp(int top, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, Ui.dp(a, top), 0, Ui.dp(a, bottom));
        return p;
    }

    private TextView title(String s) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextColor(TEXT);
        t.setTextSize(26);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(Ui.dp(a, 2), 0, 0, Ui.dp(a, 10));
        return t;
    }

    private TextView section(String s) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextColor(DIM);
        t.setTextSize(14);
        t.setLetterSpacing(0.05f);
        t.setPadding(Ui.dp(a, 2), Ui.dp(a, 12), 0, Ui.dp(a, 6));
        return t;
    }

    private TextView note(String s) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextColor(DIM);
        t.setTextSize(13);
        t.setPadding(Ui.dp(a, 2), Ui.dp(a, 4), Ui.dp(a, 2), Ui.dp(a, 8));
        return t;
    }

    private LinearLayout card() {
        LinearLayout c = column();
        c.setBackground(round(ROW, 18));
        c.setPadding(Ui.dp(a, 16), Ui.dp(a, 12), Ui.dp(a, 16), Ui.dp(a, 12));
        return c;
    }

    private View switchRow(String label, boolean on, java.util.function.Consumer<Boolean> change) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(round(ROW, 18));
        row.setPadding(Ui.dp(a, 18), Ui.dp(a, 12), Ui.dp(a, 14), Ui.dp(a, 12));
        TextView t = new TextView(a);
        t.setText(label);
        t.setTextColor(TEXT);
        t.setTextSize(16);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        MaterialSwitch s = new MaterialSwitch(a);
        // on: white track with a black knob; off: dark track with a grey knob
        int[][] states = { { android.R.attr.state_checked }, {} };
        s.setTrackTintList(new ColorStateList(states, new int[] { TEXT, 0xff2a2d34 }));
        s.setThumbTintList(new ColorStateList(states, new int[] { 0xff000000, 0xff7d808a }));
        s.setTrackDecorationTintList(new ColorStateList(states, new int[] { TEXT, 0xff4a4d55 }));
        s.setChecked(on);
        s.setOnCheckedChangeListener((b, c) -> change.accept(c));
        row.addView(s);
        row.setLayoutParams(lp(5, 5));
        return row;
    }

    private View checkBox(String label, boolean on, java.util.function.Consumer<Boolean> change) {
        CheckBox c = new CheckBox(a);
        c.setButtonDrawable(R.drawable.cb_box);
        c.setText(label);
        c.setTextColor(TEXT);
        c.setTextSize(15);
        c.setPadding(Ui.dp(a, 10), 0, 0, 0);
        c.setChecked(on);
        c.setOnCheckedChangeListener((b, v) -> change.accept(v));
        return c;
    }

    private View checkGrid(String[] labels, boolean[] values, java.util.function.BiConsumer<Integer, Boolean> change) {
        LinearLayout grid = column();
        grid.setBackground(round(ROW, 18));
        grid.setPadding(Ui.dp(a, 14), Ui.dp(a, 8), Ui.dp(a, 14), Ui.dp(a, 8));
        for (int i = 0; i < labels.length; i += 2) {
            LinearLayout row = new LinearLayout(a);
            for (int j = i; j < Math.min(i + 2, labels.length); j++) {
                final int idx = j;
                View c = checkBox(labels[j], values[j], v -> change.accept(idx, v));
                row.addView(c, new LinearLayout.LayoutParams(0, Ui.dp(a, 48), 1));
            }
            grid.addView(row);
        }
        grid.setLayoutParams(lp(4, 4));
        return grid;
    }

    private MaterialButton button(String text, int textColor, int fill, Runnable r) {
        MaterialButton b = Ui.button(a, Ui.OUTLINED, text, v -> r.run());
        b.setTextColor(textColor);
        b.setTextSize(15);
        b.setSingleLine(true);
        b.setInsetTop(0);
        b.setInsetBottom(0);
        b.setPadding(Ui.dp(a, 6), 0, Ui.dp(a, 6), 0);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMinHeight(Ui.dp(a, 54));
        b.setCornerRadius(Ui.dp(a, 18));
        if (fill != 0) {
            b.setBackgroundTintList(ColorStateList.valueOf(fill));
            b.setStrokeWidth(0);
        } else {
            b.setBackgroundTintList(ColorStateList.valueOf(0x00000000));
            b.setStrokeColor(ColorStateList.valueOf(OUTLINE));
            b.setStrokeWidth(Ui.dp(a, 1));
        }
        b.setLayoutParams(lp(5, 5));
        return b;
    }

    private MaterialButton outlined(String text, Runnable r) { return button(text, TEXT, 0, r); }

    private View buttonRow(MaterialButton... bs) {
        LinearLayout row = new LinearLayout(a);
        for (int i = 0; i < bs.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
            p.setMargins(i == 0 ? 0 : Ui.dp(a, 6), Ui.dp(a, 5), 0, Ui.dp(a, 5));
            row.addView(bs[i], p);
        }
        return row;
    }

    private View infoRow(String label, TextView value) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 6));
        TextView t = new TextView(a);
        t.setText(label);
        t.setTextColor(DIM);
        t.setTextSize(15);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        value.setTextColor(TEXT);
        value.setTextSize(15);
        value.setSingleLine(true);
        row.addView(value);
        return row;
    }

    private TextView value(String s, int color) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextColor(color);
        return t;
    }

    /** White capsule that fills up to the value, dark on the rest, with a tall white thumb: like the original panel. */
    private View slider(float min, float max, float step, float value, java.util.function.Consumer<Float> change) {
        Slider s = new Slider(a);
        s.setValueFrom(min);
        s.setValueTo(max);
        s.setStepSize(step);
        s.setValue(Math.max(min, Math.min(max, Math.round((value - min) / step) * step + min)));
        s.setTrackActiveTintList(ColorStateList.valueOf(TEXT));
        s.setTrackInactiveTintList(ColorStateList.valueOf(0xff2a2d34));
        s.setThumbTintList(ColorStateList.valueOf(TEXT));
        s.setHaloTintList(ColorStateList.valueOf(0x22ffffff));
        s.setTickVisible(false);
        s.setTrackHeight(Ui.dp(a, 24));
        s.setThumbWidth(Ui.dp(a, 4));
        s.setThumbHeight(Ui.dp(a, 44));
        s.setLabelBehavior(com.google.android.material.slider.LabelFormatter.LABEL_GONE);
        s.addOnChangeListener((sl, v, fromUser) -> { if (fromUser) change.accept(v); });
        s.setLayoutParams(lp(4, 4));
        return s;
    }

    private View scroll(View inner) {
        ScrollView s = new ScrollView(a);
        s.setClipToPadding(false);
        s.setPadding(0, 0, 0, Ui.dp(a, 12));
        s.addView(inner);
        return s;
    }

    // ---- pages

    private View renderingPage() {
        LinearLayout l = column();
        l.addView(title("Rendering"));

        String env = a.getIntent().getStringExtra("env");
        String renderer = env != null && env.toLowerCase(Locale.US).contains("renderer=vulkan") ? "Vulkan"
                : env != null && env.toLowerCase(Locale.US).contains("renderer=gl") ? "OpenGL" : "Default";
        String status = Dev.status(a);
        LinearLayout st = card();
        TextView head = new TextView(a);
        head.setText("Runtime Status");
        head.setTextColor(TEXT);
        head.setTextSize(17);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        head.setPadding(0, 0, 0, Ui.dp(a, 4));
        st.addView(head);
        st.addView(infoRow("Renderer", value(renderer, GREEN)));
        st.addView(infoRow("FEXCore", status.contains("FEX: yes") ? value("Installed", GREEN) : value("Not installed", DIM)));
        st.addView(infoRow("DXVK", status.contains("DXVK: yes") ? value("Installed", GREEN) : value("Not installed", DIM)));
        st.addView(infoRow("Zink", status.contains("Zink: yes") ? value("Installed", GREEN) : value("Not installed", DIM)));
        l.addView(st, lp(4, 8));
        l.addView(switchRow("DXVK (Direct3D on Vulkan)", a.dxvkOn(), a::setDxvkOn));
        l.addView(switchRow("Zink (OpenGL on Vulkan)", a.zinkOn(), a::setZinkOn));
        l.addView(note("Both apply the next time a game starts. Off: Wine's own Direct3D, and Android's OpenGL ES only."));

        LinearLayout lim = column();
        int limit = a.fpsLimit();
        LinearLayout head2 = new LinearLayout(a);
        TextView lt = new TextView(a);
        lt.setText("FPS Limit");
        lt.setTextColor(TEXT);
        lt.setTextSize(18);
        lt.setTypeface(Typeface.DEFAULT_BOLD);
        head2.addView(lt, new LinearLayout.LayoutParams(0, -2, 1));
        TextView lv = value(limit == 0 ? "Off" : String.valueOf(limit), DIM);
        lv.setTextSize(15);
        head2.addView(lv);
        lim.addView(head2);
        lim.addView(slider(0, 144, 1, limit, v -> {
            int n = Math.round(v);
            a.setFpsLimit(n);
            lv.setText(n == 0 ? "Off" : String.valueOf(n));
        }));
        l.addView(lim, lp(10, 4));
        l.addView(note("Caps how many frames per second are sent to the screen. Off means as fast as the game draws."));
        return scroll(l);
    }

    private View screenPage() {
        LinearLayout l = column();
        l.addView(title("Screen"));
        size = new TextView(a);
        frames = new TextView(a);
        TextView hz = new TextView(a);
        hz.setText(String.format(Locale.US, "%.0f Hz", a.getWindowManager().getDefaultDisplay().getRefreshRate()));
        LinearLayout info = card();
        info.addView(infoRow("Wine display", size));
        info.addView(infoRow("Frames drawn per second", frames));
        info.addView(infoRow("Screen refresh rate", hz));
        l.addView(info, lp(4, 8));
        l.addView(section("ORIENTATION"));
        l.addView(buttonRow(outlined("Landscape", () -> a.setOrientationMode(0)), outlined("Portrait", () -> a.setOrientationMode(1)),
                outlined("Auto", () -> a.setOrientationMode(2))));
        l.addView(note("The display scale is set in the launcher's Settings and applies when Wine starts."));
        refreshInfo();
        return scroll(l);
    }

    private View inputPage() {
        LinearLayout l = column();
        l.addView(title("Input"));
        l.addView(switchRow("Keyboard opens on text fields", a.autoKeyboard(), a::setAutoKeyboard));
        l.addView(switchRow("Touch haptic feedback", a.haptic, v -> a.haptic = v));
        l.addView(outlined("Show / hide keyboard", () -> { close(); a.toggleKeyboard(); }));
        l.addView(note("Touch goes to Wine as it is: tap to click, drag to move or select."));
        return scroll(l);
    }

    private View controlsPage() {
        LinearLayout l = column();
        l.addView(title("Controls"));
        l.addView(switchRow("On-screen controls", a.padOn(), a::setPadOn));
        l.addView(section("LAYOUT"));
        final int cur = Math.min(a.padInt("preset", 0), Pad.PRESETS.length - 1);
        final MaterialButton[] bs = new MaterialButton[Pad.PRESETS.length];
        for (int i = 0; i < bs.length; i++) {
            final int n = i;
            bs[i] = button(Pad.PRESETS[i], cur == i ? 0xff000000 : TEXT, cur == i ? TEXT : 0, () -> { a.setPadInt("preset", n); select(3); });
            bs[i].setTextSize(15);
            l.addView(bs[i]);
        }
        l.addView(section("SIZE"));
        l.addView(slider(60, 160, 5, a.padInt("size", 100), v -> a.setPadInt("size", Math.round(v))));
        l.addView(section("OPACITY"));
        l.addView(slider(20, 100, 5, a.padInt("opacity", 80), v -> a.setPadInt("opacity", Math.round(v))));
        l.addView(note("The pad sends keyboard keys to the game. Touches outside the buttons still go to the game as mouse."));
        return scroll(l);
    }

    private View hudPage() {
        LinearLayout l = column();
        l.addView(title("HUD"));
        l.addView(section("GENERAL"));
        l.addView(switchRow("Enable HUD", a.hudShown(), a::showHud));
        l.addView(section("APPEARANCE"));
        final String[] keys = { "fps", "graph", "ram", "cpu", "gpu", "bat", "pwr" };
        l.addView(checkGrid(new String[] { "FPS", "FPS graph", "RAM", "CPU (Wine)", "GPU", "Battery Temp", "Power (W)" },
                new boolean[] { a.hudOpt("fps", true), a.hudOpt("graph", true), a.hudOpt("ram", true), a.hudOpt("cpu", false), a.hudOpt("gpu", false), a.hudOpt("bat", false), a.hudOpt("pwr", false) },
                (i, v) -> a.setHudOpt(keys[i], v)));
        l.addView(section("HUD SIZE"));
        l.addView(slider(8, 24, 1, a.hudInt("size", 11), v -> a.setHudInt("size", Math.round(v))));
        l.addView(section("HUD OPACITY"));
        l.addView(slider(20, 100, 5, a.hudInt("opacity", 100), v -> a.setHudInt("opacity", Math.round(v))));
        l.addView(section("ACTIONS"));
        l.addView(outlined("Reset HUD", () -> { a.resetHud(); select(4); }));
        l.addView(note("Drag the HUD anywhere on the screen. Double-tap it to lay the lines side by side."));
        return scroll(l);
    }

    private View tasksPage() {
        LinearLayout l = column();
        l.addView(title("Task Manager"));
        cpu = value("-", TEXT);
        mem = value("-", TEXT);
        gpu = value(Gpu.text(a), TEXT);
        LinearLayout stats = new LinearLayout(a);
        stats.addView(statCard("CPU", cpu), new LinearLayout.LayoutParams(0, -2, 1));
        View gap = new View(a);
        stats.addView(gap, new LinearLayout.LayoutParams(Ui.dp(a, 10), 1));
        stats.addView(statCard("GPU", gpu), new LinearLayout.LayoutParams(0, -2, 1));
        View gap2 = new View(a);
        stats.addView(gap2, new LinearLayout.LayoutParams(Ui.dp(a, 10), 1));
        stats.addView(statCard("Memory", mem), new LinearLayout.LayoutParams(0, -2, 1));
        l.addView(stats, lp(2, 8));
        procCount = new TextView(a);
        procCount.setTextColor(TEXT);
        procCount.setTextSize(17);
        procCount.setTypeface(Typeface.DEFAULT_BOLD);
        procCount.setPadding(Ui.dp(a, 2), Ui.dp(a, 6), 0, Ui.dp(a, 6));
        l.addView(procCount);
        procList = column();
        procScroll = new ScrollView(a);
        procScroll.addView(procList);
        l.addView(procScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        refreshProcesses();
        return l;
    }

    private View statCard(String label, TextView value) {
        LinearLayout c = card();
        TextView t = new TextView(a);
        t.setText(label);
        t.setTextColor(DIM);
        t.setTextSize(14);
        c.addView(t);
        value.setTextSize(20);
        value.setTypeface(Typeface.DEFAULT_BOLD);
        c.addView(value);
        return c;
    }

    private View debugPage() {
        LinearLayout l = column();
        l.addView(title("Debug"));
        l.addView(buttonRow(outlined("Copy", a::copyLog), outlined("Clear", () -> { Logs.clear(a); if (logText != null) logText.setText(""); })));
        l.addView(note(Dev.status(a)));
        logText = new TextView(a);
        logText.setTextColor(0xffdddddd);
        logText.setTextSize(10);
        logText.setTypeface(Typeface.MONOSPACE);
        logText.setPadding(Ui.dp(a, 10), Ui.dp(a, 8), Ui.dp(a, 10), Ui.dp(a, 8));
        logScroll = new ScrollView(a);
        logScroll.setBackground(round(0xff08090c, 14));
        logScroll.addView(logText);
        l.addView(logScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        return l;
    }

    private View exitPage() {
        LinearLayout l = column();
        l.addView(title("Exit"));
        l.addView(note("Stops Wine and closes this screen. Unsaved work in Windows programs is lost."));
        l.addView(button("Stop Wine and exit", 0xff601410, 0xfff2b8b5, a::exitWine));
        l.addView(outlined("Cancel", () -> select(0)));
        return l;
    }

    // ---- live values while the panel is open

    private void refreshInfo() {
        if (size != null) {
            long d = Native.displaySize();
            size.setText(d == 0 ? "-" : (d >> 32) + " x " + (d & 0xffffffffL));
        }
        if (frames != null) {
            long f = Native.frames(), now = android.os.SystemClock.elapsedRealtime();
            frames.setText(lastTime == 0 || now <= lastTime ? "-" : String.format(Locale.US, "%.0f", (f - lastFrames) * 1000f / (now - lastTime)));
            lastFrames = f;
            lastTime = now;
        }
    }

    private void refreshProcesses() {
        if (procList == null) return;
        List<Procs.P> list = Procs.list();
        long now = android.os.SystemClock.elapsedRealtime(), ticks = Procs.totalTicks(list);
        if (lastTicksTime != 0 && now > lastTicksTime) {
            float pct = (ticks - lastTicks) * 10f / (now - lastTicksTime) * 100f / Runtime.getRuntime().availableProcessors();
            cpu.setText(Math.max(0, Math.min(100, Math.round(pct))) + "%");
        }
        lastTicks = ticks;
        lastTicksTime = now;
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        ((ActivityManager) a.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(mi);
        mem.setText(String.format(Locale.US, "%.1f/%.1f GB", (mi.totalMem - mi.availMem) / 1073741824.0, mi.totalMem / 1073741824.0));
        procCount.setText("Processes: " + list.size());
        if (gpu != null) gpu.setText(Gpu.text(a));

        int scrollY = procScroll.getScrollY();
        procList.removeAllViews();
        int me = android.os.Process.myPid();
        for (Procs.P p : list) {
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(round(ROW, 18));
            row.setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 6), Ui.dp(a, 10));
            LinearLayout names = column();
            TextView n = new TextView(a);
            n.setText(p.name);
            n.setTextColor(TEXT);
            n.setTextSize(16);
            n.setTypeface(Typeface.DEFAULT_BOLD);
            n.setSingleLine(true);
            TextView pid = new TextView(a);
            pid.setText("PID: " + p.pid + (p.pid == me ? "  (this screen)" : ""));
            pid.setTextColor(DIM);
            pid.setTextSize(13);
            names.addView(n);
            names.addView(pid);
            row.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
            TextView rss = new TextView(a);
            rss.setText(String.format(Locale.US, "%.1f MB", p.rssKb / 1024.0));
            rss.setTextColor(TEXT);
            rss.setTextSize(14);
            row.addView(rss);
            ImageView more = new ImageView(a);
            more.setImageResource(R.drawable.ic_more);
            more.setImageTintList(ColorStateList.valueOf(TEXT));
            more.setPadding(Ui.dp(a, 10), Ui.dp(a, 8), Ui.dp(a, 10), Ui.dp(a, 8));
            more.setOnClickListener(v -> {
                PopupMenu pm = new PopupMenu(a, v);
                pm.getMenu().add("End process");
                pm.setOnMenuItemClickListener(it -> {
                    if (p.pid == me) a.exitWine();
                    else android.os.Process.killProcess(p.pid);
                    ui.postDelayed(this::refreshProcesses, 400);
                    return true;
                });
                pm.show();
            });
            row.addView(more, new LinearLayout.LayoutParams(Ui.dp(a, 44), Ui.dp(a, 44)));
            procList.addView(row, lp(4, 4));
        }
        procScroll.post(() -> procScroll.scrollTo(0, scrollY));
    }

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (!open) return;
            refreshInfo();
            if (procList != null) refreshProcesses();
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
