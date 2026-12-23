package com.transiva.app;

import org.json.JSONArray;
import org.json.JSONObject;

final class SimpelPointEditPolicy {
    private SimpelPointEditPolicy() {}

    static boolean allows(JSONObject route, String point) {
        if (!"ordered".equals(route.optString("state")) || !route.optBoolean("driver_has_order") || !route.isNull("location_proposal")) return false;
        String phase = DriverOrderStateMachine.normalize(route.optString("order_status"));
        switch (point) {
            case "pickup":
                String service = route.optString("order_type");
                return "taken".equals(phase) && !route.has("merchant_status")
                        && !"food".equalsIgnoreCase(service) && !"transfood".equalsIgnoreCase(service);
            case "delivery":
                return "taken".equals(phase) || "arrived_pickup".equals(phase) || "on_delivery".equals(phase);
            case "stop":
                JSONObject ecosystem = route.optJSONObject("ecosystem");
                JSONArray stops = ecosystem == null ? null : ecosystem.optJSONArray("waypoints");
                int count = stops == null ? 0 : stops.length();
                return ("taken".equals(phase) || "arrived_pickup".equals(phase) || "on_delivery".equals(phase))
                        && !"QRIS".equalsIgnoreCase(route.optString("payment_label"))
                        && route.isNull("location_proposal")
                        && count < route.optInt("max_stops", 2);
            default:
                return false;
        }
    }

    static boolean pointChanged(JSONObject previous, JSONObject next, String point) {
        return !previous.optString(point).equals(next.optString(point));
    }
}
