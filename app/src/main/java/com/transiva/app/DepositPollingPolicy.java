package com.transiva.app;
/** Foreground cadence; wall-clock changes cannot increase request rate. */
final class DepositPollingPolicy {
    private String invoiceId = "";
    private long since;
    private int failures;
    void invoice(String id, long now) {
        if (!id.equals(invoiceId)) { invoiceId=id; since=now; failures=0; }
    }
    void success() { failures=0; }
    long delay(long now, boolean pending) {
        long base=failures>0? Math.min(120000L,10000L << Math.min(4,failures))
                : pending?30000L:now-since<60000L?10000L:now-since<180000L?20000L:30000L;
        return Math.min(120000L,base+java.util.concurrent.ThreadLocalRandom.current().nextLong(0,Math.max(1,base/5)));
    }
    long failed(long now) { failures=Math.min(8,failures+1);return delay(now,true); }
}
