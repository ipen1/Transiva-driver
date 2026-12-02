package com.transiva.app;

import android.graphics.Typeface;
import android.graphics.drawable.InsetDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

/** Read-only view of the amount and order components already synchronized by Driver Trip. */
final class DriverTripFareBadge {
    private final DriverTripActivity host;
    final TextView badge;
    private PopupWindow popup;
    private TextView[] values;

    DriverTripFareBadge(DriverTripActivity host) {
        this.host = host;
        badge = host.text("", 14, "#0B3A78", true);
        RupiahGoldText.usePlainColor(badge);
        badge.setGravity(Gravity.CENTER);
        badge.setSingleLine(true);
        badge.setFontFeatureSettings("tnum");
        badge.setMinimumHeight(host.dp(48));
        badge.setPadding(host.dp(12), 0, host.dp(12), 0);
        int fill = DriverThemeTokens.isDark(host) ? 0xff20354c : 0xffeaf2fc;
        badge.setBackground(new InsetDrawable(
                TripChrome.control(host, fill, 0, 14, 0), 0, host.dp(10), 0, host.dp(10)));
        badge.setOnClickListener(v -> show());
    }

    void bind() {
        JSONObject order = host.order;
        if (order == null) return;
        Breakdown data = Breakdown.from(order, host.isFoodOrder());
        String amount = data.valid ? money(data.total) : "—";
        boolean provisional = data.valid && data.unapplied > 0;
        String caption = (provisional ? "Est. " : "") + amount;
        if (!caption.contentEquals(badge.getText())) {
            badge.setText(caption);
            badge.setEnabled(data.valid);
            badge.setContentDescription((provisional ? "Estimasi total pesanan " : "Total pesanan ")
                    + amount + ". Buka rincian biaya.");
        }
        badge.setTextColor(TripChrome.ink(host));
        if (values == null) return;
        value(0, money(data.baseFare), data.valid);
        value(1, money(data.food), data.food > 0);
        value(2, money(data.stops), data.stops > 0);
        value(3, money(data.waiting), data.waiting > 0);
        value(4, "−" + money(data.discount), data.discount > 0);
        value(5, (provisional ? "Estimasi total  " : "Total pesanan  ") + amount, data.valid);
        value(6, "Biaya tunggu tambahan " + money(data.unapplied)
                + " masih estimasi.", provisional);
    }

    private String money(long amount) { return host.rupiah(amount).replace("Rp ", "Rp"); }

    private void value(int index, String text, boolean visible) {
        TextView field = values[index];
        if (!text.contentEquals(field.getText())) field.setText(text);
        View row = index < 5 ? (View)field.getParent() : field;
        int visibility = visible ? View.VISIBLE : View.GONE;
        if (row.getVisibility() != visibility) row.setVisibility(visibility);
    }

    private void show() {
        dismiss();
        LinearLayout panel = new LinearLayout(host);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(host.dp(14), host.dp(10), host.dp(14), host.dp(10));
        panel.addView(host.text("Rincian biaya", 16, "#0B3A78", true));
        values = new TextView[7];
        String[] names = {"Ongkir dasar", "Makanan", "Biaya singgah", "Biaya tunggu", "Potongan"};
        for (int i = 0; i < names.length; i++) {
            LinearLayout row = new LinearLayout(host);
            row.setPadding(0, host.dp(4), 0, host.dp(4));
            row.addView(host.text(names[i], 13, "#64748B", false), new LinearLayout.LayoutParams(0, -2, 1));
            values[i] = host.text("", 13, "#0B3A78", true);
            row.addView(values[i]);
            panel.addView(row);
        }
        View divider = new View(host);
        divider.setBackgroundColor(DriverThemeTokens.border(host));
        panel.addView(divider, new LinearLayout.LayoutParams(-1, host.dp(1)));
        values[5] = host.text("", 15, "#0B3A78", true);
        values[5].setPadding(0, host.dp(6), 0, 0);
        values[5].setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        panel.addView(values[5]);
        values[6] = host.text("", 12, "#64748B", false);
        panel.addView(values[6]);
        ScrollView scroll = new ScrollView(host);
        scroll.addView(panel);
        int available = host.findViewById(android.R.id.content).getWidth() - host.dp(16);
        popup = new PopupWindow(scroll, Math.min(host.dp(288), Math.max(host.dp(160), available)), -2, true);
        popup.setBackgroundDrawable(TripChrome.control(host, DriverThemeTokens.surface(host),
                DriverThemeTokens.border(host), 14, 0));
        popup.setElevation(host.dp(8));
        popup.setOutsideTouchable(true);
        popup.setOnDismissListener(() -> { popup = null; values = null; });
        bind();
        popup.showAsDropDown(badge, 0, host.dp(2), Gravity.END);
    }

    void dismiss() { if (popup != null) popup.dismiss(); }

    static final class Breakdown {
        final boolean valid;
        final long baseFare, food, stops, waiting, discount, total, unapplied;

        private Breakdown(boolean valid, long baseFare, long food, long stops, long waiting,
                          long discount, long total, long unapplied) {
            this.valid = valid;
            this.baseFare = baseFare;
            this.food = food;
            this.stops = stops;
            this.waiting = waiting;
            this.discount = discount;
            this.total = total;
            this.unapplied = unapplied;
        }

        static Breakdown from(JSONObject order, boolean foodOrder) {
            long price = order.optLong("price", order.optLong("fare", order.optLong("total", -1)));
            JSONObject waiting = order.optJSONObject("smart_waiting");
            long applied = Math.min(Math.max(0, price), amount(waiting, "applied_fee"));
            long pending = Math.max(0, amount(waiting, "total_fee") - applied);
            JSONObject note = order.optJSONObject("note");
            if (note == null) {
                try { note = new JSONObject(order.optString("note", "{}")); }
                catch (org.json.JSONException ignored) { note = new JSONObject(); }
            }
            JSONObject stop = order.optJSONObject("stop_pricing");
            if (stop == null && waiting != null) stop = waiting.optJSONObject("stop_pricing");
            if (stop == null) stop = note.optJSONObject("stop_pricing");
            long stops = amount(stop, "total_stop_fee");
            JSONObject foodDetails = foodOrder ? FoodTripPresentation.food(order) : null;
            long food = amount(foodDetails, "food_total");
            long reportedDiscount = Math.max(amount(order, "total_discount"), amount(note, "total_discount"));
            if (reportedDiscount == 0) reportedDiscount = Math.max(amount(order, "voucher_discount"),
                    amount(note, "voucher_discount")) + amount(note, "point_discount");
            long subtotal = Math.max(0, price - applied) + reportedDiscount;
            stops = Math.min(stops, subtotal);
            long fare = Math.max(0, subtotal - stops - food);
            return new Breakdown(price >= 0, fare, Math.min(food, subtotal - stops), stops,
                    applied + pending, reportedDiscount, Math.max(0, price) + pending, pending);
        }

        private static long amount(JSONObject source, String key) {
            return source == null ? 0 : Math.max(0, source.optLong(key));
        }
    }
}
