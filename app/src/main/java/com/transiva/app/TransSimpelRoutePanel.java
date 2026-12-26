package com.transiva.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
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


/** Shared route state is owned by the server. Only the customer can submit the order. */
final class TransSimpelRoutePanel {
    static final int PICKUP = 681;
    static final int DELIVERY = 682;
    static final int STOP = 683;
    final Activity activity;
    final TransSimpelRouteWidgets widgets;
    private final TransSimpelRoutePresentation presentation = new TransSimpelRoutePresentation(this);
    private final String id, linkedOrder, linkedSource;
    final LinearLayout panel;
    final SmartWaitingSwitch waitingSwitch;
    final SmartWaitingTextView waitingText;
    private final Button routeGrip;
    private final LinearLayout routeTools;
    final java.util.Map<String, LinearLayout> pointActions = new java.util.HashMap<>();
    boolean expanded = true;
    private int availablePanelHeight;
    private View resizeParent;
    private View.OnLayoutChangeListener resizeListener;
    final boolean dark;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::refresh;
    private final LinearLayout view;
    private final android.widget.ScrollView routeScroll;
    final LinearLayout tripFooter;
    final Button tripAction, cancelFood;
    boolean cancellingFood;
    final TripLocationController tripLocation;
    private android.location.Location lastFix;
    final Button clearStop;
    final Button addStop;
    final LinearLayout activeStops;
    final Button quoteRetry;
    final Button briefButton;
    final TransSimpelOrderCard purchaseHint;
    JSONObject tivaBrief;
    final TextView pickupAddress;
    final TextView stopAddress;
    final TextView deliveryAddress;
    final TextView summary;
    private final DriverUiScope network;
    private final SessionManager session;
    private JSONObject route;
    private JSONObject previous;
    private int pickerRevision = -1;
    int quotedRevision = -1;
    boolean active;
    boolean busy;
    private boolean readingRoute;

    final TextView routeTitle;
    final Button mapToggle;
    boolean mapExpanded=true;
    final TransSimpelRouteMap routeMap;

    private final DriverTripQueueBadge queueBadge;

