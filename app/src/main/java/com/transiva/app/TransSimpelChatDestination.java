package com.transiva.app;

import java.util.Locale;

import org.json.JSONObject;

/** Resolves the chat destination from the driver's assigned order payload. */
final class TransSimpelChatDestination {
    private TransSimpelChatDestination() {}

    static boolean matches(JSONObject order) {
        if (order == null) return false;
        return order.optInt("is_trans_simpel")==1 || order.optBoolean("is_trans_simpel")
                || !value(order,"simpel_room_id","simpel_order_id").isEmpty()
                || isSimpelService(order.optString("service_name"))
                || isSimpelService(order.optString("service_type"))
                || isSimpelService(order.optString("order_type"));
    }

    static String orderId(JSONObject order) {
        return value(order,"simpel_order_id","order_reference","order_id","id");
    }

    static String roomId(JSONObject order) {
        String room=value(order,"simpel_room_id","room_id","chat_room_id");
        return room.isEmpty()?"ROOM-"+orderId(order):room;
    }

    private static boolean isSimpelService(String service) {
        return "trans simpel".equals(service.trim().toLowerCase(Locale.ROOT)
                .replace('_',' ').replace('-',' '));
    }

    private static String value(JSONObject order, String... keys) {
        for (String key : keys) {
            String value=order.optString(key).trim();
            if (!value.isEmpty() && !"null".equalsIgnoreCase(value)) return value;
        }
        return "";
    }
}
