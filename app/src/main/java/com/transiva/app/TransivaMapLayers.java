package com.transiva.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;

import com.google.android.gms.maps.GoogleMap;

final class TransivaMapLayers {
    private static final String GLOBAL_CHAT = "transiva_map_global_chat";
    private static final String BUTTON = "transiva_map_layers";
    private TransivaMapLayers() {}

    static void install(FrameLayout host, GoogleMap map) {
        install(host,map,false);
    }

    static void install(FrameLayout host, GoogleMap map,boolean defaultSatellite) {
        install(host,map,defaultSatellite,null);
    }
    static void install(FrameLayout host, GoogleMap map,boolean defaultSatellite,Runnable onLayerChanged) {
        Context context = host.getContext();
        SharedPreferences preferences = context.getSharedPreferences("transiva_map_layers", Context.MODE_PRIVATE);
        boolean dark = DriverThemeTokens.isDark(context);
        boolean satellite = preferences.getBoolean("satellite_v51", false);
        apply(context, map, dark, satellite);

        View existing = host.findViewWithTag(BUTTON);
        if (existing != null) host.removeView(existing);
        ImageButton button = new ImageButton(context);
        button.setTag(BUTTON);
        button.setImageResource(R.drawable.ic_map_layers);
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setImageTintList(ColorStateList.valueOf(dark ? 0xffe8f2ff : 0xff164676));
        styleMapButton(context, button, dark);
        describe(button, satellite);
        FrameLayout.LayoutParams params = controlsLayout(context);
        params.topMargin = dp(context, 10);
        host.addView(button, params);
        PremiumBuildingTiles.installAttribution(host, map);
        // Screens with their own camera-idle callbacks call cameraIdle inside those callbacks.
        map.setOnCameraIdleListener(()->PremiumMapStyle.cameraIdle(context,map,DriverThemeTokens.isDark(context)));
        map.setOnPoiClickListener(place -> {
            if (place.name != null && !place.name.trim().isEmpty()) {
                android.widget.Toast.makeText(context, place.name, android.widget.Toast.LENGTH_SHORT).show();
            }
        });
        button.setOnLongClickListener(v -> {
            boolean cloud = PremiumMapStyle.cloud(context);
            String[] items = cloud
                    ? new String[]{"Standar Premium", "Satelit"}
                    : new String[]{"Bangunan 3D (Default)", "Standar Premium (2D)", "Satelit"};
            int checked = map.getMapType() == GoogleMap.MAP_TYPE_HYBRID ? items.length - 1
                    : (!cloud && !PremiumMapStyle.buildings3d(context) ? 1 : 0);
            new android.app.AlertDialog.Builder(context).setTitle("Tampilan peta")
                    .setSingleChoiceItems(items, checked, (dialog, which) -> {
                        dialog.dismiss();
                        boolean next = which == items.length - 1;
                        if (!cloud && !next) PremiumMapStyle.setBuildings3d(context, which == 0);
                        apply(context, map, DriverThemeTokens.isDark(context), next);
                        preferences.edit().putBoolean("satellite_v51", next).apply();
                        describe(button, next);
                        PremiumBuildingTiles.installAttribution(host, map);
                        if (onLayerChanged != null) onLayerChanged.run();
                    }).setNeutralButton(PremiumBuildingTiles.adaptiveEnabled(context) ? "Detail: ON" : "Detail: OFF", (dialog, which) -> {
                        PremiumBuildingTiles.toggleAdaptive(context);
                        apply(context,map,DriverThemeTokens.isDark(context),map.getMapType()==GoogleMap.MAP_TYPE_HYBRID);
                        PremiumBuildingTiles.installAttribution(host,map);
                    }).setNegativeButton("Tutup", null).show();
            return true;
        });
        button.setOnClickListener(v -> {
            boolean next = map.getMapType() != GoogleMap.MAP_TYPE_HYBRID;
            apply(context, map, DriverThemeTokens.isDark(context), next);
            preferences.edit().putBoolean("satellite_v51", next).apply();
            describe(button, next);
            PremiumBuildingTiles.installAttribution(host, map);
            if(onLayerChanged!=null)onLayerChanged.run();
        });
    }

    static void installGlobalChat(FrameLayout host, android.app.Activity activity, boolean compact) {
        View existing = host.findViewWithTag(GLOBAL_CHAT);
        if (existing != null) host.removeView(existing);
        ImageButton button = new ImageButton(activity);
        button.setTag(GLOBAL_CHAT);
        button.setContentDescription("Buka Chat Global");
        if (android.os.Build.VERSION.SDK_INT >= 26) button.setTooltipText("Chat Global");
        if (compact) styleTripButton(activity, button, R.drawable.ic_food_chat);
        else {
            boolean dark = DriverThemeTokens.isDark(activity);
            button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            button.setImageResource(R.drawable.ic_food_chat);
            button.setImageTintList(ColorStateList.valueOf(dark ? 0xffe8f2ff : 0xff164676));
            styleMapButton(activity, button, dark);
        }
        button.setOnClickListener(v -> DriverGlobalChatBubble.openChat(activity));
        View layer = host.findViewWithTag(BUTTON);
        FrameLayout.LayoutParams params = controlsLayout(activity);
        int layerTop = layer == null ? dp(activity, 10) : ((FrameLayout.LayoutParams) layer.getLayoutParams()).topMargin;
        params.topMargin = layerTop + dp(activity, 52);
        host.addView(button, params);
    }

