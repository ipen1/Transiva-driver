package com.transiva.app;

import android.os.SystemClock;
import java.util.LinkedHashMap;

/** V11.1: bounded per-endpoint read breaker. No global gate for writes. */
public final class DriverCircuitBreaker {
    private static final int THRESHOLD=3;
    private static final long IDLE_MS=60_000L;
    private static final LinkedHashMap<String,State> STATES=new LinkedHashMap<>(32,0.75f,true);
    private static final class State { int count; long last,until; }
    private DriverCircuitBreaker(){}
    private static String key(String endpoint){
        String s=endpoint==null?"":endpoint.toLowerCase(java.util.Locale.ROOT);
        int q=s.indexOf('?');if(q>=0)s=s.substring(0,q);
        int slash=s.lastIndexOf('/');return s.substring(slash+1);
    }
    public static synchronized boolean allowRequest(String endpoint){return remainingMs(endpoint)==0;}
    public static synchronized long remainingMs(String endpoint){
        State s=STATES.get(key(endpoint));return s==null?0:Math.max(0L,s.until-SystemClock.elapsedRealtime());
    }
    public static synchronized void onSuccess(String endpoint){STATES.remove(key(endpoint));}
    public static synchronized void onFailure(String endpoint,int status){
        if(status!=0&&status!=429&&status<500)return;
        long now=SystemClock.elapsedRealtime();String k=key(endpoint);
        State s=STATES.get(k);
        if(s==null){s=new State();STATES.put(k,s);}
        if(now-s.last>IDLE_MS)s.count=0;
        s.last=now;s.count=Math.min(6,s.count+1);
        if(s.count>=THRESHOLD)s.until=Math.max(s.until,now+Math.min(8000L,1000L<<(s.count-THRESHOLD+1)));
        while(STATES.size()>128)STATES.remove(STATES.keySet().iterator().next());
    }
}
