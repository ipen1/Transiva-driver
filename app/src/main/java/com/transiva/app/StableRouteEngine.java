package com.transiva.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Fetches OSRM routes from native Android instead of WebView JavaScript.
 * This avoids WebView CORS/fetch failures and keeps the last good route on screen.
 */
public final class StableRouteEngine {
    private static final int CONNECT_TIMEOUT_MS = 3000;
    private static final int READ_TIMEOUT_MS = 18000;
    private static final long CACHE_TTL_MS = 15000L;
    private static final java.util.LinkedHashMap<String,PreviewCache> ridePreviewCache=
            new java.util.LinkedHashMap<String,PreviewCache>(8,.75f,true){
                @Override protected boolean removeEldestEntry(java.util.Map.Entry<String,PreviewCache> entry){return size()>8;}
            };
    private static final class PreviewCache{
        final Result result; final long expiresAt; final CustomerTransportSession owner;
        PreviewCache(Result result,long ttl,CustomerTransportSession owner){this.result=result;this.owner=owner;expiresAt=android.os.SystemClock.elapsedRealtime()+ttl;}
    }
    private static String previewKey(double a,double b,double c,double d){
        return String.format(Locale.US,"%.7f,%.7f>%.7f,%.7f",a,b,c,d);
    }
    private static synchronized Result previewCached(String key,android.content.Context app){
        PreviewCache entry=ridePreviewCache.get(key);
        if(entry==null)return null;
        if(!entry.owner.matches(app)||android.os.SystemClock.elapsedRealtime()>=entry.expiresAt){ridePreviewCache.remove(key);return null;}
        return entry.result;
    }
    private static synchronized void putPreview(String key,Result result,long ttl,CustomerTransportSession owner){
        if(ttl>0)ridePreviewCache.put(key,new PreviewCache(result,ttl,owner));
    }
    static synchronized void clearVisualCache(){ridePreviewCache.clear();}

    private StableRouteEngine() {}

    public static final class Result {
        public final JSONArray latLngPoints;
        public final double distanceMeters;
        public final double durationSeconds;
        public final JSONArray maneuvers;
        public final boolean approximate;
        public String routeHash=""; public boolean localVerified,localRetryPending;

        Result(JSONArray latLngPoints, double distanceMeters, double durationSeconds,
               JSONArray maneuvers) {
            this(latLngPoints,distanceMeters,durationSeconds,maneuvers,false);
        }
        Result(JSONArray latLngPoints,double distanceMeters,double durationSeconds,JSONArray maneuvers,boolean approximate){
            this.approximate=approximate;
            this.latLngPoints = latLngPoints;
            this.distanceMeters = distanceMeters;
            this.durationSeconds = durationSeconds;
            this.maneuvers = maneuvers == null ? new JSONArray() : maneuvers;
        }

        public String pointsJson() {
            return latLngPoints == null ? "[]" : latLngPoints.toString();
        }
    }

    public static Result fetch(double fromLat, double fromLng, double toLat, double toLng) throws Exception {
        return fetchInternal(fromLat,fromLng,toLat,toLng,false,"legacy");
    }

    static Result fetchRidePreview(double fromLat,double fromLng,double toLat,double toLng)throws Exception{
        return fetchInternal(fromLat,fromLng,toLat,toLng,true,"legacy");
    }

