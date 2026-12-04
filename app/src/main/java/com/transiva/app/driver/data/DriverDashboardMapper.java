package com.transiva.app.driver.data;

import com.transiva.app.driver.domain.DriverDashboardState;
import com.transiva.app.driver.domain.DriverOrder;
import com.transiva.app.driver.domain.DriverClusterStatus;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class DriverDashboardMapper {

    private DriverDashboardMapper() {}

    public static DriverDashboardState map(JSONObject root) {
        JSONObject driver = root.optJSONObject("driver");
        JSONObject wallet = root.optJSONObject("wallet");
        JSONObject performance = root.optJSONObject("performance");
        JSONObject queue = root.optJSONObject("smart_queue");
        JSONObject assistant = root.optJSONObject("ai_assistant");
        JSONObject growth = root.optJSONObject("driver_growth");
        JSONObject hotspot = root.optJSONObject("hotspot");
        JSONObject clusterSystem = root.optJSONObject("cluster_system");

        if (driver == null) driver = new JSONObject();
        if (wallet == null) wallet = new JSONObject();
        if (performance == null) performance = new JSONObject();
        if (queue == null) queue = new JSONObject();
        if (assistant == null) assistant = new JSONObject();
        if (growth == null) growth = new JSONObject();
        if (hotspot == null) hotspot = new JSONObject();
        if (clusterSystem == null) clusterSystem = new JSONObject();

        JSONObject currentCluster = clusterSystem.optJSONObject("current");
        if (currentCluster == null) currentCluster = new JSONObject();
        JSONObject currentRegion = clusterSystem.optJSONObject("region");
        if (currentRegion == null) currentRegion = currentCluster.optJSONObject("region");
        if (currentRegion == null) currentRegion = new JSONObject();
        List<DriverClusterStatus> clusterRows = new ArrayList<>();
        JSONArray clusterArray = clusterSystem.optJSONArray("clusters");
        if (clusterArray != null) {
            for (int i = 0; i < clusterArray.length(); i++) {
                JSONObject c = clusterArray.optJSONObject(i);
                if (c != null) clusterRows.add(new DriverClusterStatus(
                        readInt(c, "id", 0),
                        readInt(c, "region_id", 0),
                        c.optString("region_name", ""),
                        c.optString("name", "Cluster"),
                        readInt(c, "active_drivers", 0)));
            }
        }

        DriverOrder active = mapOrder(root.optJSONObject("active_order"));
        List<DriverOrder> activeOrders = new ArrayList<>();
        JSONArray activeArray = root.optJSONArray("active_orders");
        if (activeArray != null) {
            for (int i = 0; i < activeArray.length(); i++) {
                DriverOrder order = mapOrder(activeArray.optJSONObject(i));
                if (order != null) activeOrders.add(order);
            }
        }
        if (activeOrders.isEmpty() && active != null) activeOrders.add(active);
        if (active == null && !activeOrders.isEmpty()) active = activeOrders.get(0);
        List<DriverOrder> offers = new ArrayList<>();

        JSONArray array = root.optJSONArray("offers");
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                DriverOrder order = mapOrder(array.optJSONObject(i));
                if (order != null) offers.add(order);
            }
        }

        return new DriverDashboardState(
                driver.optString("username", ""),
                first(driver.optString("name"), driver.optString("username"), "Driver"),
                normalizeDriverType(driver.optString("driver_type", "bike")),
                readBoolean(driver, "is_online", false),
                readBoolean(driver, "verified",
                        readBoolean(driver, "verified_by_admin", false)),
                readLong(wallet, "balance", 0),
                readLong(wallet, "pending_deposit", 0),
                readLong(wallet, "pending_withdraw", 0),
                readLong(performance, "today_earning", 0),
                readInt(performance, "today_trips", 0),
                readDouble(performance, "rating", 0),
                readInt(performance, "online_minutes", 0),
                readDouble(performance, "today_distance_km", 0),
                readInt(queue, "rank", 0),
                readInt(queue, "total", 0),
                queue.optString("label", "Belum masuk antrean"),
                assistant.optString("title", "Asisten Transiva"),
                assistant.optString("message", "Aktifkan status online untuk menerima rekomendasi."),
                readInt(growth, "driver_score", 70),
                growth.optString("score_label", "Good"),
                readLong(growth, "daily_goal", 200000),
                readInt(growth, "goal_progress", 0),
                readLong(growth, "earning_per_hour", 0),
                growth.optString("destination_mode", "off"),
                growth.optString("destination_label", ""),
                hotspot.optString("name", "Area sekitar Anda"),
                hotspot.optString("level", "NORMAL"),
                readInt(hotspot, "score", 0),
                readInt(currentRegion, "id", 0),
                currentRegion.optString("name", ""),
                readInt(currentCluster, "id", 0),
                currentCluster.optString("name", "Lokasi belum tersedia"),
                clusterRows,
                active,
                activeOrders,
                offers,
                readLong(root, "server_time_millis", System.currentTimeMillis())
        );
    }

    public static DriverOrder mapOrder(JSONObject order) {
        if (order == null || order.length() == 0) return null;

        return new DriverOrder(
                first(order.optString("id"), order.optString("order_id")),
                first(order.optString("source"), order.optString("_transiva_table"), "orders"),
                first(order.optString("service_name"), order.optString("service_type"),
                        order.optString("order_type"), "Transiva"),
                order.optString("status", ""),
                first(order.optString("pickup_address"), order.optString("pickup"), "-"),
                first(order.optString("destination_address"),
                        order.optString("delivery_address"),
                        order.optString("destination"),
                        order.optString("delivery"), "-"),
                readLong(order, "driver_earning",
                        readLong(order, "price",
                                readLong(order, "total_price", 0))),
                first(order.optString("pickup_distance_text"),
                        order.optString("distance_km"), ""),
                normalizeOfferSeconds(order),
                first(order.optString("payment_method"), "cash"),
                first(order.optString("payment_label"), "qris".equalsIgnoreCase(order.optString("payment_method")) ? "QRIS"
                        : order.optString("payment_method").equalsIgnoreCase("balance") ? "TransPay" : "Tunai"),
                order
        );
    }


    private static int normalizeOfferSeconds(JSONObject order) {
        int seconds = readInt(order, "dashboard_remaining_seconds", readInt(order, "remaining_seconds", -1));
        if (seconds < 0) {
            // Fallback defensif untuk server lama: tawaran tetap 15 detik,
            // bukan tanpa countdown. Server final tetap menjadi sumber utama.
            String status = order.optString("status", "").trim().toLowerCase(Locale.US);
            boolean likelyOffer = status.equals("pending")
                    || status.equals("offered")
                    || status.equals("merchant_accepted");
            return likelyOffer ? 15 : -1;
        }
        return Math.max(0, Math.min(15, seconds));
    }

    private static boolean readBoolean(JSONObject object, String key, boolean fallback) {
        if (object == null || !object.has(key)) return fallback;

        Object value = object.opt(key);
        if (value == null || value == JSONObject.NULL) return fallback;
        if (value instanceof Boolean) return (Boolean) value;
        if (value instanceof Number) return ((Number) value).intValue() != 0;

        String clean = String.valueOf(value).trim().toLowerCase(Locale.US);

        if (clean.equals("1") || clean.equals("true") || clean.equals("yes")
                || clean.equals("on") || clean.equals("online")
                || clean.equals("aktif")) return true;

        if (clean.equals("0") || clean.equals("false") || clean.equals("no")
                || clean.equals("off") || clean.equals("offline")
                || clean.equals("nonaktif") || clean.isEmpty()) return false;

        return fallback;
    }

    private static long readLong(JSONObject object, String key, long fallback) {
        if (object == null || !object.has(key)) return fallback;
        Object value = object.opt(key);

        if (value instanceof Number) return ((Number) value).longValue();

        try {
            return Long.parseLong(String.valueOf(value)
                    .replace("Rp", "")
                    .replace(".", "")
                    .replace(",", "")
                    .trim());
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static int readInt(JSONObject object, String key, int fallback) {
        long value = readLong(object, key, fallback);
        if (value > Integer.MAX_VALUE) return Integer.MAX_VALUE;
        if (value < Integer.MIN_VALUE) return Integer.MIN_VALUE;
        return (int) value;
    }

    private static double readDouble(JSONObject object, String key, double fallback) {
        if (object == null || !object.has(key)) return fallback;
        Object value = object.opt(key);

        if (value instanceof Number) return ((Number) value).doubleValue();

        try {
            return Double.parseDouble(String.valueOf(value)
                    .replace(",", ".")
                    .trim());
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static String normalizeDriverType(String value) {
        String clean = value == null ? "" : value.trim().toLowerCase(Locale.US);
        return clean.equals("car") || clean.equals("mobil")
                || clean.equals("transcar") ? "car" : "bike";
    }

    private static String first(String... values) {
        if (values == null) return "";

        for (String value : values) {
            if (value == null) continue;
            String clean = value.trim();

            if (!clean.isEmpty()
                    && !"null".equalsIgnoreCase(clean)
                    && !"undefined".equalsIgnoreCase(clean)) {
                return clean;
            }
        }

        return "";
    }
}
