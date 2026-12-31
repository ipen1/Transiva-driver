package com.transiva.app;
import android.location.Location;
import android.os.*;
import org.json.*;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.model.*;
import java.util.*;

/** Live road route to the same target as full-screen navigation. Fare snapshot remains read-only. */
final class TripLiveRouteController implements AutoCloseable {
    private final DriverTripActivityLayer2 host;private final NavigationRouteCoordinator requests;
    private final NavigationRecoveryPolicy recovery=new NavigationRecoveryPolicy();private final NavigationDeviationDetector deviation=new NavigationDeviationDetector();
    private final LocalRouteRecoveryGate localRecovery=new LocalRouteRecoveryGate();private final NavigationRefreshPolicy refresh=new NavigationRefreshPolicy();private final NavigationEtaEstimator eta=new NavigationEtaEstimator();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final List<double[]> shape=new ArrayList<>();private final List<Double> lengths=new ArrayList<>();
    private StableRouteEngine.Result route;private NavigationTargetPolicy.Target target;private Location last;
    private final TripRouteGlow routeGlow=new TripRouteGlow();
    private GoogleMap drawnMap;private Polyline reference;private String key="",used="car",referenceKey="";
    private boolean active,closed,suspect,evaluation,reacquiring;
    private long fixAt, requestStartedAt, stationaryDeviationSince;
    private static final long UPDATE_STATUS_MS = 5_000L;
    private static final long FIX_MAX_AGE_MS = 12_000L;
    private double total,prior=Double.NaN,originLat,originLng;
    TripLiveRouteController(DriverTripActivityLayer2 h){host=h;requests=new NavigationRouteCoordinator(h,main,new NavigationRouteCoordinator.Callback(){
        public String currentTargetKey(){return currentKey();}
        public void ready(long generation,StableRouteEngine.RouteSet set){
            if(last!=null&&NavigationGeometry.meters(originLat,originLng,last.getLatitude(),last.getLongitude())>40&&NavigationGeometry.distanceTo(set.routes.get(0).latLngPoints,last.getLatitude(),last.getLongitude())>Math.max(30,Math.min(60,last.hasAccuracy()?last.getAccuracy()*1.5:50))){recovery.failed(SystemClock.elapsedRealtime());evaluation=false;render();return;}
            long now=SystemClock.elapsedRealtime();refresh.evaluated(now,host.lastDriverLat,host.lastDriverLng);recovery.reset();
            if(evaluation&&route!=null){NavigationProgress p=NavigationProgress.remaining(route,prior,total);evaluation=false;if(!refresh.betterRoute(now,route,p.seconds,p.meters,set.routes.get(0))){localRecovery.observe(key,set.routes.get(0).localRetryPending&&!set.routes.get(0).localVerified,now);render();return;}}
            evaluation=false;route=set.routes.get(0);localRecovery.observe(key,route.localRetryPending&&!route.localVerified,now);used=set.usedProfile;eta.reset();deviation.routeChanged();suspect=false;prior=Double.NaN;install();requests.confirm(route);render();if(!host.overviewMapApplied){host.fitNativeOverview();host.overviewMapApplied=true;}
        }
        public void failed(Exception e){recovery.failed(SystemClock.elapsedRealtime(),StableRouteEngine.retryAfterMs(e));evaluation=false;render();}
    });}
    private String profile(){return "car".equals(host.resolveDriverTypeFromOrder())?"car":"motor";}
    private NavigationTargetPolicy.Target currentTarget(){return NavigationTargetPolicy.resolve(host.order,host.routeTargetMode(),Double.NaN,Double.NaN);}
    private String currentKey(){return currentTarget().key(host.order)+"|"+profile();}
    void active(boolean value){if(closed)return;active=value;main.removeCallbacks(tick);if(!value){routeGlow.stop();requests.invalidate();if(evaluation)recovery.reset();evaluation=false;}else main.post(tick);}
    private final Runnable tick=new Runnable(){public void run(){if(closed||!active||!requests.valid())return;long now=SystemClock.elapsedRealtime();
            if(recovery.due(now)&&!requests.busy())request(true);
            else if(route!=null&&freshFix(now)&&localRecovery.take(currentKey(),now,!requests.busy()&&!recovery.needed()&&!suspect&&refresh.manualRemaining(now)==0)){evaluation=true;request(true);}
            render();main.postDelayed(this,1000);}};
    void fix(Location raw){
        if(closed||raw==null)return;
        long now=SystemClock.elapsedRealtime();boolean reacquire=fixAt>0&&(now<fixAt||now-fixAt>12000);
        if(reacquire){reacquiring=true;prior=Double.NaN;suspect=false;deviation.reset();eta.reset();}
        last=new Location(raw);fixAt=now;
        if(raw.hasSpeed()&&raw.getSpeed()>1.2||host.currentSpeedKmh>5)routeGlow.stop();
        if(!currentKey().equals(key)){request(true);return;}if(route==null){request(false);return;}
        NavigationGeometry.Projection p=NavigationGeometry.project(shape,lengths,raw.getLatitude(),raw.getLongitude(),prior,raw.hasBearing()?raw.getBearing():Double.NaN,raw.hasAccuracy()?raw.getAccuracy():50,raw.hasSpeed()?raw.getSpeed():host.currentSpeedKmh/3.6);
        double acc=raw.hasAccuracy()?Math.max(1,raw.getAccuracy()):50,speed=raw.hasSpeed()?raw.getSpeed():host.currentSpeedKmh/3.6,bearing=raw.hasBearing()?raw.getBearing():Double.NaN;
        double angle=Double.isFinite(bearing)&&Double.isFinite(p.bearing)?Math.abs(((bearing-p.bearing+540)%360)-180):0;
        double distanceThreshold = Math.max(suspect ? 16 : 24, acc * 1.8);
        suspect = p.distance > distanceThreshold || (angle > 125 && speed >= 2.5 && acc <= 25);
        if(!suspect&&(!reacquiring||acc<=35)&&p.distance<=Math.max(12,Math.min(42,acc*1.5)))prior=p.progress;
        eta.offer(fixAt,speed,acc,!suspect&&p.distance<=20,NavigationProgress.expectedSpeed(route,p.progress,total));
        // A stationary driver can return off the old route after a tunnel/background gap.
        // Rebuild immediately from a fresh accurate fix; ordinary jitter still needs evidence.
        if(reacquiring&&suspect&&acc<=35&&p.distance>Math.max(30,acc*1.8)){
            reacquiring=false;evaluation=false;recovery.require(fixAt);request(true);render();return;
        }
        if(reacquiring&&!suspect&&acc<=35)reacquiring=false;
        boolean stationaryOffRoute = suspect && acc <= 30 && speed < 1.2
                && p.distance > Math.max(35, acc * 1.8)
                && NavigationGeometry.meters(originLat, originLng, raw.getLatitude(), raw.getLongitude()) > 35;
        if (!stationaryOffRoute || reacquire) stationaryDeviationSince = 0;
        if (stationaryOffRoute && stationaryDeviationSince == 0) stationaryDeviationSince = fixAt;
        boolean confirmedStationary = stationaryDeviationSince != 0 && fixAt - stationaryDeviationSince >= 3500;
        NavigationDeviationDetector.Reason reason = deviation.offer(fixAt, raw.getLatitude(), raw.getLongitude(),
                acc, speed, bearing, p.bearing, p.distance);
        if (confirmedStationary || reason != NavigationDeviationDetector.Reason.NONE) {
            stationaryDeviationSince = 0;
            evaluation = false;
            recovery.require(fixAt);
            request(true);
        } else if (!suspect && !recovery.needed() && !requests.busy()
                && refresh.due(fixAt, raw.getLatitude(), raw.getLongitude(), speed, acc,
                NavigationProgress.remaining(route, prior, total).meters)) {
            evaluation = true;
            request(true);
        }
        render();
    }
    void revokeLocal(){
        if(route==null||!route.localVerified)return;
        requests.invalidate();route=null;shape.clear();lengths.clear();visualRevision++;deviation.reset();refresh.reset();recovery.reset();eta.reset();prior=Double.NaN;suspect=false;clearLines();request(true);
    }
    void request(boolean force){
        if(closed||!active||!requests.valid())return;
        if(NavigationTargetPolicy.terminal(host.order)){requests.invalidate();route=null;clearLines();summary("Navigasi berakhir • pesanan selesai/dibatalkan");return;}
        NavigationTargetPolicy.Target next=currentTarget();String nextKey=next.key(host.order)+"|"+profile();
        if(!nextKey.equals(key)){requests.invalidate();key=nextKey;target=next;route=null;visualRevision++;shape.clear();lengths.clear();deviation.reset();recovery.reset();refresh.reset();eta.reset();prior=Double.NaN;evaluation=false;suspect=false;stationaryDeviationSince=0;clearLines();}
        target=next;if(!target.valid()||!freshFix(SystemClock.elapsedRealtime())){summary("Menunggu GPS/tujuan yang valid");return;}
        
        if(route==null){
            StableRouteEngine.RouteSet seed=TripAgreedGuidanceV92.seed(host.order,target.mode,profile(),last.getLatitude(),last.getLongitude(),target.lat,target.lng);
            if(seed!=null){route=seed.routes.get(0);used=seed.usedProfile;install();render();force=true;}
        }
        if(requests.busy()||(recovery.needed()&&!recovery.due(SystemClock.elapsedRealtime())))return;
        if(!force&&route!=null){render();return;}
        originLat=last.getLatitude();
        originLng=last.getLongitude();
        requestStartedAt=SystemClock.elapsedRealtime();
        recovery.require(requestStartedAt);
        double heading=last.hasBearing()&&last.hasSpeed()&&last.getSpeed()>=2.5&&last.hasAccuracy()&&last.getAccuracy()<=25?last.getBearing():Double.NaN;
        requests.request(key,originLat,originLng,target.lat,target.lng,profile(),heading,force);
        render();
    }
    private android.widget.TextView lastSummaryView;
    private String lastSummary = "";
    private long visualRevision;
    long visualRevision(){return visualRevision;}
    NavigationGeometry.Point visualPoint(double progress){return NavigationGeometry.at(shape,lengths,progress);}
    NavigationMotionInterpolator.Pose visualPose(Location fix){
        if(route==null||suspect||shape.size()<2)return null;
        NavigationGeometry.Projection p=NavigationGeometry.project(shape,lengths,fix.getLatitude(),fix.getLongitude(),prior,fix.hasBearing()?fix.getBearing():Double.NaN,fix.hasAccuracy()?fix.getAccuracy():50,fix.hasSpeed()?fix.getSpeed():host.currentSpeedKmh/3.6);double accuracy=fix.hasAccuracy()?fix.getAccuracy():50;
        if(p.distance>Math.max(12,Math.min(35,accuracy*1.5)))return null;NavigationGeometry.Point point=visualPoint(p.progress);if(point==null)return null;
        return new NavigationMotionInterpolator.Pose(point.lat,point.lng,point.bearing,p.progress,fix.hasSpeed()?fix.getSpeed():0,true);
    }
    private void install(){reacquiring=false;stationaryDeviationSince=0;visualRevision++;shape.clear();lengths.clear();total=0;for(int i=0;i<route.latLngPoints.length();i++){JSONArray p=route.latLngPoints.optJSONArray(i);if(p==null)continue;double[] xy={p.optDouble(0),p.optDouble(1)};if(!shape.isEmpty()){double[] q=shape.get(shape.size()-1);total+=NavigationGeometry.meters(q[0],q[1],xy[0],xy[1]);}shape.add(xy);lengths.add(total);}drawnMap=null;}
    void render(){
        try{renderMap();}catch(RuntimeException e){NavigationDiagnostics.error(host,"TRIP_LIVE_MAP_FAILED",e);summary("Peta belum siap • panduan rute tetap tersimpan");}
    }
    private void renderMap(){
        if(closed||host.googleMap==null||!host.mapReady)return;
        if(NavigationTargetPolicy.terminal(host.order)){summary("Navigasi berakhir • pesanan selesai/dibatalkan");return;}
        if(route!=null&&drawnMap!=host.googleMap){
            clearLines();List<LatLng> points=host.parseRoutePoints(route.pointsJson());
            Polyline line=host.googleMap.addPolyline(new PolylineOptions().addAll(points).width(host.dp(5)).color(DriverThemeTokens.color(host,"pickup".equals(target.mode)?"#1683FF":"#16A34A")).zIndex(3));
            if("pickup".equals(target.mode)){host.pickupPolyline=line;host.pendingPickupRoutePoints=route.pointsJson();host.pendingDeliveryRoutePoints="";}else{host.deliveryPolyline=line;host.pendingDeliveryRoutePoints=route.pointsJson();host.pendingPickupRoutePoints="";}
            if(active&&host.currentSpeedKmh<=5&&last!=null&&last.hasSpeed()&&last.getSpeed()<=1.2)routeGlow.start(host.googleMap,points,host.dp(3));
            drawnMap=host.googleMap;if(!host.overviewMapApplied){host.fitNativeOverview();host.overviewMapApplied=true;}
        }
        drawReference();
        long now = SystemClock.elapsedRealtime();
        if (target == null || !target.valid()) { summary("Menunggu titik tujuan"); return; }
        if (!freshFix(now)) {
            summary(route == null ? "Menunggu GPS" : "Menunggu GPS • rute tersimpan");
            return;
        }
        boolean updating = showUpdateStatus(requests.busy(), requestStartedAt, now);
        if (route == null) {
            summary(updating ? "Menyiapkan rute jalan…" : "Rute jalan belum tersedia");
            return;
        }
        if (suspect) {
            summary(updating ? "Memperbarui rute…" : "Posisi di luar rute • rute tersimpan");
            return;
        }
        NavigationProgress p=NavigationProgress.remaining(route,prior,total);double seconds=eta.seconds(SystemClock.elapsedRealtime(),p.meters,p.seconds,route.distanceMeters,route.durationSeconds);
        double gap=NavigationGeometry.meters(host.lastDriverLat,host.lastDriverLng,target.lat,target.lng);
        String label="pickup".equals(target.mode)?"penjemputan":target.mode.startsWith("waypoint_")?"stop berikutnya":"pengantaran";
        String text=p.meters<=20&&gap>35?"Ujung rute jalan • tujuan masih ±"+Math.round(gap)+" m":String.format(Locale.US,"Ke %s • sisa jalan %.1f km • ±%d menit",label,p.meters/1000,(int)Math.ceil(seconds/60));
        if(route.localVerified)text+=" • Jalur lokal";else if("google_routes".equals(route.etaSource))text+=" • Google Maps";else if(route.localRetryPending)text+=" • Koneksi lokal belum terhubung";
        else if(!route.comfortableRoads)text+=" • kualitas jalan belum terverifikasi";
        if("motor".equals(profile())&&!"motor".equals(used))text+="\nProfil motor belum tersedia • rute mobil";
        summary(text);
    }
    static boolean showUpdateStatus(boolean fetching, long startedAt, long now) {
        return fetching && now >= startedAt && now - startedAt < UPDATE_STATUS_MS;
    }

