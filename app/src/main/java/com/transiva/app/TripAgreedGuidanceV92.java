package com.transiva.app;
import org.json.*;
import java.util.*;
/** Geometry-only handoff for the assigned delivery. Does not set a trip status or fare. */
final class TripAgreedGuidanceV92 {
    private TripAgreedGuidanceV92(){}
    static StableRouteEngine.RouteSet seed(JSONObject order,String mode,String profile,double lat,double lng,double targetLat,double targetLng){
        if(order==null||!NavigationTargetPolicy.delivery(order)||!"delivery".equals(mode)||order.optBoolean("local_route_revoked"))return null;
        JSONObject snap=order.optJSONObject("server_route");
        AgreedRouteSnapshotV84 agreed=AgreedRouteSnapshotV84.parse(snap);
        if(agreed==null||!snap.has("navigation_revoked")||!NavigationTargetPolicy.valid(lat,lng))return null;
        try{
            JSONObject body=new JSONObject(snap.getJSONObject("route").toString());
            JSONObject meta=body.getJSONObject("transiva");
            if(!profile.equals(meta.optString("used_profile",meta.optString("requested_profile"))))return null;
            JSONObject route=body.getJSONArray("routes").getJSONObject(0);
            if(route.getJSONArray("legs").length()!=1)return null;
            JSONArray end=agreed.coordinates.getJSONArray(agreed.coordinates.length()-1);
            if(NavigationGeometry.meters(targetLat,targetLng,end.getDouble(1),end.getDouble(0))>100)return null;
            route.put("transiva_route_metadata",meta);route.remove("transiva_sync_token");
            body.put("routes",new JSONArray().put(route));
            StableRouteEngine.Result result=StableRouteEngine.parseRoutes(body).get(0);
            if(NavigationGeometry.distanceTo(result.latLngPoints,lat,lng)>45)return null;
            result.roadPolicy=42;
            return new StableRouteEngine.RouteSet(Collections.singletonList(result),profile,profile,false);
        }catch(Exception invalid){return null;}
    }
}
