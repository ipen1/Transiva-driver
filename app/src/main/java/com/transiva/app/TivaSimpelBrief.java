package com.transiva.app;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

final class TivaSimpelBrief {
    private TivaSimpelBrief() {}

    static void show(Activity activity, JSONObject brief, JSONObject route) {
        if (brief==null && route==null) return;
        TransSimpelRouteWidgets widgets=new TransSimpelRouteWidgets(activity);
        int space=widgets.dp(14);
        LinearLayout card=column(activity);
        card.setPadding(space,widgets.dp(10),space,widgets.dp(6));
        android.graphics.drawable.GradientDrawable shell=widgets.surface(
                DriverThemeTokens.surface(activity),DriverThemeTokens.border(activity));
        int radius=widgets.dp(24);
        shell.setCornerRadii(new float[]{radius,radius,radius,radius,0,0,0,0});
        card.setBackground(shell);

        View grip=new View(activity);
        grip.setBackground(widgets.surface(DriverThemeTokens.border(activity),0));
        LinearLayout.LayoutParams gripSize=new LinearLayout.LayoutParams(widgets.dp(32),widgets.dp(4));
        gripSize.gravity=Gravity.CENTER_HORIZONTAL;
        gripSize.bottomMargin=widgets.dp(8);
        card.addView(grip,gripSize);

        String kind=value(brief,"kind");
        if (kind.isEmpty()) kind=value(route,"service_kind");
        TextView title=text(activity,"Detail perjalanan",17,true);
        title.setPadding(0,widgets.dp(3),0,widgets.dp(4));
        card.addView(title);
        TextView service=text(activity,serviceLabel(kind),12,true);
        service.setTextColor(DriverThemeTokens.accent(activity));
        service.setBackground(widgets.surface(DriverThemeTokens.surfaceAlt(activity),0));
        service.setPadding(widgets.dp(8),widgets.dp(3),widgets.dp(8),widgets.dp(3));
        card.addView(service,new LinearLayout.LayoutParams(-2,-2));

        ScrollView scroll=new ScrollView(activity) {
            @Override protected void onMeasure(int widthSpec,int heightSpec) {
                int height=widgets.dp(getResources().getConfiguration().screenHeightDp);
                int cap=Math.max(widgets.dp(56),Math.round(height*.56f));
                if (MeasureSpec.getMode(heightSpec)!=MeasureSpec.UNSPECIFIED) cap=Math.min(cap,MeasureSpec.getSize(heightSpec));
                super.onMeasure(widthSpec,MeasureSpec.makeMeasureSpec(cap,MeasureSpec.AT_MOST));
            }
        };
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        LinearLayout body=column(activity);
        body.setPadding(0,widgets.dp(5),0,0);
        scroll.addView(body,new ScrollView.LayoutParams(-1,-2));
        card.addView(scroll,new LinearLayout.LayoutParams(-1,-2));

        addPoint(activity,widgets,body,"pickup","shop".equals(kind)?"Tempat belanja":"Jemput",address(route,brief,"pickup"));
        JSONArray stops=stops(route,brief);
        for (int i=0;stops!=null && i<stops.length();i++) {
            JSONObject stop=stops.optJSONObject(i);
            if (stop==null) continue;
            addPoint(activity,widgets,body,"stop","Singgah "+stop.optInt("sequence",i+1),value(stop,"address"));
        }
        addPoint(activity,widgets,body,"delivery","Antar",address(route,brief,"delivery"));
        addOrderInfo(activity,widgets,body,brief,route,kind);

        Dialog dialog=new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        Button close=widgets.button("Tutup",dialog::dismiss);
        widgets.styleSecondary(close,false);
        LinearLayout.LayoutParams action=new LinearLayout.LayoutParams(-1,-2);
        action.topMargin=widgets.dp(6);
        card.addView(close,action);
        dialog.setContentView(card);
        dialog.show();
        Window window=dialog.getWindow();
        if (window!=null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(.48f);
            int width=widgets.dp(activity.getResources().getConfiguration().screenWidthDp);
            window.setGravity(Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
            window.setLayout(Math.max(1,Math.min(widgets.dp(540),width)),-2);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
    }

    private static void addOrderInfo(Activity activity,TransSimpelRouteWidgets widgets,LinearLayout body,
                                     JSONObject brief,JSONObject route,String kind) {
        String detail=value(brief,"detail");
        if (detail.isEmpty()) detail=value(route,"service_detail");
        if (!detail.isEmpty()) {
            String heading="food".equals(kind)?"Pesanan makanan":"send".equals(kind)?"Barang kiriman":
                    "shop".equals(kind)?"Daftar belanja":"Catatan perjalanan";
            TransSimpelOrderCard summary=new TransSimpelOrderCard(activity,widgets);
            summary.bind(heading,detail,"food".equals(kind),false);
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,-2);
            size.topMargin=widgets.dp(8);
            body.addView(summary,size);
        }
        JSONObject eta=route==null?null:route.optJSONObject("delivery_estimate");
        if (eta==null && brief!=null) eta=brief.optJSONObject("delivery_estimate");
        if (eta!=null && eta.optInt("travel_min")>0) {
            String basis="straight_line_estimate".equals(eta.optString("basis"))?"garis lurus":"lewat jalan";
            addSection(activity,widgets,body,"Estimasi antar",eta.optString("distance_km")+" km "+basis
                    +" · "+eta.optInt("travel_min")+"–"+eta.optInt("travel_max")+" menit. Waktu siapkan makanan terpisah.");
        }
        String recipient=value(brief,"receiver_name"), phone=value(brief,"receiver_phone");
        if (!recipient.isEmpty() || !phone.isEmpty()) {
            addSection(activity,widgets,body,"Penerima",recipient+(recipient.isEmpty() || phone.isEmpty()?"":" · ")+phone);
        }
        String notes=value(route,"customer_note");
        if (!notes.isEmpty() && !notes.equals(detail)) addSection(activity,widgets,body,"Catatan pelanggan",notes);
    }

    private static void addPoint(Activity activity,TransSimpelRouteWidgets widgets,LinearLayout parent,
                                 String key,String title,String address) {
        LinearLayout row=new LinearLayout(activity);
        View marker=widgets.routeMarker(key);
        marker.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(marker,new LinearLayout.LayoutParams(widgets.dp(20),-1));
        LinearLayout labels=column(activity);
        labels.setPadding(widgets.dp(4),widgets.dp(5),0,widgets.dp(5));
        TextView label=text(activity,title,13,true);
        label.setTextColor(widgets.pointAccent(key));
        labels.addView(label);
        TextView line=text(activity,address.isEmpty()?"Belum diatur":address,13,false);
        line.setTextIsSelectable(true);
        labels.addView(line);
        row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        parent.addView(row,new LinearLayout.LayoutParams(-1,-2));
    }

    private static void addSection(Activity activity,TransSimpelRouteWidgets widgets,LinearLayout body,
                                   String title,String value) {
        TextView label=text(activity,title,13,true);
        label.setPadding(0,widgets.dp(8),0,widgets.dp(2));
        body.addView(label);
        TextView copy=text(activity,value,13,false);
        copy.setTextIsSelectable(true);
        body.addView(copy);
    }

    private static JSONArray stops(JSONObject route,JSONObject brief) {
        JSONObject ecosystem=route==null?null:route.optJSONObject("ecosystem");
        JSONArray points=ecosystem==null?null:ecosystem.optJSONArray("waypoints");
        if (points==null && route!=null) points=route.optJSONArray("stops");
        if (points==null && brief!=null) points=brief.optJSONArray("stops");
        if (points==null && route!=null && route.optJSONObject("stop")!=null) {
            points=new JSONArray().put(route.optJSONObject("stop"));
        }
        return points;
    }

    private static String serviceLabel(String kind) {
        switch (kind) {
            case "ride": return "Ojek";
            case "food": return "Makanan";
            case "send": return "Kirim barang";
            case "shop": return "Belanja";
            default: return "Trans Simpel";
        }
    }

    private static LinearLayout column(Activity activity) {
        LinearLayout column=new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private static TextView text(Activity activity,String copy,int size,boolean bold) {
        TextView view=new TextView(activity);
        view.setText(copy);
        view.setTextSize(size);
        view.setTextColor(DriverThemeTokens.textPrimary(activity));
        if (bold) view.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        return view;
    }

    private static String value(JSONObject object,String key) {
        return object==null || object.isNull(key)?"":object.optString(key).trim();
    }

    private static String address(JSONObject route,JSONObject brief,String kind) {
        String live=value(route==null?null:route.optJSONObject(kind),"address");
        return !live.isEmpty() || brief==null?live:value(brief.optJSONObject(kind),"address");
    }
}
