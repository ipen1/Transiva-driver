package com.transiva.app;

import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.widget.TextView;

final class DriverTripInstruction {
    private DriverTripInstruction() {}

    static void style(TextView view) {
        boolean dark = DriverThemeTokens.isDark(view.getContext());
        GradientDrawable card = new GradientDrawable();
        card.setColor(dark ? 0xff38301c : 0xfffff3ce);
        card.setStroke(dp(view, 1), dark ? 0xff8c7441 : 0xffdab15b);
        card.setCornerRadius(dp(view, 12));
        view.setBackground(card);
        view.setTextColor(dark ? 0xffffeab6 : 0xff513408);
        view.setTextSize(14);
        view.setPadding(dp(view, 12), dp(view, 8), dp(view, 12), dp(view, 8));
    }

    static CharSequence text(String title, String detail) {
        SpannableString line = new SpannableString(title + "\n" + detail);
        line.setSpan(new StyleSpan(Typeface.BOLD), 0, title.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return line;
    }

    private static int dp(TextView view, int size) {
        return Math.round(size * view.getResources().getDisplayMetrics().density);
    }
}
