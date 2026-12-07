package com.transiva.app;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;

final class DriverFloatingOrderDetails {
    private final Activity context;

    DriverFloatingOrderDetails(Activity context) { this.context = context; }

    private void addContent(LinearLayout parent, DriverOrderCardContent content) {
        if (content.lines.isEmpty() && content.note.isEmpty()) return;
        LinearLayout body = column();
        body.setPadding(dp(10), dp(8), dp(10), dp(8));
        body.setBackground(surface(DriverThemeTokens.surfaceAlt(context), 0, 12));
        int limit = content.lines.size();
        if (limit > 0) {
            body.addView(muted(content.heading, 12));
            for (int i = 0; i < limit; i++) {
                TextView line = text(content.lines.get(i), 12, false);
                body.addView(line);
            }
        }
        if (!content.note.isEmpty()) {
            TextView label = muted("Catatan pelanggan", 12);
            if (limit > 0) label.setPadding(0, dp(6), 0, 0);
            body.addView(label);
            TextView noteView = text(content.note, 12, false);
            body.addView(noteView);
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(6);
        parent.addView(body, params);
    }

    LinearLayout render(JSONObject order, DriverOrderCardContent content, int color) {
        LinearLayout detail = column();
        detail.setPadding(dp(8), dp(4), dp(8), dp(7));
        detail.setBackground(surface(DriverThemeTokens.surfaceAlt(context), 0, 10));
        addPoint(detail, "Jemput", DriverOrderCardContent.pickup(order), 0xff16ae99, true);
        JSONObject ecosystem = order.optJSONObject("ecosystem");
        JSONArray stops = ecosystem == null ? null : ecosystem.optJSONArray("waypoints");
        if (stops != null) for (int i = 0; i < stops.length(); i++) {
            JSONObject stop = stops.optJSONObject(i);
            if (stop == null) continue;
            String address = stop.optString("address");
            String note = stop.optString("note");
            if (!note.isEmpty()) address += "\n" + note;
            addPoint(detail, "Singgah " + (i + 1), address, color, true);
        }
        addPoint(detail, "Tujuan", DriverOrderCardContent.destination(order), color, false);
        detailLine(detail, "Merchant", order.optString("merchant_name"));
        detailLine(detail, "Untuk anggota keluarga", order.optString("family_name"));
        detailLine(detail, "Penerima paket", order.optString("receiver_name"));
        detailLine(detail, "Ukuran paket", order.optString("package_size"));
        if (order.optBoolean("fragile")) detailLine(detail, "Penanganan", "Barang mudah pecah");
        detailLine(detail, "Pembayaran", order.optString("payment_label"));
        double distance = order.optDouble("distance_km", 0);
        if (distance > 0) detailLine(detail, "Jarak perjalanan",
                java.text.NumberFormat.getNumberInstance(new java.util.Locale("id", "ID")).format(distance) + " km");
        addContent(detail, content);
        long price = order.optLong("price");
        if (price > 0) {
            if (order.optLong("boost_amount") > 0) {
                detail.addView(muted(money(order.optLong("boost_base")) + " → " + money(price), 12));
            }
            TextView fare = text("Ongkir · " + money(price), 15, true);
            fare.setPadding(0, dp(11), 0, 0);
            detail.addView(fare);
        }
        String group = DriverOrderCardContent.groupId(order);
        String reference = CallPeerIdentity.first(group, order.optString("order_reference"),
                DriverOrderCardContent.reference(order));
        if (!reference.isEmpty()) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.topMargin = dp(12);
            detail.addView(DriverOrderCardActions.reference(context, reference), params);
        }
        return detail;
    }

    private void detailLine(LinearLayout detail, String label, String value) {
        if (value.isEmpty()) return;
        TextView line = text(label + " · " + value, 12, false);
        line.setPadding(0, dp(3), 0, 0);
        detail.addView(line);
    }

