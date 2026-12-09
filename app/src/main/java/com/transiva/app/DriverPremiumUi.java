package com.transiva.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.FrameLayout;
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
        return DriverThemeTokens.isDark(context) ? Color.rgb(128, 184, 255) : Color.rgb(6, 98, 211);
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

    FrameLayout avatarFrame(View photo) {
        FrameLayout frame=new FrameLayout(context);
        GradientDrawable ring=surface(0xFFF0F7FF,0xFF82B9F2,100);
        ring.setShape(GradientDrawable.OVAL);
        frame.setBackground(ring);
        frame.setPadding(dp(2),dp(2),dp(2),dp(2));
        frame.addView(photo,new FrameLayout.LayoutParams(-1,-1));
        return frame;
    }

    LinearLayout card() {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(8), dp(12), dp(8));
        card.setBackground(surface(DriverThemeTokens.surface(context), DriverThemeTokens.divider(context), 14));
        return card;
    }

    GradientDrawable hero() {
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF066FE8, 0xFF0057DA, 0xFF0739B2});
        bg.setCornerRadius(dp(18));
        return bg;
    }

    TextView amount(String value, int size, int ink) {
        TextView amount = text(value, size, ink, true);
        RupiahGoldText.usePlainColor(amount);
        return amount;
    }

    ImageView icon(int resource, int tint) {
        ImageView icon = new ImageView(context);
        icon.setImageResource(resource);
        icon.setColorFilter(tint);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return icon;
    }

    TextView chip(String label, boolean selected, boolean strong) {
        int fill = selected && strong ? 0xFF076DE8 : DriverThemeTokens.surfaceAlt(context);
        int ink = selected && strong ? Color.WHITE : selected ? accentInk() : DriverThemeTokens.textPrimary(context);
        TextView chip = text(label, 12, ink, selected);
        chip.setGravity(Gravity.CENTER);
        chip.setMinHeight(dp(42));
        chip.setSelected(selected);
        GradientDrawable pill = surface(fill, selected && !strong ? accentInk() : Color.TRANSPARENT, 16);
        chip.setBackground(new RippleDrawable(ColorStateList.valueOf(0x260B7CFF),
                new InsetDrawable(pill, 0, dp(5), 0, dp(5)), null));
        chip.setPadding(dp(9), dp(6), dp(9), dp(6));
        chip.setFocusable(true);
        return chip;
    }

    LinearLayout disclosure(String label, int leadingIcon) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(40));
        if (leadingIcon != 0) {
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(18), dp(18));
            iconParams.setMarginEnd(dp(8));
            row.addView(icon(leadingIcon, accentInk()), iconParams);
        }
        TextView caption = text(label, 13, accentInk(), true);
        row.addView(caption, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(icon(R.drawable.ic_driver_premium_next, accentInk()),
                new LinearLayout.LayoutParams(dp(16), dp(16)));
        ripple(row);
        return row;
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
        params.setMargins(0, dp(4), 0, dp(4));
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
