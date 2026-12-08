package com.transiva.app;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Locale;

final class TransSimpelNextPoint {
    private TransSimpelNextPoint() {}

    static String target(JSONObject route) {
        switch (DriverOrderStateMachine.normalize(route.optString("order_status"))) {
            case "taken":
            case "arrived_pickup": return "pickup";
            case "on_delivery":
                JSONObject stop=pendingStop(route);
                return stop==null?"delivery":"waypoint_"+stop.optInt("sequence");
            default: return "";
        }
    }

    static JSONObject pendingStop(JSONObject route) {
        JSONArray stops=stops(route);
        JSONObject first=null;
        for (int i=0;stops!=null && i<stops.length();i++) {
            JSONObject point=stops.optJSONObject(i);
            if (point==null || point.optInt("sequence")<=0 || !statusLabel(point).isEmpty()) continue;
            if (first==null || point.optInt("sequence")<first.optInt("sequence")) first=point;
        }
        return first;
    }

    static JSONObject point(JSONObject route,String key) {
        if (!key.startsWith("waypoint_")) return route.optJSONObject(key);
        JSONArray stops=stops(route);
        for (int i=0;stops!=null && i<stops.length();i++) {
            JSONObject point=stops.optJSONObject(i);
            if (point!=null && key.equals("waypoint_"+point.optInt("sequence"))) return point;
        }
        return null;
    }

    static String statusLabel(JSONObject point) {
        switch (point.optString("status").trim().toLowerCase(Locale.ROOT)) {
            case "arrived": return "Tiba";
            case "skipped": return "Dilewati";
            case "cancelled":
            case "canceled": return "Dibatalkan";
            default: return "";
        }
    }

    private static JSONArray stops(JSONObject route) {
        JSONObject ecosystem=route.optJSONObject("ecosystem");
        return ecosystem==null?null:ecosystem.optJSONArray("waypoints");
    }
}
