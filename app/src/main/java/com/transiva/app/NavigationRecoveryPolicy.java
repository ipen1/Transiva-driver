package com.transiva.app;
/** Monotonic bounded recovery timing, independent of whether old geometry is displayed. */
public final class NavigationRecoveryPolicy {
 private int failures; private long due,serverUntil; private boolean needed;
 public void reset(){failures=0;due=0;serverUntil=0;needed=false;}
 public void failed(long now){failed(now,0L);}
 public void failed(long now,long retryAfterMs){needed=true;failures=Math.min(6,failures+1);serverUntil=Math.max(serverUntil,now+Math.min(60000L,Math.max(0L,retryAfterMs)));due=Math.max(serverUntil,now+Math.min(30000,2000L*(1L<<(failures-1))));}
 public void require(long now){needed=true;if(due==0)due=now;}
 public void networkAvailable(long now){if(needed)due=Math.max(now,serverUntil);}
 public boolean due(long now){return needed&&now>=due;}
 public boolean needed(){return needed;}
}
