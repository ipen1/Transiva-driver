package com.transiva.app;

import android.content.Context;
import android.os.SystemClock;
import java.util.concurrent.ConcurrentHashMap;

/** Small process-local gate that prevents several fallback pollers from firing together. */
public final class DriverPollingCoordinator {
    private static final ConcurrentHashMap<String,Long> LAST=new ConcurrentHashMap<>();
    private DriverPollingCoordinator(){}

    public static long interval(Context c,long baseMs){
        return DevicePerformanceProfile.scalePolling(c,baseMs);
    }

    public static boolean allow(String channel,long minGapMs){
        String key=channel==null?"default":channel;
        long now=SystemClock.elapsedRealtime();
        synchronized(LAST){
            Long last=LAST.get(key);
            if(last!=null && now-last<Math.max(250L,minGapMs)) return false;
            if(LAST.size()>=256&&!LAST.containsKey(key))LAST.entrySet().removeIf(e->now-e.getValue()>120000L);
            if(LAST.size()>=256&&!LAST.containsKey(key))return true;
            LAST.put(key,now); return true;
        }
    }

    public static void signalRealtime(String channel){
        if(channel!=null)synchronized(LAST){if(LAST.size()<256||LAST.containsKey(channel))LAST.put(channel,SystemClock.elapsedRealtime());}
    }
}
