package com.transiva.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.GoogleMapOptions;
import com.google.android.gms.maps.model.MapStyleOptions;
import com.google.android.gms.maps.model.MapColorScheme;

/** Visual-only policy. No positioning, camera listener, route or order mutations. */
final class PremiumMapStyle {
    private PremiumMapStyle() {}
    private static final String PREFS = "transiva_map_layers";
    static boolean cloud(Context context) {
        return !context.getString(R.string.transiva_premium_map_id).trim().isEmpty();
    }
    static GoogleMapOptions options(Context context) {
        GoogleMapOptions options = new GoogleMapOptions();
        String id = context.getString(R.string.transiva_premium_map_id).trim();
        if (!id.isEmpty()) options.mapId(id);
        return options;
    }
    static boolean buildings3d(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("buildings_3d", false);
    }
    static void setBuildings3d(Context context, boolean enabled) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("buildings_3d", enabled).apply();
    }
    static void apply(Context context, GoogleMap map, boolean dark) {
        if (map == null) return;
        boolean normal = map.getMapType() == GoogleMap.MAP_TYPE_NORMAL;
        if (normal) {
            try {
                if (cloud(context)) {
                    // Never combine cloud and legacy JSON styling on this map.
                    map.setMapColorScheme(dark ? MapColorScheme.DARK : MapColorScheme.LIGHT);
                } else {
                    boolean valid = map.setMapStyle(MapStyleOptions.loadRawResourceStyle(context,
                            dark ? R.raw.google_map_dark : R.raw.google_map_premium));
                    if (!valid) Log.w("PremiumMapStyle", "Bundled visual style rejected by renderer");
                }
            } catch (RuntimeException e) {
                Log.w("PremiumMapStyle", "Visual style unavailable", e);
            }
            // Cloud footprint/3D is selected in the Cloud editor. Native 3D toggle is local-mode only.
            try { map.setBuildingsEnabled(cloud(context) || buildings3d(context)); }
            catch (RuntimeException ignored) {}
        }
        PremiumBuildingTiles.apply(context, map, dark, normal && (cloud(context) || !buildings3d(context)));
    }
}
