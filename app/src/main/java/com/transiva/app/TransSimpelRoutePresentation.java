package com.transiva.app;

import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;

import org.json.JSONObject;

import java.text.NumberFormat;
import java.util.Locale;

final class TransSimpelRoutePresentation {
    private final TransSimpelRoutePanel host;

    TransSimpelRoutePresentation(TransSimpelRoutePanel host) { this.host = host; }

    void render(JSONObject route, int revision) {
        String state=route.optString("state");
        boolean editable="accepted".equals(state);
        boolean ordered="ordered".equals(state);
        boolean assigned=ordered && route.optBoolean("driver_has_order") && !host.tripEnded();
        if (assigned && host.active) host.tripLocation.start();
        else host.tripLocation.stop();
        JSONObject waitingState=assigned?route.optJSONObject("smart_waiting"):null;
        host.waitingSwitch.bind(waitingState);
        host.waitingText.bind(waitingState);
        String phase=DriverOrderStateMachine.normalize(route.optString("order_status"));
        String next=host.nextStep();
        boolean awaitingCustomer=assigned && !route.optBoolean("regular_trip")
                && "arrived_delivery".equals(phase) && route.optInt("customer_received")!=1;
        boolean showAction=assigned && !route.optBoolean("regular_trip") && (awaitingCustomer || !next.isEmpty());
        host.tripAction.setVisibility(showAction ? View.VISIBLE : View.GONE);
        boolean farePending=route.optJSONObject("location_proposal")!=null;
        host.tripAction.setEnabled(showAction && !awaitingCustomer && !farePending && !host.busy && !host.cancellingFood);
        host.tripAction.setText(awaitingCustomer || farePending ? "Menunggu konfirmasi" : stepLabel(next));
        JSONObject cancel=route.optJSONObject("food_cancel_request");
        boolean awaitingCancellation=cancel!=null && "pending".equals(cancel.optString("state"));
        host.cancelFood.setVisibility(assigned && route.optBoolean("food_can_cancel")
                && !route.optString("assignment_version").isEmpty()
                && DriverOrderCancellationPolicy.canCancel(route.optString("order_status"))?View.VISIBLE:View.GONE);
        host.cancelFood.setEnabled(!host.busy && !host.cancellingFood);
        boolean waiting="waiting_driver".equals(state);
        host.panel.setVisibility(editable || ordered || waiting ? View.VISIBLE : View.GONE);
        String caption="arrived_pickup".equals(phase)?"Tiba di jemput":
                "on_delivery".equals(phase)?"Menuju antar":
                "arrived_delivery".equals(phase) && route.optInt("customer_received")!=1?"Menunggu konfirmasi customer":
                "arrived_delivery".equals(phase)?"Tiba di tujuan":
                "finished".equals(phase)?"Selesai":"Menuju jemput";
        String navigation=assigned?TransSimpelNextPoint.target(route):"";
        if (navigation.startsWith("waypoint_")) caption="Menuju singgah "+navigation.substring(9);
        if (ordered) {
            android.text.SpannableString phaseTitle=new android.text.SpannableString("●  "+caption);
            phaseTitle.setSpan(new android.text.style.ForegroundColorSpan(DriverThemeTokens.accent(host.activity)),0,1,0);
            host.routeTitle.setText(phaseTitle);
        } else host.routeTitle.setText(waiting ? "Pesanan dalam antrean" : "Rute Trans Simpel");
        boolean canShowMap=(ordered || editable || waiting) && (hasLocation(route.optJSONObject("pickup"))
                || hasLocation(route.optJSONObject("delivery")) || hasLocation(route.optJSONObject("driver_position")));
        host.mapToggle.setVisibility(canShowMap?View.VISIBLE:View.GONE);
        host.mapToggle.setText(host.mapExpanded?"Tutup peta":"Buka peta");
        if (canShowMap && host.expanded && host.mapExpanded) host.routeMap.render(route);
        else host.routeMap.removeMap();
        host.briefButton.setVisibility(host.tivaBrief!=null || ordered && !route.optBoolean("regular_trip") ? View.VISIBLE : View.GONE);
        host.briefButton.setText("Rincian pesanan");
        if (awaitingCancellation) host.routeTitle.append("\nPembatalan sedang diperiksa toko");
        if ("food".equals(host.kind()) && !route.optString("merchant_status").isEmpty()) {
            String merchant=route.optString("merchant_status");
            if ("ready".equals(merchant)) host.routeTitle.append("\nPesanan siap diambil");
            if ("preparing".equals(merchant) || "merchant_accepted".equals(merchant)) {
                String ready=route.optString("estimated_ready_at");
                host.routeTitle.append(ready.length()>=16?"\nEstimasi siap "+ready.substring(11,16):"\nToko menyiapkan pesanan");
            }
        }
        boolean hasStop=route.optJSONObject("stop")!=null;
        host.clearStop.setVisibility(editable && hasStop && host.canEditPoint(TransSimpelRoutePanel.STOP)?View.VISIBLE:View.GONE);
        host.clearStop.setEnabled(!host.busy);
        host.clearStop.setContentDescription("Hapus titik singgah");
        long amount=route.optLong("total",0);
        host.widgets.showAddress(host.pickupAddress,"pickup",host.address("pickup"));
        host.widgets.showAddress(host.stopAddress,"stop",host.address("stop"));
        org.json.JSONArray planned=route.optJSONArray("stops");
        boolean multiStop=planned!=null && planned.length()>1;
        ((View)host.stopAddress.getParent()).setVisibility(hasStop && !ordered && !multiStop ? View.VISIBLE : View.GONE);
        renderStops(route,navigation);
        host.addStop.setVisibility((editable || assigned) && host.canEditPoint(TransSimpelRoutePanel.STOP) ? View.VISIBLE : View.GONE);
        host.addStop.setText(editable && hasStop ? "Ubah titik singgah" : "+ Tambah persinggahan");
        host.addStop.setEnabled(!host.busy);
        host.widgets.showAddress(host.deliveryAddress,"delivery",host.address("delivery"));
        for (String point : new String[]{"pickup", "delivery"}) {
            LinearLayout actions = host.pointActions.get(point);
            JSONObject place = route.optJSONObject(point);
            boolean valid = place != null && NavigationTargetPolicy.valid(place.optDouble("lat"), place.optDouble("lng"));
            boolean current=valid && point.equals(navigation);
            View correct = actions.getChildAt(0);
            boolean canCorrect=(assigned || editable) && valid && host.canEditPoint("pickup".equals(point)
                    ? TransSimpelRoutePanel.PICKUP : TransSimpelRoutePanel.DELIVERY);
            correct.setVisibility(canCorrect?View.VISIBLE:View.GONE);
            correct.setEnabled(!host.busy);
            Button link=(Button)actions.getChildAt(1);
            link.setVisibility(current?View.VISIBLE:View.GONE);
            actions.setVisibility(current || canCorrect?View.VISIBLE:View.GONE);
        }
        host.summary.setText(amount>0?(ordered?"Total ":"Estimasi ")+"Rp"
                +NumberFormat.getIntegerInstance(new Locale("id","ID")).format(amount)+host.paymentLabel():"");
        if (!route.optBoolean("regular_trip") && (ordered || editable || waiting)) {
            String kind=host.kind();
            String title="food".equals(kind)?"Pesanan makanan":"shop".equals(kind)?"Daftar belanja":
                    "send".equals(kind)?"Barang kiriman":"Detail perjalanan";
            String detail=host.tivaBrief==null?"":host.tivaBrief.optString("detail").trim();
            if (detail.isEmpty()) detail=route.optString("service_detail").trim();
            String note=route.optString("customer_note").trim();
            if (detail.isEmpty()) detail=note.isEmpty()?"Belum ada catatan tambahan.":note;
            else if (!note.isEmpty() && !detail.equals(note)) detail+="\n"+note;
            host.purchaseHint.bind(title,detail,"food".equals(kind),true);
            host.purchaseHint.setVisibility(View.VISIBLE);
            host.purchaseHint.setOnClickListener(v->TivaSimpelBrief.show(host.activity,host.tivaBrief,route));
            if (amount>0 && "shop".equals(kind)) host.summary.setText("Ongkir Rp"
                    +NumberFormat.getIntegerInstance(new Locale("id","ID")).format(amount)+host.paymentLabel());
        } else host.purchaseHint.setVisibility(View.GONE);
        if (ordered && "food".equals(host.kind()) && route.has("delivery_fee"))
            host.summary.append("\nOngkir Rp"+NumberFormat.getIntegerInstance(new Locale("id","ID")).format(route.optLong("delivery_fee")));
        JSONObject proposal=route.optJSONObject("location_proposal");
        if (proposal!=null) {
            long requested=route.optLong("requested_price");
            NumberFormat money=NumberFormat.getIntegerInstance(new Locale("id","ID"));
            host.summary.append("\nTambahan Rp"+money.format(Math.max(0,requested-amount))+" · Total Rp"+money.format(requested));
            if (proposal.has("new_km") && !proposal.isNull("new_km"))
                host.summary.append(String.format(new Locale("id","ID"),"\n%.1f → %.1f km",proposal.optDouble("old_km"),proposal.optDouble("new_km")));
            host.summary.append("\nMenunggu persetujuan customer");
        } else if (ordered && route.optDouble("distance_km",0)>0) {
            host.summary.append(String.format(new Locale("id","ID")," · %.1f km",route.optDouble("distance_km")));
        }
        if (waiting) host.summary.setText("Pesanan antre sampai perjalanan aktif selesai.");
        if (amount>0 && !waiting) {
            String captionText=host.summary.getText().toString();
            int currency=captionText.indexOf("Rp");
            if (currency>=0) {
                int end=currency+2;
                while (end<captionText.length() && (Character.isDigit(captionText.charAt(end))
                        || captionText.charAt(end)=='.')) end++;
                android.text.SpannableString value=new android.text.SpannableString(captionText);
                value.setSpan(new android.text.style.ForegroundColorSpan(host.dark ? 0xffffcf80 : 0xff80511b),currency,end,0);
                host.summary.setText(value);
            }
        }
        host.summary.setVisibility(waiting || amount>0 ? View.VISIBLE : View.INVISIBLE);
        updateFooter();
        boolean both=route.optJSONObject("pickup")!=null && route.optJSONObject("delivery")!=null;
        host.quoteRetry.setVisibility(editable && both && amount==0 && host.quotedRevision==revision ? View.VISIBLE : View.GONE);
        host.quoteRetry.setEnabled(!host.busy);
    }

