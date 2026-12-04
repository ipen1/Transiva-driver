package com.transiva.app;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;

/** Keeps the trip toolbar in sync with the same actionable offers counted on Dashboard. */
final class DriverTripQueueBadge {
    private static final String QUEUE_LABEL = "Buka antrean order mengambang";
    private final Activity activity;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Long> simpel = new HashMap<>();
    private final DashboardOfferMonitor offers;
    private final Runnable tick = this::render;
    private final Runnable refreshContacts = this::loadContacts;
    private final SharedPreferences.OnSharedPreferenceChangeListener changes = (prefs, key) -> {
        main.removeCallbacks(tick);
        main.post(tick);
    };
    private final BroadcastReceiver simpelPush = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            main.removeCallbacks(refreshContacts);
            main.post(refreshContacts);
        }
    };
    private DriverUiScope scope;
    private SharedPreferences prefs;
    private ImageButton button;
    private TextView badge;
    private boolean loadingContacts;
    private boolean contactsDirty;
    private int renderedCount = -1;

    DriverTripQueueBadge(Activity activity) {
        this.activity = activity;
        offers = new DashboardOfferMonitor(activity, new SessionManager(activity));
    }

    View attach(ImageButton control) {
        button = control;
        FrameLayout container = new FrameLayout(activity);
        container.addView(control, new FrameLayout.LayoutParams(-1, -1));

        renderedCount = -1;
        badge = new TextView(activity);
        badge.setGravity(Gravity.CENTER);
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(11);
        badge.setTypeface(null, Typeface.BOLD);
        badge.setIncludeFontPadding(false);
        badge.setMaxLines(1);
        badge.setMinWidth(dp(18));
        badge.setPadding(dp(4), 0, dp(4), 0);
        badge.setBackground(DriverNavigationUi.roundRect(0xff176cdb, dp(10)));
        badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        container.addView(badge, new FrameLayout.LayoutParams(-2, dp(18), Gravity.TOP | Gravity.END));
        render();
        return container;
    }

    void resume() {
        if (scope != null) return;
        scope = new DriverUiScope(activity);
        prefs = DriverBubbleOrders.prefs(activity);
        if (prefs != null) prefs.registerOnSharedPreferenceChangeListener(changes);
        ContextCompat.registerReceiver(activity, simpelPush,
                new IntentFilter(DashboardOfferForeground.ACTION_SIMPEL_REQUEST), ContextCompat.RECEIVER_NOT_EXPORTED);
        offers.start();
        render();
        loadContacts();
    }

    void pause() {
        if (scope == null) return;
        activity.unregisterReceiver(simpelPush);
        if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(changes);
        prefs = null;
        offers.stop();
        scope.close();
        scope = null;
        loadingContacts = false;
        contactsDirty = false;
        simpel.clear();
        main.removeCallbacksAndMessages(null);
    }

    private void render() {
        main.removeCallbacks(tick);
        if (badge == null) return;
        int count = 0;
        if (scope != null && scope.alive() && DriverBubbleController.driverOnline(activity)) {
            long now = System.currentTimeMillis() / 1000L;
            simpel.values().removeIf(expires -> expires <= now);
            count = DriverBubbleOrders.count(activity) + simpel.size();
        }
        if (renderedCount != count) {
            renderedCount = count;
            badge.setText(count > 99 ? "99+" : String.valueOf(count));
            badge.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
            button.setContentDescription(count > 0 ? QUEUE_LABEL + ", " + count + " tawaran aktif" : QUEUE_LABEL);
        }
        if (count > 0) main.postDelayed(tick, 1000L);
    }

    private void loadContacts() {
        DriverUiScope active = scope;
        if (active == null || !active.alive()) return;
        if (!DriverBubbleController.driverOnline(activity)) {
            simpel.clear();
            scheduleContacts(20_000L);
            return;
        }
        if (loadingContacts) {
            contactsDirty = true;
            return;
        }
        loadingContacts = true;
        if (!active.execute(() -> {
            JSONArray contacts = null;
            try {
                JSONObject reply = DriverMessageApi.post(new SessionManager(activity),
                        DriverApiConfig.BASE_URL + "transsend_contact.php",
                        new JSONObject().put("action", "list"), active.owner);
                if (reply.optBoolean("success")) contacts = reply.optJSONArray("contacts");
            } catch (Exception ignored) {
                // Retain verified requests until the next snapshot or their expiry.
            }
            JSONArray latest = contacts;
            active.post(() -> finishContacts(latest));
        })) finishContacts(null);
    }

    private void finishContacts(JSONArray contacts) {
        loadingContacts = false;
        if (contacts != null) {
            simpel.clear();
            long now = System.currentTimeMillis() / 1000L;
            for (int i = 0; i < contacts.length(); i++) {
                JSONObject request = contacts.optJSONObject(i);
                if (DashboardSimpelRequests.actionable(request, now)) {
                    simpel.put(request.optString("id"), request.optLong("expires_epoch"));
                }
            }
            render();
        }
        scheduleContacts(contactsDirty ? 0L : WaveLoadGuard.jitter(simpel.isEmpty() ? 20_000L : 6_000L));
        contactsDirty = false;
    }

    private void scheduleContacts(long delay) {
        main.removeCallbacks(refreshContacts);
        main.postDelayed(refreshContacts, delay);
    }

    private int dp(int value) { return DriverResponsiveUi.dp(activity, value); }
}
