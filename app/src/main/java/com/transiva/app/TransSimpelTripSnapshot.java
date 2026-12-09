package com.transiva.app;

import org.json.JSONException;
import org.json.JSONObject;

/** Converts the authorized chat route into the shape expected by the common trip screen. */
final class TransSimpelTripSnapshot {
    private TransSimpelTripSnapshot() {}

    static JSONObject from(JSONObject route,String roomId) throws JSONException {
        JSONObject order=new JSONObject()
                .put("id",route.optLong("order_db_id")).put("order_id",route.optString("order_id"))
                .put("source",route.optString("source")).put("status",route.optString("order_status"))
                .put("order_type",route.optString("order_type")).put("driver_type",route.optString("driver_type"))
                .put("restaurant_name",route.optString("merchant_name")).put("customer_note",route.optString("customer_note"))
                .put("assignment_version",route.optString("assignment_version"))
                .put("customer_received",route.optInt("customer_received")).put("price",route.optLong("total"))
                .put("is_trans_simpel",route.optBoolean("regular_trip")?0:1).put("ecosystem",route.optJSONObject("ecosystem"))
                .put("smart_waiting",route.optJSONObject("smart_waiting"));
        if (roomId!=null && !roomId.isEmpty()) {
            order.put("room_id",roomId);
            if (!route.optBoolean("regular_trip")) order.put("simpel_room_id",roomId);
        }
        for (String name:new String[]{"pickup","delivery"}) {
            JSONObject point=route.optJSONObject(name);
            if (point!=null && NavigationTargetPolicy.valid(point.optDouble("lat"),point.optDouble("lng"))) {
                order.put(name+"_lat",point.optDouble("lat")).put(name+"_lng",point.optDouble("lng"))
                        .put(name+"_address",point.optString("address"));
            }
        }
        return order;
    }
}
