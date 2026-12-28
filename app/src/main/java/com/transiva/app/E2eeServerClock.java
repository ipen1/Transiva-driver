package com.transiva.app;

/** Trusted HTTPS response time, maintained atomically across chat UI and workers. */
final class E2eeServerClock {
    private long epoch, measured;
    synchronized void observe(long candidate,long monotonicMs) {
        if (candidate>=1600000000L && candidate<=4102444800L && (epoch==0 || monotonicMs>=measured)) {
            epoch=candidate;
            measured=monotonicMs;
        }
    }
    synchronized boolean fresh(long monotonicMs) {
        long age=monotonicMs-measured;
        return epoch>0 && age>=0 && age<=300000L;
    }
    synchronized long now(long monotonicMs,long wallSeconds) {
        return fresh(monotonicMs) ? epoch+(monotonicMs-measured)/1000L : wallSeconds;
    }
}
