package com.transiva.app;

import android.content.Context;
import android.util.Log;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.GoogleMapOptions;
import com.google.android.gms.maps.model.MapStyleOptions;
import com.google.android.gms.maps.model.MapColorScheme;

/** Visual-only policy. No positioning, camera listener, route or order mutations. */
final class PremiumMapStyle {
    private PremiumMapStyle() {}
    private static final java.util.WeakHashMap<GoogleMap,Integer> STYLES=new java.util.WeakHashMap<>();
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
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("buildings_3d_v51", true);
    }
    static void setBuildings3d(Context context, boolean enabled) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("buildings_3d_v51", enabled).apply();
    }
    static void apply(Context context,GoogleMap map,boolean dark){apply(context,map,dark,true);}
    static void apply(Context context,GoogleMap map,boolean dark,boolean supplemental){
        if(map==null)return;
        if(map.getMapType()!=GoogleMap.MAP_TYPE_NORMAL){STYLES.remove(map);PremiumBuildingTiles.apply(context,map,dark,false);return;}
        cameraIdle(context,map,dark);
        try{map.setBuildingsEnabled(cloud(context)||buildings3d(context));}catch(RuntimeException ignored){}
        PremiumBuildingTiles.apply(context,map,dark,supplemental);
    }
    /** Hysteresis and cached styles: change POI density only once after a zoom band crossing. */
    static void cameraIdle(Context context,GoogleMap map,boolean dark){
        if(map==null||map.getMapType()!=GoogleMap.MAP_TYPE_NORMAL)return;
        Integer before=STYLES.get(map);
        int key;
        try{
            if(cloud(context)){
                key=dark?11:10;
                if(before!=null&&before==key)return;
                map.setMapColorScheme(dark?MapColorScheme.DARK:MapColorScheme.LIGHT);
            }else{
                float z=map.getCameraPosition().zoom;
                boolean wasCompact=before!=null&&(before==1||before==3);
                boolean compact=wasCompact?z<16.2f:z<15.7f;
                key=(dark?2:0)+(compact?1:0);
                if(before!=null&&before==key)return;
                int res=dark?(compact?R.raw.google_map_dark_compact:R.raw.google_map_dark)
                        :(compact?R.raw.google_map_premium_compact:R.raw.google_map_premium);
                if(!map.setMapStyle(MapStyleOptions.loadRawResourceStyle(context,res)))return;
            }
            STYLES.put(map,key);
        }catch(RuntimeException e){Log.w("PremiumMapStyle","Visual style unavailable",e);}
    }
}
