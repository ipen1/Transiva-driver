package com.transiva.app;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/** Compact layout for the grouped checkout and trip screens. */
final class FoodGroupUi {
    private final Activity activity;
    final LinearLayout root, content, footer;
    final ScrollView scroll;
    final DriverTripQueueBadge queueBadge;
    private final int canvas, surface, ink, muted, border, accent, soft, blue;
    FoodGroupUi(Activity activity, String title, Runnable back) {
        this.activity = activity;
        queueBadge = new DriverTripQueueBadge(activity);
        boolean dark = DriverThemeTokens.isDark(activity);
        canvas = dark ? 0xff101a2c : 0xffedf4fc;
        surface = dark ? 0xff19273c : 0xffffffff;
        ink = dark ? 0xffedf5ff : 0xff112c50;
        muted = dark ? 0xffbacbe0 : 0xff4d637e;
        border = dark ? 0xff344863 : 0xffd8e5f4;
        accent = dark ? 0xffa8ccff : 0xff1155b8;
        soft = dark ? 0xff283b58 : 0xffeaf3ff;
        blue = 0xff125ac7;

        root = column();
        root.setBackgroundColor(canvas);
        LinearLayout toolbar = new LinearLayout(activity);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setBackgroundColor(surface);
        Button backButton = action("‹", false, true, back);
        backButton.setTextSize(25);
        backButton.setContentDescription("Kembali");
        toolbar.addView(backButton, new LinearLayout.LayoutParams(dp(52), dp(48)));
        TextView heading = text(title, 18, true);
        heading.setPadding(dp(3), dp(8), dp(12), dp(8));
        toolbar.addView(heading, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams queue = new LinearLayout.LayoutParams(dp(44), dp(44));
        queue.setMarginEnd(dp(8));
        toolbar.addView(DriverOrderCardActions.queue(activity, queueBadge), queue);
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));

        scroll = new ScrollView(activity);
        scroll.setClipToPadding(false);
        content = column();
        content.setPadding(dp(12), dp(10), dp(12), dp(12));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        footer = column();
        footer.setBackgroundColor(surface);
        footer.setPadding(dp(12), dp(6), dp(12), dp(8));
        footer.setVisibility(View.GONE);
        root.addView(footer);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        activity.setContentView(root);
        ViewCompat.requestApplyInsets(root);
    }

    int dp(int value) { return Math.round(value * activity.getResources().getDisplayMetrics().density); }
    private LinearLayout column() {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    void clear() {
        content.removeAllViews();
        footer.removeAllViews();
        footer.setVisibility(View.GONE);
    }

    LinearLayout card() {
        LinearLayout card = column();
        card.setPadding(dp(12), dp(8), dp(12), dp(8));
        card.setBackground(background(surface, border));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(8);
        content.addView(card, params);
        return card;
    }

    private GradientDrawable background(int color, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(12));
        if (stroke != 0) drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private TextView text(String value, int size, boolean bold) {
        TextView label = new TextView(activity);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(bold ? ink : muted);
        if (bold) label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return label;
    }

    void label(LinearLayout parent, String value, int size, boolean bold) {
        if (value == null || value.isEmpty()) return;
        TextView label = text(value, size, bold);
        label.setPadding(0, dp(2), 0, dp(2));
        parent.addView(label);
    }

    void step(LinearLayout parent, String marker, String title, String detail) {
        LinearLayout row = new LinearLayout(activity);
        row.setPadding(0, dp(4), 0, dp(4));
        TextView badge = text(marker, 13, true);
        badge.setGravity(Gravity.CENTER);
        badge.setTextColor(accent);
        badge.setBackground(background(soft, 0));
        row.addView(badge, new LinearLayout.LayoutParams(dp(28), dp(28)));
        LinearLayout words = column();
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1f);
        params.setMarginStart(dp(9));
        row.addView(words, params);
        label(words, title, 14, true);
        label(words, detail, 13, false);
        parent.addView(row);
    }

    private Button action(String label, boolean primary, boolean enabled, Runnable click) {
        Button button = new Button(activity);
        button.setAllCaps(false);
        button.setText(label);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setTextSize(14);
        button.setTextColor(primary ? 0xffffffff : accent);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setPadding(dp(10), dp(5), dp(10), dp(5));
        button.setBackground(background(primary ? blue : soft, 0));
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : .56f);
        button.setOnClickListener(view -> click.run());
        return button;
    }

    void button(LinearLayout parent, String label, boolean enabled, Runnable click) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(5);
        parent.addView(action(label, false, enabled, click), params);
    }

    void primary(String title, String label, boolean enabled, Runnable click) {
        footer.setVisibility(View.VISIBLE);
        label(footer, title, 17, true);
        footer.addView(action(label, true, enabled, click), new LinearLayout.LayoutParams(-1, -2));
    }
}
