package com.transiva.app;

import org.json.JSONArray;
import org.json.JSONObject;
import java.net.HttpURLConnection;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Legacy order overview and authenticated navigation use separate contracts and caches. */
public final class StableRouteEngine {
    private StableRouteEngine(){}
    private static final class Cache {
        final Result result;final double a,b,x,y;final long at;
        Cache(Result r,double a,double b,double x,double y){result=r;this.a=a;this.b=b;this.x=x;this.y=y;at=android.os.SystemClock.elapsedRealtime();}
    }
    private static volatile Cache cache;
    // Dashboard-only cache. Never read by live guidance, fare, order or sync confirmation.
    private static final class OverviewCache {
        final java.lang.ref.WeakReference<DriverSessionOwner> owner;
        final Cache item;final String profile;
        OverviewCache(DriverSessionOwner o,Result r,double a,double b,double x,double y,String p){
            owner=new java.lang.ref.WeakReference<>(o);item=new Cache(r,a,b,x,y);profile=p;
        }
    }
    private static volatile OverviewCache overviewCache;
    static void clearVisualCache(){cache=null;overviewCache=null;}
    public static final class Result {
        public final JSONArray latLngPoints,maneuvers;
        public final double distanceMeters,durationSeconds;
        public final String summary;
        public boolean comfortableRoads;
        private boolean routePreferenceKnown;
        public int roadPolicy;
        public String etaSource="road_model";
        public String syncToken=""; public boolean localVerified,localRetryPending;
        Result(JSONArray points,double meters,double seconds,JSONArray turns){this(points,meters,seconds,turns,"");}
        Result(JSONArray points,double meters,double seconds,JSONArray turns,String summary){latLngPoints=points;distanceMeters=meters;durationSeconds=seconds;maneuvers=turns==null?new JSONArray():turns;this.summary=summary;}
        public String pointsJson(){return latLngPoints==null?"[]":latLngPoints.toString();}
    }
    public static final class RouteSet {
        public final List<Result> routes;
        public final String requestedProfile,usedProfile;
        public final boolean profileFallback;
        RouteSet(List<Result> r,String requested,String used,boolean fallback){routes=Collections.unmodifiableList(new ArrayList<>(r));requestedProfile=requested;usedProfile=used;profileFallback=fallback;}
    }
    public static Result fetch(double a,double b,double x,double y)throws Exception{return fetch(a,b,x,y,false);}
    public static Result fetch(double a,double b,double x,double y,boolean bypass)throws Exception{
        coordinates(a,b,x,y);Cache snapshot=cache;
        if(!bypass&&snapshot!=null&&android.os.SystemClock.elapsedRealtime()-snapshot.at<15000&&NavigationGeometry.meters(a,b,snapshot.a,snapshot.b)<=15&&NavigationGeometry.meters(x,y,snapshot.x,snapshot.y)<=30)return snapshot.result;
        Exception last=null;
        for(int i=0;i<2;i++){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Route cancelled");
            try{JSONObject root=request(DriverApiConfig.endpoint("customer_route_proxy.php")+query(a,b,x,y),null);Result r=parseRoutes(root).get(0);cache=new Cache(r,a,b,x,y);return r;}
            catch(Exception e){last=e;if(Thread.currentThread().isInterrupted())throw e;}
        }
        throw last;
    }
    public static Result fetchOverview(DriverSessionOwner owner,double a,double b,double x,double y)throws Exception {
        coordinates(a,b,x,y);owner.check();return parseRoutes(request(DriverApiConfig.endpoint("customer_route_proxy.php")+query(a,b,x,y),owner)).get(0);
    }
    // Match the server order profile resolver, without changing order state.
    static String previewProfile(String source,JSONObject order) {
        if ("pickup_orders".equals(source)) return "motor";
        String type=order.optString("order_type","").trim().toLowerCase(java.util.Locale.ROOT);
        String vehicle=order.optString("driver_type","").trim().toLowerCase(java.util.Locale.ROOT);
        switch(type) {
            case "transcar": case "car": case "mobil": return "car";
            case "transride": case "transbike": case "ride": case "bike": case "motor":
            case "transshop": case "transtitip": case "shop": case "titip": case "transsend": case "pickup":
            case "trans simpel": case "transsimpel":
                return ("car".equals(vehicle)||"mobil".equals(vehicle))?"car":"motor";
            case "transfood": case "food": return ("car".equals(vehicle)||"mobil".equals(vehicle))?"car":"motor";
            default: return "legacy";
        }
    }

