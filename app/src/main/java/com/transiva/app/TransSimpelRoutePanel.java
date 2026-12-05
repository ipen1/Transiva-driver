package com.transiva.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.text.NumberFormat;
import java.util.Locale;

/** Shared route state is owned by the server. Only the customer can submit the order. */
final class TransSimpelRoutePanel {
    private static final int PICKUP = 681;
    private static final int DELIVERY = 682;
    private static final int STOP = 683;
    private final Activity activity;
    private final String id, linkedOrder, linkedSource;
    private final LinearLayout panel;
    private final SmartWaitingSwitch waitingSwitch;
    private final SmartWaitingTextView waitingText;
    private final Button routeGrip;
    private final LinearLayout routeTools;
    private final java.util.Map<String, LinearLayout> pointActions = new java.util.HashMap<>();
    private boolean expanded = true;
    private int availablePanelHeight;
    private final boolean dark;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::refresh;
    private final LinearLayout view;
    private final android.widget.ScrollView routeScroll;
    private final LinearLayout tripFooter;
    private final Button tripAction, cancelFood;
    private boolean cancellingFood;
    private final TripLocationController tripLocation;
    private android.location.Location lastFix;
    private final Button clearStop;
    private final Button addStop;
    private final Button fitRoute;
    private final LinearLayout activeStops;
    private boolean mapExplored;
    private final Button quoteRetry;
    private final Button briefButton;
    private final TextView purchaseHint;
    private JSONObject tivaBrief;
    private final TextView pickupAddress;
    private final TextView stopAddress;
    private final TextView deliveryAddress;
    private final TextView summary;
    private final DriverUiScope network;
    private final SessionManager session;
    private JSONObject route;
    private JSONObject previous;
    private int pickerRevision = -1;
    private int quotedRevision = -1;
    private boolean active;
    private boolean busy;
    private boolean readingRoute;
    private boolean available=true;

    private final TextView routeTitle;
    private final Button mapToggle;
    private com.google.android.gms.maps.MapView mapView;
    private com.google.android.gms.maps.GoogleMap googleMap;
    private boolean mapExpanded=true;
    private String mapBoundsKey="";
    private com.google.android.gms.maps.model.Marker vehicleMarker;
    private final java.util.Map<String,com.google.android.gms.maps.model.BitmapDescriptor> vehicleIcons=new java.util.HashMap<>();
    private final java.util.ArrayList<com.google.android.gms.maps.model.Marker> mapMarkers=new java.util.ArrayList<>();
    private com.google.android.gms.maps.model.Polyline mapLine;
    private org.json.JSONArray mapPath;
    private String mapRouteKey="";

    private final DriverTripQueueBadge queueBadge;

    TransSimpelRoutePanel(Activity activity, String id, String linkedOrder, String linkedSource) {
        this.activity = activity;
        dark = DriverThemeTokens.isDark(activity);
        tripLocation=new TripLocationController(activity,new TripLocationController.Callback() {
            @Override public void onLocation(android.location.Location fix) {
                lastFix=fix;
                if (route!=null) waitingSwitch.bind(route.optJSONObject("smart_waiting"));
            }
            @Override public void onPermissionRequired() { }
        });
        this.id = id;
        this.linkedOrder=linkedOrder;
        this.linkedSource=linkedSource;
        network = new DriverUiScope(activity);
        session = new SessionManager(activity);
        view = new LinearLayout(activity);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setPadding(dp(6),0,dp(6),dp(4));
        panel=new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setVisibility(View.GONE);
        LinearLayout shell=new LinearLayout(activity);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setPadding(dp(2),dp(4),dp(2),dp(2));
        shell.setBackground(surface(DriverThemeTokens.surface(activity),DriverThemeTokens.border(activity)));
        panel.addView(shell,new LinearLayout.LayoutParams(-1,-2));
        routeScroll=new android.widget.ScrollView(activity) {
            @Override protected void onMeasure(int widthSpec,int heightSpec) {
                int available=availablePanelHeight>0?availablePanelHeight
                        : dp(activity.getResources().getConfiguration().screenHeightDp);
                int cap=Math.max(dp(48),Math.round(available*.48f));
                if (MeasureSpec.getMode(heightSpec)!=MeasureSpec.UNSPECIFIED) cap=Math.min(cap,MeasureSpec.getSize(heightSpec));
                super.onMeasure(widthSpec,MeasureSpec.makeMeasureSpec(cap,MeasureSpec.AT_MOST));
            }
        };
        routeScroll.setFillViewport(false);
        routeScroll.addView(view,new android.widget.ScrollView.LayoutParams(-1,-2));
        LinearLayout heading=new LinearLayout(activity);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setPadding(dp(6),0,dp(4),0);
        routeTitle=new TextView(activity);
        TextView title=routeTitle;
        title.setText("Atur rute");
        title.setTextColor(DriverThemeTokens.textPrimary(activity));
        title.setTextSize(14);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        routeGrip=button("Tutup detail  ⌃",() -> setExpanded(!expanded));
        routeGrip.setTextSize(12);
        routeGrip.setPadding(dp(9),0,dp(9),0);
        routeGrip.setMinHeight(dp(44));
        routeGrip.setElevation(0);
        routeGrip.setStateListAnimator(null);
        routeGrip.setTextColor(DriverThemeTokens.textPrimary(activity));
        routeGrip.setBackground(new android.graphics.drawable.InsetDrawable(
                ripple(DriverThemeTokens.surfaceAlt(activity),0),0,dp(7),0,dp(7)));
        heading.addView(routeGrip,new LinearLayout.LayoutParams(-2,-2));
        LinearLayout.LayoutParams titleSize=new LinearLayout.LayoutParams(0,-2,1);
        titleSize.setMarginStart(dp(8));
        titleSize.setMarginEnd(dp(6));
        heading.addView(title,titleSize);

        queueBadge=new DriverTripQueueBadge(activity);
        heading.addView(DriverOrderCardActions.queue(activity,queueBadge,true),
                new LinearLayout.LayoutParams(dp(48),dp(48)));
        installExpandGesture(routeGrip);
        installExpandGesture(title);
        routeTools = new LinearLayout(activity);
        routeTools.setGravity(Gravity.CENTER_VERTICAL);
        flatDividers(routeTools,13);
        clearStop = button("Hapus", this::removeStop);
        style(clearStop,"#F3F6FA","#41556C");
        briefButton=button("Tiva AI  ›",()->TivaSimpelBrief.show(activity,tivaBrief,route));
        briefButton.setContentDescription("Buka ringkasan pesanan");
        briefButton.setVisibility(View.GONE);
        routeTools.addView(briefButton,new LinearLayout.LayoutParams(0,-2,1));
        mapToggle=button("Sembunyikan peta",()->{
            mapExpanded=!mapExpanded;
            if(route!=null)render(route);
            if(mapExpanded)refresh();
        });
        mapToggle.setVisibility(View.GONE);
        routeTools.addView(mapToggle,new LinearLayout.LayoutParams(0,-2,1));
        fitRoute = button("Lihat rute", () -> {
            mapExplored = false;
            mapBoundsKey = "";
            paintMap();
        });
        routeTools.addView(fitRoute,new LinearLayout.LayoutParams(0,-2,1));
        for (Button tool : new Button[]{briefButton,mapToggle,fitRoute}) {
            styleFlat(tool);
            tool.setTextSize(12);
            tool.setMaxLines(2);
        }
        tripAction=button("Perbarui status",this::advanceTrip);
        styleNavigation(tripAction,true);
        tripAction.setMaxLines(2);
        tripAction.setMaxWidth(dp(174));
        tripAction.setVisibility(View.GONE);
        shell.addView(heading,new LinearLayout.LayoutParams(-1,-2));
        view.addView(routeTools,new LinearLayout.LayoutParams(-1,-2));
        shell.addView(routeScroll,new LinearLayout.LayoutParams(-1,-2));

        pickupAddress = addressLine("Jemput","pickup");
        stopAddress = addressLine("Singgah","stop");
        activeStops = new LinearLayout(activity);
        activeStops.setOrientation(LinearLayout.VERTICAL);
        view.addView(activeStops, new LinearLayout.LayoutParams(-1,-2));
        deliveryAddress = addressLine("Antar","delivery");
        addStop = button("+ Tambah persinggahan", () -> openPicker(STOP));
        view.addView(addStop, new LinearLayout.LayoutParams(-1,-2));
        tripFooter=new LinearLayout(activity);
        tripFooter.setGravity(Gravity.CENTER_VERTICAL);
        tripFooter.setPadding(dp(8),0,dp(4),0);
        tripFooter.setVisibility(View.GONE);
        LinearLayout.LayoutParams footerSize=new LinearLayout.LayoutParams(-1,-2);
        footerSize.topMargin=dp(3);
        panel.addView(tripFooter,footerSize);
        summary=new TextView(activity);
        summary.setTextColor(DriverThemeTokens.textPrimary(activity));
        summary.setTextSize(12);
        summary.setMaxLines(2);
        summary.setEllipsize(TextUtils.TruncateAt.END);
        summary.setPadding(0,dp(3),dp(5),dp(3));
        tripFooter.addView(summary,new LinearLayout.LayoutParams(0,-2,1));
        tripFooter.addView(tripAction,new LinearLayout.LayoutParams(-2,-2));
        summary.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        purchaseHint=new TextView(activity);
        DriverTripInstruction.style(purchaseHint);
        purchaseHint.setText("Harga makanan atau belanja dibahas di chat.");
        purchaseHint.setVisibility(View.GONE);
        view.addView(purchaseHint);
        view.addView(clearStop,new LinearLayout.LayoutParams(-2,dp(44)));
        quoteRetry = button("Hitung Ulang Ongkir", () -> {
            quotedRevision = -1;
            calculateIfReady();
        });
        view.addView(quoteRetry,new LinearLayout.LayoutParams(-1,dp(44)));
        waitingText=new SmartWaitingTextView(activity);

        waitingSwitch=new SmartWaitingSwitch(activity,()->TripArrivalLocation.verified(lastFix));
        waitingSwitch.setOnClickListener(v->requestWaiting());
        view.addView(waitingText.tripDetailRow(waitingSwitch),new LinearLayout.LayoutParams(-1,-2));
        cancelFood=button("Lepaskan pesanan makanan",this::releaseFoodOrder);
        cancelFood.setVisibility(View.GONE);
        view.addView(cancelFood,new LinearLayout.LayoutParams(-1,-2));
        waitingText.useProgressColors();
    }