    private static void styleMapButton(Context context, ImageButton button, boolean dark) {
        GradientDrawable surface = new GradientDrawable();
        surface.setColor(dark ? 0xff142337 : 0xfff5faff);
        surface.setCornerRadius(dp(context, 14));
        surface.setStroke(dp(context, 1), dark ? 0xff46627c : 0xffcedeed);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x406799ea), surface, null));
        button.setElevation(dp(context, 5));
    }

    private static FrameLayout.LayoutParams controlsLayout(Context context) {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(dp(context, 48), dp(context, 48),
                Gravity.TOP | Gravity.END);
        params.setMarginEnd(dp(context, 10));
        return params;
    }

    static void useTripStyle(FrameLayout host) {
        View layer = host.findViewWithTag(BUTTON);
        if (!(layer instanceof ImageButton)) return;
        styleTripButton(host.getContext(), (ImageButton) layer, R.drawable.ic_map_layers);
    }

    static void useSimpelStyle(FrameLayout host) {
        useTripStyle(host);
        View view=host.findViewWithTag(BUTTON);
        if (!(view instanceof ImageButton)) return;
        Context context=host.getContext();
        ((ImageButton)view).setImageDrawable(TripChrome.icon(context,R.drawable.ic_map_layers,18,TripChrome.ink(context)));
        int inset=dp(context,6);
        view.setBackground(new android.graphics.drawable.InsetDrawable(view.getBackground(),inset));
        view.setPadding(dp(context,15),dp(context,15),dp(context,15),dp(context,15));
        view.setElevation(0f);
    }

    private static void styleTripButton(Context context, ImageButton button, int icon) {
        button.setImageTintList(null);
        button.setImageDrawable(TripChrome.icon(context, icon, 20, TripChrome.ink(context)));
        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int padding = dp(context, 14);
        button.setBackground(TripChrome.control(context, DriverThemeTokens.surface(context),
                DriverThemeTokens.border(context), 11, 4));
        button.setPadding(padding, padding, padding, padding);
    }

    static void apply(Context context, GoogleMap map, boolean dark, boolean satellite) {
        int target=satellite?GoogleMap.MAP_TYPE_HYBRID:GoogleMap.MAP_TYPE_NORMAL;
        // Tile style only. Do not reset camera or remove polylines.
        if(map.getMapType()!=target)map.setMapType(target);
        PremiumMapStyle.apply(context, map, dark);
    }

    static void useDashboardStyle(FrameLayout host, int top) {
        dashboardButton(host, BUTTON, R.drawable.ic_map_layers, top);
        dashboardButton(host, GLOBAL_CHAT, R.drawable.ic_food_chat, top + dp(host.getContext(), 54));
        PremiumBuildingTiles.positionAttribution(host);
    }

    private static void dashboardButton(FrameLayout host, String tag, int icon, int top) {
        View view = host.findViewWithTag(tag);
        if (!(view instanceof ImageButton)) return;
        Context context = host.getContext();
        DriverDashboardControls.style(context, (ImageButton) view, icon);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(dp(context, 46), dp(context, 46), Gravity.TOP | Gravity.END);
        params.setMarginEnd(dp(context, 12));
        params.topMargin = top;
        view.setLayoutParams(params);
    }

    static void moveBelowHeader(FrameLayout host, int top) {
        View button = host.findViewWithTag(BUTTON);
        int end = dp(host.getContext(), 10);
        place(button, top, end);
        place(host.findViewWithTag(GLOBAL_CHAT), top + dp(host.getContext(), 52), end);
        PremiumBuildingTiles.positionAttribution(host);
    }

    static void moveAboveDock(FrameLayout host, int minTop, int bottom) {
        Context context = host.getContext();
        int size = dp(context, 48);
        int gap = dp(context, 3);
        int end = dp(context, 10);
        int followTop = host.getHeight() - bottom;
        int chatTop = followTop - size - gap;
        int layerTop = chatTop - size - gap;
        if (layerTop >= minTop) {
            place(host.findViewWithTag(BUTTON), layerTop, end);
            place(host.findViewWithTag(GLOBAL_CHAT), chatTop, end);
        } else {
            // In a short viewport keep each 48 dp control on the same row as recenter.
            place(host.findViewWithTag(BUTTON), Math.max(0, followTop), end + size * 2);
            place(host.findViewWithTag(GLOBAL_CHAT), Math.max(0, followTop), end + size);
        }
        PremiumBuildingTiles.positionAttribution(host);
    }

    private static void place(View button, int top, int end) {
        if (button == null) return;
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) button.getLayoutParams();
        if (params.topMargin == top && params.getMarginEnd() == end) return;
        params.topMargin = top;
        params.setMarginEnd(end);
        button.setLayoutParams(params);
    }

    private static void describe(ImageButton button, boolean satellite) {
        button.setSelected(satellite);
        String label = satellite ? "Tampilkan peta standar; tahan untuk pilihan" : "Tampilkan peta satelit; tahan untuk pilihan";
        button.setContentDescription(label);
        if (android.os.Build.VERSION.SDK_INT >= 26) button.setTooltipText(label);
    }

    private static int dp(Context context, int size) {
        return Math.round(size * context.getResources().getDisplayMetrics().density);
    }
}