    private static boolean hasLocation(JSONObject point) {
        return point!=null && NavigationTargetPolicy.valid(point.optDouble("lat"),point.optDouble("lng"));
    }

    static String stepLabel(String step) {
        switch(step) {
            case "arrived_pickup":return "Tiba di titik jemput";
            case "on_delivery":return "Mulai pengantaran";
            case "arrive_waypoint":return "Tiba di titik singgah";
            case "arrived_delivery":return "Tiba di tujuan";
            case "finished":return "Selesaikan pesanan";
            default:return "";
        }
    }

    void updateFooter() {
        host.tripFooter.setVisibility(host.summary.getVisibility()==View.VISIBLE || host.tripAction.getVisibility()==View.VISIBLE
                ? View.VISIBLE : View.GONE);
    }

    private void renderStops(JSONObject route,String navigation) {
        host.activeStops.removeAllViews();
        JSONObject ecosystem=route.optJSONObject("ecosystem");
        org.json.JSONArray stops=ecosystem==null?null:ecosystem.optJSONArray("waypoints");
        if (stops==null) {
            stops=route.optJSONArray("stops");
            if (stops==null || stops.length()<2 || "ordered".equals(route.optString("state"))) return;
        }
        for (int i=0;i<stops.length();i++) {
            JSONObject point=stops.optJSONObject(i);
            if (point==null) continue;
            int sequence=point.optInt("sequence",i+1);
            String key="waypoint_"+sequence;
            String status=TransSimpelNextPoint.statusLabel(point);
            String title="Singgah "+sequence+(status.isEmpty()?"":" · "+status);
            boolean current=key.equals(navigation) && NavigationTargetPolicy.valid(
                    point.optDouble("latitude"),point.optDouble("longitude"));
            host.widgets.stopRow(host.activeStops,title,point.optString("address"),
                    current?()->host.navigate(key):null);
        }
    }
}