    private void installExpandGesture(View handle) {
        handle.setOnClickListener(v -> setExpanded(!expanded));
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float startX, startY;
            private boolean handled;
            @Override public boolean onTouch(View v, android.view.MotionEvent event) {
                switch (event.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        startX = event.getRawX();
                        startY = event.getRawY();
                        handled = false;
                        return true;
                    case android.view.MotionEvent.ACTION_MOVE:
                        float delta = event.getRawY() - startY;
                        if (!handled && Math.abs(delta) >= dp(28)
                                && Math.abs(delta) > Math.abs(event.getRawX() - startX)) {
                            handled = true;
                            setExpanded(delta > 0);
                        }
                        return true;
                    case android.view.MotionEvent.ACTION_UP:
                        if (!handled && Math.abs(event.getRawX() - startX) < dp(20)
                                && Math.abs(event.getRawY() - startY) < dp(20)) v.performClick();
                        return true;
                    case android.view.MotionEvent.ACTION_CANCEL:
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    private void setExpanded(boolean value) {
        expanded = value;
        routeScroll.setVisibility(value ? View.VISIBLE : View.GONE);
        routeGrip.setText(value ? "Tutup detail  ⌃" : "Buka detail  ⌄");
        if (route != null) render(route);
        if (value) refresh();
    }

    static String contactId(String orderId,String roomId) {
        if (orderId != null && orderId.matches("PUD[0-9A-F]{24}")) return orderId;
        if (roomId != null && roomId.matches("ROOM-PUD[0-9A-F]{24}")) return roomId.substring(5);
        return "";
    }

    View view() { return panel; }

    void fitOnResize(View parent) {
        parent.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if (availablePanelHeight!=b-t) {
                availablePanelHeight=b-t;
                if (mapView!=null && mapView.getLayoutParams().height!=mapHeight()) {
                    mapView.getLayoutParams().height=mapHeight();
                    mapView.requestLayout();
                }
                routeScroll.requestLayout();
            }
        });
    }

    void resume() {
        active=true;
        queueBadge.resume();
        if (mapView!=null) mapView.onResume();
        if (route!=null) render(route);
        refresh();
    }

    void pause() {
        queueBadge.pause();
        tripLocation.stop();
        lastFix=null;
        if (active && mapView!=null) mapView.onPause();
        active=false;
        main.removeCallbacks(poll);
    }

    void close() { pause(); removeMap(); network.close(); }

    private void removeMap() {
        if(mapView==null)return;
        if(active)mapView.onPause();
        mapView.onStop();mapView.onDestroy();
        view.removeView(mapView);
        mapExplored=false;
        mapView=null;googleMap=null;mapBoundsKey="";mapRouteKey="";mapPath=null;mapMarkers.clear();vehicleMarker=null;vehicleIcons.clear();mapLine=null;
        routeScroll.requestLayout();
    }

    private int mapHeight() {
        int height=availablePanelHeight>0 ? availablePanelHeight
                : dp(activity.getResources().getConfiguration().screenHeightDp);
        return Math.max(dp(100),Math.min(dp(188),Math.round(height*.25f)));
    }

    private void showMap() {
        if(mapView!=null){ paintMap(); return; }
        com.google.android.gms.maps.MapView map=new com.google.android.gms.maps.MapView(activity) {
            @Override public boolean dispatchTouchEvent(android.view.MotionEvent event) {
                int action = event.getActionMasked();
                if (getParent()!=null) {
                    if (action == android.view.MotionEvent.ACTION_DOWN) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    } else if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
                        getParent().requestDisallowInterceptTouchEvent(false);
                    }
                }
                return super.dispatchTouchEvent(event);
            }
        };
        mapView=map;
        map.onCreate(null);
        int height=mapHeight();
        map.setBackground(surface(DriverThemeTokens.surfaceAlt(activity),DriverThemeTokens.border(activity)));
        map.setClipToOutline(true);
        LinearLayout.LayoutParams mapSize=new LinearLayout.LayoutParams(-1,height);
        mapSize.bottomMargin=dp(3);
        view.addView(map,1,mapSize);
        map.onStart();
        if(active)map.onResume();
        map.getMapAsync(google->{
            DriverGoogleMapStyle.apply(activity, google);
            if(mapView!=map || activity.isFinishing() || activity.isDestroyed())return;
            googleMap=google;
            TransivaMapLayers.install(map,google);
            TransivaMapLayers.useTripStyle(map);
            google.getUiSettings().setAllGesturesEnabled(true);
            google.getUiSettings().setCompassEnabled(true);
            google.setOnCameraMoveStartedListener(reason -> {
                if (reason == com.google.android.gms.maps.GoogleMap.OnCameraMoveStartedListener.REASON_GESTURE) {
                    mapExplored = true;
                }
            });
            google.getUiSettings().setMapToolbarEnabled(false);
            paintMap();
        });
    }

    private void paintMap() {
        if(googleMap==null || route==null)return;
        com.google.android.gms.maps.model.LatLngBounds.Builder bounds=new com.google.android.gms.maps.model.LatLngBounds.Builder();
        StringBuilder key=new StringBuilder();
        for(com.google.android.gms.maps.model.Marker marker:mapMarkers)if(marker!=null)marker.remove();
        mapMarkers.clear();
        String[] names={"pickup","delivery"};
        float[] colors={120f,0f};
        for(int index=0;index<names.length;index++){
            JSONObject point=route.optJSONObject(names[index]);
            if(point==null)continue;
            double lat=point.optDouble("lat"),lng=point.optDouble("lng");
            if(!Double.isFinite(lat)||!Double.isFinite(lng)||Math.abs(lat)>90||Math.abs(lng)>180)continue;
            com.google.android.gms.maps.model.LatLng position=new com.google.android.gms.maps.model.LatLng(lat,lng);
            bounds.include(position);
            key.append(position);
            mapMarkers.add(googleMap.addMarker(new com.google.android.gms.maps.model.MarkerOptions().position(position)
                    .title(index==0?"Jemput":"Antar")
                    .icon(com.google.android.gms.maps.model.BitmapDescriptorFactory.defaultMarker(colors[index]))));
        }
        updateVehicleMarker(bounds,key);
        if (mapMarkers.isEmpty() && vehicleMarker==null) return;
        JSONObject ecosystem=route.optJSONObject("ecosystem");
        org.json.JSONArray stops=ecosystem==null?null:ecosystem.optJSONArray("waypoints");
        StringBuilder stopKey=new StringBuilder();
        for (int index=0;stops!=null && index<stops.length();index++) {
            JSONObject waypoint=stops.optJSONObject(index);
            if (waypoint==null) continue;
            double lat=waypoint.optDouble("latitude"),lng=waypoint.optDouble("longitude");
            if (!NavigationTargetPolicy.valid(lat,lng)) continue;
            com.google.android.gms.maps.model.LatLng position=new com.google.android.gms.maps.model.LatLng(lat,lng);
            stopKey.append(position);
            bounds.include(position);
            mapMarkers.add(googleMap.addMarker(new com.google.android.gms.maps.model.MarkerOptions()
                    .position(position).title("Singgah "+waypoint.optInt("sequence",index+1))
                    .icon(com.google.android.gms.maps.model.BitmapDescriptorFactory.defaultMarker(35f))));
        }
        key.append(stopKey);
        String routeKey=String.valueOf(route.optJSONObject("pickup"))+"|"
                +String.valueOf(route.optJSONObject("delivery"))+"|"+stopKey;
        if (!routeKey.equals(mapRouteKey)) { mapRouteKey=routeKey;mapPath=null; }
        if (route.has("map_points")) mapPath=route.optJSONArray("map_points");
        org.json.JSONArray path=mapPath;
        java.util.ArrayList<com.google.android.gms.maps.model.LatLng> polyline=new java.util.ArrayList<>();
        if(path!=null)for(int index=0;index<path.length();index++){
            org.json.JSONArray point=path.optJSONArray(index);
            if(point!=null && Double.isFinite(point.optDouble(0)) && Double.isFinite(point.optDouble(1))) {
                com.google.android.gms.maps.model.LatLng position=new com.google.android.gms.maps.model.LatLng(point.optDouble(0),point.optDouble(1));
                polyline.add(position);bounds.include(position);
            }
        }
        if(mapLine!=null)mapLine.remove();
        mapLine=polyline.size()>1?googleMap.addPolyline(new com.google.android.gms.maps.model.PolylineOptions()
                .addAll(polyline).color(0xff0865e8).width(dp(5))):null;
        String signature=key.toString();
        if(!mapExplored && !signature.equals(mapBoundsKey)){
            mapBoundsKey=signature;
            com.google.android.gms.maps.model.LatLngBounds area=bounds.build();
            com.google.android.gms.maps.MapView root=mapView;
            root.post(()->{
                if(mapView!=root||mapExplored||root.getWidth()<=0||root.getHeight()<=0)return;
                try{ googleMap.moveCamera(com.google.android.gms.maps.CameraUpdateFactory.newLatLngBounds(area,root.getWidth(),root.getHeight(),dp(20))); }
                catch (IllegalStateException ignored) { }
            });
        }
    }

    private void updateVehicleMarker(com.google.android.gms.maps.model.LatLngBounds.Builder bounds,StringBuilder key) {
        JSONObject driver=route.optJSONObject("driver_position");
        double lat=driver==null?Double.NaN:driver.optDouble("lat");
        double lng=driver==null?Double.NaN:driver.optDouble("lng");
        if (!NavigationTargetPolicy.valid(lat,lng)) {
            if (vehicleMarker!=null) vehicleMarker.remove();
            vehicleMarker=null;
            return;
        }
        com.google.android.gms.maps.model.LatLng position=new com.google.android.gms.maps.model.LatLng(lat,lng);
        bounds.include(position);
        key.append("|driver");
        String vehicle="car".equalsIgnoreCase(driver.optString("vehicle"))?"car":"bike";
        com.google.android.gms.maps.model.BitmapDescriptor icon=vehicleIcons.get(vehicle);
        if (icon==null) {
            int drawable="car".equals(vehicle)?R.drawable.map_car_top:R.drawable.map_motor_top;
            android.graphics.Bitmap bitmap=android.graphics.BitmapFactory.decodeResource(activity.getResources(),drawable);
            icon=com.google.android.gms.maps.model.BitmapDescriptorFactory.fromBitmap(
                    android.graphics.Bitmap.createScaledBitmap(bitmap,dp(40),dp(40),true));
            vehicleIcons.put(vehicle,icon);
        }
        float bearing=(float)driver.optDouble("bearing",vehicleMarker==null?0:vehicleMarker.getRotation());
        if (vehicleMarker==null) {
            vehicleMarker=googleMap.addMarker(new com.google.android.gms.maps.model.MarkerOptions()
                    .position(position).icon(icon).anchor(.5f,.5f).flat(true).zIndex(10)
                    .rotation(bearing).title("Posisi driver"));
        } else {
            vehicleMarker.setPosition(position);
            vehicleMarker.setRotation(bearing);
            vehicleMarker.setIcon(icon);
        }
    }

    void restore(Bundle state) {
        if (state == null) return;
        setExpanded(state.getBoolean("simpel_route_expanded", true));
        mapExpanded=state.getBoolean("simpel_map_expanded", true);
        pickerRevision = state.getInt("simpel_picker_revision",-1);
        String savedPoint = state.getString("simpel_picker_previous","");
        try { previous = savedPoint.isEmpty() ? null : new JSONObject(savedPoint); }
        catch (org.json.JSONException ignored) { previous = null; }
    }

    void save(Bundle out) {
        out.putBoolean("simpel_route_expanded", expanded);
        out.putBoolean("simpel_map_expanded", mapExpanded);
        out.putInt("simpel_picker_revision",pickerRevision);
        if (previous != null) out.putString("simpel_picker_previous",previous.toString());
    }

    private Button button(String title,Runnable click) {
        Button b = new Button(activity);
        b.setAllCaps(false);
        b.setText(title);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(5),0,dp(5),0);
        b.setTextSize(13);
        b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        style(b,"#EAF1FF","#17457C");
        b.setOnClickListener(v -> click.run());
        return b;
    }

    private int dp(int value) {
        return Math.round(activity.getResources().getDisplayMetrics().density * value);
    }

    private GradientDrawable surface(int fill,int stroke) {
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(fill);
        bg.setCornerRadius(dp(12));
        if (stroke!=0) bg.setStroke(dp(1),stroke);
        return bg;
    }

    private void style(Button button,String fill,String text) {
        boolean primary="#FFFFFF".equals(text);
        boolean tiva="#502B93".equals(text);
        int background=primary?0xFF0A57B6:dark?(tiva?0xFF302947:0xFF203A56):Color.parseColor(fill);
        int foreground=primary?Color.WHITE:dark?(tiva?0xFFE3D4FF:0xFFE2F0FF):Color.parseColor(text);
        button.setMinHeight(dp(46));
        button.setTextColor(new ColorStateList(new int[][]{
                new int[]{-android.R.attr.state_enabled},new int[]{}},
                new int[]{primary?0xFFD6E5FB:DriverThemeTokens.textSecondary(activity),foreground}));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x332379DB),
                surface(background,background),null));
    }

    private static String field(int which) {
        return which==PICKUP?"pickup":which==STOP?"stop":"delivery";
    }

    private void removeStop() {
        if ((busy && !readingRoute) || route==null || !"accepted".equals(route.optString("state"))) return;
        JSONObject selected=route.optJSONObject("stop");
        if (selected==null) return;
        try {
            send("set",new JSONObject().put("point","stop").put("revision",route.optInt("revision"))
                    .put("previous",selected).put("location",JSONObject.NULL));
        } catch (org.json.JSONException error) {
            notice("Singgah belum dapat dihapus.");
        }
    }

    private TextView addressLine(String title,String key) {
        TextView line=new TextView(activity);
        line.setTextColor(DriverThemeTokens.textSecondary(activity));
        line.setTextSize(12);
        line.setMaxLines(2);
        line.setEllipsize(TextUtils.TruncateAt.END);
        line.setGravity(android.view.Gravity.CENTER_VERTICAL);
        line.setMinHeight(dp(46));
        line.setPadding(dp(3),dp(3),dp(4),dp(3));
        line.setOnClickListener(v->{
            if (route!=null && canEditPoint("pickup".equals(key)?PICKUP:"stop".equals(key)?STOP:DELIVERY)
                    && !("pickup".equals(key) && "food".equals(kind()))) {
                openPicker("pickup".equals(key)?PICKUP:"stop".equals(key)?STOP:DELIVERY);
                return;
            }
            PremiumDialogs.builder(activity)
                .setTitle(title).setMessage(route==null?"Belum diatur":address(key))
                .setPositiveButton("Tutup",null).show();
        });
        line.setTag(title);
        LinearLayout card=new LinearLayout(activity);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(0,0,dp(2),0);
        view.addView(card,new LinearLayout.LayoutParams(-1,-2));
        card.addView(routeMarker(key),new LinearLayout.LayoutParams(dp(22),dp(46)));
        card.addView(line,new LinearLayout.LayoutParams(0,-2,1));
        if (!"stop".equals(key)) {
            LinearLayout actions=new LinearLayout(activity);
            actions.setGravity(Gravity.CENTER_VERTICAL);
            flatDividers(actions,10);
            Button correct=button("Perbaiki",() -> openPicker("pickup".equals(key) ? PICKUP : DELIVERY));
            Button navigation=button("Navigasi",() -> navigate(key));
            addPointIcon(correct,R.drawable.ic_trip_correct_location,false);
            addPointIcon(navigation,R.drawable.ic_food_navigation,true);
            styleFlat(correct);
            styleNavigation(navigation,false);
            correct.setContentDescription("Perbaiki lokasi "+title.toLowerCase(Locale.ROOT));
            navigation.setContentDescription("Navigasi ke "+title.toLowerCase(Locale.ROOT));
            actions.addView(correct,new LinearLayout.LayoutParams(-2,-2));
            LinearLayout.LayoutParams navSize=new LinearLayout.LayoutParams(-2,-2);
            navSize.setMarginStart(dp(6));
            actions.addView(navigation,navSize);
            actions.setVisibility(View.GONE);
            card.addView(actions,new LinearLayout.LayoutParams(-2,-2));
            pointActions.put(key,actions);
        }
        if ("pickup".equals(key)) {
            View separator=new View(activity);
            separator.setBackgroundColor(DriverThemeTokens.divider(activity));
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,dp(1));
            size.setMarginStart(dp(25));
            view.addView(separator,size);
        }
        return line;
    }

    private View routeMarker(String key) {
        return new View(activity) {
            private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.PathEffect dashes=new android.graphics.DashPathEffect(new float[]{dp(2),dp(2)},0);

            @Override protected void onDraw(android.graphics.Canvas canvas) {
                super.onDraw(canvas);
                float x=getWidth()/2f, y=getHeight()/2f;
                boolean pickup="pickup".equals(key), delivery="delivery".equals(key);
                if (pickup || delivery) {
                    paint.setStyle(android.graphics.Paint.Style.STROKE);
                    paint.setStrokeWidth(dp(1));
                    paint.setColor(DriverThemeTokens.textMuted(activity));
                    paint.setPathEffect(dashes);
                    canvas.drawLine(x,pickup ? y+dp(6) : 0,x,pickup ? getHeight() : y-dp(6),paint);
                    paint.setPathEffect(null);
                }
                paint.setColor(pointAccent(key));
                paint.setStyle(android.graphics.Paint.Style.FILL);
                canvas.drawCircle(x,y,dp(delivery ? 4 : 5),paint);
                if (delivery) {
                    android.graphics.Path pin=new android.graphics.Path();
                    pin.moveTo(x-dp(3),y+dp(2));
                    pin.lineTo(x,y+dp(6));
                    pin.lineTo(x+dp(3),y+dp(2));
                    pin.close();
                    canvas.drawPath(pin,paint);
                    paint.setColor(DriverThemeTokens.surface(activity));
                    canvas.drawCircle(x,y,dp(2),paint);
                }
            }
        };
    }

    private int pointAccent(String key) {
        if ("pickup".equals(key)) return dark ? 0xff83e5bc : 0xff086548;
        if ("delivery".equals(key)) return dark ? 0xffffabb8 : 0xffa52232;
        return dark ? 0xffffd087 : 0xff824a00;
    }

    private void flatDividers(LinearLayout row,int inset) {
        GradientDrawable line=new GradientDrawable();
        line.setColor(DriverThemeTokens.divider(activity));
        line.setSize(dp(1),dp(1));
        row.setDividerDrawable(line);
        row.setDividerPadding(dp(inset));
        row.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
    }

    private void addPointIcon(Button button,int resource,boolean besideText) {
        android.graphics.drawable.Drawable icon=activity.getDrawable(resource).mutate();
        icon.setBounds(0,0,dp(16),dp(16));
        if (besideText) button.setCompoundDrawablesRelative(icon,null,null,null);
        else button.setCompoundDrawables(null,icon,null,null);
        button.setCompoundDrawablePadding(dp(besideText ? 4 : 1));
    }

    private void styleFlat(Button button) {
        int ink=DriverThemeTokens.textPrimary(activity);
        button.setStateListAnimator(null);
        button.setElevation(0);
        button.setTextColor(ink);
        button.setTypeface(null,Typeface.NORMAL);
        button.setTextSize(11);
        button.setMinHeight(dp(44));
        button.setPadding(dp(6),dp(3),dp(6),dp(3));
        button.setCompoundDrawableTintList(ColorStateList.valueOf(ink));
        button.setBackground(ripple(Color.TRANSPARENT,0));
    }

    private void styleNavigation(Button button,boolean primary) {
        int ink=primary ? Color.WHITE : DriverThemeTokens.textPrimary(activity);
        button.setStateListAnimator(null);
        button.setElevation(0);
        button.setTextColor(ink);
        button.setTextSize(11);
        button.setMinHeight(dp(44));
        button.setPadding(dp(8),dp(5),dp(8),dp(5));
        button.setCompoundDrawableTintList(ColorStateList.valueOf(ink));
        button.setBackground(new android.graphics.drawable.InsetDrawable(
                ripple(primary ? 0xff0964ce : Color.TRANSPARENT,
                        primary ? 0 : DriverThemeTokens.border(activity)),0,dp(5),0,dp(5)));
    }

    private RippleDrawable ripple(int fill,int stroke) {
        return new RippleDrawable(ColorStateList.valueOf(0x335697e8),surface(fill,stroke),surface(Color.WHITE,0));
    }

    private void navigate(String key) {
        if (route == null || !route.optBoolean("driver_has_order") || tripEnded()) return;
        JSONObject point = route.optJSONObject(key);
        if (point == null) return;
        double lat = point.optDouble("lat"), lng = point.optDouble("lng");
        if (!NavigationTargetPolicy.valid(lat, lng)) return;
        try {
            JSONObject order = new JSONObject()
                    .put("id", route.optLong("order_db_id")).put("order_id", route.optString("order_id"))
                    .put("source", route.optString("source")).put("status", route.optString("order_status"))
                    .put("order_type", route.optString("order_type")).put("driver_type", route.optString("driver_type"))
                    .put("restaurant_name", route.optString("merchant_name"))
                    .put("price", route.optLong("total")).put("ecosystem", route.optJSONObject("ecosystem"));
            for (String name : new String[]{"pickup", "delivery"}) {
                JSONObject location = route.optJSONObject(name);
                if (location != null) order.put(name + "_lat", location.optDouble("lat"))
                        .put(name + "_lng", location.optDouble("lng")).put(name + "_address", location.optString("address"));
            }
            activity.startActivity(new Intent(activity, DriverNavigationActivity.class)
                    .putExtra("order_json", order.toString()).putExtra("target", key)
                    .putExtra("trip_point", key).putExtra("target_lat", lat).putExtra("target_lng", lng));
        } catch (org.json.JSONException | android.content.ActivityNotFoundException error) {
            if (!NavigationExternalController.open(activity, lat, lng, route.optString("driver_type")))
                notice("Navigasi belum dapat dibuka.");
        }
    }

    private void showAddress(TextView line,String key) {
        String title=(String)line.getTag();
        String place=address(key);
        String[] parts=place.split(",",3);
        String preview=parts.length==3 && !parts[1].trim().isEmpty()
                ? parts[0].trim()+", "+parts[1].trim() : place;
        android.text.SpannableString display=new android.text.SpannableString(title+"\n"+preview);
        display.setSpan(new android.text.style.StyleSpan(Typeface.BOLD),0,title.length(),0);
        display.setSpan(new android.text.style.ForegroundColorSpan(pointAccent(key)),0,title.length(),0);
        line.setText(display);
        line.setContentDescription(title+". "+place+". Ketuk untuk melihat alamat lengkap.");
    }

    private void refresh() {
        if (active && !busy && available) {
            try { send("get",new JSONObject().put("map_live",expanded && mapExpanded).put("map",expanded && mapExpanded && (mapPath==null || mapPath.length()<2))); }
            catch (org.json.JSONException ignored) { }
        }
    }

    private void render(JSONObject update) {
        int revision=update.optInt("revision");
        if (route!=null && revision<route.optInt("revision")) return;
        if (route!=null && !route.isNull("total") && update.isNull("total")) quotedRevision=-1;
        route=update;
        String state=route.optString("state");
        boolean editable="accepted".equals(state);
        boolean ordered="ordered".equals(state);
        boolean assigned=ordered && route.optBoolean("driver_has_order") && !tripEnded();
        if (assigned && active) tripLocation.start();
        else tripLocation.stop();
        JSONObject waitingState=assigned?route.optJSONObject("smart_waiting"):null;
        waitingSwitch.bind(waitingState);
        waitingText.bind(waitingState);
        tripAction.setVisibility(assigned && !nextStep().isEmpty()?View.VISIBLE:View.GONE);
        JSONObject cancel=route.optJSONObject("food_cancel_request");
        boolean awaitingCancellation=cancel!=null && "pending".equals(cancel.optString("state"));
        tripAction.setEnabled(!busy && !cancellingFood);
        cancelFood.setVisibility(assigned && route.optBoolean("food_can_cancel")
                && !route.optString("assignment_version").isEmpty()
                && DriverOrderCancellationPolicy.canCancel(route.optString("order_status"))?View.VISIBLE:View.GONE);
        cancelFood.setEnabled(!busy && !cancellingFood);
        tripAction.setText(stepLabel());
        boolean waiting="waiting_driver".equals(state);
        panel.setVisibility(editable || ordered || waiting ? View.VISIBLE : View.GONE);
        String phase=route.optString("order_status");
        String caption="arrived_pickup".equals(phase)?"Tiba di jemput":
                "on_delivery".equals(phase)||"picked_up".equals(phase)?"Menuju antar":
                "arrived_delivery".equals(phase) && route.optInt("customer_received")==0?"Menunggu konfirmasi customer":
                "arrived_delivery".equals(phase)?"Tiba di tujuan":
                "finished".equals(phase)||"completed".equals(phase)?"Selesai":"Menuju jemput";
        if (ordered) {
            android.text.SpannableString phaseTitle=new android.text.SpannableString("●  "+caption);
            phaseTitle.setSpan(new android.text.style.ForegroundColorSpan(DriverThemeTokens.accent(activity)),0,1,0);
            routeTitle.setText(phaseTitle);
        } else routeTitle.setText(waiting ? "Pesanan dalam antrean" : "Rute Trans Simpel");
        boolean canShowMap=ordered && route.optJSONObject("pickup")!=null && route.optJSONObject("delivery")!=null;
        mapToggle.setVisibility(canShowMap?View.VISIBLE:View.GONE);
        fitRoute.setVisibility(canShowMap && mapExpanded ? View.VISIBLE : View.GONE);
        mapToggle.setText(mapExpanded?"Tutup peta":"Buka peta");
        if (canShowMap && expanded && mapExpanded) showMap();
        else removeMap();
        briefButton.setVisibility(tivaBrief!=null || (route!=null && "ordered".equals(route.optString("state"))) ? View.VISIBLE : View.GONE);
        briefButton.setText("shop".equals(kind())?"Belanja":"food".equals(kind())?"Menu":"Detail");
        if (awaitingCancellation) routeTitle.append("\nPembatalan sedang diperiksa toko");
        if ("food".equals(kind()) && !route.optString("merchant_status").isEmpty()) {
            String merchant=route.optString("merchant_status");
            if ("ready".equals(merchant)) routeTitle.append("\nPesanan siap diambil");
            if ("preparing".equals(merchant) || "merchant_accepted".equals(merchant)) {
                String ready=route.optString("estimated_ready_at");
                routeTitle.append(ready.length()>=16?"\nEstimasi siap "+ready.substring(11,16):"\nToko menyiapkan pesanan");
            }
        }
        boolean food="food".equals(kind());
        boolean send="send".equals(kind());
        boolean hasStop=route.optJSONObject("stop")!=null;
        clearStop.setVisibility(editable && hasStop && canEditPoint(STOP)?View.VISIBLE:View.GONE);
        clearStop.setEnabled(!busy);
        clearStop.setContentDescription("Hapus titik singgah");
        long amount=route.optLong("total",0);
        showAddress(pickupAddress,"pickup");
        showAddress(stopAddress,"stop");
        ((View)stopAddress.getParent()).setVisibility(hasStop && !ordered ? View.VISIBLE : View.GONE);
        renderStops(assigned);
        addStop.setVisibility((editable || assigned) && canEditPoint(STOP) ? View.VISIBLE : View.GONE);
        addStop.setText(editable && hasStop ? "Ubah titik singgah" : "+ Tambah persinggahan");
        addStop.setEnabled(!busy);
        showAddress(deliveryAddress,"delivery");
        boolean towardDropoff="picked_up".equals(phase) || "on_delivery".equals(phase) || "arrived_delivery".equals(phase);
        for (String point : new String[]{"pickup", "delivery"}) {
            LinearLayout actions = pointActions.get(point);
            JSONObject place = route.optJSONObject(point);
            boolean valid = place != null && NavigationTargetPolicy.valid(place.optDouble("lat"), place.optDouble("lng"));
            actions.setVisibility(assigned && valid ? View.VISIBLE : View.GONE);
            View correct = actions.getChildAt(0);
            correct.setEnabled(!busy && canEditPoint("pickup".equals(point) ? PICKUP : DELIVERY));
            correct.setAlpha(correct.isEnabled() ? 1f : .55f);
            styleNavigation((Button)actions.getChildAt(1),(towardDropoff ? "delivery" : "pickup").equals(point));
        }
        summary.setText(amount>0?(food?"Total makanan + ongkir":ordered?"Total":"Estimasi")+"  Rp "
                +NumberFormat.getIntegerInstance(new Locale("id","ID")).format(amount)+paymentLabel():"");
        boolean assistedPurchase=tivaBrief!=null
                && "shop".equals(kind());
        purchaseHint.setVisibility(assistedPurchase?View.VISIBLE:View.GONE);
        if (assistedPurchase) {
            purchaseHint.setMaxLines(4);
            purchaseHint.setEllipsize(android.text.TextUtils.TruncateAt.END);
            purchaseHint.setText(DriverTripInstruction.text("Daftar belanja", tivaBrief.optString("detail")));
            purchaseHint.setOnClickListener(v->TivaSimpelBrief.show(activity,tivaBrief,route));
        }
        if (amount>0 && assistedPurchase) {
            summary.setText("Ongkir  Rp "+NumberFormat.getIntegerInstance(new Locale("id","ID")).format(amount)+paymentLabel());
        }
        JSONObject proposal=route.optJSONObject("location_proposal");
        if (proposal!=null) summary.append("\nSinggah menunggu persetujuan customer");
        if (waiting) summary.setText("Pesanan antre sampai perjalanan aktif selesai.");
        if (amount>0 && !waiting) {
            String captionText=summary.getText().toString();
            int currency=captionText.indexOf("Rp ");
            if (currency>=0) {
                int end=currency+3;
                while (end<captionText.length() && (Character.isDigit(captionText.charAt(end))
                        || captionText.charAt(end)=='.')) end++;
                android.text.SpannableString value=new android.text.SpannableString(captionText);
                value.setSpan(new android.text.style.ForegroundColorSpan(dark ? 0xffffcf80 : 0xff80511b),currency,end,0);
                summary.setText(value);
            }
        }
        summary.setVisibility(waiting || amount>0 ? View.VISIBLE : View.INVISIBLE);
        updateFooter();
        boolean both=route.optJSONObject("pickup")!=null && route.optJSONObject("delivery")!=null;
        quoteRetry.setVisibility(editable && both && amount==0 && quotedRevision==revision ? View.VISIBLE : View.GONE);
        quoteRetry.setEnabled(!busy);
    }

    private void updateFooter() {
        tripFooter.setVisibility(summary.getVisibility()==View.VISIBLE || tripAction.getVisibility()==View.VISIBLE
                ? View.VISIBLE : View.GONE);
    }

    private void renderStops(boolean assigned) {
        activeStops.removeAllViews();
        JSONObject ecosystem = route.optJSONObject("ecosystem");
        org.json.JSONArray stops = ecosystem == null ? null : ecosystem.optJSONArray("waypoints");
        for (int i = 0; stops != null && i < stops.length(); i++) {
            JSONObject point = stops.optJSONObject(i);
            if (point == null) continue;
            int sequence = point.optInt("sequence", i + 1);
            String status = point.optString("status");
            String title = "Singgah " + sequence + ("arrived".equals(status) ? " · Tiba" : "");
            Button row = button(title + "\n" + point.optString("address"), () -> {
                if (assigned && !NavigationExternalController.open(activity,point.optDouble("latitude"),
                        point.optDouble("longitude"),route.optString("driver_type"))) notice("Navigasi belum dapat dibuka.");
            });
            row.setMaxLines(3);
            row.setEnabled(assigned && NavigationTargetPolicy.valid(point.optDouble("latitude"),point.optDouble("longitude")));
            activeStops.addView(row, new LinearLayout.LayoutParams(-1,-2));
        }
    }

    private String address(String key) {
        JSONObject point=route.optJSONObject(key);
        return point==null?"Belum diatur":point.optString("address").replace('\n',' ');
    }

    private String kind() {
        return tivaBrief==null?"":tivaBrief.optString("kind");
    }

    private void calculateIfReady() {
        if ("send".equals(kind())) return;
        if ("food".equals(kind())) return;

        if (!active || busy || route==null || !"accepted".equals(route.optString("state"))
                || route.optJSONObject("pickup")==null || route.optJSONObject("delivery")==null
                || !route.isNull("total")) return;
        int revision=route.optInt("revision");
        if (revision==quotedRevision) return;
        quotedRevision=revision;
        send("quote",null);
    }

    private void openPicker(int which) {
        if (route==null || !canEditPoint(which)) return;
        String field=field(which);
        pickerRevision=route.optInt("revision");
        previous=route.optJSONObject(field);
        JSONObject seed=previous!=null?previous:route.optJSONObject(which==PICKUP?"delivery":"pickup");
        Intent intent=new Intent(activity,DriverSimpelPointActivity.class)
                .putExtra("point_kind",field)
                .putExtra("title",which==PICKUP?"Atur Titik Jemput":which==STOP?"Atur Titik Singgah":"Atur Titik Antar");
        if (seed!=null) intent.putExtra("lat",seed.optDouble("lat")).putExtra("lng",seed.optDouble("lng"));
        intent.putExtra("route_contact",id).putExtra("route_snapshot",route.toString());
        for (String marker:new String[]{"pickup","delivery","stop"}) {
            JSONObject point=route.optJSONObject(marker);
            if (point!=null) intent.putExtra("saved_"+marker,point.toString());
        }

        try { activity.startActivityForResult(intent,which); }
        catch (android.content.ActivityNotFoundException e) { notice("Pemilih lokasi belum dapat dibuka."); }
    }

    boolean result(int request,int result,Intent data) {
        if (request!=PICKUP && request!=DELIVERY && request!=STOP) return false;
        if (result!=Activity.RESULT_OK || data==null || pickerRevision<0) return true;
        if (route==null) {
            deferredPickerRequest=request;
            deferredPickerResult=data;
            refresh();
            return true;
        }
        try {
            JSONObject payload=new JSONObject()
                    .put("point",field(request))
                    .put("revision",data.getIntExtra("route_revision",pickerRevision))
                    .put("previous",previousPoint(data))
                    .put("location",new JSONObject().put("lat",data.getDoubleExtra("lat",0))
                            .put("lng",data.getDoubleExtra("lng",0)).put("address",data.getStringExtra("address")));
            pickerRevision=-1;
            if (route==null || !canEditPoint(request)) {
                notice("Tahap perjalanan berubah. Buka kembali lokasi terbaru.");
                return true;
            }
            if ("ordered".equals(route.optString("state"))) {
                JSONObject location=payload.getJSONObject("location");
                submitLocation(new JSONObject().put("source",route.optString("source"))
                        .put("order_id",route.optString("order_id")).put("point",field(request))
                        .put("expected_location",payload.opt("previous"))
                        .put("apply_cash_stop",request==STOP)
                        .put("latitude",location.optDouble("lat")).put("longitude",location.optDouble("lng"))
                        .put("address",location.optString("address")));
            } else if (busy) queuedPoint=payload;
            else send("set",payload);
        } catch (Exception error) { notice("Titik belum dapat disimpan."); }
        return true;
    }

    private Object previousPoint(Intent data) throws org.json.JSONException {
        if (!data.hasExtra("route_previous")) return previous==null?JSONObject.NULL:previous;
        String point=data.getStringExtra("route_previous");
        return point==null || point.isEmpty()?JSONObject.NULL:new JSONObject(point);
    }

    private JSONObject queuedPoint, queuedProposal;
    private Intent deferredPickerResult;
    private int deferredPickerRequest;

    private void submitLocation(JSONObject payload) {
        if (busy && readingRoute) queuedProposal=payload;
        else if (!busy) send("propose",payload);
        else notice("Tunggu perubahan sebelumnya tersimpan.");
    }

    private void send(String action,JSONObject data) {
        busy=true;
        readingRoute="get".equals(action);
        main.removeCallbacks(poll);
        if (!readingRoute && route!=null) render(route);
        if ("quote".equals(action)) {
            summary.setVisibility(View.VISIBLE);
            summary.setText("Menghitung ongkir…");
            updateFooter();
        }
        if (!submit(() -> {
            try {
                JSONObject body=data==null?new JSONObject():data;
                body.put("action",action).put("contact_id",id);
                if ("get".equals(action) && id.isEmpty()) {
                    body.put("order_id",linkedOrder).put("source",linkedSource);
                }
                JSONObject reply=request(body);
                if (!reply.optBoolean("success")) throw new IllegalStateException(reply.optString("message","Permintaan belum berhasil."));
                post(() -> complete(action,reply,null));
            } catch (Exception error) {
                post(() -> complete(action,null,error.getMessage()));
            }
        })) {
            complete(action,null,"Koneksi sibuk. Coba lagi.");
        }
    }

    private void complete(String action,JSONObject reply,String failure) {
        boolean wasReading=readingRoute;
        busy=false;
        readingRoute=false;
        if (activity.isFinishing() || activity.isDestroyed()) return;
        if (reply!=null && !reply.optBoolean("available",true)) {
            available=false;
            panel.setVisibility(View.GONE);
            return;
        }
        boolean briefChanged=false;
        if (reply!=null && reply.has("tiva_brief")) {
            JSONObject latest=reply.optJSONObject("tiva_brief");
            briefChanged=!sameSelection(latest,tivaBrief);
            if (briefChanged) {
                tivaBrief=latest;
                briefButton.setVisibility(tivaBrief!=null?View.VISIBLE:View.GONE);
            }
        }
        JSONObject updated=reply==null?null:reply.optJSONObject("route");
        if (updated!=null && (!wasReading || briefChanged || !sameSelection(updated,route))) render(updated);
        else if (!wasReading && route!=null) render(route);
        if (route!=null && deferredPickerResult!=null) {
            Intent selected=deferredPickerResult;
            deferredPickerResult=null;
            result(deferredPickerRequest,Activity.RESULT_OK,selected);
            if (busy) return;
        }
        if (failure!=null && !"get".equals(action)) notice(failure);
        if ("propose".equals(action) && reply != null) notice(reply.optString("message","Lokasi diperbarui."));
        if ("trip".equals(action)||"propose".equals(action)) {
            if (active) refresh();
            return;
        }
        if (queuedProposal!=null) {
            JSONObject proposal=queuedProposal;
            queuedProposal=null;
            send("propose",proposal);
            return;
        }
        if (queuedPoint!=null) {
            JSONObject point=queuedPoint;
            queuedPoint=null;
            send("set",point);
            return;
        }
        if (active) {
            calculateIfReady();
            if (!busy && (route==null || "accepted".equals(route.optString("state"))
                    || "waiting_driver".equals(route.optString("state"))
                    || ("ordered".equals(route.optString("state")) && !tripEnded()))) main.postDelayed(poll,5000);
        }
    }

    private static boolean sameSelection(JSONObject left,JSONObject right) {
        return left==right || (left!=null && right!=null && left.toString().equals(right.toString()));
    }

    private void notice(String message) {
        if (!activity.isFinishing()) Toast.makeText(activity,message,Toast.LENGTH_LONG).show();
    }

    private boolean tripEnded() {
        String phase=DriverOrderStateMachine.normalize(route.optString("order_status"));
        return "finished".equals(phase)||"cancelled".equals(phase)||"canceled".equals(phase)
                ||"merchant_rejected".equals(phase)||"expired".equals(phase);
    }

    private boolean canEditPoint(int which) {
        if ("accepted".equals(route.optString("state"))) {
            if (tivaBrief!=null && tivaBrief.optLong("authorized_total")>0) return false;
            return (which!=STOP || kind().isEmpty() || "ride".equals(kind()))
                    && (which==DELIVERY || !"food".equals(kind()));
        }
        return SimpelPointEditPolicy.allows(route, field(which));
    }

    private JSONObject nextStop() {
        JSONObject ecosystem=route.optJSONObject("ecosystem");
        org.json.JSONArray stops=ecosystem==null?null:ecosystem.optJSONArray("waypoints");
        for (int i=0;stops!=null && i<stops.length();i++) {
            JSONObject point=stops.optJSONObject(i);
            if (point!=null && !java.util.Arrays.asList("arrived","skipped","cancelled","canceled").contains(point.optString("status"))) return point;
        }
        return null;
    }

    private String nextStep() {
        switch (DriverOrderStateMachine.normalize(route.optString("order_status"))) {
            case "taken": return "arrived_pickup";
            case "arrived_pickup": return "on_delivery";
            case "on_delivery": return nextStop()==null?"arrived_delivery":"arrive_waypoint";
            case "arrived_delivery": return route.optInt("customer_received")==1?"finished":"";
            default:return "";
        }
    }

    private String stepLabel() {
        switch(nextStep()) {
            case "arrived_pickup":return "Tiba di titik jemput";
            case "on_delivery":return "Mulai pengantaran";
            case "arrive_waypoint":return "Tiba di titik singgah";
            case "arrived_delivery":return "Tiba di tujuan";
            case "finished":return "Selesaikan pesanan";
            default:return "";
        }
    }

    private void releaseFoodOrder() {
        if (route==null || busy || cancellingFood || !route.optBoolean("driver_has_order")
                || !route.optBoolean("food_can_cancel")) return;
        String[] reasons=DriverOrderCancellationPolicy.reasons();
        PremiumDialogs.builder(activity).setTitle("Lepaskan pesanan makanan")
                .setItems(reasons,(dialog,choice)->confirmRelease(reasons[choice]))
                .setNegativeButton("Kembali",null).show();
    }

    private void confirmRelease(String reason) {
        if (route==null || cancellingFood) return;
        JSONObject expected=route;
        PremiumDialogs.builder(activity).setMessage("Pesanan akan ditawarkan ke driver pengganti.")
                .setPositiveButton("Lepaskan",(dialog,which)->{
                    if (route==null || cancellingFood || !route.optBoolean("driver_has_order")
                            || !route.optBoolean("food_can_cancel")
                            || !expected.optString("order_id").equals(route.optString("order_id"))
                            || !expected.optString("assignment_version").equals(route.optString("assignment_version"))) return;
                    submitRelease(reason, route);
                }).setNegativeButton("Kembali",null).show();
    }

    private void submitRelease(String reason, JSONObject order) {
        cancellingFood=true;
        cancelFood.setEnabled(false);
        tripAction.setEnabled(false);
        long tapped=System.currentTimeMillis();
        long started=android.os.SystemClock.elapsedRealtime();
        String context=DriverOrderTelemetry.deviceContext(activity);
        boolean queued=submit(()->{
            com.transiva.app.driver.data.DriverApiClient api=new com.transiva.app.driver.data.DriverApiClient(session);
            String message;
            try {
                message=DriverOrderActions.cancel(api,session,order.optString("order_db_id"),order.optString("source"),
                        order.optString("assignment_version"),reason,started,tapped,context);
            } catch (Exception error) {
                message=CallPeerIdentity.first(error.getMessage(),"Status pembatalan belum terkonfirmasi.");
            } finally { api.shutdown(); }
            String answer=message;
            post(()->{
                cancellingFood=false;
                notice(answer);
                if (route!=null) render(route);
                refresh();
            });
        });
        if (!queued) {
            cancellingFood=false;
            if (route!=null) render(route);
            notice("Sistem sedang sibuk. Coba lagi.");
        }
    }

    private void advanceTrip() {
        if (busy || cancellingFood || route==null || !route.optBoolean("driver_has_order")) return;
        String next=nextStep();
        if (next.isEmpty()) return;
        android.location.Location fix=TripArrivalLocation.verified(lastFix);
        if (fix==null && next.startsWith("arriv")) { notice("Tunggu GPS akurat di titik perjalanan."); return; }
        PremiumDialogs.builder(activity)
                .setMessage(stepLabel()+"?").setNegativeButton("Kembali",null)
                .setPositiveButton("Konfirmasi",(dialog,which)->{
                    if (busy || !next.equals(nextStep())) return;
                    android.location.Location confirmedFix=TripArrivalLocation.verified(lastFix);
                    if (confirmedFix==null && next.startsWith("arriv")) {
                        notice("Tunggu GPS akurat di titik perjalanan.");
                        return;
                    }
                    try {
                        JSONObject payload=new JSONObject().put("order_id",route.optString("order_id"))
                                .put("id",route.optLong("order_db_id")).put("source",route.optString("source"))
                                .put("driver",session.getUsername()).put("driver_username",session.getUsername())
                                .put("status",next);
                        if (confirmedFix!=null) payload.put("driver_lat",confirmedFix.getLatitude()).put("driver_lng",confirmedFix.getLongitude());
                        if ("arrive_waypoint".equals(next)) {
                            JSONObject stop = nextStop();
                            if (stop == null) return;
                            payload.put("sequence",stop.optInt("sequence")).put("manual_waiting", true);
                        }
                        send("trip",payload);
                    } catch (org.json.JSONException invalid) { notice("Status belum dapat disimpan."); }
                }).show();
    }

    private String paymentLabel() {
        String payment=route.optString("payment_label");
        return payment.isEmpty()?"":" · "+payment;
    }

    private void requestWaiting() {
        if (route==null || !route.optBoolean("driver_has_order")) return;
        try {
            JSONObject order=new JSONObject().put("id",route.optLong("order_db_id"))
                    .put("order_id",route.optString("order_id")).put("source",route.optString("source"));
            waitingSwitch.request(activity,session,order,TripArrivalLocation.verified(lastFix),(id,state)->{
                if (!id.equals(route.optString("order_id"))) return;
                try { route.put("smart_waiting",state); } catch (org.json.JSONException ignored) { }
                waitingText.bind(state);
                refresh();
            });
        } catch (org.json.JSONException ignored) { notice("Waktu tunggu belum tersedia."); }
    }

    private JSONObject request(JSONObject data) throws Exception {
        String action=data.optString("action");
        if ("propose".equals(action)) {
            return DriverMessageApi.post(session,DriverApiConfig.BASE_URL+"driver_propose_location.php",data,network.owner);
        }
        if ("trip".equals(action)) {
            String status=data.optString("status");
            String endpoint=DriverOrderStateMachine.endpoint(status,"pickup_orders".equals(data.optString("source")));
            if ("arrive_waypoint".equals(status)) {
                endpoint="ride_ecosystem_order.php";
                data.put("action","arrive_waypoint");
            }
            return DriverMessageApi.post(session,DriverApiConfig.BASE_URL+endpoint,data,network.owner);
        }
        return DriverMessageApi.post(session,DriverApiConfig.BASE_URL+"trans_simpel.php",data,network.owner);
    }
    private boolean submit(Runnable work) { return network.execute(work); }
    private void post(Runnable work) { network.post(work); }
}