    TransSimpelRoutePanel(Activity activity, String id, String linkedOrder, String linkedSource) {
        this.activity = activity;
        widgets = new TransSimpelRouteWidgets(activity);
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
        this.linkedSource=linkedSource!=null && linkedSource.toLowerCase(java.util.Locale.ROOT).contains("pickup")?"pickup_orders":"orders";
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
        shell.setPadding(dp(2),0,dp(2),dp(2));
        shell.setBackground(widgets.surface(DriverThemeTokens.surface(activity),DriverThemeTokens.border(activity)));
        panel.addView(shell,new LinearLayout.LayoutParams(-1,-2));
        routeScroll=new android.widget.ScrollView(activity) {
            @Override protected void onMeasure(int widthSpec,int heightSpec) {
                int available=availablePanelHeight>0?availablePanelHeight
                        : dp(activity.getResources().getConfiguration().screenHeightDp);
                int cap=Math.max(dp(48),Math.round(available*.55f));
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
        routeGrip=widgets.button("Tutup detail  ⌃",() -> setExpanded(!expanded));
        widgets.styleDetailToggle(routeGrip,true);
        heading.addView(routeGrip,new LinearLayout.LayoutParams(-2,-2));
        LinearLayout.LayoutParams titleSize=new LinearLayout.LayoutParams(0,-2,1);
        titleSize.setMarginStart(dp(8));
        titleSize.setMarginEnd(dp(6));
        heading.addView(title,titleSize);

        queueBadge=new DriverTripQueueBadge(activity);
        heading.addView(DriverOrderCardActions.queue(activity,queueBadge,true,true),
                new LinearLayout.LayoutParams(dp(48),dp(48)));
        widgets.installExpandGesture(routeGrip, this::setExpanded, () -> expanded);
        widgets.installExpandGesture(title, this::setExpanded, () -> expanded);
        routeTools = new LinearLayout(activity);
        routeTools.setGravity(Gravity.CENTER_VERTICAL);
        widgets.flatDividers(routeTools,11);
        clearStop = widgets.button("Hapus", this::removeStop);
        widgets.styleSecondary(clearStop,true);
        briefButton=widgets.button("Tiva AI  ›",()->TivaSimpelBrief.show(activity,tivaBrief,route));
        briefButton.setContentDescription("Buka ringkasan pesanan");
        briefButton.setVisibility(View.GONE);
        routeTools.addView(briefButton,new LinearLayout.LayoutParams(0,-2,1));
        mapToggle=widgets.button("Sembunyikan peta",()->{
            mapExpanded=!mapExpanded;
            if(route!=null)render(route);
            if(mapExpanded)refresh();
        });
        mapToggle.setVisibility(View.GONE);
        routeTools.addView(mapToggle,new LinearLayout.LayoutParams(0,-2,1));
        routeMap = new TransSimpelRouteMap(activity, view, routeScroll, widgets);
        for (Button tool : new Button[]{briefButton,mapToggle}) {
            widgets.styleToolbar(tool);
            tool.setMaxLines(2);
        }
        tripAction=widgets.button("Perbarui status",this::advanceTrip);
        widgets.styleProgress(tripAction);
        tripAction.setMaxWidth(dp(175));
        tripAction.setVisibility(View.GONE);
        shell.addView(heading,new LinearLayout.LayoutParams(-1,-2));
        view.addView(routeTools,0,new LinearLayout.LayoutParams(-1,-2));
        shell.addView(routeScroll,new LinearLayout.LayoutParams(-1,-2));

        pickupAddress = widgets.addressLine("Jemput","pickup",view,pointActions,
                () -> route != null && canEditPoint(PICKUP), () -> openPicker(PICKUP),
                () -> navigate("pickup"), () -> route == null ? "Belum diatur" : address("pickup"));
        stopAddress = widgets.addressLine("Singgah","stop",view,pointActions,
                () -> route != null && canEditPoint(STOP), () -> openPicker(STOP),
                () -> navigate("stop"), () -> route == null ? "Belum diatur" : address("stop"));
        activeStops = new LinearLayout(activity);
        activeStops.setOrientation(LinearLayout.VERTICAL);
        view.addView(activeStops, new LinearLayout.LayoutParams(-1,-2));
        deliveryAddress = widgets.addressLine("Antar","delivery",view,pointActions,
                () -> route != null && canEditPoint(DELIVERY), () -> openPicker(DELIVERY),
                () -> navigate("delivery"), () -> route == null ? "Belum diatur" : address("delivery"));
        addStop = widgets.button("+ Tambah persinggahan", () -> openPicker(STOP));
        widgets.styleSecondary(addStop,false);
        view.addView(addStop, new LinearLayout.LayoutParams(-2,-2));
        tripFooter=new LinearLayout(activity);
        tripFooter.setGravity(Gravity.CENTER_VERTICAL);
        tripFooter.setPadding(dp(10),0,dp(5),0);
        tripFooter.setBackground(widgets.surface(DriverThemeTokens.surface(activity),DriverThemeTokens.border(activity)));
        tripFooter.setVisibility(View.GONE);
        LinearLayout.LayoutParams footerSize=new LinearLayout.LayoutParams(-1,-2);
        footerSize.topMargin=dp(3);
        panel.addView(tripFooter,footerSize);
        summary=new TextView(activity);
        summary.setTextColor(DriverThemeTokens.textPrimary(activity));
        summary.setTextSize(12);
        summary.setPadding(0,dp(3),dp(5),dp(3));
        tripFooter.addView(summary,new LinearLayout.LayoutParams(0,-2,1));
        tripFooter.addView(tripAction,new LinearLayout.LayoutParams(-2,-2));
        widgets.adaptFooter(tripFooter,summary,tripAction);
        summary.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        purchaseHint=new TransSimpelOrderCard(activity,widgets);
        purchaseHint.setVisibility(View.GONE);
        LinearLayout.LayoutParams orderCardSize=new LinearLayout.LayoutParams(-1,-2);
        orderCardSize.topMargin=dp(2);
        view.addView(purchaseHint,orderCardSize);
        view.addView(clearStop,new LinearLayout.LayoutParams(-2,dp(44)));
        quoteRetry = widgets.button("Hitung Ulang Ongkir", () -> {
            quotedRevision = -1;
            calculateIfReady();
        });
        widgets.styleSecondary(quoteRetry,false);
        view.addView(quoteRetry,new LinearLayout.LayoutParams(-2,-2));
        waitingText=new SmartWaitingTextView(activity);

        waitingSwitch=new SmartWaitingSwitch(activity,()->TripArrivalLocation.verified(lastFix));
        waitingSwitch.setOnClickListener(v->requestWaiting());
        view.addView(waitingText.tripDetailRow(waitingSwitch),new LinearLayout.LayoutParams(-1,-2));
        cancelFood=widgets.button("Lepaskan pesanan makanan",this::releaseFoodOrder);
        widgets.styleSecondary(cancelFood,true);
        cancelFood.setVisibility(View.GONE);
        view.addView(cancelFood,new LinearLayout.LayoutParams(-2,-2));
        waitingText.useProgressColors();
    }

    private void setExpanded(boolean value) {
        if (expanded==value) return;
        expanded = value;
        routeScroll.setVisibility(value ? View.VISIBLE : View.GONE);
        widgets.styleDetailToggle(routeGrip,value);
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
        resizeParent=parent;
        resizeListener=(v,l,t,r,b,ol,ot,or,ob)->{
            if (availablePanelHeight!=b-t) {
                availablePanelHeight=b-t;
                routeMap.resize(availablePanelHeight);
                routeScroll.requestLayout();
            }
        };
        parent.addOnLayoutChangeListener(resizeListener);
    }

    void resume() {
        active=true;
        queueBadge.resume();
        routeMap.resume();
        if (route!=null) render(route); else widgets.loadingRoute(panel,routeTitle,routeScroll,routeGrip);
        refresh();
    }

    void pause() {
        queueBadge.pause();
        tripLocation.stop();
        lastFix=null;
        routeMap.pause();
        active=false;
        main.removeCallbacks(poll);
    }

    void close() { pause(); routeMap.removeMap(); network.close(); if (resizeParent!=null) resizeParent.removeOnLayoutChangeListener(resizeListener); }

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

    private int dp(int value) { return widgets.dp(value); }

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

    void navigate(String key) {
        if (route == null || !route.optBoolean("driver_has_order") || tripEnded()) return;
        JSONObject point = TransSimpelNextPoint.point(route,key);
        if (point == null) return;
        double lat = point.optDouble(key.startsWith("waypoint_")?"latitude":"lat");
        double lng = point.optDouble(key.startsWith("waypoint_")?"longitude":"lng");
        if (!NavigationTargetPolicy.valid(lat, lng)) return;
        try {
            JSONObject order=TransSimpelTripSnapshot.from(route,roomId());
            activity.startActivity(new Intent(activity, DriverNavigationActivity.class)
                    .putExtra("order_json", order.toString()).putExtra("target", key)
                    .putExtra("trip_point", key).putExtra("target_lat", lat).putExtra("target_lng", lng));
        } catch (org.json.JSONException | android.content.ActivityNotFoundException error) {
            if (!NavigationExternalController.open(activity, lat, lng, route.optString("driver_type")))
                notice("Navigasi belum dapat dibuka.");
        }
    }

    private String roomId() {
        String room=CallPeerIdentity.first(route==null?"":route.optString("chat_room_id"),activity.getIntent().getStringExtra("room_id"));
        return room!=null&&!room.isEmpty()?room:id.isEmpty()?"":"ROOM-"+id;
    }

    void recheck() { refresh(); }
    boolean matchesOrder(String orderId) { return route!=null && orderId!=null && !orderId.isEmpty() && orderId.equals(route.optString("order_id")); }
    private void refresh() {
        if (active && !busy) {
            try { send("get",new JSONObject().put("map_live",expanded && mapExpanded).put("map",route!=null && route.optJSONObject("pickup")!=null && route.optJSONObject("delivery")!=null && expanded && mapExpanded && routeMap.needsPath()).put("known_route_hash",route==null?"":route.optString("route_hash")).put("known_route_version",route==null?0:route.optLong("route_version"))); }
            catch (org.json.JSONException ignored) { }
        }
    }

    private void render(JSONObject update) {
        int revision=update.optInt("revision");
        if (route!=null && update.optString("state").equals(route.optString("state"))
                && revision<route.optInt("revision")) return;
        if (route!=null && !route.isNull("total") && update.isNull("total")) quotedRevision=-1;
        route=update; routeGrip.setEnabled(true); routeScroll.setVisibility(expanded?View.VISIBLE:View.GONE);
        if (active && activity instanceof DriverChatRoomActivity
                && !route.optBoolean("regular_trip") && route.optBoolean("driver_has_order")) {
            ((DriverChatRoomActivity)activity).onSimpelStatus(route.optString("order_status"));
        }
        presentation.render(route, revision);
    }

    String address(String key) {
        JSONObject point=route.optJSONObject(key);
        return point==null?"Belum diatur":point.optString("address").replace('\n',' ');
    }

    String kind() {
        return tivaBrief!=null?tivaBrief.optString("kind"):route==null?"":route.optString("service_kind",
                route.has("merchant_status")?"food":"");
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
    private int retriedQuoteRevision=-1;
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
            presentation.updateFooter();
        }
        if (!submit(() -> {
            try {
                JSONObject body=data==null?new JSONObject():data;
                body.put("action",action).put("contact_id",id);
                if ("get".equals(action) && id.isEmpty()) {
                    body.put("order_id",linkedOrder).put("source",linkedSource).put("trip_chat",true);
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
            panel.setVisibility(View.GONE);
            routeMap.removeMap();
            if (active) main.postDelayed(poll,id.isEmpty()?5000L:2500L);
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
        boolean firstRoute=route==null;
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
        if ("quote".equals(action) && failure!=null && active && route!=null && retriedQuoteRevision!=route.optInt("revision")) {
            retriedQuoteRevision=route.optInt("revision"); quotedRevision=-1; main.postDelayed(poll,1800L); return;
        }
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
                    || ("ordered".equals(route.optString("state")) && !tripEnded()))) main.postDelayed(poll,firstRoute && route!=null ? 250L : route!=null && "accepted".equals(route.optString("state")) ? 2500L : route!=null && route.optJSONObject("location_proposal")!=null ? 2000L : 5000L);
        }
    }

    private static boolean sameSelection(JSONObject left,JSONObject right) {
        return left==right || (left!=null && right!=null && left.toString().equals(right.toString()));
    }

    void notice(String message) {
        if (!activity.isFinishing()) Toast.makeText(activity,message,Toast.LENGTH_LONG).show();
    }

    boolean tripEnded() {
        String phase=DriverOrderStateMachine.normalize(route.optString("order_status"));
        return "finished".equals(phase)||"cancelled".equals(phase)||"canceled".equals(phase)
                ||"merchant_rejected".equals(phase)||"expired".equals(phase);
    }

    boolean canEditPoint(int which) {
        if ("accepted".equals(route.optString("state"))) {
            if (tivaBrief!=null && tivaBrief.optLong("authorized_total")>0) return false;
            return (which!=STOP || kind().isEmpty() || "ride".equals(kind()))
                    && (which==DELIVERY || !"food".equals(kind()));
        }
        return SimpelPointEditPolicy.allows(route, field(which));
    }

    private JSONObject nextStop() { return TransSimpelNextPoint.pendingStop(route); }

    String nextStep() {
        switch (DriverOrderStateMachine.normalize(route.optString("order_status"))) {
            case "taken": return "arrived_pickup";
            case "arrived_pickup": return "on_delivery";
            case "on_delivery": return nextStop()==null?"arrived_delivery":"arrive_waypoint";
            case "arrived_delivery": return route.optInt("customer_received")==1?"finished":"";
            default:return "";
        }
    }

    String stepLabel() { return TransSimpelRoutePresentation.stepLabel(nextStep()); }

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
        if (busy || cancellingFood || route==null || !route.optBoolean("driver_has_order") || !route.isNull("location_proposal")) return;
        String next=nextStep();
        if (next.isEmpty()) return;
        android.location.Location fix=TripArrivalLocation.verified(lastFix);
        if (fix==null && next.startsWith("arriv")) { notice("Tunggu GPS akurat di titik perjalanan."); return; }
        PremiumDialogs.builder(activity)
                .setMessage(stepLabel()+"?").setNegativeButton("Kembali",null)
                .setPositiveButton("Konfirmasi",(dialog,which)->{
                    if (busy || !next.equals(nextStep()) || !route.isNull("location_proposal")) return;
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

    String paymentLabel() {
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
