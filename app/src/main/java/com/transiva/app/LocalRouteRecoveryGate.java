package com.transiva.app;
/** One extra local route evaluation per active target; never changes trip state. */
final class LocalRouteRecoveryGate {
    private String target="";private long due;private boolean used;
    void observe(String key,boolean pending,long now){
        if(!key.equals(target)){target=key;used=false;due=0;}
        if(!pending){due=0;return;}
        if(!used&&due==0)due=now+8000L;
    }
    boolean take(String key,long now,boolean allowed){
        if(!allowed||used||!key.equals(target)||due==0||now<due)return false;
        used=true;due=0;return true;
    }
}
