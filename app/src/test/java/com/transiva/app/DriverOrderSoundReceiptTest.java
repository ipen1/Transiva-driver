package com.transiva.app;

import org.junit.Test;
import java.util.HashMap;
import java.util.Map;
import static org.junit.Assert.*;

public class DriverOrderSoundReceiptTest {
    @Test public void offerTokenChangesDoNotChangeTheOrderIdentity() {
        Map<String, String> data = new HashMap<>();
        data.put("order_db_id", "364");
        data.put("source", "orders");
        data.put("action_token", "offer-a");
        String identity = DriverOrderSoundReceipt.identity("42", "PUBLIC-A", data);
        data.put("action_token", "offer-b");
        assertEquals(identity, DriverOrderSoundReceipt.identity("42", "364", data));
        assertNotEquals(identity, DriverOrderSoundReceipt.identity("43", "364", data));
        data.put("source", "pickup_orders");
        assertNotEquals(identity, DriverOrderSoundReceipt.identity("42", "364", data));
    }

    @Test public void onlyFollowupOffersGetTheOneSoundPolicy() {
        Map<String, String> data = new HashMap<>();
        data.put("order_db_id", "364");
        assertFalse(DriverOrderSoundReceipt.limitSound("", "PUBLIC-A", data, false));
        assertFalse(DriverOrderSoundReceipt.limitSound("364", "PUBLIC-A", data, false));
        assertTrue(DriverOrderSoundReceipt.limitSound("363", "PUBLIC-A", data, false));
        assertTrue(DriverOrderSoundReceipt.limitSound("", "PUBLIC-A", data, true));
        data.put("single_order_sound", "1");
        assertTrue(DriverOrderSoundReceipt.limitSound(null, "PUBLIC-A", data, false));
    }
}
