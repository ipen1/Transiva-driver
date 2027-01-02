package com.transiva.app;

import android.os.Handler;
import android.os.Looper;
import java.lang.ref.WeakReference;
import java.util.Map;

/** Best effort foreground wake-up; authenticated API remains source of truth. */
final class DepositRefreshSignal {
    private static WeakReference<DepositTopUpScreen> screen=new WeakReference<>(null);
    private static long lastWake;
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    static void attach(DepositTopUpScreen host){screen=new WeakReference<>(host);}
    static void detach(DepositTopUpScreen host){if(screen.get()==host)screen.clear();}
    static void receive(Map<String,String> data){
        if(data==null||!"driver_deposit_paid".equals(data.get("type")))return;
        MAIN.post(()->{long now=android.os.SystemClock.elapsedRealtime();DepositTopUpScreen host=screen.get();if(host!=null&&(lastWake==0||now-lastWake>=1000)){lastWake=now;host.requestDepositRefresh();}});
    }
}
