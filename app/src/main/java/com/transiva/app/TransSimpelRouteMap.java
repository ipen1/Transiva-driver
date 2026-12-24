package com.transiva.app;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.json.JSONObject;

final class TransSimpelRouteMap {
    private final Activity activity;
    private final LinearLayout view;
    private final ScrollView routeScroll;
    private final TransSimpelRouteWidgets widgets;
    private JSONObject route;
    private int availablePanelHeight;
    private boolean active, mapExplored;
    private TripMapLifecycle lifecycle;
    private com.google.android.gms.maps.MapView mapView;
    private com.google.android.gms.maps.GoogleMap googleMap;
    private String mapBoundsKey="";
    private View fitControl;
    private com.google.android.gms.maps.model.Marker vehicleMarker;
    private final java.util.Map<String,com.google.android.gms.maps.model.BitmapDescriptor> vehicleIcons=new java.util.HashMap<>();
    private final java.util.ArrayList<com.google.android.gms.maps.model.Marker> mapMarkers=new java.util.ArrayList<>();
    private com.google.android.gms.maps.model.Polyline mapLine;
    private org.json.JSONArray mapPath;
    private String mapRouteKey="", staticMarkerKey="", lineKey="";

    TransSimpelRouteMap(Activity activity, LinearLayout view, ScrollView routeScroll, TransSimpelRouteWidgets widgets) {
        this.activity = activity;
        this.view = view;
        this.routeScroll = routeScroll;
        this.widgets=widgets;
    }

    void render(JSONObject route) {
        this.route = route;
        showMap();
    }

    boolean needsPath() { return mapPath == null || mapPath.length() < 2; }

    void fit() {
        mapExplored = false;
        mapBoundsKey = "";
        paintMap();
    }

    void resize(int height) {
        availablePanelHeight = height;
        if (mapView != null && mapView.getLayoutParams().height != mapHeight()) {
            mapView.getLayoutParams().height = mapHeight();
            mapView.requestLayout();
        }
    }

    void resume() {
        active = true;
        if (lifecycle!=null) {
            lifecycle.start();
            lifecycle.resume();
            if (!mapExplored) fit();
        }
    }

    void pause() {
        if (lifecycle!=null) lifecycle.stop();
        active = false;
    }

    void removeMap() {
        if(mapView==null)return;
        PremiumBuildingTiles.forget(googleMap);
        lifecycle.destroy();
        lifecycle=null;
        view.removeView(mapView);
        mapExplored=false;
        mapView=null;fitControl=null;googleMap=null;mapBoundsKey="";mapRouteKey="";staticMarkerKey="";lineKey="";mapPath=null;mapMarkers.clear();vehicleMarker=null;vehicleIcons.clear();mapLine=null;
        routeScroll.requestLayout();
    }

    private int mapHeight() {
        int height=availablePanelHeight>0 ? availablePanelHeight
                : dp(activity.getResources().getConfiguration().screenHeightDp);
        return Math.max(dp(92),Math.min(dp(132),Math.round(height*.18f)));
    }

