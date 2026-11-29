package com.transiva.app;

import android.app.Activity;
import android.location.Location;
import android.view.View;
import android.widget.Toast;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.view.Gravity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import com.transiva.app.driver.data.DriverApiClient;
import org.json.JSONObject;

final class SmartWaitingSwitch extends LinearLayout {
    interface Confirmed {
        void apply(String orderId, JSONObject waiting);
    }

    private final java.util.function.Supplier<Location> location;
    private JSONObject state;
    private boolean busy;
    private final TextView title;
    private final TextView badge;

    SmartWaitingSwitch(Activity host, java.util.function.Supplier<Location> location) {
        super(host);
        this.location = location;
        setGravity(Gravity.CENTER_VERTICAL);
        setMinimumHeight(dp(44));
        setPaddingRelative(dp(11), dp(4), dp(7), dp(4));
        setFocusable(true);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        GradientDrawable surface = DriverNavigationUi.roundRect(DriverThemeTokens.surfaceAlt(host), dp(13));
        surface.setStroke(dp(1), DriverThemeTokens.border(host));
        setBackground(new RippleDrawable(ColorStateList.valueOf(0x33086bff), surface, null));

        title = new TextView(host);
        title.setTextColor(DriverThemeTokens.textPrimary(host));
        title.setTextSize(13);
        title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(title, new LayoutParams(0, -2, 1));

        badge = new TextView(host);
        badge.setTextColor(0xffffffff);
        badge.setGravity(Gravity.CENTER);
        badge.setTextSize(11);
        badge.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        badge.setPaddingRelative(dp(10), dp(5), dp(10), dp(5));
        badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(badge, new LayoutParams(-2, -2));
        setVisibility(View.GONE);
    }

    void useTripDockStyle() {
        title.setVisibility(View.GONE);
        setMinimumHeight(dp(48));
        setPaddingRelative(dp(3), 0, dp(3), 0);
        setBackground(null);
    }

    void bind(JSONObject waiting) {
        state = waiting;
        JSONObject control = waiting == null ? null : waiting.optJSONObject("control");
        if (control == null) {
            setVisibility(View.GONE);
            return;
        }
        boolean running = !control.isNull("started_at") && control.optLong("started_at") > 0
                && control.isNull("ended_at");
        JSONObject point=control.optJSONObject("point");
        Location fix=location.get();
        boolean nearby=false;
        if (point!=null && fix!=null) {
            float[] distance=new float[1];
            Location.distanceBetween(fix.getLatitude(),fix.getLongitude(),
                    point.optDouble("lat"),point.optDouble("lng"),distance);
            nearby=distance[0]<=200;
        }
        setVisibility(running || nearby ? View.VISIBLE : View.GONE);
        boolean ready = control.optBoolean("ready");
        setEnabled(!busy && ready);
        title.setText(busy ? "Menyinkronkan waktu tunggu…" : ready
                ? "Waktu tunggu" : "Tunggu konfirmasi merchant");
        badge.setText(busy && title.getVisibility() == View.GONE ? "…" : running ? "●  ON" : "●  OFF");
        badge.setAlpha(ready ? 1f : .7f);
        badge.setBackground(DriverNavigationUi.roundRect(running ? 0xff126944 : 0xffa72b3a, dp(15)));
        setContentDescription(title.getText() + ", " + control.optString("label")
                + (ready && !busy ? (running ? ". Aktif. Ketuk untuk jeda." : ". Nonaktif. Ketuk untuk mulai.") : ""));
    }

    String tripStatus() {
        JSONObject control = state == null ? null : state.optJSONObject("control");
        if (getVisibility() != View.VISIBLE || control == null) return "";
        if (busy) return "Menyinkronkan…";
        return control.optBoolean("ready") ? "" : "Tunggu konfirmasi merchant";
    }

    @Override public CharSequence getAccessibilityClassName() {
        return android.widget.Button.class.getName();
    }

    private int dp(int size) {
        return Math.round(size * getResources().getDisplayMetrics().density);
    }

    void request(Activity host, SessionManager session, JSONObject order, Location fix, Confirmed confirmed) {
        JSONObject control = state == null ? null : state.optJSONObject("control");
        if (busy || control == null || order == null) return;
        boolean enable = !control.isNull("ended_at");
        bind(state);
        if (enable && fix == null) {
            Toast.makeText(host, "Tunggu sampai GPS akurat, lalu aktifkan kembali.", Toast.LENGTH_LONG).show();
            return;
        }
        String id = NavigationTargetPolicy.id(order);
        long dbId = order.optLong("id");
        String source = NavigationTargetPolicy.source(order);
        long waitingId = control.optLong("id");
        DriverApiClient client = new DriverApiClient(session);
        busy = true;
        bind(state);
        if (!DriverNetworkExecutor.executeOrderAction(() -> {
            JSONObject result = null;
            String error = "";
            try {
                JSONObject payload = new JSONObject().put("action", "set_waiting").put("source", source)
                        .put("order_id", id).put("order_db_id", dbId)
                        .put("session_id", waitingId).put("enabled", enable);
                if (fix != null) payload.put("driver_lat", fix.getLatitude()).put("driver_lng", fix.getLongitude());
                JSONObject response = client.post("smart_waiting.php", payload).body;
                result = response.optJSONObject("smart_waiting");
                if (!response.optBoolean("success") || result == null) {
                    throw new IllegalStateException(response.optString("message", "Waktu tunggu belum tersimpan."));
                }
            } catch (Exception failure) {
                error = CallPeerIdentity.first(failure.getMessage(), "Waktu tunggu belum tersimpan. Coba lagi.");
            }
            JSONObject verified = error.isEmpty() ? result : null;
            String message = error;
            host.runOnUiThread(() -> {
                try {
                    client.applyIfCurrent(() -> {
                        if (host.isFinishing() || host.isDestroyed()) return;
                        busy = false;
                        bind(verified == null ? state : verified);
                        if (verified != null) confirmed.apply(id, verified);
                        else Toast.makeText(host, message, Toast.LENGTH_LONG).show();
                    });
                } finally {
                    client.shutdown();
                }
            });
        })) {
            client.shutdown();
            busy = false;
            bind(state);
            Toast.makeText(host, "Coba aktifkan lagi sebentar.", Toast.LENGTH_SHORT).show();
        }
    }
}
