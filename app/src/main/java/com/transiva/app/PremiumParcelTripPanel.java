package com.transiva.app;
import android.view.*;
import android.widget.*;

final class PremiumParcelTripPanel {
    static void bind(DriverTripActivity host,LinearLayout dock){
        LinearLayout box=new LinearLayout(host);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(host.dp(4),host.dp(3),host.dp(4),host.dp(5));
        LinearLayout row=new LinearLayout(host);row.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=host.text(DeliveryTripPresentation.summary(host.order),13,"#0B3A78",true);title.setSingleLine(true);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(title,new LinearLayout.LayoutParams(0,-2,1));title.setGravity(Gravity.CENTER_VERTICAL);
        TextView details=host.text(DeliveryTripPresentation.shop(host.order)?"Daftar belanja ›":"Detail ›",11,"#0B3A78",true);details.setGravity(Gravity.CENTER);
        row.addView(details,new LinearLayout.LayoutParams(-2,-2));box.setMinimumHeight(host.dp(48));box.setFocusable(true);box.setOnClickListener(v->host.showPremiumDetails());box.addView(row);
        String payment=FoodTripPresentation.payment(host.order);
        LinearLayout metrics=new LinearLayout(host);metrics.setGravity(Gravity.CENTER_VERTICAL);
        if(DeliveryTripPresentation.shop(host.order)){
            double ref=DeliveryTripPresentation.reference(host.order);
            LinearLayout column=new LinearLayout(host);column.setOrientation(LinearLayout.VERTICAL);
            column.addView(host.text("Referensi barang",11,"#64748B",false));
            column.addView(host.text(Double.isFinite(ref)?FoodTripPresentation.money(ref):"Lihat daftar",13,"#0B3A78",true));
            metrics.addView(column,new LinearLayout.LayoutParams(0,-2,1));
        }else{
            TextView note=host.text(FoodTripPresentation.first(DeliveryTripPresentation.note(host.order),"Lihat catatan paket"),12,"#64748B",false);note.setMaxLines(2);note.setEllipsize(android.text.TextUtils.TruncateAt.END);box.addView(note);
        }
        LinearLayout fee=new LinearLayout(host);fee.setOrientation(LinearLayout.VERTICAL);
        fee.addView(host.text("Ongkir",11,"#64748B",false));
        fee.addView(host.text(FoodTripPresentation.money(host.optDouble("price","fare","total")),13,"#0B3A78",true));
        metrics.addView(fee,new LinearLayout.LayoutParams(0,-2,1));
        TextView badge=host.text(payment,11,"Tunai".equals(payment)?"#92400E":"#0B3A78",true);
        badge.setPadding(host.dp(6),host.dp(2),host.dp(6),host.dp(2));
        badge.setTextColor(TripChrome.ink(host));
        badge.setBackground(DriverNavigationUi.roundRect(DriverThemeTokens.surfaceAlt(host),host.dp(8)));metrics.addView(badge);
        box.addView(metrics);
        TextView hint=host.text(DeliveryTripPresentation.shop(host.order)?"Harga barang mengikuti struk toko":"Tunai".equals(payment)?"Tagih pelanggan":"Rp0 ditagih pelanggan",11,"#64748B",false);hint.setPadding(0,host.dp(2),0,host.dp(2));box.addView(hint);
        View divider = new View(host);
        divider.setBackgroundColor(DriverThemeTokens.border(host));
        box.addView(divider, new LinearLayout.LayoutParams(-1, host.dp(1)));
        dock.addView(box, 0, new LinearLayout.LayoutParams(-1, -2));
    }
}
