package com.transiva.app;

import android.os.SystemClock;
import java.net.HttpURLConnection;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.ThreadLocalRandom;

/** Process-local advisory backoff for explicitly read-only polls. Never retries a write. */
public final class SmartTrafficV103 {
    private static final AtomicLong UNTIL=new AtomicLong();
    private static final java.util.concurrent.ConcurrentHashMap<String,AtomicLong> LOCAL=new java.util.concurrent.ConcurrentHashMap<>();
    private static final AtomicLong IDLE_HINT_UNTIL=new AtomicLong();
    private static boolean idleNotice(String endpoint){
        String name=path(endpoint);
        return "get_customer_chat_updates.php".equals(name)||"get_driver_chat_updates.php".equals(name);
    }
    private SmartTrafficV103(){}
    // Process-local coordination: identity-scoped, bounded, no cached payloads.
    private static final java.util.LinkedHashMap<String,Lease> ACTIVE=new java.util.LinkedHashMap<>();
    private static final java.util.LinkedHashMap<String,Long> LAST_OK=new java.util.LinkedHashMap<>();
    public static final class Lease implements AutoCloseable {
        private final String key;
        private Lease(String key){this.key=key;}
        public void success(){synchronized(ACTIVE){if(ACTIVE.get(key)==this){
            LAST_OK.put(key,SystemClock.elapsedRealtime());
            while(LAST_OK.size()>256)LAST_OK.remove(LAST_OK.keySet().iterator().next());
        }}}
        @Override public void close(){synchronized(ACTIVE){if(ACTIVE.get(key)==this)ACTIVE.remove(key);}}
    }
    public static Lease claim(String channel,String account,String entity,long minimumGap){
        if(account==null||account.isEmpty()||entity==null||entity.isEmpty())return null;
        String key=channel.length()+":"+channel+account.length()+":"+account+entity;
        synchronized(ACTIVE){
            Long last=LAST_OK.get(key);
            if(ACTIVE.containsKey(key)||ACTIVE.size()>=256||
                (last!=null&&SystemClock.elapsedRealtime()-last<minimumGap))return null;
            Lease lease=new Lease(key);ACTIVE.put(key,lease);return lease;
        }
    }

    public static long remaining(){return Math.max(0L,UNTIL.get()-SystemClock.elapsedRealtime());}
    public static int retrySeconds(HttpURLConnection c,int body){
        int seconds=body;
        try{seconds=Math.max(seconds,Integer.parseInt(c.getHeaderField("Retry-After").trim()));}catch(Exception ignored){}
        return Math.max(0,Math.min(60,seconds));
    }
    public static long remaining(String endpoint){
        String name=path(endpoint);
        AtomicLong local=LOCAL.get(name);
        long endpointWait=local==null?0L:Math.max(0L,local.get()-SystemClock.elapsedRealtime());
        // Health and live trip use their own endpoint deadline: a background outage
        // must not indefinitely postpone the next real recovery probe.
        long global=remaining();
        if(isLive(name))global=Math.min(global,2000L);
        return Math.max(global,endpointWait);
    }
    private static boolean isLive(String name){
        return "customer_connection_status.php".equals(name)||"driver_api_health.php".equals(name)
            ||"check_order_status.php".equals(name)||"get_pickup_order_status.php".equals(name)
            ||"driver_trip_realtime.php".equals(name)||"driver_navigation_state.php".equals(name);
    }
    public static long endpointRemaining(String endpoint){
        AtomicLong local=LOCAL.get(path(endpoint));
        return local==null?0L:Math.max(0L,local.get()-SystemClock.elapsedRealtime());
    }
    public static void recovered(String endpoint){
        AtomicLong local=LOCAL.get(path(endpoint));if(local!=null)local.set(0L);
        if(isLive(path(endpoint)))UNTIL.set(0L);
    }
    public static long recoveryInterval(String endpoint,long base){
        return interval(endpoint,Math.max(1500L,base));
    }
    public static boolean databaseBusy(HttpURLConnection c,String code){
        String scope=c.getHeaderField("X-Transiva-Traffic-Scope");
        if("endpoint".equalsIgnoreCase(scope))return false;
        String state=c.getHeaderField("X-Transiva-DB-State");
        return "database".equalsIgnoreCase(scope)||"DATABASE_CONNECTION_FAILED".equals(code)
            ||"busy".equalsIgnoreCase(state)||"unavailable".equalsIgnoreCase(state)||"degraded".equalsIgnoreCase(state);
    }
    public static void observe(HttpURLConnection c,int status,int body){
        observe(c,status,body,"",null);
    }
    public static void observe(HttpURLConnection c,int status,int body,String code,String endpoint){
        if(status==200&&idleNotice(endpoint)){
            try{
                if("1000".equals(c.getHeaderField("X-Transiva-Idle-Poll-Jitter-Ms")))
                    IDLE_HINT_UNTIL.set(SystemClock.elapsedRealtime()+60000L);
                else IDLE_HINT_UNTIL.set(0L);
            }catch(Exception ignored){}
        }
        if(status!=503&&status!=429)return;
        int seconds=retrySeconds(c,body);
        if(seconds<=0)return;
        AtomicLong target;
        if(status==503&&databaseBusy(c,code)){
            target=UNTIL;
            if(poll(endpoint))extend(localDeadline(path(endpoint)),seconds);
        }
        else if(poll(endpoint))target=localDeadline(path(endpoint));
        else return;
        extend(target,seconds);
    }
    private static void extend(AtomicLong target,int seconds){
        long until=SystemClock.elapsedRealtime()+seconds*1000L;
        long previous;
        do{previous=target.get();if(previous>=until)return;}while(!target.compareAndSet(previous,until));
    }
    private static AtomicLong localDeadline(String key){
        AtomicLong existing=LOCAL.get(key);if(existing!=null)return existing;
        AtomicLong candidate=new AtomicLong();existing=LOCAL.putIfAbsent(key,candidate);
        return existing==null?candidate:existing;
    }
    public static long interval(String endpoint,long base){
        long jitter=ThreadLocalRandom.current().nextLong(0,Math.max(2,base/10));
        long extra=idleNotice(endpoint)&&IDLE_HINT_UNTIL.get()>SystemClock.elapsedRealtime()
            ?ThreadLocalRandom.current().nextLong(0,1001):0L;
        return Math.max(base,remaining(endpoint))+jitter+extra;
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
            case "driver_order_signal.php": case "getchat.php":
            return true; default:return false;
        }
    }
}
