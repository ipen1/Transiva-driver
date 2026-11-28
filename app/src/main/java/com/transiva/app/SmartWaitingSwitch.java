package com.transiva.app;

import android.app.Activity;
import android.location.Location;
import android.view.View;
import android.widget.Toast;
import android.widget.Button;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import com.transiva.app.driver.data.DriverApiClient;
import org.json.JSONObject;

final class SmartWaitingSwitch extends Button {
    interface Confirmed {
        void apply(String orderId, JSONObject waiting);
    }

    private final java.util.function.Supplier<Location> location;
    private JSONObject state;
    private boolean busy;

    SmartWaitingSwitch(Activity host, java.util.function.Supplier<Location> location) {
        super(host);
        this.location = location;
        setMinHeight(Math.round(44 * host.getResources().getDisplayMetrics().density));
        setTextColor(DriverThemeTokens.textPrimary(host));
        setTextSize(13);
        setAllCaps(false);
        setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        setStateListAnimator(null);
        setBackgroundTintList(null);
        setVisibility(View.GONE);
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
        boolean dark = DriverThemeTokens.isDark(getContext());
        int fill = running ? (dark ? 0xff12563d : 0xffd7f5e5) : (dark ? 0xff6a2632 : 0xffffe1e5);
        int ink = running ? (dark ? 0xffd4fae7 : 0xff12563d) : (dark ? 0xffffe4e7 : 0xff862437);
        GradientDrawable background = new GradientDrawable();
        background.setColor(fill);
        background.setCornerRadius(Math.round(13 * getResources().getDisplayMetrics().density));
        setBackground(new RippleDrawable(ColorStateList.valueOf(0x40000000), background, null));
        setTextColor(ink);
        boolean ready=control.optBoolean("ready");
        setEnabled(!busy && ready);
        String label = control.optString("label");
        setText(busy ? "Menyinkronkan waktu tunggu…"
                : !ready ? "Waktu tunggu · Menunggu konfirmasi merchant"
                : running ? "Tunggu ON · Ketuk untuk jeda" : "Tunggu OFF · Ketuk untuk mulai");
        setContentDescription(getText() + " · " + label);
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