    public static Result fetchOverview(DriverSessionOwner owner,double a,double b,double x,double y,String profile)throws Exception {
        coordinates(a,b,x,y);owner.check();
        OverviewCache hit=overviewCache;
        if(hit!=null&&hit.owner.get()==owner&&profile.equals(hit.profile)
                &&android.os.SystemClock.elapsedRealtime()-hit.item.at<8000L
                &&Double.compare(x,hit.item.x)==0&&Double.compare(y,hit.item.y)==0
                &&NavigationGeometry.meters(a,b,hit.item.a,hit.item.b)<=12){
            owner.check();return hit.item.result;
        }
        Result result;
        if("motor".equals(profile)||"car".equals(profile))
            result=fetchNavigation(owner,a,b,x,y,profile,Double.NaN,false).routes.get(0);
        else result=fetchOverview(owner,a,b,x,y);
        owner.check();
        // Do not cache any local/recovery route or live sync token in the approximate display lane.
        if(!result.localVerified&&!result.localRetryPending&&result.syncToken.isEmpty())
            overviewCache=new OverviewCache(owner,result,a,b,x,y,profile);
        return result;
    }
    public static RouteSet fetchNavigation(DriverSessionOwner owner,double a,double b,double x,double y,String profile,double heading,boolean force)throws Exception{
        return fetchNavigation(owner,a,b,x,y,profile,heading,force,"","");
    }
    public static RouteSet fetchNavigation(DriverSessionOwner owner,double a,double b,double x,double y,String profile,double heading,boolean force,String orderId,String source)throws Exception{
        coordinates(a,b,x,y);owner.check();
        String p="motor".equals(profile)?"motor":"car";
        String url=DriverApiConfig.endpoint("driver_navigation_route.php")+query(a,b,x,y)+"&profile="+p+"&alternatives=1&refresh="+(force?1:0)+"&routing_client=100";
        if(Double.isFinite(heading))url+="&heading="+String.format(Locale.US,"%.1f",(heading%360+360)%360);
        if(!orderId.isEmpty())url+="&order_id="+java.net.URLEncoder.encode(orderId,"UTF-8")+"&order_source="+java.net.URLEncoder.encode(source,"UTF-8");
        JSONObject response=request(url,owner);if(!routeContextMatches(response,p,a,b,x,y))throw new IOException("Route context mismatch");JSONObject meta=response.optJSONObject("transiva_navigation");
        if(meta==null)throw new IOException("Metadata profil rute tidak tersedia. Perbarui endpoint navigasi server.");
        if(!p.equals(meta.optString("requested_profile")))throw new IOException("Target profil respons berubah");
        String used=meta.optString("used_profile");if(!used.equals("motor")&&!used.equals("car"))throw new IOException("Profil rute tidak valid");
        if(meta.optInt("sync_version",0)>=50&&!p.equals(used))throw new IOException("Profil kendaraan rute tidak sesuai");
        List<Result> routes=parseRoutes(response);
        for(Result route:routes){
            route.roadPolicy=meta.optInt("schema_version",1);
            if(!route.routePreferenceKnown)route.comfortableRoads="avoid_unpaved".equals(meta.optString("road_preference"));
            if(meta.optBoolean("routing_fallback")||route.roadPolicy<42)route.etaSource=meta.optString("eta_source","road_model");
            if(!route.localVerified&&meta.optBoolean("routing_fallback"))route.localRetryPending=meta.optBoolean("local_retry_pending");
        }
        owner.check();
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Route cancelled");
        return new RouteSet(routes,p,used,!p.equals(used));
    }
    static final class RouteReadHttpException extends IOException {
        final long retryAfterMs;
        RouteReadHttpException(int status,long retryAfterMs){super("Route HTTP "+status);this.retryAfterMs=retryAfterMs;}
    }
    static long retryAfterMs(Exception error){return error instanceof RouteReadHttpException?((RouteReadHttpException)error).retryAfterMs:0;}
    static long parseRouteRetry(int status,String header){
        if(status!=429&&status!=503)return 0L;
        try{return Math.max(0,Math.min(60,Long.parseLong(header.trim())))*1000L;}catch(Exception ignored){return 0L;}
    }
    static final class RouteConfirmHttpException extends java.io.IOException {
        final int status;RouteConfirmHttpException(int status){super("Route sync HTTP "+status);this.status=status;}
    }
    static void confirm(DriverSessionOwner owner,String token)throws Exception{
        if(token==null||!token.matches("[a-f0-9]{64}"))return;
        HttpURLConnection c=com.transiva.app.driver.data.DriverConnectionRepository.open(DriverApiConfig.endpoint("driver_route_confirm.php"));
        try{c.setRequestMethod("POST");c.setConnectTimeout(3000);c.setReadTimeout(5000);c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");owner.pin(c);
            try(OutputStream out=c.getOutputStream()){out.write(new JSONObject().put("token",token).toString().getBytes(StandardCharsets.UTF_8));}
            int status=c.getResponseCode();owner.check();if(status<200||status>=300)throw new RouteConfirmHttpException(status);
        }finally{owner.release(c);c.disconnect();}
    }
    private static final java.util.concurrent.atomic.AtomicInteger METRIC_COUNT=new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.ScheduledExecutorService METRICS=java.util.concurrent.Executors.newSingleThreadScheduledExecutor(
        r->{Thread t=new Thread(r,"driver-route-metrics");t.setDaemon(true);return t;});
    private static final Object METRIC_LOCK=new Object();
    private static final java.util.ArrayList<JSONObject> METRIC_BATCH=new java.util.ArrayList<>();
    private static DriverSessionOwner metricOwner;private static boolean metricScheduled;
    static void metric(DriverSessionOwner owner,String category,long elapsed,boolean success){
        int sample=METRIC_COUNT.getAndIncrement();if(sample>=40||sample%4!=0||!owner.current())return;
        try{
            JSONObject data=new JSONObject().put("category",category).put("duration_ms",Math.max(0,Math.min(120000,elapsed))).put("success",success);
            synchronized(METRIC_LOCK){
                if(!owner.current())return;
                if(metricOwner==null||metricOwner!=owner){METRIC_BATCH.clear();metricOwner=owner;}
                if(METRIC_BATCH.size()<6)METRIC_BATCH.add(data);
                if(!metricScheduled){metricScheduled=true;METRICS.schedule(StableRouteEngine::flushMetrics,4,java.util.concurrent.TimeUnit.SECONDS);}
            }
        }catch(Exception ignored){}
    }
    private static void flushMetrics(){
        final DriverSessionOwner owner;final java.util.ArrayList<JSONObject> batch;
        synchronized(METRIC_LOCK){metricScheduled=false;owner=metricOwner;batch=new java.util.ArrayList<>(METRIC_BATCH);METRIC_BATCH.clear();metricOwner=null;}
        if(owner==null||batch.isEmpty()||!owner.current())return;
        HttpURLConnection c=null;
        try{
            owner.check();c=com.transiva.app.driver.data.DriverConnectionRepository.open(DriverApiConfig.endpoint("smart_ecosystem_device_metrics_v110.php"));
            c.setRequestMethod("POST");c.setConnectTimeout(2500);c.setReadTimeout(3000);c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");owner.pin(c);
            JSONObject data=new JSONObject(batch.get(0).toString());
            if(batch.size()>1){JSONArray samples=new JSONArray();for(JSONObject sample:batch)samples.put(sample);data.put("samples",samples);}
            byte[] body=data.toString().getBytes(StandardCharsets.UTF_8);
            try(OutputStream out=c.getOutputStream()){out.write(body);}c.getResponseCode();
        }catch(Exception ignored){}finally{if(c!=null){owner.release(c);c.disconnect();}}
    }
    private static String query(double a,double b,double x,double y){return String.format(Locale.US,"?from_lat=%.7f&from_lng=%.7f&to_lat=%.7f&to_lng=%.7f",a,b,x,y);}
    private static JSONObject request(String url,DriverSessionOwner owner)throws Exception{
        HttpURLConnection c=com.transiva.app.driver.data.DriverConnectionRepository.open(url);
        try{
            c.setRequestMethod("GET");c.setConnectTimeout(3000);c.setReadTimeout(25000);c.setUseCaches(false);c.setInstanceFollowRedirects(false);c.setRequestProperty("Accept","application/json");
            if(owner!=null)owner.pin(c);
            int code=c.getResponseCode();
            if(code==429||code==503)throw new RouteReadHttpException(code,parseRouteRetry(code,c.getHeaderField("Retry-After")));
            InputStream stream=code>=200&&code<300?c.getInputStream():c.getErrorStream();
            if(stream==null)throw new IOException("Route HTTP "+code);
            String raw;
            try(InputStream in=stream;ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buf=new byte[8192];int n;long deadline=System.nanoTime()+25_000_000_000L;
                while((n=in.read(buf))!=-1){if(owner!=null)owner.check();if(Thread.currentThread().isInterrupted()||System.nanoTime()>deadline)throw new InterruptedIOException("Route expired");if(out.size()+n>8388608)throw new IOException("Route response too large");out.write(buf,0,n);}
                raw=new String(out.toByteArray(),StandardCharsets.UTF_8);
            }
            if(owner!=null)owner.check();if(code<200||code>=300)throw new IOException("Route HTTP "+code);
            return new JSONObject(raw);
        }finally{if(owner!=null)owner.release(c);c.disconnect();}
    }
    static List<Result> parseRoutes(JSONObject root)throws Exception{
        if(!"Ok".equals(root.optString("code")))throw new IOException("Route unavailable");
        JSONArray routes=root.optJSONArray("routes");List<Result> results=new ArrayList<>();
        if(routes!=null)for(int k=0;k<Math.min(3,routes.length());k++){
            JSONObject r=routes.optJSONObject(k);if(r==null)continue;
            JSONObject geometry=r.optJSONObject("geometry");JSONArray coords=geometry==null?null:geometry.optJSONArray("coordinates");
            if(coords==null||coords.length()<2||coords.length()>50000)continue;JSONArray points=new JSONArray();
            for(int i=0;i<coords.length();i++){JSONArray xy=coords.optJSONArray(i);if(xy==null||xy.length()<2)throw new IOException("Invalid route geometry");double x=xy.optDouble(0,Double.NaN),y=xy.optDouble(1,Double.NaN);if(!valid(y,x))throw new IOException("Invalid route point");points.put(new JSONArray().put(y).put(x));}
            double distance=r.optDouble("distance",Double.NaN),duration=r.optDouble("duration",Double.NaN);
            if(!Double.isFinite(distance)||!Double.isFinite(duration)||distance<0||duration<0)throw new IOException("Invalid route metrics");
            JSONArray legs=r.optJSONArray("legs");String summary="";if(legs!=null&&legs.optJSONObject(0)!=null)summary=legs.optJSONObject(0).optString("summary","");
            Result result=new Result(points,distance,duration,parseManeuvers(r),summary);result.syncToken=r.optString("transiva_sync_token","");JSONObject rm=r.optJSONObject("transiva_route_metadata");JSONArray ids=rm==null?null:rm.optJSONArray("connector_ids");result.localVerified=ids!=null&&ids.length()>0;if(rm!=null){result.routePreferenceKnown=rm.has("paved_preference");result.comfortableRoads=rm.optBoolean("paved_preference");result.localRetryPending=rm.optBoolean("local_retry_pending");result.etaSource=rm.optString("eta_source","road_model");}results.add(result);
        }
        if(results.isEmpty())throw new IOException("No route returned");return results;
    }
    private static JSONArray parseManeuvers(JSONObject route)throws Exception{
        JSONArray out=new JSONArray(),legs=route.optJSONArray("legs");double cumulative=0;
        if(legs==null)return out;
        for(int l=0;l<legs.length();l++){
            JSONObject leg=legs.optJSONObject(l);JSONArray steps=leg==null?null:leg.optJSONArray("steps");if(steps==null)continue;
            for(int i=0;i<steps.length();i++){
                JSONObject step=steps.optJSONObject(i);if(step==null)continue;JSONObject man=step.optJSONObject("maneuver");
                double distance=Math.max(0,step.optDouble("distance",0));
                if(man!=null){JSONObject item=new JSONObject().put("distance_from_start",cumulative).put("step_distance",distance).put("step_duration",Math.max(0,step.optDouble("duration",0))).put("name",step.optString("name")).put("type",man.optString("type")).put("modifier",man.optString("modifier")).put("exit",man.optInt("exit",0)).put("destinations",step.optString("destinations"));
                    if(Double.isFinite(man.optDouble("bearing_before",Double.NaN)))item.put("bearing_before",man.optDouble("bearing_before"));if(Double.isFinite(man.optDouble("bearing_after",Double.NaN)))item.put("bearing_after",man.optDouble("bearing_after"));
                    JSONArray loc=man.optJSONArray("location");if(loc!=null&&loc.length()>1)item.put("lng",loc.optDouble(0)).put("lat",loc.optDouble(1));
                    JSONArray intersections=step.optJSONArray("intersections");JSONObject junction=intersections==null?null:intersections.optJSONObject(0);
                    JSONArray lanes=junction==null?null:junction.optJSONArray("lanes"),junctionLocation=junction==null?null:junction.optJSONArray("location");
                    if(lanes!=null&&lanes.length()>0&&loc!=null&&loc.length()>1&&junctionLocation!=null&&junctionLocation.length()>1
                            &&NavigationGeometry.meters(loc.optDouble(1),loc.optDouble(0),junctionLocation.optDouble(1),junctionLocation.optDouble(0))<=20)
                        item.put("lanes",new JSONArray(lanes.toString()));
                    out.put(item);
                }cumulative+=distance;
            }
        }return out;
    }
    private static void coordinates(double a,double b,double x,double y){if(!valid(a,b)||!valid(x,y))throw new IllegalArgumentException("Invalid route coordinates");}
    private static boolean valid(double lat,double lng){return Double.isFinite(lat)&&Double.isFinite(lng)&&Math.abs(lat)<=90&&Math.abs(lng)<=180&&!(lat==0&&lng==0);}
    static boolean routeContextMatches(JSONObject response,String profile,double a,double b,double x,double y){
        // Old server compatibility. If V10 binding is present, malformed or stale context fails closed.
        if(!response.has("routing_context_v100"))return true;
        JSONObject ctx=response.optJSONObject("routing_context_v100");
        if(ctx==null||ctx.optInt("version")!=100||!profile.equals(ctx.optString("profile")))return false;
        JSONArray points=ctx.optJSONArray("points");if(points==null||points.length()!=2)return false;
        JSONObject first=points.optJSONObject(0),last=points.optJSONObject(1);
        if(first==null||last==null)return false;
        return sameRouteCoord(first.optDouble("latitude",Double.NaN),a)&&sameRouteCoord(first.optDouble("longitude",Double.NaN),b)
            &&sameRouteCoord(last.optDouble("latitude",Double.NaN),x)&&sameRouteCoord(last.optDouble("longitude",Double.NaN),y);
    }
    private static boolean sameRouteCoord(double actual,double expected){
        return Double.isFinite(actual)&&Double.isFinite(expected)&&Math.abs(actual-expected)<=.0000001;
    }
}
