package com.transiva.app;

import java.util.Arrays;
import java.util.Locale;

/** Display-only route selection; does not change trip actions or fare calculation. */
final class CustomerTripRoutePolicy {
    private CustomerTripRoutePolicy(){}
    static boolean usesSharedProfile(String source,String orderType){
        String type=orderType==null?"":orderType.trim().toLowerCase(Locale.ROOT);
        return (source!=null&&source.contains("pickup"))||Arrays.asList("transride","transbike","transcar","ride","bike","motor","car","transshop","transtitip","shop","titip","transsend","pickup","trans simpel","transsimpel","mobil").contains(type);
    }
    static String visualProfile(String active,String vehicle){
        if("car".equals(active)||"motor".equals(active))return active;
        return "car".equalsIgnoreCase(vehicle)||"mobil".equalsIgnoreCase(vehicle)?"car":"motor";
    }
    static boolean pendingStop(String state){
        return !Arrays.asList("arrived","cancelled","canceled","skipped").contains(state);
    }
}
