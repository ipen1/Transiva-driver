package com.transiva.app;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TripLiveRouteStatusTest {
    @Test public void updateStatusRequiresAnActualRequestAndExpiresDuringSlowLookups() {
        assertFalse(TripLiveRouteController.showUpdateStatus(false, 1000, 1000));
        assertTrue(TripLiveRouteController.showUpdateStatus(true, 1000, 1000));
        assertTrue(TripLiveRouteController.showUpdateStatus(true, 1000, 5999));
        assertFalse(TripLiveRouteController.showUpdateStatus(true, 1000, 6000));
        assertFalse(TripLiveRouteController.showUpdateStatus(true, 1000, 999));
    }
}
