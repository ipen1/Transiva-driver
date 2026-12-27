package com.transiva.app;
/** Bounded local route reevaluation per active target. No trip status mutation. */
final class LocalRouteRecoveryGate {
    private String target="";private long due;private int attempts;
    void observe(String key,boolean pending,long now){
        if(!key.equals(target)){target=key;attempts=0;due=0;}
        if(!pending){due=0;return;}
        if(attempts<2&&due==0)due=now+(attempts==0?5000L:18000L);
    }
    boolean take(String key,long now,boolean allowed){
        if(!allowed||attempts>=2||!key.equals(target)||due==0||now<due)return false;
        attempts++;due=0;return true;
    }
}
