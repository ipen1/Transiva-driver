package com.transiva.app;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class AgreedRouteSnapshotV84Test {
    private static final String H="aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private JSONObject snapshot(String inner,JSONArray xy)throws Exception{
        return new JSONObject().put("route_hash",H).put("version",2).put("route",new JSONObject()
                .put("transiva",new JSONObject().put("route_hash",inner).put("connector_ids",new JSONArray().put(7)))
                .put("routes",new JSONArray().put(new JSONObject().put("geometry",new JSONObject().put("coordinates",xy)))));
    }
    @Test public void validatesAgreedHashAndAllVertices()throws Exception{
        JSONArray coords=new JSONArray().put(new JSONArray().put(120.1).put(-.7)).put(new JSONArray().put(120.15).put(-.8));
        AgreedRouteSnapshotV84 ref=AgreedRouteSnapshotV84.parse(snapshot(H,coords));
        assertNotNull(ref);assertEquals(H+"|2",ref.key);assertEquals(0xFF16A34A,ref.activeColor);
        assertNull(AgreedRouteSnapshotV84.parse(snapshot("different",coords)));
        coords.put(new JSONArray().put(999).put(-.8));
        assertNull(AgreedRouteSnapshotV84.parse(snapshot(H,coords)));
    }
}
