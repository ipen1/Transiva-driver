package com.transiva.app;

import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

final class DriverTripFoodCard {
    private final DriverTripActivity host;

    DriverTripFoodCard(DriverTripActivity host) { this.host = host; }

    void render(){
        JSONObject order = host.order;
        JSONObject shoppingPlan=DriverShoppingPlanView.plan(order);
        if (shoppingPlan != null) {
            LinearLayout costs = host.card();
            costs.addView(host.text("Rincian TransTitip", 14, "#0B3A78", true));
            int budget = shoppingPlan.optInt("goods_budget");
            if (budget > 0) host.rowText(costs, "Plafon barang", host.rupiah(budget));
            boolean adjusted = "approved".equalsIgnoreCase(order.optString("price_change_status"));
            host.rowText(costs, adjusted ? "Total disetujui" : "Ongkir",
                    host.rupiah(host.optDouble("price", "fare", "total")));
            costs.addView(host.text("Harga barang sesuai struk toko", 12, "#64748B", false));
            host.add(costs, 0, 0, 0, host.dp(6));
            host.add(DriverShoppingPlanView.view(host, shoppingPlan, false), 0, 0, 0, host.dp(8));
            return;
        }
        JSONObject food = host.isFoodOrder() ? FoodTripPresentation.food(order) : host.parseFoodNote();
        if (food == null) {
            if (DeliveryTripPresentation.special(order)) {
                LinearLayout summary = host.card();
                summary.addView(host.text(DeliveryTripPresentation.service(order), 16, "#0B3A78", true));
                if (DeliveryTripPresentation.shop(order)) {
                    double reference = DeliveryTripPresentation.reference(order);
                    if (Double.isFinite(reference)) host.rowText(summary, "Referensi barang", host.rupiah(reference));
                    summary.addView(host.text("Harga barang mengikuti struk toko", 12, "#64748B", false));
                }
                host.rowText(summary, "Ongkir", host.rupiah(host.optDouble("price", "fare", "total")));
                host.rowText(summary, "Pembayaran", FoodTripPresentation.payment(order));
                host.add(summary, 0, 0, 0, host.dp(10));
            }
            host.addPlainNoteCard();
            return;
        }
        LinearLayout c = host.card(); c.setPadding(host.dp(16), host.dp(13), host.dp(16), host.dp(13));
        c.addView(host.text("🍔 Detail Order Makanan", 18, "#0B3A78", true));
        host.rowText(c, "🏪 Resto", host.first(food.optString("restaurant_name"), host.pickupAddress(), "Resto"));
        host.rowText(c, "🧾 Total Makanan", host.rupiah(food.optDouble("food_total", 0)));
        host.rowText(c, host.vehicleEmoji() + " Ongkir", host.rupiah(food.optDouble("delivery_fee", host.optDouble("price"))));
        double voucherDiscount = food.optDouble("voucher_discount", host.optDouble("voucher_discount"));
        double pointDiscount=food.optDouble("point_discount",food.optDouble("hemat_discount",host.optDouble("point_discount")));
        if(food.optInt("discount_breakdown_version",0)<2)voucherDiscount=Math.max(0,voucherDiscount-pointDiscount);
        if(voucherDiscount>0)host.rowText(c,"🏷 Voucher Customer","- "+host.rupiah(voucherDiscount));
        if(pointDiscount>0)host.rowText(c,"✨ Poin Transiva","- "+host.rupiah(pointDiscount));
        if(voucherDiscount+pointDiscount>0)host.rowText(c,"🛡 Ditanggung","Transiva • pendapatan driver tidak berkurang");
        host.rowText(c, "💳 Pembayaran", host.first(food.optString("payment_label"), food.optString("payment_method"), "-"));
        host.rowText(c, "💰 Total Bayar", host.rupiah(food.optDouble("total", host.optDouble("price", "total"))));
        host.rowText(c, "Tagih pelanggan", host.rupiah("Tunai".equals(FoodTripPresentation.payment(order))
                ? FoodTripPresentation.total(order) : 0));
        TextView menuTitle = host.text("📦 Menu Pesanan", 16, "#0B3A78", true); menuTitle.setPadding(0, host.dp(12),0,host.dp(6)); c.addView(menuTitle);
        JSONArray items = food.optJSONArray("items");
        if(items == null || items.length() == 0){ c.addView(host.text("-", 14, "#64748B", false)); }
        else{
            for(int i=0;i<items.length();i++){
                JSONObject it = items.optJSONObject(i); if(it == null) continue;
                String name = host.first(it.optString("name"), it.optString("food_name"), it.optString("menu_name"), "Menu");
                int qty = it.optInt("qty", it.optInt("quantity", 1));
                double subtotal = it.optDouble("subtotal", it.optDouble("total", it.optDouble("price",0) * qty));
                LinearLayout r = new LinearLayout(host); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(0, host.dp(7),0,host.dp(7));
                LinearLayout l = new LinearLayout(host); l.setOrientation(LinearLayout.VERTICAL);
                l.addView(host.text(name, 15, "#111827", true));
                l.addView(host.text(qty + "x pesanan", 12, "#64748B", false));
                String optionText = foodItemOptions(it);
                if (!optionText.isEmpty()) {
                    boolean dark = DriverThemeTokens.isDark(host);
                    TextView topping = host.text(optionText, 11, dark ? "#FFE9B5" : "#54370C", true);
                    GradientDrawable fill = new GradientDrawable();
                    fill.setColor(dark ? 0xff645029 : 0xffffdfa4);
                    fill.setCornerRadius(host.dp(9));
                    topping.setBackground(fill);
                    topping.setPadding(host.dp(8), host.dp(3), host.dp(8), host.dp(3));
                    LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, -2);
                    size.topMargin = host.dp(3);
                    size.setMarginEnd(host.dp(6));
                    l.addView(topping, size);
                }
                r.addView(l, new LinearLayout.LayoutParams(0,-2,1));
                r.addView(host.text(host.rupiah(subtotal), 14, "#111827", true));
                c.addView(r);
                Object storedNote = it.opt("note");
                String itemNote = storedNote instanceof String ? (String) storedNote
                        : host.first(it.optString("item_note"), it.optString("customer_note"));
                if (!itemNote.isEmpty()) {
                    TextView instruction = host.text("Catatan menu: " + itemNote, 13, "#334155", false);
                    instruction.setPadding(host.dp(10), 0, host.dp(10), host.dp(6));
                    c.addView(instruction, new LinearLayout.LayoutParams(-1, -2));
                }
            }
        }
        String merchantStatus = host.first(food.optString("merchant_status"), "");
        int cookMinutes = food.optInt("cook_minutes", 0);
        String readyAt = host.first(food.optString("estimated_ready_at"), "");
        if (merchantStatus.isEmpty()) host.rowText(c, "🍳 Dapur", FoodTripPresentation.kitchen(order));
        if(!merchantStatus.isEmpty()){
            String kitchen = "Status merchant: " + merchantStatusLabel(merchantStatus);
            if(cookMinutes > 0) kitchen += " • estimasi " + cookMinutes + " menit";
            host.rowText(c, "🍳 Dapur", kitchen);
        }
        if(!readyAt.isEmpty()) host.rowText(c, "⏱ Siap sekitar", readyAt);
        Object savedNote = food.opt("customer_note");
        String customerNote = savedNote instanceof String ? (String) savedNote
                : host.first(food.optString("note_customer"), food.optString("text"));
        if (customerNote.isEmpty()) customerNote = host.customerNote();
        if (!customerNote.isEmpty()) {
            TextView noteTitle = host.text("Catatan pelanggan", 15, "#0B3A78", true);
            noteTitle.setPadding(0, host.dp(10), 0, host.dp(4));
            c.addView(noteTitle);
            c.addView(host.text(customerNote, 14, "#111827", false), new LinearLayout.LayoutParams(-1, -2));
        }
        host.add(c,0,0,0,host.dp(12));
    }
    String merchantStatusLabel(String raw){
        String s = host.first(raw, "").toLowerCase(Locale.US).trim();
        if(s.equals("merchant_accepted") || s.equals("accepted")) return "Pesanan diterima";
        if(s.equals("preparing") || s.equals("processing")) return "Sedang disiapkan";
        if(s.equals("ready")) return "Pesanan siap diambil";
        if(s.equals("merchant_rejected") || s.equals("rejected")) return "Ditolak merchant";
        return raw;
    }
    String foodItemOptions(JSONObject item){
        if(item == null) return "";
        String direct = host.first(item.optString("options_text"), item.optString("selected_options_text"), "");
        if(!direct.isEmpty()) return direct;
        JSONArray a = item.optJSONArray("selected_options");
        if(a == null) a = item.optJSONArray("options");
        if(a == null || a.length() == 0) return "";
        StringBuilder b = new StringBuilder();
        for(int i=0;i<a.length();i++){
            Object value = a.opt(i);
            String label = "";
            if(value instanceof JSONObject){
                JSONObject o = (JSONObject)value;
                label = host.first(o.optString("name"), o.optString("label"), o.optString("option_name"), o.optString("value"), "");
            }else if(value != null && value != JSONObject.NULL){
                label = String.valueOf(value).trim();
            }
            if(label.isEmpty()) continue;
            if(b.length() > 0) b.append(", ");
            b.append(label);
        }
        return b.toString();
    }
}
