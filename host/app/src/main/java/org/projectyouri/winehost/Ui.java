package org.projectyouri.winehost;

import android.content.Context;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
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
        return b;
    }

    /** Buttons side by side, same width. */
    static LinearLayout row(Context c, View... views) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        for (View v : views) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(dp(c, 4), dp(c, 4), dp(c, 4), dp(c, 4));
            r.addView(v, lp);
        }
        return r;
    }

    static TextView text(Context c, String s, int appearance) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextAppearance(appearance);
        return t;
    }

    static MaterialCardView card(Context c, String title, View... content) {
        MaterialCardView card = new MaterialCardView(c, null, com.google.android.material.R.attr.materialCardViewFilledStyle);
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(c, 16), dp(c, 16), dp(c, 16), dp(c, 12));
        TextView t = text(c, title, com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
        t.setPadding(0, 0, 0, dp(c, 8));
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
        } else e.setSingleLine(true);
        til.addView(e, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(c, 8), 0, 0);
        til.setLayoutParams(lp);
        return til;
    }

    static String value(TextInputLayout til) { return til.getEditText().getText().toString(); }

    private Ui() { }
}
