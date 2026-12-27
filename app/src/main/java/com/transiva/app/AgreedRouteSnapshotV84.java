package com.transiva.app;

import org.json.JSONArray;
import org.json.JSONObject;

/** Read-only reference from the priced order. Live GPS navigation remains independent. */
final class AgreedRouteSnapshotV84 {
    final String key;
    final JSONArray coordinates;
    final int referenceColor, activeColor;
    private AgreedRouteSnapshotV84(String key,JSONArray coordinates,int rgb){
        this.key=key;this.coordinates=coordinates;this.referenceColor=0xAA000000|rgb;this.activeColor=0xFF000000|rgb;
    }
    static AgreedRouteSnapshotV84 parse(JSONObject snapshot){
        if(snapshot==null||snapshot.optBoolean("navigation_revoked"))return null;
        String hash=snapshot.optString("route_hash");
        if(!hash.matches("[a-f0-9]{64}"))return null;
        JSONObject body=snapshot.optJSONObject("route");
        if(body==null)return null;
        JSONObject meta=body.optJSONObject("transiva");
        if(meta!=null&&meta.has("route_hash")&&!hash.equals(meta.optString("route_hash")))return null;
        JSONArray routes=body.optJSONArray("routes");JSONObject first=routes==null?null:routes.optJSONObject(0);
        JSONObject geometry=first==null?null:first.optJSONObject("geometry");
        JSONArray coords=geometry==null?null:geometry.optJSONArray("coordinates");
        if(coords==null||coords.length()<2||coords.length()>50000)return null;
        for(int i=0;i<coords.length();i++){
            JSONArray xy=coords.optJSONArray(i);
            if(xy==null||xy.length()<2||!NavigationTargetPolicy.valid(xy.optDouble(1,Double.NaN),xy.optDouble(0,Double.NaN)))return null;
        }
        JSONArray ids=meta==null?null:meta.optJSONArray("connector_ids");
        int color=ids!=null&&ids.length()>0?0x16A34A:meta!=null&&"google_routes".equals(meta.optString("engine"))?0xD97706:0x1673D9;
        return new AgreedRouteSnapshotV84(hash+"|"+snapshot.optLong("version",0),coords,color);
    }
}
