package com.transiva.app;

import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import androidx.core.content.ContextCompat;
import org.json.*;
import java.util.*;
import java.util.function.*;

/** Last-message map bubble shared across screens, with no disappearance timer. */
final class TripMapChatPreview {
    private final Activity activity;private final FrameLayout mapLayer;
    private final Supplier<JSONObject> order;private final Supplier<PointF> customerPin;
    private Supplier<PointF> merchantPin;private final IntSupplier visibleTop,visibleBottom;
    private IntSupplier rightInset = () -> 0;
    private final Runnable openCustomer;private Runnable openMerchant;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final LinearLayout bubble;
    private final TextView message, hint;
    private final ImageView photo;
    private final TripBubbleMedia media;
    private float downX, downY, anchorX, swipeX;
    private boolean dragging, settling;
    private DriverUiScope scope;private boolean registered,busy,nextMerchant;
    private static final java.util.concurrent.ExecutorService SECURE_IO=java.util.concurrent.Executors.newFixedThreadPool(2);
    private TripBubbleStore.Message current,securePreview;
    private String secureOrder="";
    private String previewAccount="";
    private boolean secureBusy, secureRequested;
    private long secureRefreshAt;
    private String identity="",shown="",dismissedSecure="";

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    TripMapChatPreview(Activity activity,FrameLayout mapLayer,Supplier<JSONObject> order,Supplier<PointF> customer,
                       IntSupplier top,IntSupplier bottom,Runnable open){
        this.activity=activity;this.mapLayer=mapLayer;this.order=order;customerPin=customer;visibleTop=top;visibleBottom=bottom;openCustomer=open;
        bubble=new LinearLayout(activity);bubble.setOrientation(LinearLayout.VERTICAL);bubble.setPadding(dp(9),dp(5),dp(9),dp(5));bubble.setElevation(dp(6));
        int surface=DriverThemeTokens.surface(activity);
        android.graphics.drawable.GradientDrawable glass=DriverNavigationUi.roundRect(Color.argb(178,Color.red(surface),Color.green(surface),Color.blue(surface)),dp(17));glass.setStroke(dp(1),DriverThemeTokens.border(activity));bubble.setBackground(glass);
        photo = new ImageView(activity);
        photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        android.graphics.drawable.GradientDrawable frame = DriverNavigationUi.roundRect(surface, dp(7));
        frame.setStroke(1, DriverThemeTokens.border(activity));
        photo.setBackground(frame);
        photo.setClipToOutline(true);
        photo.setPadding(1, 1, 1, 1);
        photo.setVisibility(View.GONE);
        bubble.addView(photo, new LinearLayout.LayoutParams(dp(104), dp(56)));
        media = new TripBubbleMedia(activity, new LinearLayout(activity));

        message = new TextView(activity);
        message.setTextSize(12);
        message.setMaxWidth(dp(114));
        message.setMaxLines(2);
        message.setEllipsize(TextUtils.TruncateAt.END);
        message.setTextColor(DriverThemeTokens.textPrimary(activity));
        bubble.addView(message, new LinearLayout.LayoutParams(-2, -2));
        hint = new TextView(activity);
        hint.setText("Baca selengkapnya");
        hint.setTextSize(10);
        hint.setSingleLine(true);
        hint.setVisibility(View.GONE);
        hint.setTextColor(DriverThemeTokens.accent(activity));
        bubble.addView(hint, new LinearLayout.LayoutParams(-2, -2));
        message.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> message.post(this::updateReadMore));
        mapLayer.addView(bubble,new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.LEFT));
        bubble.setVisibility(View.INVISIBLE);
        bubble.setOnClickListener(v -> openRoom());
        bubble.setOnTouchListener((v,event) -> touch(event));
    }

    private boolean touch(MotionEvent event) {
        float dx = event.getRawX() - downX;
        float dy = Math.abs(event.getRawY() - downY);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (settling) return true;
                bubble.animate().cancel();
                bubble.setAlpha(1f);
                downX = event.getRawX();
                downY = event.getRawY();
                dragging = true;
                bubble.getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging) return true;
                swipeX = Math.min(0, dx);
                bubble.setTranslationX(anchorX + swipeX);
                bubble.setAlpha(Math.max(.3f, 1f + swipeX / Math.max(1, bubble.getWidth())));
                return true;
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_UP:
                if (!dragging) return true;
                dragging = false;
                bubble.getParent().requestDisallowInterceptTouchEvent(false);
                if (event.getActionMasked() == MotionEvent.ACTION_UP && dx < -dp(32) && dy < -dx) {
                    TripBubbleStore.Message dismissed = current;
                    JSONObject activeOrder = order.get();
                    if (dismissed != null && dismissed.secure()) {
                        dismissedSecure=dismissed.key();
                        securePreview=null;
                        E2eeEntry.markPreviewRead(activity,dismissed.secureRoom,dismissed.secureId,dismissed.secureAuthor);
                    } else if (dismissed != null) TripBubbleStore.dismiss(activity, activeOrder, dismissed);
                    settling = true;
                    bubble.animate().translationX(anchorX - bubble.getWidth() - dp(16)).alpha(0)
                            .setDuration(185).withEndAction(() -> {
                                settling = false;
                                swipeX = 0;
                                hide();
                                restore();
                            }).start();
                } else if (event.getActionMasked() == MotionEvent.ACTION_UP
                        && Math.abs(dx) < dp(10) && dy < dp(10)) {
                    swipeX = 0;
                    bubble.performClick();
                } else {
                    settling = true;
                    bubble.animate().translationX(anchorX).alpha(1).setDuration(150)
                            .withEndAction(() -> { settling = false; swipeX = 0; }).start();
                }
                return true;
            default:
                return true;
        }
    }

    private void hide() {
        bubble.setVisibility(View.INVISIBLE);
        media.close();
        photo.setVisibility(View.GONE);
        hint.setVisibility(View.GONE);
        shown = "";
    }

    TripMapChatPreview merchant(Supplier<PointF> point,Runnable open){merchantPin=point;openMerchant=open;return this;}
    private void openRoom(){if(scope==null||!scope.alive()||current==null)return;boolean merchant=current.merchant;dismissCurrent();if(merchant&&openMerchant!=null)openMerchant.run();else openCustomer.run();}
    private void dismissCurrent(){
        if(current==null)return;
        if (current.secure()) securePreview=null;
        else TripBubbleStore.dismiss(activity,order.get(),current);
        current=TripBubbleStore.latest(activity,order.get());
        bubble.animate().cancel();
        hide();
    }
    void start(){
        if(scope!=null)return;scope=new DriverUiScope(activity);
        if (!previewAccount.equals(scope.owner.userId())) {
            previewAccount=scope.owner.userId();
            securePreview=null;
            secureOrder="";
        }
        try{ContextCompat.registerReceiver(activity,updates,new IntentFilter(TransivaFirebaseService.ACTION_DRIVER_DATA_CHANGED),ContextCompat.RECEIVER_NOT_EXPORTED);registered=true;}catch(RuntimeException e){NavigationDiagnostics.error(activity,"MAP_CHAT_RECEIVER_FAILED",e);}
        shown="";restore();main.post(poll);main.post(position);
    }
    void stop(){
        if(scope!=null)scope.close();scope=null;busy=false;
        secureBusy=false;
        secureRequested=false;
        secureRefreshAt=0;
        if(registered){try{activity.unregisterReceiver(updates);}catch(IllegalArgumentException ignored){}}registered=false;
        main.removeCallbacksAndMessages(null);
        bubble.animate().cancel();
        dragging=settling=false;
        swipeX=0;
        hide();
    }
    private final BroadcastReceiver updates=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent intent){
        String type=String.valueOf(intent.getStringExtra("type")).toLowerCase(Locale.US);
        if((!type.contains("chat")&&!type.contains("message"))||type.contains("global")||type.contains("mention"))return;
        if(type.contains("merchant")&&(!type.equals("merchant_driver_chat")||merchantPin==null))return;
        JSONObject o=order.get();String id=intent.getStringExtra("order_id");
        String room=intent.getStringExtra("room_id");
        if(o!=null&&(NavigationTargetPolicy.id(o).equalsIgnoreCase(id)||o.optString("id").equals(id)
                || (!canonical(room).isEmpty() && canonical(room).equals(canonical(o.optString("room_id")))))) {
            refreshSecure(scope,o);
            nextMerchant=type.equals("merchant_driver_chat");
            if(!busy){main.removeCallbacks(poll);main.postDelayed(poll,180);}
        }
    }};
    private final Runnable poll=this::fetch;
    private void fetch(){
        DriverUiScope request=scope;JSONObject o=order.get();
        if(request==null||!request.alive()||busy)return;
        if(o==null||NavigationTargetPolicy.id(o).isEmpty()){
            main.postDelayed(poll,1000);
            return;
        }
        if(NavigationTargetPolicy.terminal(o))return;
        final boolean merchant=nextMerchant&&merchantPin!=null&&FoodTripPresentation.isFood(o);
        final String key=NavigationTargetPolicy.identity(o);
        String room=merchant?"ROOM-MD-"+NavigationTargetPolicy.id(o).toUpperCase(Locale.US).replaceAll("[^A-Z0-9-]",""):FoodTripPresentation.first(o.optString("simpel_room_id"),o.optString("room_id"),o.optString("chat_room_id"),"ROOM-"+NavigationTargetPolicy.id(o));
        String url=android.net.Uri.parse("https://transiva.my.id/server/"+(merchant?"getMerchantDriverChat.php":"getChat.php")).buildUpon()
                .appendQueryParameter("order_id",NavigationTargetPolicy.id(o)).appendQueryParameter("order_db_id",o.optString("id"))
                .appendQueryParameter("source",NavigationTargetPolicy.source(o)).appendQueryParameter("room_id",room)
                 .appendQueryParameter("page_mode","latest").appendQueryParameter("limit","24").build().toString();
        busy=true;
        if(!request.execute(()->{try{
            JSONObject response=DriverMessageApi.get(new SessionManager(activity),url,request.owner);
            request.post(()->delivered(request,key,merchant,response));
        }catch(Exception e){request.post(()->delivered(request,key,merchant,null));}}))delivered(request,key,merchant,null);
    }

    private void refreshSecure(DriverUiScope request,JSONObject snapshot) {
        if (request==null || !request.alive() || snapshot==null || NavigationTargetPolicy.terminal(snapshot)) return;
        if (secureBusy) { secureRequested=true; return; }
        secureBusy=true;
        String key=NavigationTargetPolicy.identity(snapshot);
        SECURE_IO.execute(() -> {
            TripBubbleStore.Message loaded=null;
            boolean available=false;
            try {
                loaded=loadSecure(snapshot);
                available=true;
            } catch (Exception temporary) { /* Keep the previous decrypted preview for this order. */ }
            TripBubbleStore.Message incoming=loaded;
            boolean success=available;
            request.post(() -> {
                if (scope!=request) return;
                secureBusy=false;
                if (success && key.equals(NavigationTargetPolicy.identity(order.get()))) {
                    secureOrder=key;
                    securePreview=incoming!=null && !incoming.key().equals(dismissedSecure)?incoming:null;
                    restore();
                }
                if (secureRequested) {
                    secureRequested=false;
                    refreshSecure(request,order.get());
                }
            });
        });
    }

    private TripBubbleStore.Message loadSecure(JSONObject o) throws Exception {
        E2eeApi owner=new E2eeApi(activity);
        if (!new java.io.File(activity.getNoBackupFilesDir(),"secure-chat-"+owner.uid+"/identity.sealed").isFile()) return null;
        try (E2eeLocalStore local=new E2eeLocalStore(activity,owner.uid)) {
            Set<String> rooms=new LinkedHashSet<>();
            for (String candidate : new String[]{o.optString("simpel_room_id"),o.optString("room_id"),
                    o.optString("chat_room_id"),NavigationTargetPolicy.id(o)}) {
                String normalized=canonical(candidate);
                if (!normalized.isEmpty()) rooms.add("order:"+normalized);
            }
            JSONObject customer=null;
            for (String room:rooms) {
                JSONObject next=local.latestUnseen(room,owner.uid);
                if (next!=null && (customer==null || next.optLong("at")>customer.optLong("at"))) customer=next;
            }
            String dbId=o.optString("id");
            JSONObject merchant=null;
            if (merchantPin!=null && FoodTripPresentation.isFood(o) && dbId.matches("[1-9][0-9]*")) {
                merchant=local.latestUnseen("merchant:"+dbId,owner.uid);
            }
            owner.requireCurrent();
            boolean fromMerchant=merchant!=null && (customer==null || merchant.optLong("at")>customer.optLong("at"));
            JSONObject latest=fromMerchant?merchant:customer;
            return latest==null?null:new TripBubbleStore.Message(latest.put("merchant",fromMerchant).put("raw",E2eeWorker.preview(latest)));
        }
    }

    private static String canonical(String raw) {
        if (raw==null || raw.trim().isEmpty()) return "";
        String value=raw.trim().toUpperCase(Locale.US).replace('_','-').replaceAll("[^A-Z0-9-]","");
        return value.isEmpty() || value.startsWith("ROOM-") ? value : "ROOM-"+value;
    }

    private void delivered(DriverUiScope request,String key,boolean merchant,JSONObject result){
        if(scope!=request)return;busy=false;
        if(key.equals(NavigationTargetPolicy.identity(order.get()))&&result!=null&&result.optBoolean("success")&&"driver".equalsIgnoreCase(result.optString("viewer_type","driver"))){
            JSONArray rows=result.optJSONArray("messages");
            if(rows!=null)for(int i=0;i<rows.length();i++){
                JSONObject row=rows.optJSONObject(i);if(row==null)continue;
                if("driver".equalsIgnoreCase(row.optString("sender_type"))){
                    TripBubbleStore.Message previous=TripBubbleStore.get(activity,order.get(),merchant);
                    if(previous!=null&&row.optLong("id")>previous.id)TripBubbleStore.ack(activity,order.get(),previous);
                    continue;
                }
                // The shared merchant-driver endpoint stores the merchant as "customer".
                if (!"customer".equalsIgnoreCase(row.optString("sender_type"))) continue;
                boolean read=row.optBoolean("is_read")||row.optInt("is_read")!=0;
                TripBubbleStore.offer(activity,order.get(),row.optLong("id"),row.optString("message"),merchant,read);
            }
        }
        restore();nextMerchant=!merchant;main.removeCallbacks(poll);
        main.postDelayed(poll,!merchant&&merchantPin!=null&&FoodTripPresentation.isFood(order.get())?250:7000);
    }
    private void restore(){
        if(scope==null||!scope.alive()||dragging||settling)return;
        String id=NavigationTargetPolicy.identity(order.get());
        if (!identity.equals(id)) {
            identity = id;
            if (!id.equals(secureOrder)) securePreview=null;
            bubble.animate().cancel();
            hide();
        }
        TripBubbleStore.Message legacy=TripBubbleStore.latest(activity,order.get());
        current=id.equals(secureOrder) && securePreview!=null?securePreview:legacy;
        if(current==null||current.dismissed||NavigationTargetPolicy.terminal(order.get())){
            if (!shown.isEmpty()) hide();
            return;
        }
        if(shown.equals(current.key()))return;
        shown=current.key();
        String raw=current.raw;
        media.close();
        photo.setVisibility(View.GONE);
        photo.setImageDrawable(null);
        if (!current.secure() && TripBubbleContent.image(raw)) media.thumbnail(raw, photo);
        String preview=current.secure()?raw:TripBubbleContent.image(raw)?"Foto":TripBubbleContent.voice(raw)?"Pesan suara":TripBubbleContent.text(raw);
        if(raw.startsWith("[[STICKER"))preview="Stiker";
        hint.setVisibility(View.GONE);
        message.setText(preview);
        bubble.setContentDescription(preview);
        message.post(this::updateReadMore);
    }

    private void updateReadMore() {
        if (scope == null || !scope.alive() || shown.isEmpty() || current == null) return;
        android.text.Layout layout = message.getLayout();
        boolean plainText = !TripBubbleContent.image(current.raw) && !TripBubbleContent.voice(current.raw)
                && !current.raw.startsWith("[[STICKER");
        boolean overflow = false;
        if (plainText && layout != null && layout.getLineCount() > 0) {
            int lastLine = layout.getLineCount() - 1;
            overflow = layout.getEllipsisCount(lastLine) > 0
                    || layout.getLineEnd(lastLine) < message.length();
        }
        int visibility = overflow ? View.VISIBLE : View.GONE;
        if (hint.getVisibility() != visibility) hint.setVisibility(visibility);
    }
    void setRightInset(IntSupplier inset) {
        rightInset = inset;
    }

    private final Runnable position=new Runnable(){@Override public void run(){
        if(scope==null||!scope.alive()){
            securePreview=null;
            hide();
            return;
        }
        long now=SystemClock.elapsedRealtime();
        if (now>=secureRefreshAt) {
            secureRefreshAt=now+3200;
            refreshSecure(scope,order.get());
        }
        restore();
        if(!dragging&&!settling&&current!=null&&!current.dismissed&&!NavigationTargetPolicy.terminal(order.get())){
            PointF point=current.merchant&&merchantPin!=null?merchantPin.get():customerPin.get();
            int top=Math.max(dp(6),visibleTop.getAsInt()+dp(6)),bottom=Math.min(mapLayer.getHeight(),visibleBottom.getAsInt())-dp(6);
            int width=bubble.getWidth(),height=bubble.getHeight();
            int mapWidth=mapLayer.getWidth()-Math.max(0,rightInset.getAsInt()),mapHeight=mapLayer.getHeight();
            if (width>0 && height>0 && mapWidth>0 && mapHeight>0) {
                boolean fits=top+height<=bottom;
                boolean onMap=fits && point!=null && point.x>=0 && point.x<=mapWidth && point.y>=top && point.y<=bottom;
                float scale=fits?1f:.82f;
                int shownWidth=Math.round(width*scale),shownHeight=Math.round(height*scale);
                float x=onMap?point.x-width/2f:mapWidth-shownWidth-dp(9),y=top;
                if (onMap) {
                    float above=point.y-height-dp(30);
                    if (above>=top)y=above;
                    else if (point.y+height+dp(10)<=bottom)y=point.y+dp(10);
                    else x=point.x<mapWidth/2f?mapWidth-width-dp(9):dp(9);
                } else if (!fits) {
                    // A compact corner preview survives transient changes in header or dock height.
                    int preferredBottom=bottom>=shownHeight+dp(6)?bottom:mapHeight-dp(6);
                    y=Math.max(dp(6),Math.min(top,preferredBottom-shownHeight));
                }
                anchorX=Math.max(dp(8),Math.min(x,mapWidth-shownWidth-dp(8)));
                bubble.setPivotX(0);
                bubble.setPivotY(0);
                bubble.setScaleX(scale);
                bubble.setScaleY(scale);
                bubble.setTranslationX(anchorX);
                bubble.setTranslationY(y);
                if(bubble.getVisibility()!=View.VISIBLE){
                    bubble.setVisibility(View.VISIBLE);
                    if (Build.VERSION.SDK_INT<26 || android.animation.ValueAnimator.areAnimatorsEnabled()) {
                        bubble.setAlpha(0);
                        bubble.animate().alpha(1f).setDuration(160).start();
                    } else bubble.setAlpha(1f);
                }
            }
        }
        main.postDelayed(this,200);
    }};
    private int dp(int value){return Math.round(value*activity.getResources().getDisplayMetrics().density);}
}
