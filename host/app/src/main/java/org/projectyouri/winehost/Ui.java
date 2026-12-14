package org.projectyouri.winehost;

import android.content.Context;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

/** Small Material 3 builders, so the screens stay short. */
final class Ui {
    static final int FILLED = R.layout.button_filled, TONAL = R.layout.button_tonal,
            OUTLINED = R.layout.button_outlined, TEXT = R.layout.button_text;

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static MaterialButton button(Context c, int style, String text, View.OnClickListener l) {
        MaterialButton b = (MaterialButton) LayoutInflater.from(c).inflate(style, null);
        b.setText(text);
        b.setOnClickListener(l);
        
        // توحيد الحواف الدائرية (Material 3 Shape)
        b.setCornerRadius(dp(c, 12));
        // توحيد الخط
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setAllCaps(false);
        return b;
    }

    /** Buttons side by side, same width. */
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
        t.setTextColor(MaterialColors.getColor(c, com.google.android.material.R.attr.colorOnSurface, 0xFFFFFFFF));
        return t;
    }

    static MaterialCardView card(Context c, String title, View... content) {
        // بطاقة Material 3 ديناميكية
        MaterialCardView card = new MaterialCardView(c, null, com.google.android.material.R.attr.materialCardViewFilledStyle);
        card.setCardBackgroundColor(MaterialColors.getColor(c, com.google.android.material.R.attr.colorSurfaceContainer, 0xFF282A31));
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
        
        TextInputEditText e = new TextInputEditText(til.getContext());
        e.setText(value);
        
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
