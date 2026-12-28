package com.transiva.app;

import android.os.SystemClock;
import java.net.HttpURLConnection;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.ThreadLocalRandom;

/** Process-local advisory backoff for explicitly read-only polls. Never retries a write. */
public final class SmartTrafficV103 {
    private static final AtomicLong UNTIL=new AtomicLong();
    private static final java.util.concurrent.ConcurrentHashMap<String,AtomicLong> LOCAL=new java.util.concurrent.ConcurrentHashMap<>();
    private SmartTrafficV103(){}
    public static long remaining(){return Math.max(0L,UNTIL.get()-SystemClock.elapsedRealtime());}
    public static int retrySeconds(HttpURLConnection c,int body){
        int seconds=body;
        try{seconds=Math.max(seconds,Integer.parseInt(c.getHeaderField("Retry-After").trim()));}catch(Exception ignored){}
        return Math.max(0,Math.min(60,seconds));
    }
    public static long remaining(String endpoint){
        AtomicLong local=LOCAL.get(path(endpoint));
        return Math.max(remaining(),local==null?0L:Math.max(0L,local.get()-SystemClock.elapsedRealtime()));
    }
    public static boolean databaseBusy(HttpURLConnection c,String code){
        String scope=c.getHeaderField("X-Transiva-Traffic-Scope");
        String state=c.getHeaderField("X-Transiva-DB-State");
        return "database".equalsIgnoreCase(scope)||"DATABASE_CONNECTION_FAILED".equals(code)
            ||"busy".equalsIgnoreCase(state)||"unavailable".equalsIgnoreCase(state)||"degraded".equalsIgnoreCase(state);
    }
    public static void observe(HttpURLConnection c,int status,int body){
        observe(c,status,body,"",null);
    }
    public static void observe(HttpURLConnection c,int status,int body,String code,String endpoint){
        if(status!=503&&status!=429)return;
        int seconds=retrySeconds(c,body);
        if(seconds<=0)return;
        AtomicLong target;
        if(status==503&&databaseBusy(c,code))target=UNTIL;
        else if(poll(endpoint))target=LOCAL.computeIfAbsent(path(endpoint),k->new AtomicLong());
        else return;
        long until=SystemClock.elapsedRealtime()+seconds*1000L;
        long previous;
        do{previous=target.get();if(previous>=until)return;}while(!target.compareAndSet(previous,until));
    }
    public static long interval(String endpoint,long base){
        long jitter=ThreadLocalRandom.current().nextLong(0,Math.max(2,base/10));
        return Math.max(base,remaining(endpoint))+jitter;
    }
    public static long interval(long base){
        long jitter=ThreadLocalRandom.current().nextLong(0,Math.max(2,base/10));
        return Math.max(base,remaining())+jitter;
    }
    private static String path(String endpoint){
        String path=endpoint==null?"":endpoint.toLowerCase(java.util.Locale.ROOT);
        int query=path.indexOf('?');if(query>=0)path=path.substring(0,query);
        int slash=path.lastIndexOf('/');if(slash>=0)path=path.substring(slash+1);
        return path;
    }
    public static boolean poll(String endpoint){
        switch(path(endpoint)){
            case "check_order_status.php": case "get_pickup_order_status.php":
            case "customer_get_active_orders.php": case "getbalance.php":
            case "driver_dashboard_native.php": case "driver_trip_realtime.php":
            case "driver_navigation_state.php": case "smart_waiting.php":
            case "driver_chat_notification_status.php": case "customer_chat_notification_status.php":
            case "get_driver_chat_updates.php": case "get_customer_chat_updates.php":
            case "customer_connection_status.php": case "driver_api_health.php":
            return true; default:return false;
        }
    }
}
