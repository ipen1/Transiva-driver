package com.transiva.app;
/** Transport pacing only. No route, fare, crypto or trip state mutation. */
final class RealtimePolicyV120 {
    static final long FULL_REFRESH_MS=15000L;
    static final long LIVE_BUDGET_MS=4500L;
    private RealtimePolicyV120(){}
    static long chatInterval(long base,int idle){
        return Math.min(30000L,base+Math.min(3,Math.max(0,idle))*5000L);
    }
    static boolean compactAllowed(long now,long lastFull,boolean assigned,boolean disabled){
        return !disabled&&assigned&&lastFull>0&&now>=lastFull&&now-lastFull<FULL_REFRESH_MS;
    }
    static long initialJitter(){return java.util.concurrent.ThreadLocalRandom.current().nextLong(100L,850L);}
    static boolean stationary(float speed,float distance,float accuracy,long sinceAck){
        return speed>=0f&&speed<0.8f&&distance>=0f&&distance<8f&&accuracy>0f&&accuracy<=35f&&sinceAck>=0&&sinceAck<10000L;
    }
}
