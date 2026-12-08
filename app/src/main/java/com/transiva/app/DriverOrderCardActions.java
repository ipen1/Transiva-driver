package com.transiva.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

final class DriverOrderCardActions {
    private DriverOrderCardActions() {}

    static android.view.View queue(Activity host, DriverTripQueueBadge badge) {
        return queue(host,badge,false);
    }

    static android.view.View queue(Activity host, DriverTripQueueBadge badge, boolean compact) {
        return queue(host,badge,compact,false);
    }

    static android.view.View queue(Activity host,DriverTripQueueBadge badge,boolean compact,boolean inset) {
        ImageButton button = new ImageButton(host);
        button.setImageResource(R.drawable.ic_driver_order_queue);
        button.setImageTintList(ColorStateList.valueOf(DriverThemeTokens.accent(host)));
        button.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        if (compact) {
            button.setImageTintList(ColorStateList.valueOf(DriverThemeTokens.textPrimary(host)));
            button.setBackground(TripChrome.control(host,DriverThemeTokens.surface(host),
                    DriverThemeTokens.border(host),11,4));
        } else button.setBackground(ripple(host));
        if (inset) {
            button.setImageDrawable(TripChrome.icon(host,R.drawable.ic_driver_order_queue,19,TripChrome.ink(host)));
            button.setBackground(new android.graphics.drawable.InsetDrawable(button.getBackground(),dp(host,6)));
        }
        button.setContentDescription("Buka antrean order mengambang");
        button.setOnClickListener(v -> host.startActivity(new Intent(host, DriverFloatingOrdersActivity.class)));
        return badge.attach(button);
    }

    static TextView group(Activity host, String id) {
        TextView button = control(host, "Buka pesanan gabungan  ›");
        button.setOnClickListener(v -> openGroup(host, id));
        return button;
    }

    static void openGroup(Activity host, String id) {
        if (id.isEmpty()) return;
        host.startActivity(new Intent(host, FoodGroupDriverActivity.class)
                .putExtra("group_trip_id", id));
    }

    static TextView reference(Activity host, String value) {
        TextView row = control(host, "Nomor pesanan\nNo. " + value);
        row.setTextColor(DriverThemeTokens.textSecondary(host));
        row.setContentDescription("Nomor pesanan " + value + ". Ketuk untuk menyalin.");
        row.setOnClickListener(v -> {
            ClipboardManager clipboard = host.getSystemService(ClipboardManager.class);
            if (clipboard == null) return;
            clipboard.setPrimaryClip(ClipData.newPlainText("Nomor pesanan", value));
            Toast.makeText(host, "Nomor pesanan disalin", Toast.LENGTH_SHORT).show();
        });
        return row;
    }

    static TextView control(Activity host, String text) {
        TextView view = new TextView(host);
        view.setText(text);
        view.setTextSize(13);
        view.setTypeface(null, Typeface.BOLD);
        view.setTextColor(DriverThemeTokens.accent(host));
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setMinHeight(dp(host, 44));
        view.setPadding(dp(host, 12), dp(host, 6), dp(host, 12), dp(host, 6));
        view.setBackground(ripple(host));
        view.setAccessibilityDelegate(new android.view.View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(android.view.View target,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(target, info);
                info.setClassName("android.widget.Button");
            }
        });
        return view;
    }

    private static RippleDrawable ripple(Activity host) {
        GradientDrawable base = DriverNavigationUi.roundRect(DriverThemeTokens.surfaceAlt(host), dp(host, 12));
        base.setStroke(dp(host, 1), DriverThemeTokens.border(host));
        return new RippleDrawable(ColorStateList.valueOf(0x2984aefa), base, null);
    }

    private static int dp(Activity host, int value) {
        return DriverResponsiveUi.dp(host, value);
    }
}