    private void showMap() {
        if(!active) return;
        if(mapView!=null){ paintMap(); return; }
        com.google.android.gms.maps.MapView map=new com.google.android.gms.maps.MapView(activity, PremiumMapStyle.options(activity)) {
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
        lifecycle=new TripMapLifecycle();
        lifecycle.bind(map);
        lifecycle.start();
        lifecycle.resume();
        map.getMapAsync(google->{
            if(mapView!=map || activity.isFinishing() || activity.isDestroyed())return;
            DriverGoogleMapStyle.apply(activity, google);
            googleMap=google;
            TransivaMapLayers.install(map,google,true);
            TransivaMapLayers.useSimpelStyle(map);
            android.widget.Button fit=widgets.button("Lihat rute",this::fit);
            widgets.styleFit(fit);
            android.widget.FrameLayout.LayoutParams params=new android.widget.FrameLayout.LayoutParams(
                    -2,-2,android.view.Gravity.BOTTOM|android.view.Gravity.END);
            params.bottomMargin=dp(2);
            params.setMarginEnd(dp(5));
            map.addView(fit,params);
            fitControl=fit;
            map.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
                if (!mapExplored && (r-l!=or-ol || b-t!=ob-ot)) {
                    mapBoundsKey="";
                    paintMap();
                }
            });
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
        String markerKey=String.valueOf(route.optJSONObject("pickup"))+"|"+route.optJSONObject("delivery")
                +"|"+(route.optJSONObject("ecosystem")==null?route.optJSONArray("stops"):route.optJSONObject("ecosystem").optJSONArray("waypoints"));
        boolean replaceMarkers=!markerKey.equals(staticMarkerKey);
        if (replaceMarkers) {
            for(com.google.android.gms.maps.model.Marker marker:mapMarkers)if(marker!=null)marker.remove();
            mapMarkers.clear();staticMarkerKey=markerKey;
        }
        String[] names={"pickup","delivery"};
        float[] colors={120f,0f};
        for(int index=0;index<names.length;index++){
            JSONObject point=route.optJSONObject(names[index]);
            if(point==null)continue;
            double lat=point.optDouble("lat"),lng=point.optDouble("lng");
            if(!NavigationTargetPolicy.valid(lat,lng))continue;
            com.google.android.gms.maps.model.LatLng position=new com.google.android.gms.maps.model.LatLng(lat,lng);
            bounds.include(position);
            key.append(position);
            if (replaceMarkers) mapMarkers.add(googleMap.addMarker(new com.google.android.gms.maps.model.MarkerOptions().position(position)
                    .title(index==0?"Jemput":"Antar")
                    .icon(com.google.android.gms.maps.model.BitmapDescriptorFactory.defaultMarker(colors[index]))));
        }
        updateVehicleMarker(bounds,key);
        JSONObject ecosystem=route.optJSONObject("ecosystem");
        org.json.JSONArray stops=ecosystem==null?route.optJSONArray("stops"):ecosystem.optJSONArray("waypoints");
        StringBuilder stopKey=new StringBuilder();
        for (int index=0;stops!=null && index<stops.length();index++) {
            JSONObject waypoint=stops.optJSONObject(index);
            if (waypoint==null) continue;
            double lat=waypoint.optDouble("latitude",waypoint.optDouble("lat")),
                    lng=waypoint.optDouble("longitude",waypoint.optDouble("lng"));
            if (!NavigationTargetPolicy.valid(lat,lng)) continue;
            com.google.android.gms.maps.model.LatLng position=new com.google.android.gms.maps.model.LatLng(lat,lng);
            stopKey.append(position);
            bounds.include(position);
            if (replaceMarkers) mapMarkers.add(googleMap.addMarker(new com.google.android.gms.maps.model.MarkerOptions()
                    .position(position).title("Singgah "+waypoint.optInt("sequence",index+1))
                    .icon(com.google.android.gms.maps.model.BitmapDescriptorFactory.defaultMarker(35f))));
        }
        if (mapMarkers.isEmpty() && vehicleMarker==null) return;
        key.append(stopKey);
        String routeKey=String.valueOf(route.optJSONObject("pickup"))+"|"
                +String.valueOf(route.optJSONObject("delivery"))+"|"+stopKey+"|"+route.optString("route_hash")+"|"+route.optLong("route_version");
        if (!routeKey.equals(mapRouteKey)) { mapRouteKey=routeKey;mapPath=null; }
        if (route.has("map_points")) mapPath=route.optJSONArray("map_points");
        org.json.JSONArray path=mapPath;
        java.util.ArrayList<com.google.android.gms.maps.model.LatLng> polyline=new java.util.ArrayList<>();
        if(path!=null)for(int index=0;index<path.length();index++){
            org.json.JSONArray point=path.optJSONArray(index);
            if(point!=null && NavigationTargetPolicy.valid(point.optDouble(0),point.optDouble(1))) {
                com.google.android.gms.maps.model.LatLng position=new com.google.android.gms.maps.model.LatLng(point.optDouble(0),point.optDouble(1));
                polyline.add(position);bounds.include(position);
            }
        }
        String nextLine=polyline.toString();
        if (!nextLine.equals(lineKey)) {
            if(mapLine!=null)mapLine.remove();
            mapLine=polyline.size()>1?googleMap.addPolyline(new com.google.android.gms.maps.model.PolylineOptions()
                    .addAll(polyline).color(0xff0865e8).width(dp(5))):null;
            lineKey=nextLine;
        }
        String signature=key+"|"+polyline.hashCode();
        if (!mapExplored && !signature.equals(mapBoundsKey)) {
            mapBoundsKey=signature;
            com.google.android.gms.maps.model.LatLngBounds area=bounds.build();
            com.google.android.gms.maps.MapView root=mapView;
            root.post(()->fitCamera(root,area,signature));
        }
    }

    private void fitCamera(com.google.android.gms.maps.MapView root,
                           com.google.android.gms.maps.model.LatLngBounds area,String signature) {
        if (mapView!=root || googleMap==null || mapExplored || !signature.equals(mapBoundsKey)) return;
        int width=root.getWidth(), height=root.getHeight();
        if (width<=0 || height<=0) {
            mapBoundsKey="";
            return;
        }
        // Marker tips are the anchor; leave more room above the route than below it.
        int start=Math.min(dp(18),width/5);
        int fitWidth=fitControl==null?0:fitControl.getWidth();
        int end=Math.min(Math.max(dp(60),fitWidth+dp(10)),width/3);
        int top=Math.min(dp(42),height*2/5);
        int bottom=Math.min(dp(22),height/4);
        int horizontalShift=(end-start)*(root.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL?-1:1);
        try {
            googleMap.moveCamera(com.google.android.gms.maps.CameraUpdateFactory.newLatLngBounds(
                    area,width-start-end,height-top-bottom,0));
            googleMap.moveCamera(com.google.android.gms.maps.CameraUpdateFactory.scrollBy(
                    horizontalShift/2f,(bottom-top)/2f));
        } catch (IllegalStateException unavailable) {
            mapBoundsKey="";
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

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private GradientDrawable surface(int fill, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(12));
        shape.setStroke(dp(1), stroke);
        return shape;
    }
}