    static Result fetchVehicle(double fromLat,double fromLng,double toLat,double toLng,String profile)throws Exception{
        if("legacy".equals(profile))return fetch(fromLat,fromLng,toLat,toLng);
        return fetchVehicle(fromLat,fromLng,toLat,toLng,profile,false);
    }
    static Result fetchVehicle(double fromLat,double fromLng,double toLat,double toLng,String profile,boolean force)throws Exception{
        if("legacy".equals(profile))return fetch(fromLat,fromLng,toLat,toLng);
        return fetchInternal(fromLat,fromLng,toLat,toLng,true,"car".equals(profile)?"car":"motor",force);
    }
    private static Result fetchInternal(double fromLat,double fromLng,double toLat,double toLng,boolean ridePreview,String profile)throws Exception{
        return fetchInternal(fromLat,fromLng,toLat,toLng,ridePreview,profile,false);
    }
    private static Result fetchInternal(double fromLat,double fromLng,double toLat,double toLng,boolean ridePreview,String profile,boolean force)throws Exception{
        if (!valid(fromLat, fromLng) || !valid(toLat, toLng)) {
            throw new IllegalArgumentException("Invalid route coordinates");
        }

        android.content.Context app=TransivaCustomerApplication.appContext();
        if(app==null)throw new java.io.IOException("Route context unavailable");
        CustomerTransportSession owner=CustomerTransportSession.capture(app);
        owner.check(app);
        String previewKey=profile+"|"+previewKey(fromLat,fromLng,toLat,toLng);
        Result cached=force?null:previewCached(previewKey,app);
        if (cached != null) return cached;

        Exception last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException("Route cancelled");
            HttpURLConnection connection = null;
            try {
                owner.check(app);
                String base = ApiConfig.server("customer_route_proxy.php");
                String endpoint = base + "?from_lat=" + String.format(Locale.US, "%.7f", fromLat)
                        + "&from_lng=" + String.format(Locale.US, "%.7f", fromLng)
                        + "&to_lat=" + String.format(Locale.US, "%.7f", toLat)
                        + "&to_lng=" + String.format(Locale.US, "%.7f", toLng)
                        + "&profile=" + profile+(force?"&refresh=1":"");
                connection = CustomerApiClient.open(app, endpoint);
                owner.pin(app,connection);
                CustomerRequestCancellation.attach(connection);
                CustomerLoadingCoordinator.attach(connection);
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                connection.setReadTimeout(READ_TIMEOUT_MS);
                connection.setUseCaches(false);
                connection.setRequestProperty("Accept", "application/json");
                connection.setRequestProperty("User-Agent", "Transiva-Android/1.0");

                int code = connection.getResponseCode();
                InputStream stream = code >= 200 && code < 300
                        ? connection.getInputStream() : connection.getErrorStream();
                String raw = readAll(stream);
                owner.check(app);
                if(code==401||code==403){CustomerApiClient.handleSessionResponse(app,code,raw);throw new java.io.InterruptedIOException("Route authorization failed");}
                if(code==429||code==422)throw new java.io.InterruptedIOException("Route HTTP "+code);
                if (code < 200 || code >= 300) {
                    throw new IllegalStateException("Route HTTP " + code);
                }

                JSONObject root = new JSONObject(raw);
                JSONObject meta=root.optJSONObject("transiva");
                if(!"legacy".equals(profile)){
                    if(meta==null||!profile.equals(meta.optString("used_profile")))throw new IllegalStateException("Profile route mismatch");}
                JSONArray routes = root.optJSONArray("routes");
                if (routes == null || routes.length() == 0) {
                    throw new IllegalStateException("No route returned");
                }
                JSONObject route = routes.getJSONObject(0);
                JSONObject geometry = route.optJSONObject("geometry");
                JSONArray coordinates = geometry == null ? null : geometry.optJSONArray("coordinates");
                if (coordinates == null || coordinates.length() < 2) {
                    throw new IllegalStateException("Route geometry empty");
                }

                JSONArray points = new JSONArray();
                for (int i = 0; i < coordinates.length(); i++) {
                    JSONArray lngLat = coordinates.optJSONArray(i);
                    if (lngLat == null || lngLat.length() < 2) continue;
                    double lng = lngLat.optDouble(0, Double.NaN);
                    double lat = lngLat.optDouble(1, Double.NaN);
                    if (!valid(lat,lng)) throw new java.io.IOException("Invalid route geometry");
                    JSONArray latLng = new JSONArray();
                    latLng.put(lat);
                    latLng.put(lng);
                    points.put(latLng);
                }
                if (points.length() < 2) throw new IllegalStateException("Route points empty");

                JSONArray maneuvers = parseManeuvers(route);
                Result result = new Result(points,
                        route.optDouble("distance", 0d),
                        route.optDouble("duration", 0d),
                        maneuvers);
                if(!Double.isFinite(result.distanceMeters)||!Double.isFinite(result.durationSeconds)||result.distanceMeters<0||result.durationSeconds<0)
                    throw new java.io.IOException("Invalid route metrics");
                long ttl=CACHE_TTL_MS;
                if(meta!=null){
                    result.routeHash=meta.optString("route_hash");
                    JSONArray connectors=meta.optJSONArray("connector_ids");
                    result.localVerified=connectors!=null&&connectors.length()>0;
                    result.localRetryPending=meta.optBoolean("local_retry_pending");
                    ttl=Math.min(ttl,Math.max(0,meta.optLong("visual_cache_ttl_seconds",15))*1000L);
                    if(result.localRetryPending||meta.optBoolean("stale_recovery"))ttl=0;
                    else if(meta.optBoolean("detour_detected")&&!result.localVerified)ttl=Math.min(ttl,5000L);
                }
                owner.check(app);
                putPreview(previewKey,result,ttl,owner);
                return result;
            } catch (Exception e) {
                last = e;
                if(e instanceof java.io.InterruptedIOException||e instanceof InterruptedException||Thread.currentThread().isInterrupted())throw e;
                if (attempt < 1) {
                    try { Thread.sleep(180L); } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw ie;
                    }
                }
            } finally {
                if (connection != null) { CustomerLoadingCoordinator.detach(connection);CustomerRequestCancellation.detach(connection);connection.disconnect(); }
            }
        }
        if(!"legacy".equals(profile))throw last==null?new IllegalStateException("Rute belum tersedia"):last;
        TransivaCrashReporter.record(last == null ? new IllegalStateException("Route failed") : last,
                "route_fallback", "straight_line");
        return straightLineFallback(fromLat, fromLng, toLat, toLng);
    }

    private static Result straightLineFallback(double fromLat, double fromLng, double toLat, double toLng) throws Exception {
        JSONArray points = new JSONArray();
        JSONArray a = new JSONArray(); a.put(fromLat); a.put(fromLng); points.put(a);
        JSONArray b = new JSONArray(); b.put(toLat); b.put(toLng); points.put(b);
        double distance = meters(fromLat, fromLng, toLat, toLng);
        // Conservative city-speed fallback. It is explicitly approximate and keeps the map usable offline.
        double duration = Math.max(60d, distance / 7.0d);
        return new Result(points, distance, duration, new JSONArray(),true);
    }


    /**
     * Compact OSRM turn instructions. distance_from_start is based on step
     * distance, which is good enough for a lightweight navigation banner.
     */
    private static JSONArray parseManeuvers(JSONObject route) throws Exception {
        JSONArray out = new JSONArray();
        JSONArray legs = route.optJSONArray("legs");
        if (legs == null) return out;

        double cumulative = 0d;
        for (int li = 0; li < legs.length(); li++) {
            JSONObject leg = legs.optJSONObject(li);
            if (leg == null) continue;
            JSONArray steps = leg.optJSONArray("steps");
            if (steps == null) continue;

            for (int si = 0; si < steps.length(); si++) {
                JSONObject step = steps.optJSONObject(si);
                if (step == null) continue;
                JSONObject man = step.optJSONObject("maneuver");
                if (man == null) {
                    cumulative += Math.max(0d, step.optDouble("distance", 0d));
                    continue;
                }

                JSONObject item = new JSONObject();
                item.put("distance_from_start", cumulative);
                item.put("step_distance", Math.max(0d, step.optDouble("distance", 0d)));
                item.put("name", step.optString("name", ""));
                item.put("type", man.optString("type", ""));
                item.put("modifier", man.optString("modifier", ""));

                JSONArray loc = man.optJSONArray("location"); // [lng,lat]
                if (loc != null && loc.length() >= 2) {
                    item.put("lng", loc.optDouble(0, 0d));
                    item.put("lat", loc.optDouble(1, 0d));
                }
                out.put(item);
                cumulative += Math.max(0d, step.optDouble("distance", 0d));
            }
        }
        return out;
    }

    private static double meters(double lat1, double lng1, double lat2, double lng2) {
        double r = 6371000d;
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double dp = Math.toRadians(lat2 - lat1), dl = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dp/2d)*Math.sin(dp/2d) +
                Math.cos(p1)*Math.cos(p2)*Math.sin(dl/2d)*Math.sin(dl/2d);
        return r * 2d * Math.atan2(Math.sqrt(a), Math.sqrt(1d-a));
    }

    private static String readAll(InputStream stream) throws Exception {
        if (stream == null) return "";
        BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
        StringBuilder out = new StringBuilder();
        String line;
        try { while ((line = reader.readLine()) != null) {
            if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException("Route cancelled");
            if(out.length()+line.length()>8388608)throw new java.io.IOException("Route response too large");
            out.append(line);
        } } finally { reader.close(); }
        return out.toString();
    }

    private static boolean valid(double lat, double lng) {
        return Double.isFinite(lat) && Double.isFinite(lng)
                && lat >= -90d && lat <= 90d && lng >= -180d && lng <= 180d
                && !(lat == 0d && lng == 0d);
    }
}
