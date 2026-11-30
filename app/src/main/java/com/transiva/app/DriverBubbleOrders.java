package com.transiva.app;

import android.content.Context;
import android.content.SharedPreferences;

import com.transiva.app.driver.domain.DriverDashboardState;
import com.transiva.app.driver.domain.DriverOrder;

import java.util.Map;

/** Keeps actionable offers by source and order ID. Chat counts stay in their read repositories. */
public final class DriverBubbleOrders {
    private static final long MAX_OFFER_MS = 300_000;
    private static final String SEEN = "observed|";
    private static final String PREFS = "driver_bubble_offers_v1";

    private DriverBubbleOrders() {}

    static String account(Context context) {
        SessionManager session = new SessionManager(context);
        if (!session.isLoggedIn()) return "";
        String id = session.getId();
        if (id == null || id.isEmpty()) id = session.getUserId();
        return id != null && id.matches("[0-9]+") ? id : "";
    }

    private static SharedPreferences prefs(Context context) {
        String account = account(context);
        return account.isEmpty() ? null : context.getSharedPreferences(PREFS + "_" + account, Context.MODE_PRIVATE);
    }

    private static String key(String id, String source) {
        if (id == null || id.trim().isEmpty()) return "";
        return ("pickup".equals(source) || "pickup_orders".equals(source) ? "pickup_orders" : "orders") + "|" + id.trim();
    }

    static boolean offer(Context context, String id, String source, long remainingMs) {
        SharedPreferences prefs = prefs(context);
        String key = key(id, source);
        if (prefs == null || key.isEmpty() || remainingMs <= 0) return false;
        synchronized (prefs) {
            long now = System.currentTimeMillis();
            long previous = prefs.getLong(key, 0);
            if (previous < 0 && -previous > now) return false;
            long end = now + Math.min(remainingMs, MAX_OFFER_MS);
            prefs.edit().putLong(key, end).putLong(SEEN + key, now).apply();
            if (previous != end) DriverBubbleOverlayService.refreshBadge();
            return true;
        }
    }

    public static void resolve(Context context, String id, String source) {
        SharedPreferences prefs = prefs(context);
        String key = key(id, source);
        if (prefs == null || key.isEmpty()) return;
        synchronized (prefs) {
            long now = System.currentTimeMillis();
            if (prefs.getLong(key, 0) < -now) return;
            // Suppress delayed pushes from the same offer after confirmed assignment or reservation.
            prefs.edit().putLong(key, -(now + MAX_OFFER_MS)).remove(SEEN + key).apply();
            DriverBubbleOverlayService.refreshBadge();
        }
    }

    static void sync(Context context, DriverDashboardState state) {
        if (!state.online) return;
        for (DriverOrder order : state.activeOrders) resolve(context, order.id, order.source);
        for (DriverOrder offer : state.offers) {
            if (offer.raw.optBoolean("queued")) resolve(context, offer.id, offer.source);
            else offer(context, offer.id, offer.source, offer.remainingSeconds * 1000L);
        }
    }

    static void reconcile(Context context, org.json.JSONArray offers, long requestedAt) {
        SharedPreferences prefs = prefs(context);
        if (prefs == null || offers == null) return;
        java.util.Set<String> live = new java.util.HashSet<>();
        for (int i = 0; i < offers.length(); i++) {
            org.json.JSONObject row = offers.optJSONObject(i);
            if (row == null) continue;
            String id = row.optString("id"), source = row.optString("source");
            if (!row.optBoolean("queued") && row.optLong("remaining_seconds") > 0) live.add(key(id, source));
        }
        boolean changed = false;
        synchronized (prefs) {
            SharedPreferences.Editor editor = prefs.edit();
            for (Map.Entry<String, ?> item : prefs.getAll().entrySet()) {
                String key = item.getKey();
                if (key.startsWith(SEEN) || !(item.getValue() instanceof Long)
                        || (Long) item.getValue() <= 0 || live.contains(key)) continue;
                // A push arriving after the request was sent may be newer than its snapshot.
                if (prefs.getLong(SEEN + key, 0) >= requestedAt) continue;
                editor.remove(key).remove(SEEN + key);
                changed = true;
            }
            if (changed) editor.apply();
        }
        if (changed) DriverBubbleOverlayService.refreshBadge();
    }

    static int count(Context context) {
        SharedPreferences prefs = prefs(context);
        if (prefs == null) return 0;
        synchronized (prefs) {
            long now = System.currentTimeMillis();
            int count = 0;
            SharedPreferences.Editor expired = null;
            for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
                if (entry.getKey().startsWith(SEEN) || !(entry.getValue() instanceof Long)) continue;
                long end = (Long) entry.getValue();
                if (end > now) count++;
                else if (Math.abs(end) <= now) {
                    if (expired == null) expired = prefs.edit();
                    expired.remove(entry.getKey()).remove(SEEN + entry.getKey());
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
