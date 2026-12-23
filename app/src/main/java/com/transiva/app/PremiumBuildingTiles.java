package com.transiva.app;

import android.content.Context;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.model.Tile;
import com.google.android.gms.maps.model.TileOverlay;
import com.google.android.gms.maps.model.TileOverlayOptions;
import com.google.android.gms.maps.model.TileProvider;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.WeakHashMap;

/** Optional independently sourced, transparent footprints. Google SDK requests
 * tiles only for the visible viewport on background threads; no GPS or order API. */
final class PremiumBuildingTiles {
    private static final WeakHashMap<GoogleMap, State> overlays = new WeakHashMap<>();
    private static final String ROOT = "https://transiva.my.id/server/premium_building_tiles/";
    private static final java.util.concurrent.Semaphore REQUESTS = new java.util.concurrent.Semaphore(3);
    private static final class State {
        final TileOverlay overlay;
        final boolean dark;
        State(TileOverlay overlay, boolean dark) { this.overlay=overlay; this.dark=dark; }
    }
    private PremiumBuildingTiles() {}
    static void apply(Context context, GoogleMap map, boolean dark, boolean show) {
        show = show && context.getResources().getBoolean(R.bool.transiva_supplemental_buildings);
        State state=overlays.get(map);
        if (!show || (state!=null && state.dark!=dark)) {
            if (state!=null) {
                try { state.overlay.remove(); } catch (RuntimeException ignored) {}
                overlays.remove(map);
            }
            state=null;
        }
        if (!show || state!=null) return;
        try {
            TileOverlay overlay=map.addTileOverlay(new TileOverlayOptions()
                    .tileProvider((x,y,z)->tile(x,y,z,dark)).zIndex(-10f).fadeIn(true));
            if (overlay!=null) overlays.put(map,new State(overlay,dark));
        } catch (RuntimeException ignored) {}
    }
    static void installAttribution(android.widget.FrameLayout host, GoogleMap map) {
        final String tag = "transiva_footprint_attribution";
        android.view.View old=host.findViewWithTag(tag);
        if(old!=null) host.removeView(old);
        if(!overlays.containsKey(map)) return;
        android.widget.TextView label=new android.widget.TextView(host.getContext());
        label.setTag(tag);
        label.setText(R.string.transiva_building_attribution);
        label.setTextSize(10);
        label.setTextColor(0xff233c51);
        label.setBackgroundColor(0xeef8fbff);
        label.setPadding(6,2,6,2);
        android.widget.FrameLayout.LayoutParams lp=new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin=4;
        host.addView(label,lp);
    }
    static void forget(GoogleMap map) {
        State state=overlays.remove(map);
        if (state!=null) try { state.overlay.remove(); } catch (RuntimeException ignored) {}
    }
    private static Tile tile(int x,int y,int z,boolean dark) {
        if(z<17 || z>20 || x<0 || y<0 || x>=(1<<z) || y>=(1<<z)) return TileProvider.NO_TILE;
        HttpURLConnection connection=null;
        boolean acquired=false;
        try {
            acquired=REQUESTS.tryAcquire(3000,java.util.concurrent.TimeUnit.MILLISECONDS);
            if(!acquired) return null; // transient busy: allow SDK retry
            connection=(HttpURLConnection)new URL(ROOT+(dark?"dark":"light")+"/"+z+"/"+x+"/"+y+".png").openConnection();
            connection.setConnectTimeout(2500);
            connection.setReadTimeout(3500);
            connection.setInstanceFollowRedirects(false);
            int status=connection.getResponseCode();
            if(status==404 || status==204) return TileProvider.NO_TILE;
            if(status!=200) return null;
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            try(InputStream stream=connection.getInputStream()) {
                byte[] chunk=new byte[4096];
                for(int n;(n=stream.read(chunk))!=-1;) {
                    if(out.size()+n>262144) return TileProvider.NO_TILE;
                    out.write(chunk,0,n);
                }
            }
            byte[] png=out.toByteArray();
            if(png.length<24 || png[0]!=(byte)137 || png[1]!=80 || png[2]!=78 || png[3]!=71) return TileProvider.NO_TILE;
            // Restrict to the published 256px PNG tile dimensions.
            if(png[16]!=0 || png[17]!=0 || png[18]!=1 || png[19]!=0 ||
               png[20]!=0 || png[21]!=0 || png[22]!=1 || png[23]!=0) return TileProvider.NO_TILE;
            return new Tile(256,256,png);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception ignored) {
            return null;
        } finally {
            if(connection!=null) connection.disconnect();
            if(acquired) REQUESTS.release();
        }
    }
}
