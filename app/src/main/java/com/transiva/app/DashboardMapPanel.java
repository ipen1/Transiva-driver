package com.transiva.app;

import android.Manifest;
import android.animation.ValueAnimator;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.core.content.ContextCompat;
import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.MapView;
import com.google.android.gms.maps.model.BitmapDescriptorFactory;
import com.google.android.gms.maps.model.Circle;
import com.google.android.gms.maps.model.CircleOptions;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;
import com.transiva.app.driver.domain.DriverDashboardState;
import com.transiva.app.driver.domain.DriverOrder;

import java.util.LinkedHashMap;
import java.util.Map;

final class DashboardMapPanel {
    static final String ACCEPT_ACTION = "dashboard_offer_accept";
    private static final int WAVE_COLOR = 0x00EA6043;
    private final DriverDashboardActivity host;
    private final FrameLayout page;
    private final FrameLayout controls;
    private final MapView mapView;
    private final DriverMapStatusBar statusBar;
    private final DriverUiScope queueScope;
    private final DashboardSimpelRequests simpelRequests;
    private final TextView queueBadge;
    private SharedPreferences queuePrefs;
    private final SharedPreferences.OnSharedPreferenceChangeListener queueListener =
            (preferences, key) -> refreshQueueBadge();

    private void refreshQueueBadge() {
        queueBadge.post(() -> { if (resumed && !destroyed) updateQueueBadge(); });
    }
    private final ScrollView offers;
    private final LinearLayout popup;
    private static final String ACTIVE = "dashboard:active";
    private final FrameLayout acceptDock;
    private final LinearLayout tabs;
    private final TextView offersTab, activeTab;
    private java.util.List<String> liveKeys = java.util.Collections.emptyList();
    private int appliedPadding = -1;
    private long lastPulseAt;
    private com.google.android.gms.tasks.CancellationTokenSource locateRequest;
    private final Map<String, Pin> pins = new LinkedHashMap<>();
    private final Map<String, DriverOrder> assignedPickups = new LinkedHashMap<>();
    private String assignedFocus = "";
    private String activePreviewKey = "";
    private Marker activeTarget;
    private com.google.android.gms.maps.model.Polyline activeRoute;
    private String requestedAssignment = "";
    private GoogleMap map;
    private ValueAnimator pulse;
    private boolean resumed;
    private boolean centered;
    private boolean destroyed;
    private DriverDashboardState state;
    private String focusedOffer = "";
    private View actionCard;
    private android.view.ViewGroup actionHome;
    private android.view.ViewGroup.LayoutParams actionParams;
    private String requestedId = "", requestedToken = "";

