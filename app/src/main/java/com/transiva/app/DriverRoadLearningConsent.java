package com.transiva.app;

import android.content.Context;
import android.content.SharedPreferences;

/** Optional use of existing active-trip GPS for aggregated road suggestions.
 * Account-scoped, default OFF; never changes tracking, availability, fare or trip status. */
final class DriverRoadLearningConsent {
    private DriverRoadLearningConsent(){}
    private static SharedPreferences prefs(Context c){
        return c.getApplicationContext().getSharedPreferences("transiva_road_learning_v50",Context.MODE_PRIVATE);
    }
    private static String key(Context c){
        SessionManager s=new SessionManager(c);
        if(!s.isLoggedIn()||!"driver".equals(s.normalizeRole(s.getRole())))return "";
        String id=s.getId();if(id==null||id.isEmpty())id=s.getUserId();
        return id==null||id.isEmpty()?"":"consent_"+id;
    }
    static boolean enabled(Context c){synchronized(SessionManager.class){String k=key(c);return !k.isEmpty()&&prefs(c).getBoolean(k,false);}}
    static void set(Context c,boolean active){synchronized(SessionManager.class){String k=key(c);if(!k.isEmpty())prefs(c).edit().putBoolean(k,active).apply();}}
}
