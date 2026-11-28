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
import com.google.android.gms.maps.model.MapStyleOptions;

final class TransivaMapLayers {
    private static final String BUTTON = "transiva_map_layers";
    private TransivaMapLayers() {}

    static void install(FrameLayout host, GoogleMap map) {
        Context context = host.getContext();
        SharedPreferences preferences = context.getSharedPreferences("transiva_map_layers", Context.MODE_PRIVATE);
        boolean dark = DriverThemeTokens.isDark(context);
        boolean satellite = preferences.getBoolean("satellite", false);
        apply(context, map, dark, satellite);

        View existing = host.findViewWithTag(BUTTON);
        if (existing != null) host.removeView(existing);
        ImageButton button = new ImageButton(context);
        button.setTag(BUTTON);
        button.setImageResource(R.drawable.ic_map_layers);
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setImageTintList(ColorStateList.valueOf(dark ? 0xffe8f2ff : 0xff164676));
        GradientDrawable surface = new GradientDrawable();
        surface.setColor(dark ? 0xff142337 : 0xfff5faff);
        surface.setCornerRadius(dp(context, 14));
        surface.setStroke(dp(context, 1), dark ? 0xff46627c : 0xffcedeed);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x406799ea), surface, null));
        button.setElevation(dp(context, 5));
        describe(button, satellite);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(dp(context, 48), dp(context, 48),
                Gravity.TOP | Gravity.END);
        params.topMargin = dp(context, 10);
        params.setMarginEnd(dp(context, 10));
        host.addView(button, params);
        button.setOnClickListener(v -> {
            boolean next = map.getMapType() != GoogleMap.MAP_TYPE_HYBRID;
            apply(context, map, DriverThemeTokens.isDark(context), next);
            preferences.edit().putBoolean("satellite", next).apply();
            describe(button, next);
        });
    }

    static void apply(Context context, GoogleMap map, boolean dark, boolean satellite) {
        map.setMapType(satellite ? GoogleMap.MAP_TYPE_HYBRID : GoogleMap.MAP_TYPE_NORMAL);
        if (!satellite) {
            map.setMapStyle(dark ? MapStyleOptions.loadRawResourceStyle(context, R.raw.google_map_dark) : null);
        }
    }

    static void moveBelowHeader(FrameLayout host, int top) {
        View button = host.findViewWithTag(BUTTON);
        if (button == null) return;
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) button.getLayoutParams();
        if (params.topMargin == top) return;
        params.topMargin = top;
        button.setLayoutParams(params);
    }

    private static void describe(ImageButton button, boolean satellite) {
        button.setSelected(satellite);
        String label = satellite ? "Tampilkan peta standar" : "Tampilkan peta satelit";
        button.setContentDescription(label);
        if (android.os.Build.VERSION.SDK_INT >= 26) button.setTooltipText(label);
    }

    private static int dp(Context context, int size) {
        return Math.round(size * context.getResources().getDisplayMetrics().density);
    }
}
