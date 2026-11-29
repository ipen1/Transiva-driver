package com.transiva.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Map;

/** Persists the sound decision across dismissals, offer cycles and process restarts. */
final class DriverOrderSoundReceipt {
    private static final String PREFS = "driver_order_sound_receipts_v1";
    private static final long RETENTION_MS = 7 * 24 * 60 * 60 * 1000L;
    private final SharedPreferences receipts;
    private final String key;
    private final long now;
    final boolean oneSound;
    final boolean alreadyAlerted;

    private DriverOrderSoundReceipt(SharedPreferences receipts, String key, long now,
                                    boolean oneSound, boolean alreadyAlerted) {
        this.receipts = receipts;
        this.key = key;
        this.now = now;
        this.oneSound = oneSound;
        this.alreadyAlerted = alreadyAlerted;
    }

    static DriverOrderSoundReceipt load(Context context, String orderId, Map<String, String> data) {
        SessionManager session = new SessionManager(context);
        String key = identity(session.getUserId(), orderId, data);
        if (key.isEmpty()) return null;
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long saved = prefs.getLong(key, 0);
        boolean seen = saved != 0 && now - Math.abs(saved) < RETENTION_MS;
        boolean single = limitSound(session.get("current_order_id"), orderId, data, seen && saved < 0);
        return new DriverOrderSoundReceipt(prefs, key, now, single, seen);
    }

    static String identity(String account, String orderId, Map<String, String> data) {
        String id = canonicalId(orderId, data);
        String source = value(data, "source");
        if ("pickup".equals(source)) source = "pickup_orders";
        if (!"pickup_orders".equals(source)) source = "orders";
        return account == null || account.isEmpty() || id.isEmpty() ? "" : account + "|" + source + "|" + id;
    }

    static boolean limitSound(String activeOrder, String orderId, Map<String, String> data, boolean limitedBefore) {
        String active = activeOrder == null ? "" : activeOrder.trim();
        return limitedBefore || "1".equals(value(data, "single_order_sound"))
                || (!active.isEmpty() && !active.equals(canonicalId(orderId, data)) && !active.equals(orderId));
    }

    private static String canonicalId(String orderId, Map<String, String> data) {
        String id = value(data, "order_db_id");
        return id.isEmpty() && orderId != null ? orderId.trim() : id;
    }

    int notificationId() {
        return ("driver-followup|" + key).hashCode() & Integer.MAX_VALUE;
    }

    // Call only after Android accepts the notification, so a failed post can be retried.
    void posted() {
        SharedPreferences.Editor edit = receipts.edit();
        Map<String, ?> all = receipts.getAll();
        if (all.size() > 100) {
            for (Map.Entry<String, ?> entry : all.entrySet()) {
                if (entry.getValue() instanceof Long
                        && now - Math.abs((Long) entry.getValue()) >= RETENTION_MS) {
                    edit.remove(entry.getKey());
                }
            }
        }
        edit.putLong(key, oneSound ? -now : now).apply();
    }

    private static String value(Map<String, String> data, String key) {
        String value = data == null ? null : data.get(key);
        return value == null ? "" : value.trim();
    }
}
