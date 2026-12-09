package com.transiva.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class DriverPremiumUi {
    private static final Locale INDONESIAN = Locale.forLanguageTag("id-ID");
    private final Context context;

    DriverPremiumUi(Context context) {
        this.context = context;
    }

    int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    int accentInk() {
        return DriverThemeTokens.isDark(context) ? Color.rgb(128, 184, 255) : Color.rgb(8, 82, 176);
    }

    int positiveInk() {
        return DriverThemeTokens.isDark(context) ? Color.rgb(134, 239, 172) : Color.rgb(6, 105, 65);
    }

    int negativeInk() {
        return DriverThemeTokens.isDark(context) ? Color.rgb(252, 165, 165) : Color.rgb(180, 35, 24);
    }

    TextView text(String label, int size, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(label);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        return view;
    }

    GradientDrawable surface(int fill, int stroke, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(radius));
        if (stroke != Color.TRANSPARENT) shape.setStroke(dp(1), stroke);
        return shape;
    }

    LinearLayout card() {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        card.setBackground(surface(DriverThemeTokens.surface(context), DriverThemeTokens.border(context), 15));
        return card;
    }

    GradientDrawable hero() {
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(5, 100, 223), Color.rgb(9, 54, 155)});
        bg.setCornerRadius(dp(18));
        return bg;
    }

    TextView chip(String label, boolean selected, boolean strong) {
        int fill = selected && strong ? Color.rgb(6, 91, 210) : DriverThemeTokens.surfaceAlt(context);
        int ink = selected && strong ? Color.WHITE : selected ? accentInk() : DriverThemeTokens.textPrimary(context);
        TextView chip = text(label, 12, ink, selected);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(9), dp(6), dp(9), dp(6));
        chip.setMinHeight(dp(48));
        chip.setSelected(selected);
        chip.setBackground(surface(fill, selected && !strong ? accentInk() : Color.TRANSPARENT, 12));
        ripple(chip);
        return chip;
    }

    TextView paymentBadge(String method) {
        boolean dark = DriverThemeTokens.isDark(context);
        int ink = accentInk();
        int fill = dark ? 0xFF203B61 : 0xFFEAF4FF;
        if ("Tunai".equals(method)) {
            ink = positiveInk();
            fill = dark ? 0xFF173E35 : 0xFFE3F7ED;
        } else if ("QRIS".equals(method)) {
            ink = dark ? 0xFFDBC1FF : 0xFF6435A6;
            fill = dark ? 0xFF372753 : 0xFFF2EAFF;
        }
        return badge(method, ink, fill);
    }

    TextView badge(String label, int ink, int fill) {
        TextView badge = text(label, 11, ink, true);
        badge.setGravity(Gravity.CENTER);
        badge.setPadding(dp(8), dp(4), dp(8), dp(4));
        badge.setBackground(surface(fill, Color.TRANSPARENT, 10));
        return badge;
    }

    void ripple(View target) {
        target.setFocusable(true);
        target.setForeground(new RippleDrawable(ColorStateList.valueOf(0x240B7CFF), null,
                surface(Color.WHITE, Color.TRANSPARENT, 12)));
    }

    View line() {
        View line = new View(context);
        line.setBackgroundColor(DriverThemeTokens.divider(context));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(1));
        params.setMargins(0, dp(5), 0, dp(5));
        line.setLayoutParams(params);
        return line;
    }

    static String date(String value) {
        return formatDate(value, "d MMM yyyy");
    }

    static String dateTime(String value) {
        String day = date(value);
        return !day.equals(value) && value.length() >= 16
                && value.substring(11, 16).matches("[0-2][0-9]:[0-5][0-9]")
                ? day + " · " + value.substring(11, 16) : day;
    }

    static String time(String value) {
        String formatted = dateTime(value);
        int separator = formatted.indexOf(" · ");
        return separator >= 0 ? formatted.substring(separator + 3) : formatted;
    }

    private static String formatDate(String value, String displayPattern) {
        if (value.length() < 10) return value;
        SimpleDateFormat parser = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        parser.setLenient(false);
        ParsePosition position = new ParsePosition(0);
        Date parsed = parser.parse(value.substring(0, 10), position);
        if (parsed == null || position.getIndex() != 10) return value;
        return new SimpleDateFormat(displayPattern, INDONESIAN).format(parsed);
    }
}
