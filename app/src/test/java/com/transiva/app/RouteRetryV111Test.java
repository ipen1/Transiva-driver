package com.transiva.app;
import org.junit.Test;
import static org.junit.Assert.*;
public class RouteRetryV111Test {
    @Test public void respectsServerCooldownEvenAfterReconnect(){
        NavigationRecoveryPolicy p=new NavigationRecoveryPolicy();
        p.failed(1000,12000);p.networkAvailable(2000);
        assertFalse(p.due(12999));assertTrue(p.due(13000));
        p.reset();assertFalse(p.needed());
    }
    @Test public void capsRetryAndDoesNotUseItForAuthentication(){
        assertEquals(3000,StableRouteEngine.parseRouteRetry(503,"3"));
        assertEquals(60000,StableRouteEngine.parseRouteRetry(429,"999"));
        assertEquals(0,StableRouteEngine.parseRouteRetry(401,"30"));
        assertEquals(0,StableRouteEngine.parseRouteRetry(503,"invalid"));
    }
}