    DashboardMapPanel(DriverDashboardActivity host, FrameLayout page, Bundle saved) {
        this.host = host;
        this.page = page;
        queueScope=new DriverUiScope(host);
        mapView = new MapView(host);
        mapView.onCreate(saved == null ? null : saved.getBundle("dashboard_map"));
        page.addView(mapView, 0, new FrameLayout.LayoutParams(-1, -1));
        controls = new FrameLayout(host);
        page.addView(controls, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout top = host.card();
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(13), 0, dp(3), 0);
        top.setElevation(dp(6));
        statusBar = new DriverMapStatusBar(host, top);
        android.widget.ImageButton menu = DriverDashboardControls.icon(host, R.drawable.ic_dashboard_more, "Menu dashboard driver");
        menu.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        menu.setElevation(0f);
        menu.setOnClickListener(v -> showDetails());
        top.addView(menu, new LinearLayout.LayoutParams(dp(38), dp(44)));
        FrameLayout.LayoutParams topParams = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        topParams.setMargins(dp(12), dp(10), dp(12), 0);
        controls.addView(top, topParams);
        FrameLayout.LayoutParams fcmParams=new FrameLayout.LayoutParams(dp(44),dp(44),Gravity.TOP|Gravity.START);
        fcmParams.setMarginStart(dp(76));
        fcmParams.topMargin=dp(66);
        controls.addView(FcmReadinessBanner.create(host),fcmParams);

        android.widget.ImageButton queue = DriverDashboardControls.icon(host, R.drawable.ic_driver_order_queue, "Buka antrean order");
        queue.setOnClickListener(v->host.startActivity(new Intent(host, DriverFloatingOrdersActivity.class)));
        FrameLayout.LayoutParams queueParams=new FrameLayout.LayoutParams(dp(46),dp(46),Gravity.TOP|Gravity.START);
        queueParams.setMarginStart(dp(12));
        queueParams.topMargin=dp(66);
        controls.addView(queue,queueParams);

        queueBadge=host.text("",11,"#FFFFFF",true);
        queueBadge.setTextColor(0xffffffff);
        queueBadge.setGravity(Gravity.CENTER);
        queueBadge.setElevation(dp(7));
        queueBadge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        queueBadge.setBackground(DriverNavigationUi.roundRect(0xff176cdb,dp(10)));
        queueBadge.setVisibility(View.GONE);
        FrameLayout.LayoutParams badgeParams=new FrameLayout.LayoutParams(dp(23),dp(20),Gravity.TOP|Gravity.START);
        badgeParams.setMarginStart(dp(45));
        badgeParams.topMargin=dp(62);
        controls.addView(queueBadge,badgeParams);
        popup = new LinearLayout(host);
        popup.setOrientation(LinearLayout.VERTICAL);
        popup.setVisibility(View.GONE);
        popup.setElevation(dp(6));
        popup.setBackground(host.round("#FFFFFF", dp(22)));
        popup.setPadding(dp(9), 0, dp(9), dp(5));
        tabs = new LinearLayout(host);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        offersTab = tab("Tawaran", this::nextOffer);
        activeTab = tab("Order aktif", () -> selectOffer(ACTIVE, false));
        tabs.addView(offersTab, new LinearLayout.LayoutParams(0, dp(44), 1));
        tabs.addView(activeTab, new LinearLayout.LayoutParams(0, dp(44), 1));
        popup.addView(tabs, new LinearLayout.LayoutParams(-1, -2));
        offers = new ScrollView(host);
        offers.setFillViewport(false);
        offers.setVerticalScrollBarEnabled(false);
        offers.addView(host.orderSections, new ScrollView.LayoutParams(-1, -2));
        popup.addView(offers, new LinearLayout.LayoutParams(-1, -2));
        simpelRequests = new DashboardSimpelRequests(host, queueScope, () -> syncPins(false));
        popup.addView(simpelRequests.view(), new LinearLayout.LayoutParams(-1, -2));
        acceptDock = new FrameLayout(host);
        acceptDock.setVisibility(View.GONE);
        popup.addView(acceptDock, new LinearLayout.LayoutParams(-1, -2));
        FrameLayout.LayoutParams offerParams = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        offerParams.setMargins(dp(10), 0, dp(10), dp(10));
        offerParams.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        controls.addView(popup, offerParams);
        page.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int width = Math.min(dp(560), Math.max(0,r-l-dp(20)));
            if (width > 0 && offerParams.width != width) {
                offerParams.width = width;
                popup.setLayoutParams(offerParams);
            }
        });

        android.widget.ImageButton locate = DriverDashboardControls.icon(host, R.drawable.ic_dashboard_recenter, "Pusatkan ke lokasi saya");
        locate.setOnClickListener(v -> centerDriver(true));
        FrameLayout.LayoutParams locateParams = new FrameLayout.LayoutParams(dp(46), dp(46), Gravity.BOTTOM | Gravity.END);
        locateParams.rightMargin = dp(12);
        locateParams.bottomMargin = dp(25);
        controls.addView(locate, locateParams);
        popup.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int margin = (popup.getVisibility() == View.VISIBLE ? popup.getHeight() : 0) + dp(21);
            if (locateParams.bottomMargin != margin) {
                locateParams.bottomMargin = margin;
                locate.setLayoutParams(locateParams);
            }
            updateMapPadding();
        });
        page.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> limitPopup());
        mapView.getMapAsync(this::ready);
    }

    private void ready(GoogleMap value) {
            DriverGoogleMapStyle.apply(host, value);
        if (destroyed || host.isFinishing()) return;
        map = value;
        TransivaMapLayers.install(controls, value);
        TransivaMapLayers.installGlobalChat(controls, host, false);
        TransivaMapLayers.useDashboardStyle(controls, dp(66));
        map.getUiSettings().setMapToolbarEnabled(false);
        map.getUiSettings().setMyLocationButtonEnabled(false);
        map.setOnMarkerClickListener(marker -> {
            Object tag = marker.getTag();
            if (!(tag instanceof String) || !pins.containsKey(tag)) return false;
            DriverOrder assigned = assignedPickups.get(tag);
            if (assigned != null) host.openTrip(assigned);
            else selectOffer((String) tag, false);
            return true;
        });
        enableLocation();
        updateMapPadding();
        if (focusedOffer.isEmpty()) centerDriver(false);
        syncPins(true);
    }

    void present(DriverDashboardState snapshot) {
        state = snapshot;
        updateQueueBadge();
        simpelRequests.setOnline(snapshot.online);
        statusBar.present(snapshot.online, snapshot.balance);
        boolean visible = host.orderSections.getVisibility() == View.VISIBLE || !simpelRequests.keys().isEmpty();
        boolean wasVisible = popup.getVisibility() == View.VISIBLE;
        popup.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (visible && !wasVisible && !DevicePerformanceProfile.get(host).reduceMapMotion) {
            popup.setAlpha(0f);
            popup.setTranslationY(dp(12));
            popup.animate().alpha(1f).translationY(0).setDuration(220).start();
        } else if (!visible) {
            popup.animate().cancel();
            popup.setAlpha(1f);
            popup.setTranslationY(0f);
        }
        restoreAction();
        syncPins(false);
        limitPopup();
    }

    void requestedOffer(Intent intent) {
        if (intent == null) return;
        if (intent.hasExtra(DashboardOfferForeground.SIMPEL_REQUEST)) {
            simpelRequests.focus(intent);
            return;
        }
        requestedId = textExtra(intent, "order_db_id");
        if (requestedId.isEmpty()) requestedId = textExtra(intent, "order_id");
        requestedToken = textExtra(intent, "dashboard_offer_token");
        requestedAssignment = textExtra(intent, "simpel_assigned_id");
    }

    private static String textExtra(Intent intent, String key) {
        String value = intent.getStringExtra(key);
        return value == null ? "" : value;
    }

    private void syncPins(boolean mapJustReady) {
        if (state == null) return;
        updateQueueBadge();
        Map<String, DriverOrder> live = new LinkedHashMap<>();
        String preferred = "";
        boolean onTrip = state.activeOrders != null && !state.activeOrders.isEmpty();
        if (state.online && !onTrip && state.offers != null) for (DriverOrder order : state.offers) {
            if (order.raw == null || order.raw.optBoolean("queued")
                    || (state.activeOrders != null && state.activeOrders.size() >= ("pickup_orders".equals(order.source) ? 1 : 2))) continue;
            String key = host.offerCountdownController.key(order);
            if (host.offerCountdownController.remainingMillis(key) <= 0) continue;
            live.put(key, order);
            if (!requestedId.isEmpty()
                    && (requestedId.equals(order.id) || requestedId.equals(order.raw.optString("id")))
                    && (requestedToken.isEmpty() || requestedToken.equals(order.raw.optString("offer_action_token")))) {
                preferred = key;
            }
        }
        if (!preferred.isEmpty()) { requestedId = ""; requestedToken = ""; }
        java.util.List<String> nextKeys = new java.util.ArrayList<>(live.keySet());
        if (state.online && !onTrip) {
            String contactFocus = simpelRequests.preferredKey();
            if (preferred.isEmpty()) preferred = contactFocus;
            nextKeys.addAll(simpelRequests.keys());
        }
        boolean newOffer = !liveKeys.containsAll(nextKeys);
        if (preferred.isEmpty() && simpelRequests.contains(focusedOffer)) {
            for (String orderKey : live.keySet()) {
                if (!liveKeys.contains(orderKey)) {
                    preferred = orderKey;
                    break;
                }
            }
        }
        liveKeys = nextKeys;
        boolean activeShown = ACTIVE.equals(focusedOffer) && host.activeBox.getChildCount() > 0 && !newOffer;
        String next = !preferred.isEmpty() ? preferred : activeShown || liveKeys.contains(focusedOffer) ? focusedOffer
                : liveKeys.isEmpty() ? "" : liveKeys.get(0);
        boolean changed = !next.equals(focusedOffer);
        assignedPickups.clear();
        String assignment = "";
        if (state.activeOrders != null) for (DriverOrder order : state.activeOrders) {
            if (order.raw == null || order.raw.optInt("is_trans_simpel", 0) != 1
                    || !("driver_accepted".equals(order.status) || "taken".equals(order.status))) continue;
            String key = "active-pickup:" + order.source + ":" + order.id;
            assignedPickups.put(key, order);
            live.put(key, order);
            if (assignment.isEmpty() || requestedAssignment.equals(order.id)) assignment = key;
        }
        boolean focusAssignment = !assignment.isEmpty()
                && (next.isEmpty() || ACTIVE.equals(next) || !requestedAssignment.isEmpty())
                && (mapJustReady || changed || !assignment.equals(assignedFocus) || !requestedAssignment.isEmpty());
        if (focusAssignment) {
            next = ACTIVE;
            if (map != null) requestedAssignment = "";
        }
        assignedFocus = assignment;
        if (map != null) {
            Map<String, LatLng> points = new LinkedHashMap<>();
            for (Map.Entry<String, DriverOrder> entry : live.entrySet()) {
                LatLng point = pickup(entry.getValue().raw);
                if (point != null) points.put(entry.getKey(), point);
            }
            if (state.online) for (String key : simpelRequests.keys()) {
                org.json.JSONObject point = simpelRequests.point(key);
                if (point == null) continue;
                double lat = point.optDouble("lat", Double.NaN);
                double lng = point.optDouble("lng", Double.NaN);
                if (NavigationTargetPolicy.valid(lat, lng)) points.put(key, new LatLng(lat, lng));
            }
            pins.entrySet().removeIf(entry -> {
                if (points.containsKey(entry.getKey())) return false;
                entry.getValue().remove();
                return true;
            });
            for (Map.Entry<String, LatLng> entry : points.entrySet()) {
                LatLng point = entry.getValue();
                Pin pin = pins.get(entry.getKey());
                if (pin == null) {
                    Pin created = new Pin(point, entry.getKey());
                    if (created.marker != null) pins.put(entry.getKey(), created);
                    else created.remove();
                } else pin.move(point);
            }
        }
        selectOffer(next, changed || mapJustReady || !preferred.isEmpty() || focusAssignment);
        updatePulse();
    }

    private void updateQueueBadge() {
        int count = state != null && state.online
                ? DriverBubbleOrders.count(host) + simpelRequests.keys().size() : 0;
        queueBadge.setText(count > 99 ? "99+" : String.valueOf(count));
        queueBadge.setContentDescription(count + " tawaran aktif");
        queueBadge.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
    }

    private void syncActivePreview(boolean show) {
        if (!show || state.activeOrders == null || state.activeOrders.isEmpty()) {
            clearActivePreview();
            return;
        }
        DriverOrder selection=state.activeOrders.get(0);
        for (DriverOrder order : state.activeOrders) {
            if (order.id.equals(host.session.get("current_order_id"))
                    && order.source.equals(host.session.get("current_order_source"))) selection=order;
        }
        previewActiveOrder(selection,false);
    }

    void previewActiveOrder(DriverOrder order, boolean focus) {
        if (map==null || order.raw==null) return;
        NavigationTargetPolicy.Target target = "arrived_pickup".equals(DriverOrderStateMachine.normalize(order.status))
                ? NavigationTargetPolicy.resolveTripPoint(order.raw,"pickup")
                : NavigationTargetPolicy.resolve(order.raw,"auto",Double.NaN,Double.NaN);
        if (!target.valid()) { clearActivePreview(); return; }
        LatLng endpoint=new LatLng(target.lat,target.lng);
        org.json.JSONObject location=host.session.getLastLocationJson();
        double lat=location.optDouble("latitude",Double.NaN),lng=location.optDouble("longitude",Double.NaN);
        boolean gps=NavigationTargetPolicy.valid(lat,lng);
        String key=target.key(order.raw)+(gps?"|gps":"");
        if (focus) {
            if (gps && NavigationGeometry.meters(lat,lng,target.lat,target.lng)>120
                    && NavigationGeometry.meters(lat,lng,target.lat,target.lng)<25000) {
                com.google.android.gms.maps.model.LatLngBounds bounds=new com.google.android.gms.maps.model.LatLngBounds.Builder()
                        .include(new LatLng(lat,lng)).include(endpoint).build();
                try { map.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds,dp(32))); }
                catch (IllegalStateException smallMap) { map.animateCamera(CameraUpdateFactory.newLatLngZoom(endpoint,15.5f)); }
            } else map.animateCamera(CameraUpdateFactory.newLatLngZoom(endpoint,15.5f));
        }
        if (key.equals(activePreviewKey)) return;
        clearActivePreview();
        activePreviewKey=key;
        activeTarget=map.addMarker(new MarkerOptions().position(endpoint).icon(BitmapDescriptorFactory.defaultMarker(
                "pickup".equals(target.mode)?BitmapDescriptorFactory.HUE_GREEN:BitmapDescriptorFactory.HUE_ORANGE)));
        if (!gps || NavigationGeometry.meters(lat,lng,target.lat,target.lng)<15) return;
        queueScope.execute(()->{
            try {
                StableRouteEngine.Result route=StableRouteEngine.fetchOverview(queueScope.owner,lat,lng,target.lat,target.lng,previewProfile(order));
                java.util.List<LatLng> points=new java.util.ArrayList<>();
                for (int i=0;i<route.latLngPoints.length();i++) {
                    org.json.JSONArray point=route.latLngPoints.optJSONArray(i);
                    if (point!=null) points.add(new LatLng(point.optDouble(0),point.optDouble(1)));
                }
                queueScope.post(()->{
                    if (map!=null && key.equals(activePreviewKey) && points.size()>1) {
                        if(activeRoute!=null) activeRoute.remove();
                        activeRoute=map.addPolyline(new com.google.android.gms.maps.model.PolylineOptions()
                                .addAll(points).color(0xff1689ff).width(dp(5)));
                    }
                });
            } catch (Exception ignored) { }
        });
    }

    // Match the server order profile resolver, without changing order state.
    private static String previewProfile(DriverOrder order) {
        if ("pickup_orders".equals(order.source)) return "motor";
        String type=order.raw.optString("order_type","").trim().toLowerCase(java.util.Locale.ROOT);
        String vehicle=order.raw.optString("driver_type","").trim().toLowerCase(java.util.Locale.ROOT);
        switch(type) {
            case "transcar": case "car": case "mobil": return "car";
            case "transride": case "transbike": case "ride": case "bike": case "motor":
            case "transshop": case "transtitip": case "shop": case "titip": case "transsend": case "pickup":
                return ("car".equals(vehicle)||"mobil".equals(vehicle))?"car":"motor";
            default: return "legacy";
        }
    }

    private void clearActivePreview() {
        activePreviewKey="";
        if(activeTarget!=null) { activeTarget.remove(); activeTarget=null; }
        if(activeRoute!=null) { activeRoute.remove(); activeRoute=null; }
    }

    private LatLng pickup(org.json.JSONObject raw) {
        double lat = NavigationTargetPolicy.coord(raw, "pickup_lat", "user_lat");
        double lng = NavigationTargetPolicy.coord(raw, "pickup_lng", "user_lng");
        if (!NavigationTargetPolicy.valid(lat, lng)) {
            lat = raw.optDouble("sender_lat", Double.NaN);
            lng = raw.optDouble("sender_lng", Double.NaN);
        }
        return NavigationTargetPolicy.valid(lat, lng) ? new LatLng(lat, lng) : null;
    }

    private TextView tab(String label, Runnable action) {
        TextView tab = host.text(label, 12, "#0B3A78", true);
        tab.setGravity(Gravity.CENTER);
        tab.setOnClickListener(v -> action.run());
        return tab;
    }

    private void nextOffer() {
        if (liveKeys.isEmpty()) return;
        int next = (liveKeys.indexOf(focusedOffer) + 1) % liveKeys.size();
        selectOffer(liveKeys.get(next), true);
    }

    private void selectOffer(String key, boolean moveCamera) {
        boolean changed = !key.equals(focusedOffer);
        if (changed) restoreAction();
        focusedOffer = key;
        boolean requestVisible = simpelRequests.contains(key);
        simpelRequests.show(requestVisible ? key : "");
        offers.setVisibility(requestVisible ? View.GONE : View.VISIBLE);
        View selectedAction = null;
        for (int i = 0; i < host.offerBox.getChildCount(); i++) {
            View card = host.offerBox.getChildAt(i);
            boolean selected = key.equals(card.getTag());
            card.setVisibility(selected ? View.VISIBLE : View.GONE);
            if (selected && card != actionCard) {
                selectedAction = card.findViewWithTag(ACCEPT_ACTION);
                if (selectedAction != null) actionCard = card;
            }
        }
        boolean activeShown = key.isEmpty() || ACTIVE.equals(key);
        boolean hasActive = host.activeBox.getChildCount() > 0;
        if (requestVisible) acceptDock.removeAllViews();
        host.activeBox.setVisibility(activeShown ? View.VISIBLE : View.GONE);
        syncActivePreview(activeShown);
        tabs.setVisibility(!liveKeys.isEmpty() && (hasActive || liveKeys.size() > 1) ? View.VISIBLE : View.GONE);
        activeTab.setVisibility(hasActive ? View.VISIBLE : View.GONE);
        int offerIndex = liveKeys.indexOf(key);
        offersTab.setText(liveKeys.size() > 1 && offerIndex >= 0
                ? "Tawaran " + (offerIndex + 1) + "/" + liveKeys.size() + " ›"
                : "Tawaran (" + liveKeys.size() + ")");
        offersTab.setBackground(host.round(!activeShown ? "#F2F7FF" : "#FFFFFF", dp(16)));
        activeTab.setBackground(host.round(activeShown ? "#F2F7FF" : "#FFFFFF", dp(16)));
        if (host.priorityOrderTitle != null && host.priorityOrderTitle.getParent() instanceof View) {
            ((View) host.priorityOrderTitle.getParent()).setVisibility(activeShown ? View.VISIBLE : View.GONE);
        }
        if (selectedAction != null) {
            actionHome = (android.view.ViewGroup) selectedAction.getParent();
            actionParams = selectedAction.getLayoutParams();
            actionHome.removeView(selectedAction);
            acceptDock.removeAllViews();
            acceptDock.addView(selectedAction, new FrameLayout.LayoutParams(-1, dp(48)));
        } else if (changed || key.isEmpty() || host.offerBox.getChildCount() == 0) acceptDock.removeAllViews();
        acceptDock.setVisibility(acceptDock.getChildCount() == 0 ? View.GONE : View.VISIBLE);
        popup.setVisibility(key.isEmpty() && host.activeBox.getChildCount() == 0 ? View.GONE : View.VISIBLE);
        if (changed) offers.scrollTo(0, 0);
        limitPopup();
        Pin pin = pins.get(ACTIVE.equals(key) ? assignedFocus : key);
        if (moveCamera && pin != null) {
            centered = true;
            popup.post(() -> {
                if (map == null || !key.equals(focusedOffer)) return;
                updateMapPadding();
                map.animateCamera(CameraUpdateFactory.newLatLngZoom(pin.marker.getPosition(), 15.6f));
            });
        }
    }

    private void restoreAction() {
        if (acceptDock.getChildCount() > 0) {
            View action = acceptDock.getChildAt(0);
            acceptDock.removeView(action);
            if (actionHome != null && actionCard != null && actionCard.getParent() == host.offerBox) {
                actionHome.addView(action, actionParams);
            }
        }
        actionHome = null;
        actionCard = null;
        actionParams = null;
    }

    void expire() {
        simpelRequests.tick();
        updateQueueBadge();
        if (liveKeys.stream().anyMatch(key -> !simpelRequests.contains(key)
                && host.offerCountdownController.remainingMillis(key) <= 0)) syncPins(false);
    }

    private void limitPopup() {
        int available = page.getHeight();
        if (available <= 0) return;
        if (offers.getVisibility() == View.GONE) {
            updateMapPadding();
            return;
        }
        int cap = Math.max(dp(72), Math.round(available * (ACTIVE.equals(focusedOffer) ? .43f : .54f)) - (acceptDock.getVisibility() == View.VISIBLE ? dp(51) : 0)
                - (tabs.getVisibility() == View.VISIBLE ? dp(44) : 0));
        offers.measure(View.MeasureSpec.makeMeasureSpec(Math.min(dp(560), Math.max(0, page.getWidth() - dp(20))), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(cap, View.MeasureSpec.AT_MOST));
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) offers.getLayoutParams();
        int height = popup.getVisibility() == View.VISIBLE ? Math.min(cap, offers.getMeasuredHeight()) : 0;
        if (lp.height != height) { lp.height = height; offers.setLayoutParams(lp); }
        updateMapPadding();
    }

    private void updateMapPadding() {
        if (map == null) return;
        int bottom = popup.getVisibility() == View.VISIBLE ? popup.getHeight() + dp(21) : dp(20);
        if (bottom == appliedPadding) return;
        appliedPadding = bottom;
        map.setPadding(dp(6), dp(62), dp(6), bottom);
    }

    private boolean hasLocation() {
        return ContextCompat.checkSelfPermission(host, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(host, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    @android.annotation.SuppressLint("MissingPermission")
    private void enableLocation() {
        if (map != null && hasLocation()) try { map.setMyLocationEnabled(true); } catch (SecurityException ignored) {}
    }

    @android.annotation.SuppressLint("MissingPermission")
    private void centerDriver(boolean requested) {
        if (map == null || (!requested && centered)) return;
        org.json.JSONObject cached = host.session.getLastLocationJson();
        double lat = cached.optDouble("latitude", Double.NaN), lng = cached.optDouble("longitude", Double.NaN);
        if (NavigationTargetPolicy.valid(lat, lng)) {
            setCenter(new LatLng(lat, lng), requested);
        } else if (!centered) map.moveCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(-2.2, 120.3), 5.5f));
        if (!hasLocation()) {
            if (requested) host.ensureLocationReady();
            return;
        }
        try {
            if (locateRequest != null) locateRequest.cancel();
            locateRequest = new com.google.android.gms.tasks.CancellationTokenSource();
            com.google.android.gms.location.CurrentLocationRequest query =
                    new com.google.android.gms.location.CurrentLocationRequest.Builder()
                            .setPriority(com.google.android.gms.location.Priority.PRIORITY_BALANCED_POWER_ACCURACY)
                            .setMaxUpdateAgeMillis(30_000L).setDurationMillis(6000L).build();
            com.google.android.gms.location.LocationServices.getFusedLocationProviderClient(host)
                    .getCurrentLocation(query, locateRequest.getToken()).addOnSuccessListener(host, location -> {
                        if (location == null || map == null || destroyed || !resumed
                                || (!requested && pins.containsKey(focusedOffer))) return;
                        setCenter(new LatLng(location.getLatitude(), location.getLongitude()), requested);
                    });
        } catch (SecurityException ignored) {}
    }

    private void setCenter(LatLng point, boolean animate) {
        centered = true;
        if (animate) map.animateCamera(CameraUpdateFactory.newLatLngZoom(point, 15.5f));
        else map.moveCamera(CameraUpdateFactory.newLatLngZoom(point, 15.5f));
    }

    private void showDetails() {
        host.startActivity(new Intent(host, DriverMenuActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    void updateStatusEnabled() { statusBar.updateEnabled(); }

    void start() { mapView.onStart(); }
    void resume() {
        mapView.onResume();
        resumed = true;
        statusBar.setResumed(true);
        queuePrefs = DriverBubbleOrders.prefs(host);
        if (queuePrefs != null) queuePrefs.registerOnSharedPreferenceChangeListener(queueListener);
        updateQueueBadge();
        simpelRequests.resume();
        enableLocation();
        centerDriver(false);
        updatePulse();
    }
    void pause() {
        resumed = false;
        statusBar.setResumed(false);
        if (queuePrefs != null) queuePrefs.unregisterOnSharedPreferenceChangeListener(queueListener);
        queuePrefs = null;
        simpelRequests.pause();
        if (locateRequest != null) locateRequest.cancel();
        updatePulse();
        mapView.onPause();
    }
    void stop() { mapView.onStop(); }
    void lowMemory() { mapView.onLowMemory(); }
    void save(Bundle out) { Bundle mapState = new Bundle(); mapView.onSaveInstanceState(mapState); out.putBundle("dashboard_map", mapState); }
    void destroy() {
        statusBar.setResumed(false);
        if (queuePrefs != null) queuePrefs.unregisterOnSharedPreferenceChangeListener(queueListener);
        queuePrefs = null;
        simpelRequests.pause();
        queueScope.close();
        clearActivePreview();
        destroyed = true;
        if (pulse != null) pulse.cancel();
        pins.clear();
        map = null;
        mapView.onDestroy();
    }

    private void updatePulse() {
        if (!resumed || pins.isEmpty()) {
            if (pulse != null) { pulse.cancel(); pulse = null; }
            return;
        }
        if (pulse != null) return;
        boolean lowerRate = DevicePerformanceProfile.get(host).reduceMapMotion;
        for (Pin pin : pins.values()) pin.frame(0f);
        pulse = ValueAnimator.ofFloat(0f, 1f);
        pulse.setDuration(2400L);
        pulse.setRepeatCount(ValueAnimator.INFINITE);
        pulse.setInterpolator(new LinearInterpolator());
        pulse.addUpdateListener(animation -> {
            long now = android.os.SystemClock.elapsedRealtime();
            if (now - lastPulseAt < (lowerRate ? 66 : 32)) return;
            lastPulseAt = now;
            float time = (float) animation.getAnimatedValue();
            for (Pin pin : pins.values()) pin.frame(time);
        });
        pulse.start();
    }

    private final class Pin {
        final Marker marker;
        final Circle core;
        final Circle[] rings;
        Pin(LatLng point, String key) {
            core = map.addCircle(new CircleOptions().center(point).radius(28)
                    .fillColor(0x32F27547).strokeColor(0xB3E95635).strokeWidth(dp(2)).zIndex(3));
            rings = new Circle[]{wave(point), wave(point), wave(point)};
            frame(0f);
            boolean assigned = assignedPickups.containsKey(key);
            marker = map.addMarker(new MarkerOptions().position(point)
                    .title(assigned ? "Jemput pesanan Trans Simpel"
                            : simpelRequests.contains(key) ? "Jemput · Permintaan Trans Simpel" : "Titik jemput")
                    .icon(BitmapDescriptorFactory.defaultMarker(assigned
                            ? BitmapDescriptorFactory.HUE_AZURE : BitmapDescriptorFactory.HUE_ORANGE)).zIndex(6));
            if (marker != null) marker.setTag(key);
        }
        void move(LatLng point) {
            if (marker.getPosition().equals(point)) return;
            marker.setPosition(point);
            core.setCenter(point);
            for (Circle ring : rings) ring.setCenter(point);
        }
        void frame(float time) {
            for (int i = 0; i < rings.length; i++) waveFrame(rings[i], (time + i / (float) rings.length) % 1f);
        }
        void remove() {
            if (marker != null) marker.remove();
            core.remove();
            for (Circle ring : rings) ring.remove();
        }
    }

    private Circle wave(LatLng point) {
        return map.addCircle(new CircleOptions().center(point).radius(30)
                .fillColor(Color.TRANSPARENT).strokeWidth(dp(2)).zIndex(2));
    }

    private void waveFrame(Circle circle, float time) {
        circle.setRadius(20 + 165 * time);
        float opacity = (1f - time) * (1f - time);
        circle.setStrokeColor(WAVE_COLOR | ((int) (205 * opacity) << 24));
        circle.setFillColor(WAVE_COLOR | ((int) (13 * opacity) << 24));
    }

    private int dp(int value) { return host.dp(value); }
}
