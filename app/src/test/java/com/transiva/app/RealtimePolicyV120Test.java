package com.transiva.app;
import org.junit.Test;
import static org.junit.Assert.*;
public class RealtimePolicyV120Test {
    @Test public void refreshIsBounded() {
        assertTrue(RealtimePolicyV120.compactAllowed(14999,1,true,false));
        assertFalse(RealtimePolicyV120.compactAllowed(15001,1,true,false));
        assertFalse(RealtimePolicyV120.compactAllowed(2,1,false,false));
        assertFalse(RealtimePolicyV120.compactAllowed(2,1,true,true));
    }
    @Test public void idlePollingAndGpsBoundaries() {
        assertEquals(10000L,RealtimePolicyV120.chatInterval(10000,0));
        assertEquals(30000L,RealtimePolicyV120.chatInterval(15000,10));
        assertTrue(RealtimePolicyV120.stationary(.2f,2f,5f,9000));
        assertFalse(RealtimePolicyV120.stationary(1f,2f,5f,9000));
        assertFalse(RealtimePolicyV120.stationary(.2f,8f,5f,9000));
        assertFalse(RealtimePolicyV120.stationary(.2f,2f,5f,10000));
    }
}
