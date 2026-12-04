package com.transiva.app;

import android.content.Context;
import android.content.SharedPreferences;

import com.transiva.app.driver.domain.DriverDashboardState;
import com.transiva.app.driver.domain.DriverOrder;

import java.util.HashMap;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;

/** Keeps actionable offers by source and order ID. Chat counts stay in their read repositories. */
public final class DriverBubbleOrders {
    private static final long MAX_OFFER_MS = 300_000;
    private static final String SEEN = "observed|";
    private static final String BATCH = "batch|";
    private static final String PREFS = "driver_bubble_offers_v1";

    private DriverBubbleOrders() {}

    static String account(Context context) {
        SessionManager session = new SessionManager(context);
        if (!session.isLoggedIn()) return "";
        String id = session.getId();
        if (id == null || id.isEmpty()) id = session.getUserId();
        return id != null && id.matches("[0-9]+") ? id : "";
    }

    static SharedPreferences prefs(Context context) {
        String account = account(context);
        return account.isEmpty() ? null : context.getSharedPreferences(PREFS + "_" + account, Context.MODE_PRIVATE);
    }

    private static String key(String id, String source) {
        if (id == null || id.trim().isEmpty()) return "";
        return ("pickup".equals(source) || "pickup_orders".equals(source) ? "pickup_orders" : "orders") + "|" + id.trim();
    }

    static boolean offer(Context context, String id, String source, long remainingMs) {
        return offer(context, id, source, remainingMs, 0);
    }

    static boolean offer(Context context, String id, String source, long remainingMs, long batch) {
        SharedPreferences prefs = prefs(context);
        String key = key(id, source);
        if (prefs == null || key.isEmpty() || remainingMs <= 0) return false;
        synchronized (prefs) {
            long now = System.currentTimeMillis();
            long previous = prefs.getLong(key, 0);
            long recorded = prefs.getLong(BATCH + key, 0);
            if (batch > 0 && batch < recorded || previous < -now && (recorded == 0 || batch <= recorded)) return false;
            long end = now + Math.min(remainingMs, MAX_OFFER_MS);
            prefs.edit().putLong(key, end).putLong(SEEN + key, now)
                    .putLong(BATCH + key, Math.max(batch, recorded)).apply();
            if (previous != end) DriverBubbleOverlayService.refreshBadge();
            return true;
        }
    }

    public static void resolve(Context context, String id, String source) {
        resolve(context, id, source, 0);
    }

    static void resolve(Context context, String id, String source, long batch) {
        SharedPreferences prefs = prefs(context);
        String key = key(id, source);
        if (prefs == null || key.isEmpty()) return;
        synchronized (prefs) {
            long now = System.currentTimeMillis();
            long recorded = prefs.getLong(BATCH + key, 0);
            if (batch > 0 && batch < recorded || prefs.getLong(key, 0) < -now && batch <= recorded) return;
            prefs.edit().putLong(key, -(now + MAX_OFFER_MS)).putLong(SEEN + key, now)
                    .putLong(BATCH + key, Math.max(batch, recorded)).apply();
            DriverBubbleOverlayService.refreshBadge();
        }
    }

    static void sync(Context context, DriverDashboardState state) {
        if (!state.online) return;
        for (DriverOrder order : state.activeOrders) resolve(context, order.id, order.source);
        for (DriverOrder offer : state.offers) {
            long batch = offer.raw.optLong("batch_no");
            if (offer.raw.optBoolean("queued")) resolve(context, offer.id, offer.source, batch);
            else offer(context, offer.id, offer.source, remainingMillis(offer.raw, offer.remainingSeconds), batch);
        }
    }

    static void reconcile(Context context, JSONArray offers, long requestedAt) {
        reconcile(context, offers, requestedAt, 0);
    }

