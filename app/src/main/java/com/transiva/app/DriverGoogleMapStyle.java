package com.transiva.app;

import android.content.Context;
import com.google.android.gms.maps.GoogleMap;

final class DriverGoogleMapStyle {
    private DriverGoogleMapStyle() { }

    static void apply(Context context, GoogleMap map) {
        if (map == null) return;
        PremiumMapStyle.apply(context, map, DriverThemeTokens.isDark(context));
    }
}