    private void addPoint(LinearLayout card, String caption, String address, int color, boolean first) {
        LinearLayout row = new LinearLayout(context);
        row.setBaselineAligned(false);
        android.widget.FrameLayout track = new android.widget.FrameLayout(context);
        if (first) {
            View stem = new View(context);
            stem.setBackgroundColor(DriverThemeTokens.border(context));
            android.widget.FrameLayout.LayoutParams stemParams = new android.widget.FrameLayout.LayoutParams(
                    dp(2), -1, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            stemParams.topMargin = dp(14);
            track.addView(stem, stemParams);
        }
        View dot = new View(context);
        dot.setBackground(surface(color, 0, 8));
        android.widget.FrameLayout.LayoutParams dotParams = new android.widget.FrameLayout.LayoutParams(
                dp(8), dp(8), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        dotParams.topMargin = dp(8);
        track.addView(dot, dotParams);
        row.addView(track, new LinearLayout.LayoutParams(dp(22), -1));
        LinearLayout labels = column();
        labels.setPadding(dp(4), dp(3), 0, dp(5));
        labels.addView(muted(caption, 12));
        labels.addView(text(CallPeerIdentity.first(address, "Alamat belum tersedia"), 12, false));
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        if (first) params.topMargin = dp(7);
        card.addView(row, params);
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    GradientDrawable surface(int color, int border, int radius) {
        GradientDrawable background = DriverNavigationUi.roundRect(color, dp(radius));
        if (border != 0) background.setStroke(dp(1), border);
        return background;
    }

    android.graphics.drawable.RippleDrawable ripple(int fill, int border, int radius) {
        return new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x338abfff), surface(fill, border, radius),
                surface(android.graphics.Color.WHITE, 0, radius));
    }

    private String money(long amount) {
        return "Rp" + java.text.NumberFormat.getIntegerInstance(new java.util.Locale("id","ID")).format(amount);
    }

    private TextView muted(String value, int sp) {
        TextView label = text(value, sp, false);
        label.setTextColor(DriverThemeTokens.textSecondary(context));
        return label;
    }

    private TextView text(CharSequence value, int sp, boolean bold) {
        TextView text=new TextView(context);
        text.setText(value);
        text.setTextSize(sp);
        text.setTextColor(DriverThemeTokens.textPrimary(context));
        if (bold) text.setTypeface(null, Typeface.BOLD);
        return text;
    }
    private int dp(float value) { return DriverResponsiveUi.dp(context,value); }
    void addIdentityPreview(LinearLayout card, String label, String name) {
        if (!name.trim().isEmpty()) addRoutePreview(card, label, name);
    }

    void addRoutePreview(LinearLayout card, String label, String address) {
        TextView route = new TextView(context);
        route.setText(label + " · " + CallPeerIdentity.first(address, "Alamat belum tersedia"));
        route.setTextSize(12);
        route.setTextColor(DriverThemeTokens.textPrimary(context));
        route.setSingleLine(true);
        route.setEllipsize(android.text.TextUtils.TruncateAt.END);
        route.setPadding(0, dp(2), 0, 0);
        card.addView(route);
    }

    static int serviceColor(String service, boolean dark) {
        switch (service) {
            case "TransFood": return dark ? 0xffffba83 : 0xffa63e12;
            case "TransShop": return dark ? 0xff7ce2c3 : 0xff086451;
            case "TransSend": return dark ? 0xff86dbf2 : 0xff076685;
            case "TransCar": return dark ? 0xffbfcaff : 0xff4246a2;
            case "Trans Simpel": return dark ? 0xffe1baff : 0xff743a9d;
            default: return dark ? 0xff9dcaff : 0xff075bb8;
        }
    }

    android.widget.ImageView icon(int resource,int tint) {
        android.widget.ImageView view=new android.widget.ImageView(context);
        view.setImageResource(resource);
        view.setColorFilter(tint);
        view.setPadding(dp(8),dp(8),dp(8),dp(8));
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }

    LinearLayout.LayoutParams cardLayout() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(5);
        return params;
    }

}
