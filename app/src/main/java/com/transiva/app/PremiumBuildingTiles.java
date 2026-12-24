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
import java.util.WeakHashMap;

/** Optional independently sourced, transparent footprints. Google SDK requests
 * tiles only for the visible viewport on background threads; no GPS or order API. */
final class PremiumBuildingTiles {
    private static final WeakHashMap<GoogleMap, State> overlays = new WeakHashMap<>();
    private static final String ROOT = "https://transiva.my.id/server/premium_building_tiles/";
    private static final java.util.concurrent.Semaphore REQUESTS = new java.util.concurrent.Semaphore(3);
    private static final String PREFS="transiva_map_layers";
    private static final String ATTRIBUTION="transiva_footprint_attribution";
    private static final class State {
        final TileOverlay overlay;
        final boolean dark,openEnabled,customEnabled,native3d;
        State(TileOverlay overlay,boolean dark,boolean openEnabled,boolean customEnabled,boolean native3d){
            this.overlay=overlay;this.dark=dark;this.openEnabled=openEnabled;this.customEnabled=customEnabled;this.native3d=native3d;
        }
    }
    private PremiumBuildingTiles() {}
    static boolean adaptiveEnabled(Context context){
        return context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getBoolean("adaptive_buildings_v51",true);
    }
    static void toggleAdaptive(Context context){
        context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit()
                .putBoolean("adaptive_buildings_v51",!adaptiveEnabled(context)).apply();
    }
    static void apply(Context context,GoogleMap map,boolean dark,boolean show){
        boolean open=show&&adaptiveEnabled(context);
        boolean custom=show&&context.getResources().getBoolean(R.bool.transiva_supplemental_buildings);
        boolean native3d=PremiumMapStyle.cloud(context)||PremiumMapStyle.buildings3d(context);
        State state=overlays.get(map);
        if(state!=null&&state.dark==dark&&state.openEnabled==open&&state.customEnabled==custom&&state.native3d==native3d)return;
        forget(map);
        if(!open&&!custom)return;
        try{
            AdaptiveBuildingTiles provider=open?new AdaptiveBuildingTiles(dark,native3d):null;
            // One supplemental tile per viewport coordinate. Prefer surveyed Transiva tiles;
            // never stack two independent footprint images for the same tile.
            TileOverlay overlay=map.addTileOverlay(new TileOverlayOptions().tileProvider((x,y,z)->{
                if(custom){Tile own=tile(x,y,z,dark);if(own!=null&&own!=TileProvider.NO_TILE)return own;}
                return provider!=null?provider.getTile(x,y,z):TileProvider.NO_TILE;
            }).zIndex(-20f).fadeIn(true));
            if(overlay!=null)overlays.put(map,new State(overlay,dark,open,custom,native3d));
        }catch(RuntimeException ignored){}
    }
    static void installAttribution(android.widget.FrameLayout host,GoogleMap map){
        android.view.View old=host.findViewWithTag(ATTRIBUTION);
        if(old!=null)host.removeView(old);
        State state=overlays.get(map);if(state==null)return;
        String sources=state.openEnabled?"© OpenStreetMap • OpenMapTiles • OpenFreeMap":"";
        if(state.customEnabled)sources+=(sources.isEmpty()?"":"\n")+host.getContext().getString(R.string.transiva_building_attribution);
        android.widget.TextView label=new android.widget.TextView(host.getContext());
        label.setTag(ATTRIBUTION);label.setText(sources);label.setTextSize(8.5f);
        label.setTextColor(state.dark?0xffe2ebf4:0xff263b47);
        android.graphics.drawable.GradientDrawable surface=new android.graphics.drawable.GradientDrawable();
        surface.setColor(state.dark?0xd9263848:0xd9ffffff);surface.setCornerRadius(dp(host,6));
        label.setBackground(surface);
        label.setPadding(dp(host,5),dp(host,2),dp(host,5),dp(host,2));label.setElevation(1f);
        label.setContentDescription(sources+" — informasi sumber data");
        if(state.openEnabled)label.setOnClickListener(v->{
            try{
                android.content.Intent intent=new android.content.Intent(android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://www.openstreetmap.org/copyright"));
                if(!(host.getContext() instanceof android.app.Activity))intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                host.getContext().startActivity(intent);
            }catch(RuntimeException ignored){}
        });
        android.widget.FrameLayout.LayoutParams lp=new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,android.widget.FrameLayout.LayoutParams.WRAP_CONTENT);
        host.addView(label,lp);positionAttribution(host);
    }
    private static int dp(android.widget.FrameLayout host,int n){
        return Math.round(n*host.getResources().getDisplayMetrics().density);
    }
    static void positionAttribution(android.widget.FrameLayout host){
        android.view.View label=host.findViewWithTag(ATTRIBUTION),button=host.findViewWithTag("transiva_map_layers");
        if(label==null||button==null)return;
        android.widget.FrameLayout.LayoutParams b=(android.widget.FrameLayout.LayoutParams)button.getLayoutParams();
        android.widget.FrameLayout.LayoutParams p=(android.widget.FrameLayout.LayoutParams)label.getLayoutParams();
        int gravity=android.view.Gravity.END|(b.gravity&android.view.Gravity.VERTICAL_GRAVITY_MASK);
        int end=b.getMarginEnd()+b.width+dp(host,4);
        int max=host.getWidth()>0?Math.max(dp(host,90),host.getWidth()-end-dp(host,10)):dp(host,218);
        int width=Math.min(dp(host,238),max);
        android.widget.TextView text=(android.widget.TextView)label;
        if(text.getMaxWidth()!=width)text.setMaxWidth(width);
        if(p.gravity!=gravity||p.topMargin!=b.topMargin||p.bottomMargin!=b.bottomMargin||p.getMarginEnd()!=end){
            p.gravity=gravity;p.topMargin=b.topMargin;p.bottomMargin=b.bottomMargin;p.setMarginEnd(end);label.setLayoutParams(p);
        }
    }
    static void forget(GoogleMap map){
        if(map==null)return;
        State s=overlays.remove(map);if(s==null)return;
        try{s.overlay.remove();}catch(RuntimeException ignored){}
    }
    private static Tile tile(int x,int y,int z,boolean dark) {
        if(z<17 || z>20 || x<0 || y<0 || x>=(1<<z) || y>=(1<<z)) return TileProvider.NO_TILE;
        HttpURLConnection connection=null;
        boolean acquired=false;
        try {
            acquired=REQUESTS.tryAcquire(3000,java.util.concurrent.TimeUnit.MILLISECONDS);
            if(!acquired) return null; // transient busy: allow SDK retry
            connection=DriverHttpTransport.openPublicMapTile(ROOT+(dark?"dark":"light")+"/"+z+"/"+x+"/"+y+".png");
            connection.setConnectTimeout(2500);
            connection.setReadTimeout(3500);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Accept","image/png");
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
