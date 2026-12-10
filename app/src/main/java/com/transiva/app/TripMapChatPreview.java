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
    private final Runnable openCustomer;private Runnable openMerchant;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final LinearLayout bubble;
    private final TextView heading,message;
    private float downX,downY;
    private DriverUiScope scope;private boolean registered,busy,nextMerchant;
    private TripBubbleStore.Message current;private String identity="",shown="";

    TripMapChatPreview(Activity activity,FrameLayout mapLayer,Supplier<JSONObject> order,Supplier<PointF> customer,
                       IntSupplier top,IntSupplier bottom,Runnable open){
        this.activity=activity;this.mapLayer=mapLayer;this.order=order;customerPin=customer;visibleTop=top;visibleBottom=bottom;openCustomer=open;
        bubble=new LinearLayout(activity);bubble.setOrientation(LinearLayout.VERTICAL);bubble.setPadding(dp(9),dp(5),dp(9),dp(5));bubble.setElevation(dp(6));
        int surface=DriverThemeTokens.surface(activity);
        android.graphics.drawable.GradientDrawable glass=DriverNavigationUi.roundRect(Color.argb(178,Color.red(surface),Color.green(surface),Color.blue(surface)),dp(17));glass.setStroke(dp(1),DriverThemeTokens.border(activity));bubble.setBackground(glass);
        heading=new TextView(activity);heading.setTextSize(10);heading.setTypeface(null,Typeface.BOLD);
        heading.setTextColor(DriverThemeTokens.accent(activity));heading.setSingleLine(true);
        bubble.addView(heading,new LinearLayout.LayoutParams(-1,-2));
        message=new TextView(activity);message.setTextSize(12);message.setMaxLines(2);
        message.setEllipsize(TextUtils.TruncateAt.END);message.setTextColor(DriverThemeTokens.textPrimary(activity));
        bubble.addView(message,new LinearLayout.LayoutParams(-1,-2));
        TextView hint=new TextView(activity);
        hint.setText("Ketuk untuk membuka chat");hint.setTextSize(9);hint.setSingleLine(true);
        hint.setTextColor(DriverThemeTokens.textSecondary(activity));
        bubble.addView(hint,new LinearLayout.LayoutParams(-1,-2));
        mapLayer.addView(bubble,new FrameLayout.LayoutParams(dp(152),-2,Gravity.TOP|Gravity.LEFT));
        bubble.setVisibility(View.INVISIBLE);
        bubble.setOnClickListener(v->openRoom());
        bubble.setOnTouchListener((v,event)->{
            if(event.getActionMasked()==MotionEvent.ACTION_DOWN){
                downX=event.getRawX();downY=event.getRawY();
                v.getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
            if(event.getActionMasked()==MotionEvent.ACTION_UP){
                float dx=event.getRawX()-downX,dy=Math.abs(event.getRawY()-downY);
                if(dx<-dp(34)&&dy<Math.abs(dx)*.65f)dismissCurrent();
                else if(Math.abs(dx)<dp(18)&&dy<dp(18))v.performClick();
                return true;
            }
            return true;
        });
    }
    TripMapChatPreview merchant(Supplier<PointF> point,Runnable open){merchantPin=point;openMerchant=open;return this;}
    private void openRoom(){if(scope==null||!scope.alive()||current==null)return;boolean merchant=current.merchant;dismissCurrent();if(merchant&&openMerchant!=null)openMerchant.run();else openCustomer.run();}
    private void dismissCurrent(){
        if(current==null)return;
        TripBubbleStore.dismiss(activity,order.get(),current);
        current=TripBubbleStore.latest(activity,order.get());
        bubble.animate().cancel();
        bubble.setVisibility(View.INVISIBLE);
        shown="";
    }
    void start(){
        if(scope!=null)return;scope=new DriverUiScope(activity);
        try{ContextCompat.registerReceiver(activity,updates,new IntentFilter(TransivaFirebaseService.ACTION_DRIVER_DATA_CHANGED),ContextCompat.RECEIVER_NOT_EXPORTED);registered=true;}catch(RuntimeException e){NavigationDiagnostics.error(activity,"MAP_CHAT_RECEIVER_FAILED",e);}
        shown="";restore();main.post(poll);main.post(position);
    }
    void stop(){
        if(scope!=null)scope.close();scope=null;busy=false;
        if(registered){try{activity.unregisterReceiver(updates);}catch(IllegalArgumentException ignored){}}registered=false;
        main.removeCallbacksAndMessages(null);bubble.animate().cancel();message.animate().cancel();bubble.setScaleX(1);bubble.setScaleY(1);bubble.setRotation(0);bubble.setVisibility(View.INVISIBLE);shown="";
    }
    private final BroadcastReceiver updates=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent intent){
        String type=String.valueOf(intent.getStringExtra("type")).toLowerCase(Locale.US);
        if((!type.contains("chat")&&!type.contains("message"))||type.contains("global")||type.contains("mention"))return;
        if(type.contains("merchant")&&(!type.equals("merchant_driver_chat")||merchantPin==null))return;
        JSONObject o=order.get();String id=intent.getStringExtra("order_id");
        if(o!=null&&(NavigationTargetPolicy.id(o).equalsIgnoreCase(id)||o.optString("id").equals(id))){nextMerchant=type.equals("merchant_driver_chat");if(!busy){main.removeCallbacks(poll);main.postDelayed(poll,180);}}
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
        if(!request.execute(()->{try{JSONObject response=DriverMessageApi.get(new SessionManager(activity),url,request.owner);request.post(()->delivered(request,key,merchant,response));}
            catch(Exception e){request.post(()->delivered(request,key,merchant,null));}}))delivered(request,key,merchant,null);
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
                if(!"customer".equalsIgnoreCase(row.optString("sender_type")))continue;
                boolean read=row.optBoolean("is_read")||row.optInt("is_read")!=0;
                TripBubbleStore.offer(activity,order.get(),row.optLong("id"),row.optString("message"),merchant,read);
            }
        }
        restore();nextMerchant=!merchant;main.removeCallbacks(poll);
        main.postDelayed(poll,!merchant&&merchantPin!=null&&FoodTripPresentation.isFood(order.get())?250:7000);
    }
    private void restore(){
        if(scope==null||!scope.alive())return;
        String id=NavigationTargetPolicy.identity(order.get());
        if(!identity.equals(id)){identity=id;shown="";}
        current=TripBubbleStore.latest(activity,order.get());
        if(current==null||current.dismissed||NavigationTargetPolicy.terminal(order.get())){
            bubble.setVisibility(View.INVISIBLE);shown="";return;
        }
        if(shown.equals(current.key()))return;
        shown=current.key();
        heading.setText(current.merchant?"Pesan merchant":"Pesan pelanggan");
        String raw=current.raw;
        String preview=TripBubbleContent.image(raw)?"Foto":TripBubbleContent.voice(raw)?"Pesan suara":TripBubbleContent.text(raw);
        if(raw.startsWith("[[STICKER"))preview="Stiker";
        message.setText(preview);
        bubble.setContentDescription(heading.getText()+". "+preview+". Ketuk untuk membuka chat.");
    }
    private final Runnable position=new Runnable(){@Override public void run(){
        if(scope==null||!scope.alive())return;restore();
        if(current!=null&&!current.dismissed&&!NavigationTargetPolicy.terminal(order.get())){
            PointF point=current.merchant&&merchantPin!=null?merchantPin.get():customerPin.get();
            int top=Math.max(dp(6),visibleTop.getAsInt()+dp(6)),bottom=Math.min(mapLayer.getHeight(),visibleBottom.getAsInt())-dp(6);
            int width=Math.min(dp(154),Math.max(dp(100),mapLayer.getWidth()-dp(18)));
            if(bubble.getLayoutParams().width!=width){bubble.getLayoutParams().width=width;bubble.requestLayout();shown="";}
            int height=bubble.getHeight();boolean fits=height>0&&top+height<=bottom;
            if(fits){
                boolean onMap=point!=null&&point.x>=0&&point.x<=mapLayer.getWidth()&&point.y>=top&&point.y<=bottom;
                float x=onMap?point.x-width/2f:mapLayer.getWidth()-width-dp(9),y=top;
                if(onMap){float above=point.y-height-dp(30);if(above>=top)y=above;else if(point.y+height+dp(10)<=bottom)y=point.y+dp(10);else x=point.x<mapLayer.getWidth()/2f?mapLayer.getWidth()-width-dp(9):dp(9);}
                bubble.setTranslationX(Math.max(dp(8),Math.min(x,mapLayer.getWidth()-width-dp(8))));bubble.setTranslationY(y);
                if(bubble.getVisibility()!=View.VISIBLE){
                    bubble.setVisibility(View.VISIBLE);bubble.setPivotX(width/2f);bubble.setPivotY(height);
                    if (Build.VERSION.SDK_INT<26 || android.animation.ValueAnimator.areAnimatorsEnabled()) {
                        bubble.setScaleX(.28f);bubble.setScaleY(.28f);bubble.setAlpha(0);
                        bubble.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(245)
                                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
                    } else {
                        bubble.setScaleX(1f);bubble.setScaleY(1f);bubble.setAlpha(1f);
                    }
                }
            }else bubble.setVisibility(View.INVISIBLE);
        }
        main.postDelayed(this,200);
    }};
    private int dp(int value){return Math.round(value*activity.getResources().getDisplayMetrics().density);}
}