    private boolean freshFix(long now) {
        return last != null && now >= fixAt && now - fixAt <= FIX_MAX_AGE_MS
                && NavigationTargetPolicy.valid(last.getLatitude(), last.getLongitude());
    }
    private void drawReference(){
        JSONObject snapshot=host.order==null?null:host.order.optJSONObject("server_route");
        String k=System.identityHashCode(host.googleMap)+"|"+(host.order==null?"":host.order.optString("order_id",host.order.optString("id")))+"|"+(snapshot==null?"":snapshot.optString("route_hash")+"|"+snapshot.optLong("version",0));
        k+="|"+(host.order!=null&&host.order.optBoolean("local_route_revoked"))+"|"+(snapshot!=null&&snapshot.optBoolean("navigation_revoked"));
        if(k.equals(referenceKey))return;
        referenceKey=k;
        AgreedRouteSnapshotV84 agreed=AgreedRouteSnapshotV84.parse(snapshot);
        if(reference!=null){remove(reference);reference=null;}
        if(agreed==null||(host.order!=null&&host.order.optBoolean("local_route_revoked")))return;
        List<LatLng> points=new ArrayList<>();
        for(int i=0;i<agreed.coordinates.length();i++){
            JSONArray xy=agreed.coordinates.optJSONArray(i);
            points.add(new LatLng(xy.optDouble(1),xy.optDouble(0)));
        }
        // This line is the customer's originally agreed route, never live GPS guidance.
        reference=host.googleMap.addPolyline(new PolylineOptions().addAll(points).width(host.dp(3)).color(agreed.referenceColor).zIndex(1));
    }
    private void summary(String value) {
        if (host.tripLiveSummary == null || (host.tripLiveSummary == lastSummaryView && value.equals(lastSummary))) return;
        lastSummaryView = host.tripLiveSummary;
        lastSummary = value;
        lastSummaryView.setText(value);
    }
    private void remove(Polyline p){if(p!=null)try{p.remove();}catch(RuntimeException e){NavigationDiagnostics.error(host,"TRIP_LINE_REMOVE_FAILED",e);}}
    private void clearLines(){routeGlow.stop();remove(host.pickupPolyline);remove(host.deliveryPolyline);host.pickupPolyline=null;host.deliveryPolyline=null;drawnMap=null;}
    @Override public void close(){closed=true;routeGlow.stop();main.removeCallbacksAndMessages(null);requests.close();remove(reference);}
}
