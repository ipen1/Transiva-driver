package com.transiva.app;

import android.widget.LinearLayout;

import org.json.JSONObject;

import java.text.NumberFormat;
import java.util.Locale;

final class DriverTripCommissionPanel {
    private DriverTripCommissionPanel() {}

    static void add(DriverTripActivity host, JSONObject order) {
        JSONObject policy = order.optJSONObject("stop_pricing");
        if (policy == null) {
            try {
                policy = new JSONObject(order.optString("note", "{}")).optJSONObject("stop_pricing");
            } catch (org.json.JSONException ignored) {}
        }
        if (policy == null) return;
        LinearLayout card = host.card();
        card.setPadding(host.dp(14), host.dp(12), host.dp(14), host.dp(12));
        card.addView(host.text("Biaya tunggu masuk ke total ongkir", 14, "#0B477D", true));
        JSONObject commission = order.optJSONObject("commission");
        if (commission != null) {
            NumberFormat money = NumberFormat.getIntegerInstance(new Locale("id", "ID"));
            card.addView(host.text("Potongan sebelum biaya tunggu Rp" + money.format(commission.optInt("app_fee")),
                    12, "#64748B", false));
        }
        host.add(card, 0, host.dp(8), 0, host.dp(8));
    }
}
