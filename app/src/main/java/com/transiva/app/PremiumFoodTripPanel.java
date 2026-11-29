package com.transiva.app;

import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;

/** Condensed order and payment information above the shared trip actions. */
final class PremiumFoodTripPanel {
    private final DriverTripActivity host;

    PremiumFoodTripPanel(DriverTripActivity host) {
        this.host = host;
    }

    void bind() {
        JSONObject order = host.order;
        JSONObject food = FoodTripPresentation.food(order);
        LinearLayout summary = new LinearLayout(host);
        summary.setOrientation(LinearLayout.VERTICAL);
        summary.setMinimumHeight(host.dp(48));
        summary.setPadding(host.dp(4), host.dp(3), host.dp(4), host.dp(5));
        summary.setFocusable(true);
        summary.setOnClickListener(v -> host.showPremiumDetails());

        LinearLayout itemRow = new LinearLayout(host);
        itemRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView item = host.text(FoodTripPresentation.items(order), 13, "#0B3A78", true);
        item.setMaxLines(2);
        item.setEllipsize(TextUtils.TruncateAt.END);
        item.setTextColor(TripChrome.ink(host));
        item.setIncludeFontPadding(false);
        itemRow.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
        TextView details = host.text("Lihat detail ›", 11, "#0B3A78", true);
        details.setTextColor(TripChrome.ink(host));
        details.setPadding(host.dp(6), 0, 0, 0);
        itemRow.addView(details);
        summary.addView(itemRow);

        String payment = FoodTripPresentation.payment(order);
        LinearLayout paymentRow = new LinearLayout(host);
        paymentRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView pay = host.text("Tunai".equals(payment)
                ? "Tagih " + FoodTripPresentation.money(FoodTripPresentation.total(order))
                : "Rp0 ditagih", 13, "#0B3A78", true);
        pay.setTextColor(TripChrome.ink(host));
        paymentRow.addView(pay, new LinearLayout.LayoutParams(0, -2, 1));
        TextView badge = host.text(payment, 10, "#0B3A78", true);
        badge.setTextColor(TripChrome.ink(host));
        badge.setPadding(host.dp(6), host.dp(2), host.dp(6), host.dp(2));
        badge.setBackground(DriverNavigationUi.roundRect(DriverThemeTokens.surfaceAlt(host), host.dp(8)));
        paymentRow.addView(badge);
        summary.addView(paymentRow);

        TextView cost = host.text("Makanan " + FoodTripPresentation.money(food.optDouble("food_total"))
                + " · Ongkir " + FoodTripPresentation.money(food.optDouble("delivery_fee", order.optDouble("price"))),
                11, "#64748B", false);
        cost.setIncludeFontPadding(false);
        summary.addView(cost);
        String state = DriverOrderStateMachine.normalize(order.optString("status"));
        if ("taken".equals(state) || "arrived_pickup".equals(state)) {
            TextView kitchen = host.text("◷  " + FoodTripPresentation.kitchen(order), 10, "#0B3A78", true);
            kitchen.setTextColor(DriverThemeTokens.isDark(host) ? 0xffa4e1bf : 0xff165941);
            kitchen.setIncludeFontPadding(false);
            kitchen.setPadding(0, host.dp(2), 0, 0);
            summary.addView(kitchen);
        }
        View divider = new View(host);
        divider.setBackgroundColor(DriverThemeTokens.divider(host));
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, host.dp(1));
        dividerParams.topMargin = host.dp(4);
        summary.addView(divider, dividerParams);
        host.actionDock.addView(summary, 0, new LinearLayout.LayoutParams(-1, -2));
    }
}
