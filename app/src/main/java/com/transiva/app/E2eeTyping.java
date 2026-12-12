package com.transiva.app;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class E2eeTyping {
    interface Value<T> { T get(); }
    private static final long RECENCY = 3500;
    private static final long HEARTBEAT = 2800;
    private static final long ACTIVE_DELAY = 1500;
    private static final long IDLE_DELAY = 2400;
    private static final long ACTIVE_WINDOW = 12000;
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Value<E2eeApi> session;
    private final Value<JSONObject> route;
    private final Value<Boolean> available;
    private final EditText input;
    private final View dots;
    private final Runnable tick=this::exchange;
    private boolean active, running, advertised, publishSoon;
    private long lastEdit, lastHeartbeat, lastActivity;
    private int generation;

    E2eeTyping(LinearLayout page,ScrollView scroll,EditText input,Value<E2eeApi> session,
               Value<JSONObject> route,Value<Boolean> available) {
        this.input=input;
        this.session=session;
        this.route=route;
        this.available=available;
        dots=new Dots(page.getContext());
        dots.setVisibility(View.GONE);
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(ChatRoomUi.dp(page.getContext(),52),
                ChatRoomUi.dp(page.getContext(),28));
        size.setMarginStart(ChatRoomUi.dp(page.getContext(),10));
        page.addView(dots,page.indexOfChild(scroll)>=0?page.indexOfChild(scroll)+1:page.getChildCount(),size);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count) {
                if (!active || !input.hasFocus() || !input.hasWindowFocus()) return;
                long now=SystemClock.elapsedRealtime();
                boolean first=lastEdit==0 || now-lastEdit>=RECENCY;
                lastActivity=now;
                lastEdit=s.toString().trim().isEmpty()?0:now;
                if ((first && lastEdit!=0) || (lastEdit==0 && (advertised || running))) signalNow();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
    }

    void attach() {
        active=true;
        pulse();
    }

    void pulse() {
        lastActivity=SystemClock.elapsedRealtime();
        wake(150);
    }

    void detach() {
        active=false;
        generation++;
        lastEdit=0;
        advertised=false;
        publishSoon=false;
        dots.setVisibility(View.GONE);
        main.removeCallbacks(tick);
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
        if (!visible() || !available.get()) {
            if (dots.getVisibility()!=View.GONE) dots.setVisibility(View.GONE);
            lastEdit=0;
            wake(IDLE_DELAY);
            return;
        }
        E2eeApi owner=session.get();
        JSONObject context=route.get();
        if (owner==null || context==null) { wake(IDLE_DELAY); return; }
        long now=SystemClock.elapsedRealtime();
        boolean typing=input.hasFocus() && input.hasWindowFocus() && lastEdit>0 && now-lastEdit<RECENCY;
        boolean publish=typing!=advertised || (typing && now-lastHeartbeat>=HEARTBEAT);
        int epoch=generation;
        running=true;
        IO.execute(() -> {
            Boolean remote=null;
            try {
                JSONObject request=new JSONObject(context.toString()).put("action","typing");
                if (publish) request.put("typing",typing);
                JSONObject response=owner.request(request);
                remote=response.optBoolean("peer_typing");
            } catch (Exception unavailable) { /* The next heartbeat expires the transient indicator. */ }
            Boolean result=remote;
            main.post(() -> {
                running=false;
                if (active && generation==epoch && owner.isCurrent()) {
                    dots.setVisibility(Boolean.TRUE.equals(result) && visible()?View.VISIBLE:View.GONE);
                    if (Boolean.TRUE.equals(result)) lastActivity=SystemClock.elapsedRealtime();
                    if (publish && result!=null) {
                        advertised=typing;
                        lastHeartbeat=now;
                    }
                }
                boolean recent=SystemClock.elapsedRealtime()-lastActivity<ACTIVE_WINDOW;
                boolean immediate=publishSoon;
                publishSoon=false;
                wake(immediate?0:result!=null && recent ? ACTIVE_DELAY : IDLE_DELAY);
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
            paint.setColor(0xffebf3fc);
            canvas.drawRoundRect(0,0,width,height,height*.48f,height*.48f,paint);
            paint.setColor(0xff2b659f);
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
