package com.transiva.app;

import com.transiva.app.driver.domain.DriverDashboardState;
import java.util.Locale;
import com.transiva.app.driver.domain.DriverOrder;

final class DashboardServiceLabels {
    private DashboardServiceLabels() {}

    static String aiServiceLabel(DriverOrder order) {
        if (order == null) return "";
        String raw = first(order.serviceName,
                order.raw == null ? "" : order.raw.optString("order_type"),
                order.raw == null ? "" : order.raw.optString("service_type"),
                order.source).toLowerCase(Locale.US);
        if (raw.contains("simpel")) return "Trans Simpel";
        if (raw.contains("pickup") || raw.contains("send")) return "TransSend";
        if (raw.contains("shop") || raw.contains("mart")) return "TransShop";
        if (raw.contains("food")) return "TransFood";
        if (raw.contains("car") || raw.contains("mobil")) return "TransCar";
        if (raw.contains("ride") || raw.contains("bike") || raw.contains("motor")) return "TransRide";
        return clean(order.serviceName);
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
