package com.transiva.app;

import android.os.SystemClock;
import java.net.HttpURLConnection;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.ThreadLocalRandom;

/** Process-local advisory backoff for explicitly read-only polls. Never retries a write. */
public final class SmartTrafficV103 {
    private static final AtomicLong UNTIL=new AtomicLong();
    private SmartTrafficV103(){}
    public static long remaining(){return Math.max(0L,UNTIL.get()-SystemClock.elapsedRealtime());}
    public static int retrySeconds(HttpURLConnection c,int body){
        int seconds=body;
        try{seconds=Math.max(seconds,Integer.parseInt(c.getHeaderField("Retry-After")));}catch(Exception ignored){}
        return Math.max(0,Math.min(60,seconds));
    }
    public static void observe(HttpURLConnection c,int status,int body){
        if(status!=503&&status!=429)return;
        int seconds=retrySeconds(c,body);
        // Only 503 shared-service cooldown propagates process-wide; endpoint 429 is local.
        if(status==503&&seconds>0){
            long target=SystemClock.elapsedRealtime()+seconds*1000L;
            long previous;
            do{previous=UNTIL.get();if(previous>=target)return;}while(!UNTIL.compareAndSet(previous,target));
        }
    }
    public static long interval(long base){
        long jitter=ThreadLocalRandom.current().nextLong(0,Math.max(2,base/10));
        return Math.max(base,remaining())+jitter;
    }
    public static boolean poll(String endpoint){
        String path=endpoint==null?"":endpoint.toLowerCase(java.util.Locale.ROOT);
        int query=path.indexOf('?');if(query>=0)path=path.substring(0,query);
        int slash=path.lastIndexOf('/');if(slash>=0)path=path.substring(slash+1);
        switch(path){
            case "check_order_status.php": case "get_pickup_order_status.php":
            case "customer_get_active_orders.php": case "getbalance.php":
            case "driver_dashboard_native.php": case "driver_trip_realtime.php":
            case "driver_navigation_state.php": case "smart_waiting.php":
            case "driver_chat_notification_status.php": case "customer_chat_notification_status.php":
            return true; default:return false;
        }
    }
}
