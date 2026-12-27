package com.transiva.app;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class TripAgreedGuidanceV92Test {
    private JSONObject order()throws Exception{
        String h="aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        JSONArray xy=new JSONArray().put(new JSONArray().put(120.10).put(-.70)).put(new JSONArray().put(120.11).put(-.70));
        JSONObject route=new JSONObject().put("geometry",new JSONObject().put("coordinates",xy)).put("distance",1112).put("duration",180).put("legs",new JSONArray().put(new JSONObject()));
        JSONObject body=new JSONObject().put("code","Ok").put("routes",new JSONArray().put(route)).put("transiva",new JSONObject().put("route_hash",h).put("used_profile","motor").put("connector_ids",new JSONArray().put(7)));
        return new JSONObject().put("status","on_delivery").put("server_route",new JSONObject().put("route_hash",h).put("navigation_revoked",false).put("route",body));
    }
    @Test public void exactDeliveryCanSeedButNotPickup()throws Exception{
        JSONObject o=order();
        assertNotNull(TripAgreedGuidanceV92.seed(o,"delivery","motor",-.70,120.105,-.70,120.11));
        assertNull(TripAgreedGuidanceV92.seed(o,"pickup","motor",-.70,120.105,-.70,120.11));
        assertNull(TripAgreedGuidanceV92.seed(o,"delivery","car",-.70,120.105,-.70,120.11));
        assertNull(TripAgreedGuidanceV92.seed(o,"delivery","motor",-.75,120.105,-.70,120.11));
        o.getJSONObject("server_route").put("navigation_revoked",true);
        assertNull(TripAgreedGuidanceV92.seed(o,"delivery","motor",-.70,120.105,-.70,120.11));
    }
}
