package com.transiva.app;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Display fields for the queue. IDs used by order actions stay separate. */
final class DriverOrderCardContent {
    final String service;
    final List<String> lines = new ArrayList<>();
    final String note;
    final String heading;

    DriverOrderCardContent(JSONObject order) {
        JSONObject metadata = metadata(order);
        String type = first(string(order, "service_name"), string(order, "order_type"),
                string(order, "service_type")).toLowerCase(Locale.ROOT);
        if (type.contains("simpel") || order.optInt("is_trans_simpel") == 1
                || order.optBoolean("is_trans_simpel")) service = "Trans Simpel";
        else if (type.contains("food")) service = "TransFood";
        else if (type.contains("shop") || type.contains("mart")) service = "TransShop";
        else if (type.contains("send") || type.contains("pickup") || "pickup_orders".equals(order.optString("source"))) service = "TransSend";
        else if (type.contains("car") || type.contains("mobil")) service = "TransCar";
        else service = "TransRide";

        JSONArray stores = order.optJSONArray("stores");
        JSONObject plan = order.optJSONObject("shopping_plan");
        if (plan == null) plan = metadata.optJSONObject("shopping_plan");
        JSONArray items = order.optJSONArray("items");
        if (items == null) items = metadata.optJSONArray("items");
        String plainNote = first(string(order, "customer_note"), string(order, "order_note"),
                string(order, "special_instructions"), string(metadata, "customer_note"),
                string(metadata, "text"), string(metadata, "note"),
                string(order, "note"));
        if (stores != null) {
            heading = "Pesanan per toko";
            for (int i = 0; i < stores.length(); i++) {
                JSONObject store = stores.optJSONObject(i);
                if (store == null) continue;
                String name = first(string(store, "name"), "Toko " + (i + 1));
                List<String> products = new ArrayList<>();
                addItems(products, store.optJSONArray("items"));
                lines.add(products.isEmpty() ? name : name + "\n" + products.stream().collect(java.util.stream.Collectors.joining("\n")));
            }
        } else if (plan != null || "TransShop".equals(service)) {
            heading = "Daftar belanja";
            if (plan != null) {
                addShoppingPoint("Toko pertama", plan.optJSONObject("pickup"));
                JSONArray stops = plan.optJSONArray("stops");
                if (stops != null) for (int i = 0; i < stops.length(); i++) {
                    addShoppingPoint("Singgah " + (i + 1), stops.optJSONObject(i));
                }
            }
            if (lines.isEmpty()) addItems(lines, items);
            if (lines.isEmpty() && !plainNote.isEmpty()) lines.add(plainNote);
            plainNote = first(string(order, "customer_note"), string(metadata, "customer_note"));
        } else if (items != null || "TransFood".equals(service)) {
            heading = "Menu pesanan";
            addItems(lines, items);
        } else if ("TransSend".equals(service) || !string(order, "item_name").isEmpty()) {
            heading = "Isi paket";
            String name = first(string(order, "item_name"), string(metadata, "item_name"));
            String category = first(string(order, "item_category"), string(metadata, "item_category"));
            if (!name.isEmpty()) lines.add(category.isEmpty() ? name : name + " · " + category);
            else if (!category.isEmpty()) lines.add(category);
        } else {
            heading = "Catatan perjalanan";
        }
        note = lines.contains(plainNote) ? "" : plainNote;
    }

    static String reference(JSONObject order) {
        return first(string(order, "id"), string(order, "order_id"), string(order, "order_reference"))
                .replaceFirst("^#+\\s*", "");
    }

    static String groupId(JSONObject order) {
        for (String value : new String[]{string(order, "group_trip_id"),
                string(metadata(order), "food_group_parent"), string(order, "order_reference"),
                string(order, "order_id"), reference(order)}) {
            if (value.matches("FG-[A-F0-9]{24}")) return value;
        }
        return "";
    }

    private void addShoppingPoint(String title, JSONObject point) {
        String note = string(point, "note");
        if (!note.isEmpty()) lines.add(title + "\n" + note);
    }

    private static void addItems(List<String> dest, JSONArray items) {
        if (items == null) return;
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) continue;
            String name = first(string(item, "name"), string(item, "menu_name"), string(item, "item_name"));
            if (name.isEmpty()) continue;
            int count = item.optInt("qty", item.optInt("quantity", 0));
            String line = count > 0 ? count + "×  " + name : name;
            String options = string(item, "options");
            String note = string(item, "note");
            if (!options.isEmpty()) line += "\n" + options;
            if (!note.isEmpty()) line += "\nCatatan: " + note;
            dest.add(line);
        }
    }

    private static JSONObject metadata(JSONObject order) {
        JSONObject nested = order == null ? null : order.optJSONObject("note");
        if (nested != null) return nested;
        if (order != null && order.opt("note") instanceof String) {
            try { return new JSONObject(order.optString("note")); }
            catch (JSONException ignored) { /* Older orders store a plain note. */ }
        }
        return new JSONObject();
    }

    static String pickup(JSONObject order) {
        JSONArray stores = order.optJSONArray("stores");
        return first(string(order, "pickup_address"),
                stores == null ? "" : string(stores.optJSONObject(0), "name"));
    }

    static String destination(JSONObject order) {
        return first(string(order, "delivery_address"), string(order, "destination_address"));
    }

    private static String string(JSONObject row, String key) {
        if (row == null) return "";
        Object value = row.opt(key);
        if (!(value instanceof String) && !(value instanceof Number)) return "";
        String text = value.toString().trim();
        return text.isEmpty() || "-".equals(text) || "null".equalsIgnoreCase(text)
                || text.startsWith("{") || text.startsWith("[") ? "" : text;
    }

    private static String first(String... values) {
        for (String value : values) if (!value.isEmpty()) return value;
        return "";
    }
}
