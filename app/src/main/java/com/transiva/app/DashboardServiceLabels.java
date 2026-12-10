package com.transiva.app;

import com.transiva.app.driver.domain.DriverDashboardState;
import java.util.Locale;
import org.json.JSONException;
import org.json.JSONObject;
import com.transiva.app.driver.domain.DriverOrder;

final class DashboardServiceLabels {
    private DashboardServiceLabels() {}

    static String aiServiceLabel(DriverOrder order) {
        if (order == null) return "";
        JSONObject data = order.raw;
        if (isSimpelFoodGroup(data)) return "Simpel Food";
        if (TransSimpelChatDestination.matches(data)
                || clean(order.serviceName).toLowerCase(Locale.ROOT).contains("simpel")) {
            return simpelLabel(order);
        }
        String raw = first(order.serviceName,
                order.raw == null ? "" : order.raw.optString("order_type"),
                order.raw == null ? "" : order.raw.optString("service_type"),
                order.source).toLowerCase(Locale.US);
        if (raw.contains("pickup") || raw.contains("send")) return "TransSend";
        if (raw.contains("shop") || raw.contains("mart")) return "TransShop";
        if (raw.contains("food")) return "TransFood";
        if (raw.contains("car") || raw.contains("mobil")) return "TransCar";
        if (raw.contains("ride") || raw.contains("bike") || raw.contains("motor")) return "TransRide";
        return clean(order.serviceName);
    }

    private static boolean isSimpelFoodGroup(JSONObject data) {
        if (data == null || clean(data.optString("group_trip_id")).isEmpty()) return false;
        try {
            JSONObject note = new JSONObject(data.optString("note"));
            return "trans_simpel".equalsIgnoreCase(note.optString("food_group_service"));
        } catch (JSONException invalidNote) {
            return false;
        }
    }

    private static String simpelLabel(DriverOrder order) {
        JSONObject data = order.raw;
        String source = clean(order.source);
        String type = clean(order.serviceName) + " " + source;
        if (data != null) {
            type += " " + data.optString("order_type") + " " + data.optString("service_type");
        }
        type = type.toLowerCase(Locale.ROOT);
        if (type.contains("send") || type.contains("pickup")) return "Simpel Send";
        if (type.contains("food")) return "Simpel Food";
        if (type.contains("shop") || type.contains("mart")) return "Simpel Shop";
        return "Simpel Jek";
    }

    static String joinServices(java.util.LinkedHashSet<String> services) {
        if (services == null || services.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        for (String service : services) {
            if (clean(service).isEmpty()) continue;
            if (out.length() > 0) out.append(", ");
            out.append(service);
        }
        return out.toString();
    }

    static String serviceIcon(String service) {
        String s = clean(service).toLowerCase(Locale.US);
        if (s.contains("food")) return "🍜";
        if (s.contains("send")) return "📦";
        if (s.contains("car")) return "🚗";
        if (s.contains("shop") || s.contains("mart")) return "🛍";
        return "🏍";
    }

    static String serviceSubtitle(String service) {
        String s = clean(service).toLowerCase(Locale.US);
        if (s.contains("food")) return "Ambil pesanan di merchant lalu antar ke customer";
        if (s.contains("send")) return "Ambil paket dari pengirim lalu antar ke penerima";
        if (s.contains("car")) return "Jemput penumpang • layanan mobil Transiva";
        if (s.contains("shop") || s.contains("mart")) return "Belanja titipan customer lalu antar ke tujuan";
        return "Jemput penumpang • layanan motor Transiva";
    }

    static int effectiveHotspotScore(DriverDashboardState state) {
        if (state == null) return 0;
        int serverScore = Math.max(0, state.hotspotScore);
        int activeCount = state.activeOrders == null ? 0 : state.activeOrders.size();
        int offerCount = state.offers == null ? 0 : state.offers.size();

        // Fallback lokal agar semua jenis order, termasuk TransSend/pickup,
        // ikut terbaca walaupun backend hotspot lama hanya menghitung tabel orders.
        int localScore = Math.min(100, (activeCount * 25) + (offerCount * 18));
        return Math.max(serverScore, localScore);
    }

    static String effectiveHotspotLevel(DriverDashboardState state, int score) {
        if (score >= 70) return "RAMAI";
        if (score >= 35) return "SEDANG";
        if (score > 0) return "ADA ORDER";
        return state == null ? "NORMAL" : first(state.hotspotLevel, "NORMAL");
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }

    private static String first(String... values) {
        for (String value : values) {
            String text = clean(value);
            if (!text.isEmpty() && !"null".equalsIgnoreCase(text) && !"undefined".equalsIgnoreCase(text)) return text;
        }
        return "";
    }
}
