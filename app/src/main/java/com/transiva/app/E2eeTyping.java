package com.transiva.app;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class E2eeTyping {
    interface Value<T> { T get(); }
    private static final long RECENCY = 3800;
    private static final long HEARTBEAT = 2300;
    private static final long ACTIVE_DELAY = 1200;
    private static final long IDLE_DELAY = 2000;
    private static final long RETRY_DELAY = 3200;
    private static final ExecutorService IO=Executors.newFixedThreadPool(2);
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Value<E2eeApi> session;
    private final Value<JSONObject> route;
    private final Value<Boolean> available;
    private final EditText input;
    private final ScrollView scroll;
    private final ViewTreeObserver.OnWindowFocusChangeListener focusChanged = this::onWindowFocus;
    private final View dots;
    private final Runnable tick=this::exchange;
    private final Runnable expireRemote=this::expireRemoteIndicator;
    private void expireRemoteIndicator(){lastRemoteSeen=0;showRemote(false);}
    private boolean active, running, advertised, publishSoon;
    private long lastEdit, lastHeartbeat, lastRemoteSeen;
    private int generation;
    private int indicatorRevision;

    E2eeTyping(LinearLayout rows,ScrollView scroll,EditText input,Value<E2eeApi> session,
               Value<JSONObject> route,Value<Boolean> available) {
        this.input=input;
        this.scroll=scroll;
        this.session=session;
        this.route=route;
        this.available=available;
        dots=new Dots(rows.getContext());
        dots.setVisibility(View.GONE);
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(ChatRoomUi.dp(rows.getContext(),52),
                ChatRoomUi.dp(rows.getContext(),28));
        size.setMarginStart(ChatRoomUi.dp(rows.getContext(),10));
        size.topMargin=ChatRoomUi.dp(rows.getContext(),4);
        size.bottomMargin=ChatRoomUi.dp(rows.getContext(),6);
        ViewGroup.LayoutParams contentSize=rows.getLayoutParams();
        scroll.removeView(rows);
        LinearLayout content=new LinearLayout(rows.getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.addView(rows,new LinearLayout.LayoutParams(-1,-2));
        content.addView(dots,size);
        scroll.addView(content,contentSize);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count) {
                if (!active || !input.isEnabled() || !input.hasFocus() || !input.hasWindowFocus()) return;
                long now=SystemClock.elapsedRealtime();
                boolean first=lastEdit==0 || now-lastEdit>=RECENCY;
                lastEdit=s.toString().trim().isEmpty()?0:now;
                if ((first && lastEdit!=0) || (lastEdit==0 && (advertised || running))) signalNow();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
    }

    static JSONObject routeFor(JSONObject room, JSONObject target, boolean legacyOrder) {
        if (room == null || target == null) return null;
        if (legacyOrder) return target;
        try {
            return new JSONObject(target.toString())
                    .put("expected_room", room.getString("room"))
                    .put("expected_peer", room.getString("peer"));
        } catch (org.json.JSONException incomplete) {
            return null;
        }
    }

    void attach() {
        if (active) return;
        active=true;
        input.getViewTreeObserver().addOnWindowFocusChangeListener(focusChanged);
        pulse();
    }

    void pulse() {
        signalNow();
    }

    void routeReady() {
        if (active) signalNow();
    }

    void detach() {
        active=false;
        generation++;
        lastEdit=0;
        lastRemoteSeen=0;
        advertised=false;
        publishSoon=false;
        if (input.getViewTreeObserver().isAlive()) {
            input.getViewTreeObserver().removeOnWindowFocusChangeListener(focusChanged);
        }
        dots.setVisibility(View.GONE);
        main.removeCallbacks(tick);
        main.removeCallbacks(expireRemote);
    }

    void incomingMessage() {
        indicatorRevision++;
        main.removeCallbacks(expireRemote);
        lastRemoteSeen=0;
        dots.setVisibility(View.GONE);
    }

    private void onWindowFocus(boolean focused) {
        if (!focused) {
            lastEdit=0;
            incomingMessage();
        }
        signalNow();
    }

    private void showRemote(boolean isTyping) {
        int visibility=isTyping?View.VISIBLE:View.GONE;
        if (dots.getVisibility()==visibility) return;
        View content = scroll.getChildAt(0);
        int remaining = content == null ? 0 : content.getBottom() - scroll.getScrollY() - scroll.getHeight();
        boolean follow = isTyping && remaining <= ChatRoomUi.dp(scroll.getContext(), 48);
        dots.setVisibility(visibility);
        if (follow) ChatRoomUi.followLatest(scroll);
    }

    private void wake(long delay) {
        main.removeCallbacks(tick);
        if (active) main.postDelayed(tick,delay);
    }

    private void signalNow() {
        if (running) {
            publishSoon=true;
            return;
        }
        wake(0);
    }

    private boolean visible() {
        return input.isShown() && input.getWindowVisibility()==View.VISIBLE;
    }

    private void exchange() {
        if (!active) return;
        if (running) return;
        if (!available.get()) {
            showRemote(false);
            lastRemoteSeen=0;
            advertised=false;
            wake(IDLE_DELAY);
            return;
        }
        E2eeApi owner=session.get();
        JSONObject context=route.get();
        if (owner==null || context==null) { wake(IDLE_DELAY); return; }
        long now=SystemClock.elapsedRealtime();
        boolean viewing=visible() && input.hasWindowFocus();
        boolean typing=viewing && input.isEnabled() && input.hasFocus() && lastEdit>0 && now-lastEdit<RECENCY;
        if (!viewing && !advertised) return;
        boolean publish=typing!=advertised || (typing && now-lastHeartbeat>=HEARTBEAT);
        int epoch=generation;
        int revision=indicatorRevision;
        String requestContext=context.toString();
        running=true;
        IO.execute(() -> {
            Boolean remote=null;
            try {
                JSONObject request=new JSONObject(requestContext).put("action","typing");
                if (publish) request.put("typing",typing);
                JSONObject response=owner.request(request);
                if (response.has("peer_typing")) remote=response.optBoolean("peer_typing");
            } catch (Exception unavailable) { /* The next heartbeat expires the transient indicator. */ }
            Boolean result=remote;
            main.post(() -> {
                running=false;
                JSONObject currentRoute = active ? route.get() : null;
                boolean sameRoom = active && generation == epoch && owner.isCurrent()
                        && currentRoute != null && requestContext.equals(currentRoute.toString());
                if (sameRoom) {
                    if (revision == indicatorRevision) {
                        long receivedAt = SystemClock.elapsedRealtime();
                        if (Boolean.TRUE.equals(result)) {lastRemoteSeen = receivedAt; main.removeCallbacks(expireRemote);main.postDelayed(expireRemote,RECENCY);}
                        else if (Boolean.FALSE.equals(result)) lastRemoteSeen = 0;
                        boolean fresh = lastRemoteSeen > 0 && receivedAt - lastRemoteSeen < RECENCY;
                        showRemote(fresh && visible() && input.hasWindowFocus() && available.get());
                    }
                    if (publish && result != null) {
                        advertised=typing;
                        lastHeartbeat=now;
                    }
                } else {
                    advertised=false;
                }
                boolean immediate=publishSoon;
                publishSoon=false;
                wake(immediate ? 0 : result == null ? RETRY_DELAY : typing || Boolean.TRUE.equals(result)
                        ? ACTIVE_DELAY : IDLE_DELAY);
            });
        });
    }

    private static final class Dots extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);

        Dots(android.content.Context context) {
            super(context);
            setContentDescription("Lawan chat sedang mengetik");
            setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float width=getWidth(), height=getHeight();
            boolean dark=(getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    == android.content.res.Configuration.UI_MODE_NIGHT_YES;
            paint.setColor(dark?0xff253750:0xffebf3fc);
            canvas.drawRoundRect(0,0,width,height,height*.48f,height*.48f,paint);
            paint.setColor(dark?0xffa6d4ff:0xff2b659f);
            boolean animate=android.os.Build.VERSION.SDK_INT<26 || android.animation.ValueAnimator.areAnimatorsEnabled();
            double phase=animate?(SystemClock.uptimeMillis()%960)/960d*2*Math.PI:0;
            for (int i=0;i<3;i++) {
                double lift=animate?Math.max(0,Math.sin(phase-i*1.05)):0;
                canvas.drawCircle(width*(.27f+i*.23f),height*(.55f-.19f*(float)lift),height*.11f,paint);
            }
            if (animate && isShown()) postInvalidateOnAnimation();
        }
    }
}
