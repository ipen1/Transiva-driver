package com.transiva.app;
import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.animation.ObjectAnimator;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import com.transiva.app.driver.data.DriverApiClient;
import com.transiva.app.driver.data.DriverNetworkRepository;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.MapView;
import com.google.android.gms.maps.MapsInitializer;
import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.model.BitmapDescriptorFactory;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.LatLngBounds;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.gms.maps.model.Polyline;
import com.google.android.gms.maps.model.PolylineOptions;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.Locale;
import android.util.Base64;
public class DriverTripActivity extends DriverTripActivityLayer2 {
    DriverTripQueueBadge queueBadge;
    private LinearLayout retainedMapCard;
    private FrameLayout premiumMap;
    private LinearLayout itinerary;
    private TextView pickupLine, deliveryLine;
    private TripMapChatPreview chatPreview;
    private int premiumTop = -1, premiumBottom = -1;
    private boolean mapFirstRide;
    @Override protected boolean premiumRideTrip() { return mapFirstRide; }
    private View retainedMapSlot;
    private ScrollView premiumHeaderPanel;
    private View premiumDockPanel;
    private PremiumRideTripLayout premiumLayout;
    private LinearLayout premiumSwipeDock;
    private NavigationFrameTelemetry frameTelemetry;
    private boolean realtimeTripRunning=false,realtimeBusy;
    private long realtimeGeneration;
    private DriverApiClient realtimeClient;
    private String realtimeSignature="";
    private DriverOrderSyncSignal orderSignal;
    private final Runnable realtimeTripPoll=new Runnable(){ public void run(){ if(!realtimeTripRunning||order==null||session==null)return; refreshButtons();refreshTripRealtime(); if(tripRecovery.due(android.os.SystemClock.elapsedRealtime()))requestStableRoute(true); mainHandler.postDelayed(this,3000L); } };
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        // Keep navigation/trip information visible while this Activity is in front.
        // Android automatically releases this flag when the Activity window is gone.
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        try{
            DriverSystemBars.setStatusBarColor(this, DriverThemeTokens.background(this));
            DriverSystemBars.setNavigationBarColor(this, DriverThemeTokens.background(this));
        }catch(Exception e){ TransivaDiagnostics.error(this,"order","TRIP_WINDOW_SETUP_FAILED",e); }
        session = new SessionManager(this);
        tripRouteScope = new DriverUiScope(this);
        if (!tripDetailsScreen()) {
            tripLiveRoutes = new TripLiveRouteController(this);
            tripVehicleMotion = new TripVehicleMotionController(this);
        }
        api = new DriverNetworkRepository(session);
        tripLocationController = new TripLocationController(this, new TripLocationController.Callback() {
            @Override public void onLocation(Location location) { onDriverLocationChanged(location); }
            @Override public void onPermissionRequired() {
                requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 701);
            }
        });
        loadSession();
        tripSnapshotStore = new TripOrderSnapshotStore(this);
        orderSignal = new DriverOrderSyncSignal(this, () -> order, this::refreshTripRealtime);
        loadOrder();
        String group = DriverOrderCardContent.groupId(order);
        if (!group.isEmpty()) {
            DriverOrderCardActions.openGroup(this, group);
            finish();
            return;
        }
        if(order!=null)try{order.put("source",isPickupOrder()?"pickup_orders":"orders");if(!NavigationTargetPolicy.terminal(order)){session.put("current_order_source",isPickupOrder()?"pickup_orders":"orders");session.put("current_order_id",orderId());}}catch(org.json.JSONException e){NavigationDiagnostics.error(this,"TRIP_SOURCE_FAILED",e);}
        actionSession = TripActionSession.get(this, order);
        mapFirstRide = order != null
                && (DeliveryTripPresentation.special(order) || isFoodOrder() || isRideService(order.optString("order_type")) || isRideService(order.optString("service_name")));
        queueBadge = new DriverTripQueueBadge(this);
        buildBase();
        if(order == null){ renderEmpty();
            renderEcosystemFeatures(); return; }
        renderOrder();
        // Realtime response includes the ecosystem atomically with the order.
        refreshButtons();
        // Warm StableRouteEngine cache before the driver taps Navigasi.
        // When a valid location already exists, native navigation can reuse it instantly.
        mainHandler.postDelayed(() -> {
            if(valid(lastDriverLat,lastDriverLng)) requestStableRoute(true);
        }, 250L);
    }
    @Override protected void onStart(){super.onStart();try{if(mapView!=null)mapView.onStart();}catch(RuntimeException e){NavigationDiagnostics.error(this,"TRIP_MAP_START_FAILED",e);}}
    @Override protected void onStop(){try{if(mapView!=null)mapView.onStop();}catch(RuntimeException e){NavigationDiagnostics.error(this,"TRIP_MAP_STOP_FAILED",e);}super.onStop();}
    @Override protected void onResume(){ super.onResume(); adoptActionSession(); if(isFinishing())return; if(queueBadge!=null)queueBadge.resume(); NavigationDisplayPolicy.prefer(this,NavigationCompatibilityProfile.resolve(this,"auto").visualFrameMs); if(frameTelemetry==null)frameTelemetry=new NavigationFrameTelemetry(this,"trip");frameTelemetry.start(); if(tripLiveRoutes!=null)tripLiveRoutes.active(true); if(tripVehicleMotion!=null)tripVehicleMotion.active(true); realtimeTripRunning=true;if(orderSignal!=null)orderSignal.active(true);tripStateFresh=actionSession!=null&&actionSession.fresh();refreshButtons(); mainHandler.removeCallbacks(realtimeTripPoll); mainHandler.post(realtimeTripPoll); try{ if(mapView!=null) mapView.onResume(); }catch(Exception e){ TransivaDiagnostics.error(this,"order","TRIP_MAP_RESUME_FAILED",e); } if(order != null) startLocationWatch(); if(communicationController!=null) communicationController.onStart(); if(chatPreview!=null && itinerary.isShown())chatPreview.start(); }
    @Override protected void onPause(){ if(queueBadge!=null)queueBadge.pause(); if(premiumLayout!=null){premiumLayout.detailsDrag.reset();premiumLayout.fare.dismiss();} if(chatPreview!=null)chatPreview.stop(); if(orderSignal!=null)orderSignal.active(false); if(frameTelemetry!=null)frameTelemetry.close(); if(tripLiveRoutes!=null)tripLiveRoutes.active(false); if(tripVehicleMotion!=null)tripVehicleMotion.active(false); tripStateFresh=false;tripSliding=false;tripTouchingMap=false;realtimeGeneration++;realtimeBusy=false;if(realtimeClient!=null)realtimeClient.shutdown(); destinationExtension.close(); realtimeTripRunning=false; mainHandler.removeCallbacks(realtimeTripPoll); if(communicationController!=null) communicationController.onStop(); stopLocationWatch(); try{ if(mapView!=null) mapView.onPause(); }catch(Exception e){ TransivaDiagnostics.error(this,"order","TRIP_MAP_PAUSE_FAILED",e); } super.onPause(); }
    @Override protected void onDestroy(){ if(tripVehicleMotion!=null)tripVehicleMotion.close(); if(tripLiveRoutes!=null)tripLiveRoutes.close(); realtimeGeneration++;if(realtimeClient!=null)realtimeClient.shutdown(); tripRouteGeneration++; if(tripRequestOwner!=null)tripRequestOwner.close();if(tripRouteScope!=null)tripRouteScope.close(); if(communicationController!=null) communicationController.onStop(); stopLocationWatch(); try{ if(mapView != null) mapView.onDestroy(); }catch(Exception e){ TransivaDiagnostics.error(this,"order","TRIP_MAP_DESTROY_FAILED",e); } super.onDestroy(); }
    @Override public void onLowMemory(){ super.onLowMemory(); try{ if(mapView!=null) mapView.onLowMemory(); }catch(Exception ignored){ TransivaDiagnostics.error(this,"order","NON_FATAL_EXCEPTION",ignored); } }
    private void adoptActionSession() {
        if (actionSession == null || order == null) return;
        JSONObject latest = actionSession.order();
        if (!NavigationTargetPolicy.same(order, latest)) return;
        boolean changed = !NavigationTargetPolicy.revision(order).equals(NavigationTargetPolicy.revision(latest));
        order = TripActionSession.merge(order, latest);
        if (changed && NavigationTargetPolicy.terminal(latest) && !tripDetailsScreen()) { clearActiveOrder(); finish(); return; }
        Location fix = actionSession.fix();
        if (fix != null) { tripArrivalFix = fix; lastDriverLat = fix.getLatitude(); lastDriverLng = fix.getLongitude(); }
        tripLastSync = actionSession.syncedAt();
        if (changed) renderOrder();
    }
    private SmartWaitingTextView waitingView;
    private SmartWaitingSwitch waitingSwitch;

    private void bindWaiting(JSONObject state) {
        if (waitingSwitch!=null) waitingSwitch.bind(state);
        if (waitingView!=null) waitingView.bind(state);
    }

    private void setTripWaiting() {
        tripMutationStarted();
        waitingSwitch.request(this,session,order,trustedArrivalFix(),(id,state)->{
            if (!id.equals(NavigationTargetPolicy.id(order))) return;
            tripMutationStarted();
            try {
                order.put("smart_waiting",state);
            } catch (org.json.JSONException error) {
                NavigationDiagnostics.error(this,"TRIP_WAITING_RESPONSE",error);
            }
            bindWaiting(state);
            saveActiveOrder();
            tripNeedsSync();
        });
    }
    private String waitingActionKey(JSONObject snapshot){
        JSONObject waiting=snapshot.optJSONObject("smart_waiting"),active=waiting==null?null:waiting.optJSONObject("active");
        return active==null?"":active.optString("id")+"|"+active.optString("point_key");
    }
    private void refreshTripRealtime(){
        if(NavigationTargetPolicy.terminal(order)||tripCancelRunning||realtimeBusy||updatingStatus||waypointArrivalBusy||!realtimeTripRunning||tripRouteScope==null||!tripRouteScope.alive())return;
        final long dbId=order.optLong("id",0);
        final String key=orderId(),before=status();final boolean pickup=isPickupOrder();final long mutation=tripMutationVersion;
        final long sharedVersion = actionSession == null ? -1 : actionSession.version();
        final long generation=++realtimeGeneration;final DriverApiClient client=new DriverApiClient(session,true);realtimeClient=client;realtimeBusy=true;
        boolean queued=tripRouteScope.execute(()->{
            try{
                JSONObject query=new JSONObject().put("order_id",key).put("order_db_id",dbId);if(pickup)query.put("source","pickup_orders");
                DriverApiClient.Result result=client.post(pickup?"smart_waiting.php":"driver_trip_realtime.php",query);
                final JSONObject state=result.body.optJSONObject("smart_waiting"),fresh=result.body.optJSONObject("order");
                tripRouteScope.post(()->{
                    if(mutation!=tripMutationVersion||tripCancelRunning||updatingStatus||waypointArrivalBusy||generation!=realtimeGeneration||!realtimeTripRunning||!key.equals(orderId())||pickup!=isPickupOrder()||!before.equals(status()))return;
                    try{
                        if (actionSession != null && (actionSession.busy() || actionSession.version() != sharedVersion)) return;
                        if(fresh==null)return;
                        String freshId=first(fresh.optString("order_id"),fresh.optString("id"));
                        if(!key.equals(freshId)&&!internalId().equals(fresh.optString("id")))return;
                        if(actionSession!=null)actionSession.synced(fresh);
                        tripConnectionLost=false;
                        if(NavigationTargetPolicy.terminal(fresh) && !DriverOrderStateMachine.normalize(fresh.optString("status")).equals("finished")){
                            showTripEnded(fresh.optString("status"));
                            return;
                        }
                        tripStateFresh=true;tripLastSync=android.os.SystemClock.elapsedRealtime();
                        if(pickup){
                            order.put("smart_waiting",state);bindWaiting(state);
                            if(fresh!=null){
                                String signature=fresh.optString("status")+"|"+fresh.optString("assignment_version")+"|"+fresh.optInt("customer_received")+"|"+fresh.optString("price")+"|"+fresh.optString("price_change_status")+"|"+String.valueOf(fresh.optJSONObject("ecosystem"))+"|"+fresh.optString("pickup_lat")+"|"+fresh.optString("pickup_lng")+"|"+fresh.optString("delivery_lat")+"|"+fresh.optString("delivery_lng")+"|"+fresh.optString("destination_lat")+"|"+fresh.optString("destination_lng");
                                if(!signature.equals(realtimeSignature)){realtimeSignature=signature;java.util.Iterator<String> fields=fresh.keys();while(fields.hasNext()){String field=fields.next();order.put(field,fresh.opt(field));}saveActiveOrder();renderOrder();refreshButtons();requestStableRoute(false);}
                                if(NavigationTargetPolicy.terminal(order)){NavigationSessionStore.clear(this);NavigationGuidanceService.stop(this);DriverGuardianManager.invalidate(this);}
                            }
                        }
                        else if(fresh!=null){
                            String incoming=first(fresh.optString("order_id"),fresh.optString("id"));if(!key.equals(incoming)&&!internalId().equals(fresh.optString("id")))return;
                            JSONObject routeSnapshot=fresh.optJSONObject("server_route");
                            String signature=fresh.optString("status")+"|"+fresh.optString("assignment_version")+"|"+fresh.optString("customer_received")+"|"+fresh.optString("price")+"|"+NavigationTargetPolicy.revision(fresh)+"|"+fresh.optString("delivery_lat")+"|"+fresh.optString("delivery_lng")+"|"+String.valueOf(fresh.optJSONObject("ecosystem"))+"|"+String.valueOf(fresh.optJSONObject("destination_extension"))+"|"+String.valueOf(fresh.optJSONObject("extra_fare_request"))+"|"+fresh.optString("price_change_status")+"|"+waitingActionKey(fresh)+"|"+(routeSnapshot==null?"":routeSnapshot.optString("route_hash")+":"+routeSnapshot.optLong("version"))+(isFoodOrder()||DeliveryTripPresentation.special(order)?fresh.optString("note")+String.valueOf(fresh.optJSONObject("shopping_plan")):"");
                            JSONObject waiting=fresh.optJSONObject("smart_waiting");order.put("smart_waiting",waiting);bindWaiting(waiting);
                            if(signature.equals(realtimeSignature)){refreshButtons();return;}realtimeSignature=signature;
                            order=fresh;saveActiveOrder();renderOrder();refreshButtons();requestStableRoute(false);
                            String next=status();if(NavigationTargetPolicy.terminal(order)){NavigationSessionStore.clear(this);NavigationGuidanceService.stop(this);DriverGuardianManager.invalidate(this);}
                        }
                        refreshButtons();
                    }catch(Exception error){TransivaDiagnostics.error(this,"navigation","TRIP_REFRESH_APPLY_FAILED",error);}
                });
            }catch(Exception error){
                tripRouteScope.post(() -> {
                    if(generation!=realtimeGeneration||mutation!=tripMutationVersion||!realtimeTripRunning||tripCancelRunning
                            ||!key.equals(orderId())||pickup!=isPickupOrder())return;
                    if(DriverOrderSyncSignal.assignmentEnded(error)) showTripEnded("assignment_ended");
                    else {
                        tripConnectionLost=true;
                        refreshButtons();
                    }
                });
            }
            finally{client.shutdown();tripRouteScope.post(()->{if(generation==realtimeGeneration)realtimeBusy=false;});}
        });
        if(!queued){realtimeBusy=false;client.shutdown();}
    }
    private void showTripEnded(String status) {
        if (order == null || NavigationTargetPolicy.terminal(order)) return;
        try { order.put("status", status); }
        catch (org.json.JSONException invalid) { return; }
        realtimeTripRunning = false;
        mainHandler.removeCallbacks(realtimeTripPoll);
        tripMutationStarted();
        if (tripLiveRoutes != null) tripLiveRoutes.active(false);
        if (tripVehicleMotion != null) tripVehicleMotion.active(false);
        stopLocationWatch();
        NavigationGuidanceService.stopFor(this, order);
        tripSnapshotStore.clearFor(order);
        DriverMessageUnreadRepository.clearOrder(this, tripOrderId());
        renderEmpty();
        tripNeedsSync();
        String message = status.contains("cancel") ? "Pesanan dibatalkan." : "Penugasan pesanan ini telah berakhir.";
        PremiumDialogs.builder(this).setTitle("Perjalanan Berakhir").setMessage(message)
                .setCancelable(false).setPositiveButton("Kembali", (dialog, button) -> finish()).show();
    }
    protected void loadSession(){
        try{
            SessionManager s = new SessionManager(this);
            driverUsername = first(s.getUsername(), s.getName(), "");
            driverType = normalizeDriverType(first(s.getDriverType(), s.getRole(), ""));
        }catch(Exception e){ TransivaDiagnostics.error(this,"session","TRIP_SESSION_LOAD_FAILED",e); }
        if(driverUsername.isEmpty()) driverUsername = getSharedPreferences(PREF_NAME, MODE_PRIVATE).getString("username", "");
        driverType = normalizeDriverType(first(driverType, getSharedPreferences(PREF_NAME, MODE_PRIVATE).getString("driver_type", ""), "motor"));
    }
    protected String normalizeDriverType(String value){
        value = first(value, "motor").toLowerCase(Locale.US).trim();
        if(value.equals("car") || value.equals("mobil") || value.equals("driver_car") || value.equals("transcar") || value.equals("angkot") || value.equals("taxi")) return "car";
        if(value.equals("bike") || value.equals("motorcycle") || value.equals("moto") || value.equals("driver_motor") || value.equals("transbike")) return "motor";
        return value.contains("car") || value.contains("mobil") ? "car" : "motor";
    }
    protected String resolveDriverTypeFromOrder(){
        if(order == null) return normalizeDriverType(driverType);
        String value = first(
                order.optString("driver_type"),
                order.optString("vehicle_type"),
                order.optString("price_mode"),
                order.optString("mode"),
                order.optString("service_mode"),
                order.optString("order_mode"),
                order.optString("active_driver_type"),
                driverType,
                "motor"
        );
        return normalizeDriverType(value);
    }
    protected String vehicleEmoji(){
        return "car".equals(resolveDriverTypeFromOrder()) ? "🚘" : "🏍️";
    }
    protected String vehicleLabel(){
        return "car".equals(resolveDriverTypeFromOrder()) ? "Mobil / Car" : "Motor / Bike";
    }
    protected void loadOrder(){
        try{
            String raw = first(getIntent().getStringExtra("order_json"), getIntent().getStringExtra("active_order_json"), pref("driver_active_order_json"), pref("active_order_json"), pref("activeOrder"));
            if(raw.trim().startsWith("{")) order = new JSONObject(raw);
        }catch(Exception ignored){ TransivaDiagnostics.error(this,"order","NON_FATAL_EXCEPTION",ignored); }
        if(order == null){
            String id = first(getIntent().getStringExtra("order_id"), pref("driver_active_order_id"));
            if(!id.isEmpty()){
                order = new JSONObject();
                try{
                    order.put("id", id); order.put("order_id", id); order.put("status", first(pref("driver_active_order_status"), "taken"));
                    order.put("pickup_address", pref("driver_active_pickup_address")); order.put("delivery_address", pref("driver_active_delivery_address"));
                    order.put("pickup_lat", pref("driver_active_pickup_lat")); order.put("pickup_lng", pref("driver_active_pickup_lng"));
                    order.put("delivery_lat", pref("driver_active_delivery_lat")); order.put("delivery_lng", pref("driver_active_delivery_lng"));
                    order.put("price", pref("driver_active_price"));
                }catch(Exception ignored){ TransivaDiagnostics.error(this,"order","NON_FATAL_EXCEPTION",ignored); }
            }
        }
        if(order != null){
            orderKind = first(getIntent().getStringExtra("order_kind"), order.optString("order_kind"), order.optString("source"), order.optString("source_table"), order.optString("type"), pref("driver_active_order_kind"), "orders").toLowerCase(Locale.US);
            orderKind = orderKind.contains("pickup") ? "pickup" : "order";
            driverType = resolveDriverTypeFromOrder();
            saveActiveOrder();
        }
    }
    static boolean isRideService(String raw) {
        String name = raw.toLowerCase(Locale.US).replaceAll("[^a-z]", "");
        return java.util.Arrays.asList("transride", "transbike", "transcar", "ride", "bike", "car")
                .stream().anyMatch(type -> name.equals(type) || (type.startsWith("trans") && name.startsWith(type)));
    }
    protected void buildBase(){
        if (premiumRideTrip()) { buildPremiumBase(); return; }
        FrameLayout page = new FrameLayout(this); page.setBackgroundColor(DriverThemeTokens.color(this, "#F3F8FF"));
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        page.addView(screen, new FrameLayout.LayoutParams(-1, -1));
        ScrollView scroll = new NavigationTripScrollView(this);
        screen.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setPadding(dp(14), dp(12), dp(14), dp(16));
        scroll.addView(root, new ScrollView.LayoutParams(-1,-2));
        actionDock = new LinearLayout(this);
        actionDock.setOrientation(LinearLayout.VERTICAL);
        actionDock.setPadding(dp(14), dp(8), dp(14), dp(10));
        actionDock.setBackgroundColor(DriverThemeTokens.surface(this));
        screen.addView(actionDock, new LinearLayout.LayoutParams(-1, -2));
        progressBar = new ProgressBar(this);
        progressBar.setVisibility(View.GONE);
        page.addView(progressBar, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER));
        setContentView(page);
        DriverAppSettings.apply(this);
    }
    private void buildPremiumBase() {
        PremiumRideTripLayout layout = new PremiumRideTripLayout(this);
        premiumLayout = layout;
        premiumMap = layout.premiumMap;
        itinerary = layout.itinerary;
        actionDock = layout.actionDock;
        premiumHeaderPanel = layout.headerPanel;
        premiumDockPanel = layout.dockPanel;
        premiumSwipeDock = layout.swipeDock;
        pickupLine = layout.pickupLine;
        deliveryLine = layout.deliveryLine;
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(8), dp(12), dp(12));
        progressBar = new ProgressBar(this);
        progressBar.setElevation(dp(8));
        progressBar.setVisibility(View.GONE);
        premiumMap.addView(progressBar, new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER));
        chatPreview = FoodTripChatFactory.trip(this, premiumMap, () -> order,
                () -> premiumHeaderPanel.getBottom(), () -> premiumDockPanel.getTop() - dp(46));
        setContentView(premiumMap);
        DriverAppSettings.apply(this);
    }
    void showPremiumDetails() {
        openPremiumDetails(false);
    }

    void openPremiumDetails(boolean dragged) {
        if (order == null || NavigationTargetPolicy.terminal(order) || isFinishing()) return;
        Intent details = new Intent(this, DriverTripDetailsActivity.class)
                .putExtra("order_json", order.toString()).putExtra("order_kind", orderKind)
                .putExtra("trip_fix", trustedArrivalFix())
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(details);
        overridePendingTransition(dragged ? R.anim.global_chat_hold : R.anim.trip_details_enter,
                R.anim.global_chat_hold);
    }

    @Override protected void refreshButtons() {
        super.refreshButtons();
        if (premiumLayout != null) premiumLayout.fare.bind();
    }

    void updatePremiumMapInsets() {
        if (tripSliding || googleMap == null || premiumHeaderPanel == null || premiumDockPanel.getTop() <= 0) return;
        int topInset = premiumHeaderPanel.getBottom() + dp(4);
        int bottomInset = premiumMap.getHeight() - premiumDockPanel.getTop() + dp(5);
        if (mapView != null) {
            TransivaMapLayers.moveAboveDock(mapView, topInset + dp(4), bottomInset + dp(51));
        }
        if (topInset + bottomInset + dp(46) >= premiumMap.getHeight()) return;
        if (topInset == premiumTop && bottomInset == premiumBottom) return;
        premiumTop = topInset;
        premiumBottom = bottomInset;
        googleMap.setPadding(dp(5), topInset, dp(5), bottomInset);
        fitNativeOverview();
    }
    protected void renderEmpty(){
        if (premiumMap != null) {
            if (chatPreview != null) chatPreview.stop();
            premiumMap.removeAllViews();
            premiumMap.addView(root, new FrameLayout.LayoutParams(-1, -2));
        }
        root.removeAllViews(); top("Driver Trip", "");
        LinearLayout c = card(); c.setPadding(dp(18), dp(16), dp(18), dp(16));
        c.addView(text(order == null ? "Order tidak ditemukan." : "Perjalanan telah berakhir.", 16, "#64748B", false));
        Button back = outline("Kembali ke Dashboard"); back.setOnClickListener(v -> finish()); c.addView(back, btnLp(14)); add(c,0,dp(8),0,0);
    }
    protected void renderOrder(){
        if(tripTouchingMap||tripSliding){pendingTripRender=true;return;}
        LinearLayout displayRoot=root;
        root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        retainedMapSlot=null;
        try {
        root.removeAllViews();
        if (!premiumRideTrip() && !tripDetailsScreen()) top("Driver Trip", "");
        addHeaderCard();
        JSONObject stopPolicy=order.optJSONObject("stop_pricing");
        if(stopPolicy==null){try{stopPolicy=new JSONObject(order.optString("note","{}")).optJSONObject("stop_pricing");}catch(Exception ignored){}}
        if(stopPolicy!=null && !tripDetailsScreen()){
            LinearLayout appreciation=card();appreciation.setPadding(dp(14),dp(12),dp(14),dp(12));
            appreciation.addView(text("WAKTU ANDA BERHARGA",11,"#A17A2B",true));
            appreciation.addView(text("100% biaya tunggu untuk Anda",14,"#0B477D",true));
            appreciation.addView(text("Karena kami menghargai waktu driver",12,"#64748B",false));
            JSONObject commission=order.optJSONObject("commission");
            if(commission!=null)appreciation.addView(text("Potongan aplikasi Rp"+java.text.NumberFormat.getNumberInstance(new Locale("id","ID")).format(commission.optInt("app_fee"))+" • Bersih Rp"+java.text.NumberFormat.getNumberInstance(new Locale("id","ID")).format(commission.optInt("driver_net"))+" + biaya tunggu",12,"#64748B",false));
            add(appreciation,0,dp(8),0,dp(8));
        }
        waitingView=new SmartWaitingTextView(this);
        if (tripDetailsScreen()) add(waitingView.compactDetailRow(),0,0,0,dp(6));
        else if (!premiumRideTrip()) root.addView(waitingView,new LinearLayout.LayoutParams(-1,-2));
        if (waitingSwitch==null) {
            waitingSwitch=new SmartWaitingSwitch(this,this::trustedArrivalFix);
            waitingSwitch.setOnClickListener(v->setTripWaiting());
        } else if (waitingSwitch.getParent() instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup)waitingSwitch.getParent()).removeView(waitingSwitch);
        }
        if (!premiumRideTrip() || tripDetailsScreen()) {
            add(waitingSwitch,0,0,0,dp(6));
            bindWaiting(order.optJSONObject("smart_waiting"));
        }
        if(actionDock!=null)actionDock.removeAllViews();
        addLocationCard("Jemput", pickupAddress(), true);
        addLocationCard("Pengantaran", deliveryAddress(), false);
        if(!"arrived_delivery".equals(status()) || extensionNeedsArrival())addMapCard();
        if (tripDetailsScreen()) addFoodOrNoteCard();
        addActions();
        if("arrived_delivery".equals(status()) && !extensionNeedsArrival())addMapCard();
        if (!tripDetailsScreen() && !premiumRideTrip()) {
            Button details = outline("Detail pesanan");
            details.setOnClickListener(v -> showPremiumDetails());
            add(details, 0, 0, 0, dp(10));
        }
        if (tripDetailsScreen()) {
            String reference = DriverOrderCardContent.reference(order);
            if (!reference.isEmpty()) add(DriverOrderCardActions.reference(this, reference), 0, dp(8), 0, dp(8));
        }
        } finally {
            LinearLayout fresh=root;root=displayRoot;
            TripMapContent.apply(displayRoot,fresh,retainedMapCard,retainedMapSlot);
        }
        if (premiumRideTrip() && !tripDetailsScreen()) {
            pickupLine.setText(PremiumRideTripLayout.shortPlace(
                    isFoodOrder() ? FoodTripPresentation.restaurant(order) : pickupAddress()));
            deliveryLine.setText(PremiumRideTripLayout.shortPlace(deliveryAddress()));
            updateTripPointCorrection((LinearLayout)((View)pickupLine.getParent()).getParent(),true);
            updateTripPointCorrection((LinearLayout)((View)deliveryLine.getParent()).getParent(),false);
        }
        if (premiumRideTrip() && !tripDetailsScreen() && actionDock!=null) {
            premiumSwipeDock.removeAllViews();
            for (View view : new View[]{dockHint, arrivedPickupBtn, startDeliveryBtn, waypointBtn,
                    arrivedDeliveryBtn, finishBtn}) {
                actionDock.removeView(view);
                premiumSwipeDock.addView(view);
            }
            actionDock.addView(waitingView.tripDetailRow(waitingSwitch), 0, new LinearLayout.LayoutParams(-1, -2));
            actionDock.addView(premiumLayout.detailsDrag.handle(), 0);
            bindWaiting(order.optJSONObject("smart_waiting"));
        }
        if(mapReady){initNativeTripMarkers();applyPendingRoute();updateMap();}
    }
    protected void top(String title, String sub){
        LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL); row.setPadding(0,0,0,dp(14));
        TextView back = text("‹", 38, "#0B3A78", true); back.setGravity(Gravity.CENTER); back.setBackground(round("#FFFFFF", dp(22))); back.setOnClickListener(v -> finish());
        row.addView(back, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); col.setPadding(dp(14),0,0,0);
        col.addView(text(title, 21, "#0B3A78", true)); if(!sub.isEmpty())col.addView(text(sub, 12, "#64748B", false)); row.addView(col, new LinearLayout.LayoutParams(0,-2,1));
        TextView online = text("• Online", 13, "#059669", true); online.setGravity(Gravity.CENTER); online.setPadding(dp(12), dp(8), dp(12), dp(8)); online.setBackground(round("#DCFCE7", dp(22))); row.addView(online);
        LinearLayout.LayoutParams queue = new LinearLayout.LayoutParams(dp(44), dp(44));
        queue.setMarginStart(dp(6));
        row.addView(DriverOrderCardActions.queue(this, queueBadge), queue);
        root.addView(row);
    }
    void showCustomerNote() {
        JSONObject shopping = DriverShoppingPlanView.plan(order);
        if (shopping != null) {
            ScrollView scroll = new ScrollView(this);
            scroll.addView(DriverShoppingPlanView.view(this, shopping, false));
            PremiumDialogs.builder(this).setTitle("Daftar belanja").setView(scroll)
                    .setPositiveButton("Tutup", null).show();
            return;
        }
        info("Catatan pelanggan", first(customerNote(), "Tidak ada catatan pelanggan."));
    }
    protected void addHeaderCard(){
        LinearLayout h = card(); h.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL); h.addView(top);
        LinearLayout left = new LinearLayout(this); left.setOrientation(LinearLayout.VERTICAL); top.addView(left, new LinearLayout.LayoutParams(0,-2,1));
        left.addView(text(cleanServiceLabel() + " • " + vehicleLabel(), 14, "#64748B", true));
        statusBadge = text(statusLabel(status()), 12, "#FFFFFF", true); statusBadge.setGravity(Gravity.CENTER); statusBadge.setPadding(dp(12), dp(7), dp(12), dp(7)); statusBadge.setBackground(gradient("#086BFF", "#2EA2FF", dp(18))); top.addView(statusBadge);
        LinearLayout stats = new LinearLayout(this); stats.setOrientation(LinearLayout.HORIZONTAL); stats.setGravity(Gravity.CENTER); LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1,-2); sp.setMargins(0, dp(14),0,0); h.addView(stats, sp);
        mini(stats, "", "Total Bayar", rupiah(optDouble("price", "fare", "total"))); mini(stats, "", "Jarak Pesanan", one(optDouble("distance_km")) + " KM"); mini(stats, "", "Estimasi Awal", zero(optDouble("duration_minutes")) + " menit");
        double orderVoucher = optDouble("total_discount", "voucher_discount"); if(orderVoucher > 0){ TextView subsidy=text("🏷 Customer mendapat potongan " + rupiah(orderVoucher) + " • biaya ditanggung Transiva • pendapatan Anda tetap dihitung dari ongkir normal.",12,"#047857",true); subsidy.setPadding(dp(12),dp(10),dp(12),dp(10)); h.addView(subsidy); }
        distanceInfo = text("📡 Mengukur jarak driver...", 13, "#64748B", false); distanceInfo.setPadding(0, dp(10),0,0); h.addView(distanceInfo);
        tripLiveSummary=text("Menyiapkan rute jalan…",13,"#0878F9",true);tripLiveSummary.setPadding(0,dp(6),0,dp(4));h.addView(tripLiveSummary);
        if (premiumRideTrip()) {
            h.removeView(tripLiveSummary);
            View previousSummary = itinerary.findViewWithTag("trip_route_summary");
            if (previousSummary != null) itinerary.removeView(previousSummary);
            tripLiveSummary.setTag("trip_route_summary");
            tripLiveSummary.setSingleLine(true);
            tripLiveSummary.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tripLiveSummary.setTextColor(TripChrome.ink(this));
            tripLiveSummary.setTextSize(11);
            tripLiveSummary.setIncludeFontPadding(false);
            tripLiveSummary.setPadding(dp(5), dp(4), dp(5), dp(4));
            android.graphics.drawable.GradientDrawable statusDot = DriverNavigationUi.roundRect(
                    DriverThemeTokens.accent(this), dp(8));
            statusDot.setBounds(0, 0, dp(5), dp(5));
            tripLiveSummary.setCompoundDrawablesRelative(statusDot, null, null, null);
            tripLiveSummary.setCompoundDrawablePadding(dp(8));
            LinearLayout.LayoutParams summary = new LinearLayout.LayoutParams(-1, -2);
            summary.topMargin = dp(1);
            itinerary.addView(tripLiveSummary, summary);
        }
        h.addView(text("Garis berwarna: panduan aktif • abu-abu: rute pesanan",11,"#64748B",false));
        distanceHint = text("", 13, "#059669", true); distanceHint.setPadding(dp(12), dp(9), dp(12), dp(9)); distanceHint.setBackground(stroke("#ECFDF5", "#86EFAC", dp(14), 1)); LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1,-2); hp.setMargins(0, dp(8),0,0); h.addView(distanceHint, hp);
        TextView pay = text(order != null && "qris".equalsIgnoreCase(order.optString("payment_method")) ? "QRIS lunas · Rp0 ditagih"
                : isNonCash() ? "💳 NON-TUNAI • TransPay" : "💵 TUNAI • Tagih customer", 13, isNonCash() ? "#1D4ED8" : "#B45309", true); pay.setGravity(Gravity.CENTER); pay.setPadding(dp(12),dp(9),dp(12),dp(9)); pay.setBackground(stroke(isNonCash()?"#EFF6FF":"#FFFBEB", isNonCash()?"#93C5FD":"#FCD34D", dp(14),1)); LinearLayout.LayoutParams payLp=new LinearLayout.LayoutParams(-1,-2); payLp.setMargins(0,dp(8),0,0); h.addView(pay,payLp);
        add(h,0,dp(8),0,dp(12));
    }
    protected void mini(LinearLayout parent, String icon, String label, String value){
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); box.setGravity(Gravity.CENTER); box.setPadding(dp(3),0,dp(3),0);
        TextView i = text(icon, 20, "#0B3A78", false); i.setGravity(Gravity.CENTER); if(!icon.isEmpty())box.addView(i);
        TextView l = text(label, 11, "#64748B", false); l.setGravity(Gravity.CENTER); box.addView(l);
        TextView v = text(value, 13, "#111827", true); v.setGravity(Gravity.CENTER); box.addView(v);
        parent.addView(box, new LinearLayout.LayoutParams(0,-2,1));
    }
    protected void addLocationCard(String title, String body, boolean pickup){
        // Satu baris tanpa tombol navigasi samping. Tombol navigasi utama tetap ada di kartu Aksi Perjalanan.
        LinearLayout c = card(); c.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout row=new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout info=new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        TextView heading = text(title + ":", 12, "#0B3A78", true);
        heading.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD_ITALIC);
        info.addView(heading);
        TextView address=text(first(body,"-"),14,"#111827",false);
        address.setMaxLines(2);
        address.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(address);
        row.addView(info,new LinearLayout.LayoutParams(0,-2,1));
        addTripPointActions(row,pickup);
        c.addView(row,new LinearLayout.LayoutParams(-1,-2));
        c.setOnClickListener(v->openTripLocation(title,body,pickup));
        add(c,0,0,0,dp(12));
    }
    void addTripPointActions(LinearLayout row, boolean pickup) {
        addTripPointButton(row, R.drawable.ic_food_navigation, pickup ? "Rute jemput" : "Rute antar", () -> {
            if (order != null) new TripCommunicationController(this, order, driverUsername, null)
                    .openNavigation(pickup, lastDriverLat, lastDriverLng, true);
        });
        addTripPointButton(row, R.drawable.ic_trip_correct_location,
                pickup ? "Perbaiki titik jemput" : "Perbaiki titik antar",
                () -> DriverLocationProposal.show(this, session, order, trustedArrivalFix(), pickup ? "pickup" : "delivery"))
                .setTag("tripPointCorrection");
        updateTripPointCorrection(row,pickup);
    }

    private void updateTripPointCorrection(LinearLayout row, boolean pickup) {
        View correction=row.findViewWithTag("tripPointCorrection");
        if (correction != null) correction.setVisibility(DriverLocationProposal.canCorrect(order, pickup ? "pickup" : "delivery")
                ? View.VISIBLE : View.GONE);
    }

    private View addTripPointButton(LinearLayout row, int icon, String description, Runnable action) {
        android.widget.ImageButton button = new android.widget.ImageButton(this);
        button.setImageDrawable(TripChrome.icon(this, icon, 18, TripChrome.ink(this)));
        button.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        int imagePadding = dp(14);
        button.setContentDescription(description);
        button.setBackgroundTintList(null);
        button.setBackground(TripChrome.control(this, DriverThemeTokens.surfaceAlt(this), 0, 10, 6));
        button.setPadding(imagePadding, imagePadding, imagePadding, imagePadding);
        button.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(dp(48),dp(48));
        cell.setMarginStart(0);
        row.addView(button,cell);
        return button;
    }

    void openTripLocation(String title, String address, boolean pickup) {
        if (order!=null && (order.optInt("is_trans_simpel",0)!=0
                || orderId().startsWith("TS-") || "Trans Simpel".equalsIgnoreCase(order.optString("order_type")))) {
            TripCommunicationController navigation=communicationController;
            if (navigation==null) navigation=new TripCommunicationController(this,order,driverUsername,null);
            navigation.openNavigation(pickup,lastDriverLat,lastDriverLng);
            return;
        }
        info(title,first(address,"-"));
    }

    protected void addMapCard(){
        if (premiumRideTrip() && retainedMapCard != null) return;
        if (retainedMapCard != null) {
            retainedMapSlot = new View(this);
            retainedMapSlot.setVisibility(View.GONE);
            root.addView(retainedMapSlot, new LinearLayout.LayoutParams(-1, 0));
            return;
        }
        LinearLayout c = card();retainedMapCard=c; c.setPadding(dp(9), dp(8), dp(9), dp(9));
        if (premiumRideTrip()) {
            c.setPadding(0, 0, 0, 0);
            c.setElevation(0);
        } else c.addView(text("Peta perjalanan", 15, "#0B3A78", true));
        mapView = new MapView(this);
        mapView.onCreate(null);
        try { MapsInitializer.initialize(getApplicationContext(), MapsInitializer.Renderer.LATEST, null); } catch (Throwable ignored) { TransivaDiagnostics.error(this,"order","NON_FATAL_EXCEPTION",ignored); }
        final MapView createdMapView=mapView;
        mapView.getMapAsync(map -> {
            DriverGoogleMapStyle.apply(this, map);
            if(isFinishing()||isDestroyed()||mapView!=createdMapView)return;
            googleMap = map; mapReady = true;
            TransivaMapLayers.install(createdMapView, map);
            if (premiumRideTrip()) {
                TransivaMapLayers.useTripStyle(createdMapView);
                TransivaMapLayers.installGlobalChat(createdMapView, this, true);
            }
            try {
                googleMap.getUiSettings().setCompassEnabled(true);
                googleMap.getUiSettings().setZoomControlsEnabled(false);
                googleMap.getUiSettings().setMapToolbarEnabled(false);
                googleMap.setBuildingsEnabled(true);
                googleMap.getUiSettings().setScrollGesturesEnabled(true);
                googleMap.getUiSettings().setZoomGesturesEnabled(true);
                googleMap.getUiSettings().setRotateGesturesEnabled(true);
                googleMap.getUiSettings().setTiltGesturesEnabled(true);
                googleMap.setOnCameraMoveStartedListener(reason->{if(reason==com.google.android.gms.maps.GoogleMap.OnCameraMoveStartedListener.REASON_GESTURE){tripCameraFollowing=false;tripCameraBrowsing=true;if(tripFollowButton!=null)tripFollowButton.setVisibility(View.VISIBLE);}});
            } catch (Throwable ignored) { TransivaDiagnostics.error(this,"order","NON_FATAL_EXCEPTION",ignored); }
            if(tripSavedCamera!=null){googleMap.moveCamera(CameraUpdateFactory.newCameraPosition(tripSavedCamera));tripSavedCamera=null;}
            if (premiumRideTrip()) updatePremiumMapInsets();
            initNativeTripMarkers();
            applyPendingRoute();
            updateMap();
            if(pendingPickupRoutePoints.isEmpty()) requestStableRoute(true);
        });
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-1, dp(214)); mp.setMargins(0,dp(6),0,0);
        NavigationGestureContainer mapFrame=new NavigationGestureContainer(this);mapFrame.interaction(value->tripInteraction(true,value));mapFrame.addView(mapView,new FrameLayout.LayoutParams(-1,-1));
        tripFollowButton=text("◎  Ikuti",14,"#FFFFFF",true);tripFollowButton.setGravity(Gravity.CENTER);tripFollowButton.setBackground(round("#146DE8",dp(24)));tripFollowButton.setElevation(dp(4));tripFollowButton.setContentDescription("Ikuti posisi kendaraan pada peta perjalanan");
        FrameLayout.LayoutParams flp=new FrameLayout.LayoutParams(dp(86),dp(48),Gravity.BOTTOM|Gravity.RIGHT);flp.setMargins(dp(10),dp(10),dp(10),dp(10));mapFrame.addView(tripFollowButton,flp);tripFollowButton.setVisibility(premiumRideTrip() || !tripCameraFollowing ? View.VISIBLE : View.GONE);
        tripFollowButton.setOnClickListener(v->{tripCameraFollowing=true;tripCameraBrowsing=false;if (!premiumRideTrip()) tripFollowButton.setVisibility(View.GONE);if(googleMap!=null)googleMap.stopAnimation();if(tripVehicleMotion!=null)tripVehicleMotion.recenter();});
        if (premiumRideTrip()) {
            mp = new LinearLayout.LayoutParams(-1, -1);
            tripFollowButton.setText("");
            tripFollowButton.setCompoundDrawablesRelative(null,
                    TripChrome.icon(this, R.drawable.ic_trip_correct_location, 18, TripChrome.ink(this)), null, null);
            tripFollowButton.setBackground(TripChrome.control(this, DriverThemeTokens.surface(this),
                    DriverThemeTokens.border(this), 11, 4));
            tripFollowButton.setPadding(0, dp(15), 0, 0);
            flp.width = dp(48);
            premiumDockPanel.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                int margin = premiumMap.getHeight() - t + dp(8);
                if (flp.bottomMargin != margin) {
                    flp.bottomMargin = margin;
                    tripFollowButton.setLayoutParams(flp);
                }
            });
            premiumMap.addView(c, 0, new FrameLayout.LayoutParams(-1, -1));
        } else add(c,0,0,0,dp(12));
        c.addView(mapFrame, mp);
        if(realtimeTripRunning){mapView.onStart();mapView.onResume();}
    }
    protected void initNativeTripMarkers(){
        if(googleMap==null) return;
        double pLat=coord("pickup_lat","user_lat"), pLng=coord("pickup_lng","user_lng");
        double dLat=coord("delivery_lat","destination_lat"), dLng=coord("delivery_lng","destination_lng");
        if(valid(pLat,pLng)){LatLng position=new LatLng(pLat,pLng);if(pickupMarker==null)pickupMarker=googleMap.addMarker(new MarkerOptions().position(position).title("Pickup").icon((isFoodOrder()||DeliveryTripPresentation.special(order)) ? BitmapDescriptorFactory.fromBitmap(FoodTripMarker.bitmap(this,true,DeliveryTripPresentation.kind(order))) : BitmapDescriptorFactory.defaultMarker(premiumRideTrip() ? BitmapDescriptorFactory.HUE_ORANGE : BitmapDescriptorFactory.HUE_RED)));else pickupMarker.setPosition(position);}else if(pickupMarker!=null){pickupMarker.remove();pickupMarker=null;}
        if(valid(dLat,dLng)){LatLng position=new LatLng(dLat,dLng);if(deliveryMarker==null)deliveryMarker=googleMap.addMarker(new MarkerOptions().position(position).title("Tujuan Akhir").icon((isFoodOrder()||DeliveryTripPresentation.special(order)) ? BitmapDescriptorFactory.fromBitmap(FoodTripMarker.bitmap(this,false,DeliveryTripPresentation.kind(order))) : BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN)));else deliveryMarker.setPosition(position);}else if(deliveryMarker!=null){deliveryMarker.remove();deliveryMarker=null;}
        for(Marker m:waypointMarkers){ try{m.remove();}catch(Exception ignored){} } waypointMarkers.clear();
        DriverEcosystemFeatures eco=DriverEcosystemFeatures.from(order);
        for(int i=0;i<eco.waypoints.length();i++){ JSONObject w=eco.waypoints.optJSONObject(i); if(w==null)continue; double wl=w.optDouble("latitude",0),wn=w.optDouble("longitude",0); if(!valid(wl,wn))continue; int seq=w.optInt("sequence",i+1); String note=first(w.optString("note"),w.optString("address"),""); Marker m=googleMap.addMarker(new MarkerOptions().position(new LatLng(wl,wn)).title("Stop "+seq+(note.isEmpty()?"":" • "+note)).icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_ORANGE))); if(m!=null)waypointMarkers.add(m); }
        fitNativeOverview();
    }
    protected java.util.List<LatLng> parseRoutePoints(String json){
        java.util.ArrayList<LatLng> out=new java.util.ArrayList<>();
        try{ JSONArray a=new JSONArray(first(json,"[]")); for(int i=0;i<a.length();i++){ JSONArray q=a.optJSONArray(i); if(q!=null && q.length()>=2){ double lat=q.optDouble(0),lng=q.optDouble(1); if(valid(lat,lng)) out.add(new LatLng(lat,lng)); } } }catch(Exception ignored){ TransivaDiagnostics.error(this,"order","NON_FATAL_EXCEPTION",ignored); }
        return out;
    }
    protected void fitNativeOverview(){
        if(googleMap==null||tripSliding||tripCameraBrowsing||tripCameraFollowing) return;
        try{
            final com.google.android.gms.maps.GoogleMap fittedMap=googleMap;final MapView fittedView=mapView;
            LatLngBounds.Builder b=new LatLngBounds.Builder(); int n=0;
            if(pickupMarker!=null){b.include(pickupMarker.getPosition());n++;}
            if(deliveryMarker!=null){b.include(deliveryMarker.getPosition());n++;}
            for(Marker m:waypointMarkers){ if(m!=null){b.include(m.getPosition());n++;} }
            if(driverMarker!=null){b.include(driverMarker.getPosition());n++;}
            for(LatLng p:parseRoutePoints(pendingPickupRoutePoints)){b.include(p);n++;}
            for(LatLng p:parseRoutePoints(pendingDeliveryRoutePoints)){b.include(p);n++;}
            if(n>=2) mapView.post(() -> { if(googleMap!=fittedMap||mapView!=fittedView||tripSliding||tripCameraBrowsing||tripCameraFollowing||isFinishing()||isDestroyed())return;try{ googleMap.animateCamera(CameraUpdateFactory.newLatLngBounds(b.build(), dp(42))); }catch(Exception ignored){ TransivaDiagnostics.error(this,"order","NON_FATAL_EXCEPTION",ignored); } });
            else if(n==1){ LatLng x=driverMarker!=null?driverMarker.getPosition():(pickupMarker!=null?pickupMarker.getPosition():deliveryMarker.getPosition()); googleMap.moveCamera(CameraUpdateFactory.newLatLngZoom(x,15f)); }
        }catch(Exception ignored){ TransivaDiagnostics.error(this,"order","NON_FATAL_EXCEPTION",ignored); }
    }
    protected String routeTargetMode(){
        String st = status();
        if(st.equals("arrived_pickup") || st.equals("on_delivery") || st.equals("arrived_delivery")) return "delivery";
        return "pickup";
    }
    protected double bearing(double lat1, double lng1, double lat2, double lng2){
        double dLng = Math.toRadians(lng2 - lng1);
        lat1 = Math.toRadians(lat1);
        lat2 = Math.toRadians(lat2);
        double y = Math.sin(dLng) * Math.cos(lat2);
        double x = Math.cos(lat1) * Math.sin(lat2) - Math.sin(lat1) * Math.cos(lat2) * Math.cos(dLng);
        return (Math.toDegrees(Math.atan2(y, x)) + 360) % 360;
    }
    protected void addFoodOrNoteCard(){
        JSONObject shoppingPlan=DriverShoppingPlanView.plan(order);
        if (shoppingPlan != null) {
            add(DriverShoppingPlanView.view(this, shoppingPlan, false), 0, 0, 0, dp(10));
            addPlainNoteCard();
            return;
        }
        JSONObject food = isFoodOrder() ? FoodTripPresentation.food(order) : parseFoodNote();
        if (food == null) {
            if (DeliveryTripPresentation.special(order)) {
                LinearLayout summary = card();
                summary.addView(text(DeliveryTripPresentation.service(order), 16, "#0B3A78", true));
                if (DeliveryTripPresentation.shop(order)) {
                    double reference = DeliveryTripPresentation.reference(order);
                    if (Double.isFinite(reference)) rowText(summary, "Referensi barang", rupiah(reference));
                    summary.addView(text("Harga barang mengikuti struk toko", 12, "#64748B", false));
                }
                rowText(summary, "Ongkir", rupiah(optDouble("price", "fare", "total")));
                rowText(summary, "Pembayaran", FoodTripPresentation.payment(order));
                add(summary, 0, 0, 0, dp(10));
            }
            addPlainNoteCard();
            return;
        }
        LinearLayout c = card(); c.setPadding(dp(16), dp(13), dp(16), dp(13));
        c.addView(text("🍔 Detail Order Makanan", 18, "#0B3A78", true));
        rowText(c, "🏪 Resto", first(food.optString("restaurant_name"), pickupAddress(), "Resto"));
        rowText(c, "🧾 Total Makanan", rupiah(food.optDouble("food_total", 0)));
        rowText(c, vehicleEmoji() + " Ongkir", rupiah(food.optDouble("delivery_fee", optDouble("price"))));
        double voucherDiscount = food.optDouble("voucher_discount", optDouble("voucher_discount"));
        double pointDiscount=food.optDouble("point_discount",food.optDouble("hemat_discount",optDouble("point_discount")));
        if(food.optInt("discount_breakdown_version",0)<2)voucherDiscount=Math.max(0,voucherDiscount-pointDiscount);
        if(voucherDiscount>0)rowText(c,"🏷 Voucher Customer","- "+rupiah(voucherDiscount));
        if(pointDiscount>0)rowText(c,"✨ Poin Transiva","- "+rupiah(pointDiscount));
        if(voucherDiscount+pointDiscount>0)rowText(c,"🛡 Ditanggung","Transiva • pendapatan driver tidak berkurang");
        rowText(c, "💳 Pembayaran", first(food.optString("payment_label"), food.optString("payment_method"), "-"));
        rowText(c, "💰 Total Bayar", rupiah(food.optDouble("total", optDouble("price", "total"))));
        rowText(c, "Tagih pelanggan", rupiah("Tunai".equals(FoodTripPresentation.payment(order))
                ? FoodTripPresentation.total(order) : 0));
        TextView menuTitle = text("📦 Menu Pesanan", 16, "#0B3A78", true); menuTitle.setPadding(0, dp(12),0,dp(6)); c.addView(menuTitle);
        JSONArray items = food.optJSONArray("items");
        if(items == null || items.length() == 0){ c.addView(text("-", 14, "#64748B", false)); }
        else{
            for(int i=0;i<items.length();i++){
                JSONObject it = items.optJSONObject(i); if(it == null) continue;
                String name = first(it.optString("name"), it.optString("food_name"), it.optString("menu_name"), "Menu");
                int qty = it.optInt("qty", it.optInt("quantity", 1));
                double subtotal = it.optDouble("subtotal", it.optDouble("total", it.optDouble("price",0) * qty));
                LinearLayout r = new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(0, dp(7),0,dp(7));
                LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL);
                l.addView(text(name, 15, "#111827", true));
                l.addView(text(qty + "x pesanan", 12, "#64748B", false));
                String optionText = foodItemOptions(it);
                if(!optionText.isEmpty()) l.addView(text("• " + optionText, 12, "#475569", false));
                r.addView(l, new LinearLayout.LayoutParams(0,-2,1));
                r.addView(text(rupiah(subtotal), 14, "#111827", true));
                c.addView(r);
                Object storedNote = it.opt("note");
                String itemNote = storedNote instanceof String ? (String) storedNote
                        : first(it.optString("item_note"), it.optString("customer_note"));
                if (!itemNote.isEmpty()) {
                    TextView instruction = text("Catatan menu: " + itemNote, 13, "#334155", false);
                    instruction.setPadding(dp(10), 0, dp(10), dp(6));
                    c.addView(instruction, new LinearLayout.LayoutParams(-1, -2));
                }
            }
        }
        String merchantStatus = first(food.optString("merchant_status"), "");
        int cookMinutes = food.optInt("cook_minutes", 0);
        String readyAt = first(food.optString("estimated_ready_at"), "");
        if (merchantStatus.isEmpty()) rowText(c, "🍳 Dapur", FoodTripPresentation.kitchen(order));
        if(!merchantStatus.isEmpty()){
            String kitchen = "Status merchant: " + merchantStatusLabel(merchantStatus);
            if(cookMinutes > 0) kitchen += " • estimasi " + cookMinutes + " menit";
            rowText(c, "🍳 Dapur", kitchen);
        }
        if(!readyAt.isEmpty()) rowText(c, "⏱ Siap sekitar", readyAt);
        Object savedNote = food.opt("customer_note");
        String customerNote = savedNote instanceof String ? (String) savedNote
                : first(food.optString("note_customer"), food.optString("text"));
        if (customerNote.isEmpty()) customerNote = customerNote();
        if (!customerNote.isEmpty()) {
            TextView noteTitle = text("Catatan pelanggan", 15, "#0B3A78", true);
            noteTitle.setPadding(0, dp(10), 0, dp(4));
            c.addView(noteTitle);
            c.addView(text(customerNote, 14, "#111827", false), new LinearLayout.LayoutParams(-1, -2));
        }
        add(c,0,0,0,dp(12));
    }
    protected String merchantStatusLabel(String raw){
        String s = first(raw, "").toLowerCase(Locale.US).trim();
        if(s.equals("merchant_accepted") || s.equals("accepted")) return "Pesanan diterima";
        if(s.equals("preparing") || s.equals("processing")) return "Sedang disiapkan";
        if(s.equals("ready")) return "Pesanan siap diambil";
        if(s.equals("merchant_rejected") || s.equals("rejected")) return "Ditolak merchant";
        return raw;
    }
    protected String foodItemOptions(JSONObject item){
        if(item == null) return "";
        String direct = first(item.optString("options_text"), item.optString("selected_options_text"), "");
        if(!direct.isEmpty()) return direct;
        JSONArray a = item.optJSONArray("selected_options");
        if(a == null) a = item.optJSONArray("options");
        if(a == null || a.length() == 0) return "";
        StringBuilder b = new StringBuilder();
        for(int i=0;i<a.length();i++){
            Object value = a.opt(i);
            String label = "";
            if(value instanceof JSONObject){
                JSONObject o = (JSONObject)value;
                label = first(o.optString("name"), o.optString("label"), o.optString("option_name"), o.optString("value"), "");
            }else if(value != null && value != JSONObject.NULL){
                label = String.valueOf(value).trim();
            }
            if(label.isEmpty()) continue;
            if(b.length() > 0) b.append(", ");
            b.append(label);
        }
        return b.toString();
    }
    protected void renderEcosystemFeatures(){ if(order==null)return; DriverEcosystemFeatures f=DriverEcosystemFeatures.from(order); if(distanceHint!=null && !f.summary().isEmpty()){String old=String.valueOf(distanceHint.getText()); if(!old.contains("Guardian")) distanceHint.setText(old+f.summary());} }
    protected void loadEcosystemFeatures(){
        if(order==null||session==null)return; final String oid=orderId();
        DriverEcosystemApi.load(session,oid,e->{ if(e==null)return; try{order.put("ecosystem",e);}catch(Exception ignored){} renderEcosystemFeatures(); if(googleMap!=null){initNativeTripMarkers();} });
    }
}
