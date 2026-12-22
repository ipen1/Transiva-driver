package com.transiva.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.model.*;
import org.json.*;
import java.net.HttpURLConnection;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Read-only, viewport-scoped overlay of approved surveyed roads. Never a navigation or fare source. */
final class LocalRoadOverlayV2 implements AutoCloseable {
    interface Viewport { double[] current(); } // latitude, longitude, zoom
    interface Renderer { void show(List<List<double[]>> roads); }
    interface Profile { String value(); }
    private final Context context;private final Viewport viewport;private final Renderer renderer;private final Profile profile;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"local-road-overlay");t.setDaemon(true);return t;});
    private boolean running,closed,busy,drawn;private long generation,lastAttempt,expires;
    private List<List<double[]>> lastRoads=Collections.emptyList();
    private double loadedLat=Double.NaN,loadedLng=Double.NaN;private String loadedProfile="",loadedSession="";
    private static final class Data {List<List<double[]>> roads=new ArrayList<>();int ttl=45;}
    LocalRoadOverlayV2(Context c,Viewport v,Renderer r,Profile p){context=c.getApplicationContext();viewport=v;renderer=r;profile=p;}
    static LocalRoadOverlayV2 google(Context c,GoogleMap map,Profile profile){
        List<Polyline> lines=new ArrayList<>();float density=c.getResources().getDisplayMetrics().density;
        return new LocalRoadOverlayV2(c,()->{CameraPosition p=map.getCameraPosition();return new double[]{p.target.latitude,p.target.longitude,p.zoom};},roads->{
            for(Polyline p:lines)try{p.remove();}catch(RuntimeException ignored){}lines.clear();
            boolean satellite=map.getMapType()==GoogleMap.MAP_TYPE_HYBRID||map.getMapType()==GoogleMap.MAP_TYPE_SATELLITE;
            int outline=satellite?0xFFF0F8FF:0xFF527989;
            int fill=satellite?0xFF7297B6:0xFFB5C6D1;
            for(List<double[]> road:roads){
                ArrayList<LatLng> points=new ArrayList<>();for(double[] p:road)points.add(new LatLng(p[1],p[0]));
                if(points.size()<2)continue;
                // Below live and checkout polylines. Coloured edge distinguishes the local overlay from base tiles.
                lines.add(map.addPolyline(new PolylineOptions().addAll(points).width(13*density).color(outline).zIndex(.45f).geodesic(false).jointType(JointType.ROUND).startCap(new RoundCap()).endCap(new RoundCap())));
                lines.add(map.addPolyline(new PolylineOptions().addAll(points).width(9*density).color(fill).zIndex(.46f).geodesic(false).jointType(JointType.ROUND).startCap(new RoundCap()).endCap(new RoundCap())));
            }
        },profile);
    }
    void active(boolean on){if(closed)return;if(running==on)return;running=on;generation++;main.removeCallbacks(tick);lastAttempt=0;if(on)main.post(tick);else clear();}
    void refresh(){if(closed)return;generation++;lastAttempt=0;clear();}
    void redrawForLayer(){
        if(closed||!running||!drawn)return;
        double[] p=viewport.current();
        if(p==null||p.length<3||!Double.isFinite(p[0])||!Double.isFinite(p[1])||p[2]<16.5
                ||SystemClock.elapsedRealtime()>=expires||!loadedProfile.equals(profile.value())
                ||!loadedSession.equals(session())||Math.hypot(p[0]-loadedLat,p[1]-loadedLng)>.004){clear();return;}
        try{renderer.show(lastRoads);}catch(RuntimeException ignored){clear();}
    }
    private void clear(){if(drawn){try{renderer.show(Collections.emptyList());}catch(RuntimeException ignored){}drawn=false;}lastRoads=Collections.emptyList();loadedLat=Double.NaN;loadedProfile="";expires=0;}
    private final Runnable tick=new Runnable(){public void run(){if(closed||!running)return;try{poll();}catch(RuntimeException ignored){}if(!closed&&running)main.postDelayed(this,2500);}};
    private String session(){String t=new SessionManager(context).getToken();return t==null?"":t;}
    private void poll(){
        double[] p=viewport.current();String prof=profile.value(),token=session();long now=SystemClock.elapsedRealtime();
        if(p==null||p.length<3||!Double.isFinite(p[0])||!Double.isFinite(p[1])||p[2]<16.5||Math.abs(p[0])>85||Math.abs(p[1])>180||token.isEmpty()||!("motor".equals(prof)||"car".equals(prof))){clear();return;}
        boolean changed=!prof.equals(loadedProfile)||!token.equals(loadedSession)||!Double.isFinite(loadedLat)||Math.hypot(p[0]-loadedLat,p[1]-loadedLng)>.004;
        if(changed||now>=expires)clear();
        if(busy||now-lastAttempt<5000||(!changed&&expires-now>15000))return;
        lastAttempt=now;busy=true;long gen=generation;double lat=p[0],lng=p[1];
        try{io.execute(()->{
            Data data=null;try{data=fetch(lat,lng,prof,token);}catch(Exception ignored){}
            final Data result=data;
            main.post(()->{busy=false;if(closed||!running||gen!=generation||!token.equals(session())||!prof.equals(profile.value())||result==null)return;
                double[] current=viewport.current();if(current==null||current[2]<16.5||Math.hypot(current[0]-lat,current[1]-lng)>.004)return;
                loadedLat=lat;loadedLng=lng;loadedProfile=prof;loadedSession=token;expires=SystemClock.elapsedRealtime()+result.ttl*1000L;
                try{lastRoads=result.roads;drawn=true;renderer.show(lastRoads);}catch(RuntimeException ignored){clear();}
            });
        });}catch(RejectedExecutionException ignored){busy=false;}
    }
    private Data fetch(double lat,double lng,String prof,String token)throws Exception{
        String query=String.format(Locale.US,"local_road_overlay.php?lat=%.6f&lng=%.6f&profile=%s",lat,lng,prof);
        HttpURLConnection c=com.transiva.app.driver.data.DriverConnectionRepository.open(DriverApiConfig.endpoint(query));
        DriverSessionOwner owner=DriverSessionOwner.capture(context);
        try{
            owner.pin(c);c.setConnectTimeout(3500);c.setReadTimeout(6000);c.setUseCaches(false);c.setInstanceFollowRedirects(false);
            if(!token.equals(session()))throw new IOException("session changed");
            if(c.getResponseCode()!=200)throw new IOException("overlay unavailable");
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();try(InputStream in=c.getInputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(bytes.size()+n>400000)throw new IOException("too large");bytes.write(b,0,n);}}
            JSONObject root=new JSONObject(bytes.toString("UTF-8"));if(!root.optBoolean("success"))throw new IOException("unavailable");
            Data out=new Data();out.ttl=Math.min(45,Math.max(1,root.optInt("ttl",45)));JSONArray rows=root.optJSONArray("roads");
            for(int i=0;rows!=null&&i<Math.min(80,rows.length());i++){
                JSONObject row=rows.optJSONObject(i);if(row==null||!Arrays.asList(prof,"both").contains(row.optString("profile")))continue;
                int ttl=row.optInt("ttl",0);if(ttl<=0)continue;JSONArray pts=row.optJSONArray("geometry");if(pts==null||pts.length()<2||pts.length()>30)continue;
                List<double[]> line=new ArrayList<>();boolean valid=true;
                for(int k=0;k<pts.length();k++){JSONArray xy=pts.optJSONArray(k);if(xy==null||xy.length()!=2){valid=false;break;}double x=xy.optDouble(0),y=xy.optDouble(1);if(!Double.isFinite(x)||!Double.isFinite(y)||Math.abs(x)>180||Math.abs(y)>85){valid=false;break;}line.add(new double[]{x,y});}
                if(valid){out.roads.add(line);out.ttl=Math.min(out.ttl,ttl);}
            }return out;
        }finally{owner.release(c);owner.close();c.disconnect();}
    }
    public void close(){if(closed)return;active(false);closed=true;generation++;io.shutdownNow();}
}