    static void reconcile(Context context, JSONArray offers, long requestedAt, long serverNow) {
        SharedPreferences prefs = prefs(context);
        if (prefs == null || offers == null) return;
        long now = System.currentTimeMillis();
        Map<String, Long> live = new HashMap<>();
        Map<String, Long> batches = new HashMap<>();
        for (int i = 0; i < offers.length(); i++) {
            JSONObject row = offers.optJSONObject(i);
            if (row == null || row.optBoolean("queued")) continue;
            String key = key(row.optString("id"), row.optString("source"));
            long epoch = row.optLong("offer_expires_epoch");
            long remaining = serverNow > 0 && epoch > 0 && epoch < Long.MAX_VALUE / 1000
                    ? Math.max(0, Math.min(MAX_OFFER_MS, epoch * 1000L - serverNow))
                    : remainingMillis(row, row.optLong("remaining_seconds"));
            long batch = row.optLong("batch_no");
            if (!key.isEmpty() && remaining > 0 && batch >= batches.getOrDefault(key, 0L)) {
                live.put(key, now + remaining);
                batches.put(key, batch);
            }
        }
        boolean changed = false;
        synchronized (prefs) {
            SharedPreferences.Editor editor = prefs.edit();
            for (Map.Entry<String, ?> item : prefs.getAll().entrySet()) {
                String key = item.getKey();
                if (key.startsWith(SEEN) || key.startsWith(BATCH) || !(item.getValue() instanceof Long)
                        || (Long) item.getValue() <= 0 || live.containsKey(key)) continue;
                // A push arriving after the request was sent may be newer than its snapshot.
                if (prefs.getLong(SEEN + key, 0) >= requestedAt) continue;
                editor.remove(key).remove(SEEN + key).remove(BATCH + key);
                changed = true;
            }
            for (Map.Entry<String, Long> entry : live.entrySet()) {
                String key = entry.getKey();
                long previous = prefs.getLong(key, 0);
                long batch = batches.get(key);
                long recorded = prefs.getLong(BATCH + key, 0);
                if (prefs.getLong(SEEN + key, 0) >= requestedAt || batch > 0 && batch < recorded) continue;
                // Only an explicitly newer batch can reopen a resolved offer.
                if (previous < -now && batch <= recorded) continue;
                editor.putLong(key, entry.getValue()).putLong(SEEN + key, requestedAt)
                        .putLong(BATCH + key, Math.max(batch, recorded));
                changed = true;
            }
            if (changed) editor.apply();
        }
        if (changed) DriverBubbleOverlayService.refreshBadge();
    }

    private static long remainingMillis(JSONObject row, long seconds) {
        long epoch = row.optLong("offer_expires_epoch");
        if (epoch > 0 && epoch < Long.MAX_VALUE / 1000) {
            return Math.max(0, Math.min(MAX_OFFER_MS, epoch * 1000L - System.currentTimeMillis()));
        }
        String expiry = row.optString("offer_expired_at");
        if (expiry.isEmpty()) return Math.max(0, Math.min(300, seconds)) * 1000L;
        return PushExpiryPolicy.remainingMillis(java.util.Collections.singletonMap("offer_expired_at", expiry),
                System.currentTimeMillis(), false);
    }

    static int count(Context context) {
        SharedPreferences prefs = prefs(context);
        if (prefs == null) return 0;
        synchronized (prefs) {
            long now = System.currentTimeMillis();
            int count = 0;
            SharedPreferences.Editor expired = null;
            for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
                if (entry.getKey().startsWith(SEEN) || entry.getKey().startsWith(BATCH) || !(entry.getValue() instanceof Long)) continue;
                long end = (Long) entry.getValue();
                if (end > now) count++;
                else if (Math.abs(end) <= now) {
                    if (expired == null) expired = prefs.edit();
                    expired.remove(entry.getKey()).remove(SEEN + entry.getKey()).remove(BATCH + entry.getKey());
                }
            }
            if (expired != null) expired.apply();
            return count;
        }
    }

    static boolean contains(Context context, String id, String source) {
        SharedPreferences prefs = prefs(context);
        return prefs != null && prefs.getLong(key(id, source), 0) > System.currentTimeMillis();
    }
}
