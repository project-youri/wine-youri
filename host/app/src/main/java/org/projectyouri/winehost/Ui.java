package org.projectyouri.winehost;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

final class Ui {
    static final int FILLED = R.layout.button_filled, TONAL = R.layout.button_tonal,
            OUTLINED = R.layout.button_outlined, TEXT = R.layout.button_text;

    // ألوان Material 3 الداكنة القسرية
    public static final int COLOR_BG = 0xFF141218;
    public static final int COLOR_SURFACE = 0xFF1D1B20;
    public static final int COLOR_CARD = 0xFF2B2930;
    public static final int COLOR_PRIMARY = 0xFFD0BCFF;
    public static final int COLOR_ON_PRIMARY = 0xFF381E72;
    public static final int COLOR_TEXT = 0xFFE6E0E9;
    public static final int COLOR_TEXT_DIM = 0xFF938F99;

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static MaterialButton button(Context c, int style, String text, View.OnClickListener l) {
        MaterialButton b = (MaterialButton) LayoutInflater.from(c).inflate(style, null);
        b.setText(text);
        b.setOnClickListener(l);
        
        b.setCornerRadius(dp(c, 12));
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setAllCaps(false);
        
        if (style == FILLED) {
            b.setBackgroundTintList(ColorStateList.valueOf(COLOR_PRIMARY));
            b.setTextColor(COLOR_ON_PRIMARY);
        } else if (style == TONAL) {
            b.setBackgroundTintList(ColorStateList.valueOf(0xFF4A4458)); // Tonal dark
            b.setTextColor(COLOR_PRIMARY);
        } else if (style == OUTLINED) {
            b.setTextColor(COLOR_PRIMARY);
            b.setStrokeColor(ColorStateList.valueOf(0xFF49454F));
            b.setStrokeWidth(dp(c, 1));
        } else {
            b.setTextColor(COLOR_PRIMARY);
        }
        return b;
    }

    static LinearLayout row(Context c, View... views) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        for (View v : views) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(dp(c, 6), dp(c, 6), dp(c, 6), dp(c, 6));
            r.addView(v, lp);
        }
        return r;
    }

    static TextView text(Context c, String s, int appearance) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextAppearance(appearance);
        t.setTextColor(COLOR_TEXT);
        return t;
    }

    static MaterialCardView card(Context c, String title, View... content) {
        MaterialCardView card = new MaterialCardView(c, null, com.google.android.material.R.attr.materialCardViewFilledStyle);
        card.setCardBackgroundColor(COLOR_CARD); // لون داكن
        card.setRadius(dp(c, 16));
        card.setCardElevation(0);
        card.setStrokeWidth(0);
        
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(c, 20), dp(c, 20), dp(c, 20), dp(c, 16));
        
        TextView t = text(c, title, com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(0, 0, 0, dp(c, 12));
        l.addView(t);
        
        for (View v : content) l.addView(v);
        card.addView(l);
        
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(c, 16), dp(c, 8), dp(c, 16), dp(c, 8));
        card.setLayoutParams(lp);
        return card;
    }

    static TextInputLayout field(Context c, String hint, String value, boolean multiline) {
        TextInputLayout til = new TextInputLayout(c, null, com.google.android.material.R.attr.textInputOutlinedStyle);
        til.setHint(hint);
        til.setBoxBackgroundColor(COLOR_SURFACE);
        
        TextInputEditText e = new TextInputEditText(til.getContext());
        e.setText(value);
        e.setTextColor(COLOR_TEXT);
        
        if (multiline) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            e.setMinLines(3);
        } else {
            e.setSingleLine(true);
        }
        
        til.addView(e, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(c, 8), 0, 0);
        til.setLayoutParams(lp);
        return til;
    }

    static String value(TextInputLayout til) { 
        return til.getEditText() != null ? til.getEditText().getText().toString() : ""; 
    }

    private Ui() { }
}
