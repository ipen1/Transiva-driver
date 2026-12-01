package com.transiva.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.gms.tasks.CancellationTokenSource;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class FoodGroupDriverActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable poll = () -> refresh(false);
    private DriverUiScope scope;
    private SessionManager session;
    private LinearLayout content;
    private String id = "", error = "";
    private JSONObject trip;
    private JSONArray trips;
    private boolean visible, busy;
    private CancellationTokenSource locationRequest;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        scope = new DriverUiScope(this);
        session = new SessionManager(this);
        String requested = getIntent().getStringExtra("group_trip_id");
        id = state == null ? (requested == null ? "" : requested) : state.getString("id", "");
        ScrollView scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int inset = Math.round(16 * getResources().getDisplayMetrics().density);
        content.setPadding(inset, inset, inset, inset);
        scroll.addView(content);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(scroll, (view, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.systemBars()
                            | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        setContentView(scroll);
        androidx.core.view.ViewCompat.requestApplyInsets(scroll);
        render();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String requested = intent.getStringExtra("group_trip_id");
        if (requested != null && !requested.equals(id)) {
            id = requested;
            trip = null;
            render();
            refresh(true);
        }
    }

    @Override protected void onResume() { super.onResume(); visible = true; refresh(true); }
    @Override protected void onPause() {
        visible = false;
        main.removeCallbacks(poll);
        if (locationRequest != null) {
            locationRequest.cancel();
            locationRequest = null;
            busy = false;
        }
        super.onPause();
    }
    @Override protected void onDestroy() {
        if (locationRequest != null) locationRequest.cancel();
        if (scope != null) scope.close();
        super.onDestroy();
    }
    @Override protected void onSaveInstanceState(Bundle state) { state.putString("id", id); super.onSaveInstanceState(state); }

    private void refresh(boolean showLoading) {
        if (visible) send(id.isEmpty() ? "list" : "get", 0, null, showLoading);
    }

    private void send(String action, int sequence, Location location, boolean showLoading) {
        if (busy) return;
        String requestId = id;
        JSONObject body = new JSONObject();
        try {
            body.put("action", action).put("id", id).put("sequence", sequence);
            if (location != null) body.put("driver_lat", location.getLatitude()).put("driver_lng", location.getLongitude());
        } catch (JSONException invalid) { return; }
        busy = true;
        main.removeCallbacks(poll);
        if (showLoading) { error = ""; render(); }
        if (!scope.execute(() -> {
            try {
                JSONObject response = DriverMessageApi.post(session, DriverApiConfig.BASE_URL + "food_group_trip.php", body, scope.owner);
                scope.post(() -> complete(requestId, response,
                        response.optBoolean("success") ? "" : response.optString("message", "Aksi belum tersimpan.")));
            } catch (Exception failure) {
                scope.post(() -> complete(requestId, null, "Koneksi gagal. Perbarui status sebelum mencoba lagi."));
            }
        })) complete(requestId, null, "Sistem sedang sibuk. Coba lagi.");
    }

    private void complete(String requestId, JSONObject response, String failure) {
        busy = false;
        if (!id.equals(requestId)) { refresh(true); return; }
        error = failure;
        if (response != null && failure.isEmpty()) {
            if (requestId.isEmpty()) trips = response.optJSONArray("trips");
            else trip = response.optJSONObject("trip");
        }
        render();
        if (visible) main.postDelayed(poll, 6000);
    }

    private void verifyLocation(String action, int sequence) {
        if (busy) return;
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 7302);
            error = "Izinkan lokasi presisi, lalu tekan tombol sekali lagi.";
            render();
            return;
        }
        busy = true;
        main.removeCallbacks(poll);
        error = "";
        render();
        String requestId = id;
        CancellationTokenSource request = new CancellationTokenSource();
        locationRequest = request;
        try {
            LocationServices.getFusedLocationProviderClient(this)
                    .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, request.getToken())
                    .addOnCompleteListener(this, task -> {
                        if (isFinishing() || isDestroyed() || locationRequest != request) return;
                        locationRequest = null;
                        busy = false;
                        if (!id.equals(requestId)) { refresh(true); return; }
                        Location location = task.isSuccessful() ? task.getResult() : null;
                        if (location == null || !location.hasAccuracy() || location.getAccuracy() > 100
                                || SystemClock.elapsedRealtimeNanos() - location.getElapsedRealtimeNanos() > 30_000_000_000L) {
                            complete(id, null, "GPS belum akurat. Nyalakan lokasi dan coba dari tempat terbuka.");
                        } else send(action, sequence, location, true);
                    });
        } catch (SecurityException denied) {
            locationRequest = null;
            complete(requestId, null, "Izin lokasi presisi diperlukan.");
        }
    }

    private void navigate(JSONObject point) {
        if (point == null) return;
        String coordinates = point.optDouble("lat") + "," + point.optDouble("lng");
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + coordinates));
        try { startActivity(intent); }
        catch (android.content.ActivityNotFoundException unavailable) {
            try { startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://www.google.com/maps/dir/?api=1&destination=" + coordinates))); }
            catch (android.content.ActivityNotFoundException noMaps) {
                android.widget.Toast.makeText(this, "Aplikasi peta belum tersedia.", android.widget.Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void line(String value, int size) {
        if (value == null || value.isEmpty()) return;
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setPadding(0, 10, 0, 10);
        content.addView(text);
    }

    private void button(String title, Runnable click) {
        Button button = new Button(this);
        button.setText(title);
        button.setAllCaps(false);
        button.setEnabled(!busy);
        button.setOnClickListener(view -> click.run());
        content.addView(button, new LinearLayout.LayoutParams(-1, -2));
    }

    private void confirm(String message, String action) {
        new AlertDialog.Builder(this).setMessage(message).setNegativeButton("Kembali", null)
                .setPositiveButton("Lanjutkan", (dialog, which) -> send(action, 0, null, true)).show();
    }

    private String status(String state) {
        switch (state) {
            case "waiting_driver": return "Tawaran baru";
            case "driver_accepted": return "Menuju toko";
            case "arrived_pickup": return "Pengambilan makanan";
            case "on_delivery": return "Menuju tujuan";
            case "arrived_delivery": return "Tiba di tujuan";
            case "expired": return "Tawaran kedaluwarsa";
            case "rejected": return "Tawaran ditolak";
            case "cancelled": return "Dibatalkan";
            case "finished": return "Selesai";
            default: return "Perjalanan gabungan";
        }
    }

    private void render() {
        content.removeAllViews();
        line("Pesanan gabungan", 24);
        if (busy) line("Memuat…", 15);
        line(error, 15);
        if (id.isEmpty()) {
            if (trips != null) for (int i = 0; i < trips.length(); i++) {
                JSONObject row = trips.optJSONObject(i);
                if (row == null) continue;
                JSONArray shops = row.optJSONArray("stores");
                String first = shops == null || shops.optJSONObject(0) == null ? "" : shops.optJSONObject(0).optString("name");
                button(status(row.optString("state")) + " · " + first, () -> {
                    id = row.optString("id");
                    trip = row;
                    refresh(true);
                });
            }
            if (trips != null && trips.length() == 0) line("Belum ada pesanan gabungan.", 16);
        } else if (trip != null) {
            String state = trip.optString("state");
            line(status(state), 21);
            line(trip.optString("reason"), 15);
            JSONArray shops = trip.optJSONArray("stores");
            boolean storeStage = "driver_accepted".equals(state) || "arrived_pickup".equals(state);
            boolean next = true, allConfirmed = true;
            if (shops != null) for (int i = 0; i < shops.length(); i++) {
                JSONObject shop = shops.optJSONObject(i);
                if (shop != null && "pending".equals(shop.optString("status"))) allConfirmed = false;
            }
            if (shops != null) for (int i = 0; i < shops.length(); i++) {
                JSONObject shop = shops.optJSONObject(i);
                if (shop == null) continue;
                int sequence = shop.optInt("sequence");
                boolean picked = shop.optBoolean("picked");
                boolean ready = "ready".equals(shop.optString("status"));
                boolean arrived = shop.optBoolean("arrived");
                line(sequence + ". " + shop.optString("name") + (picked ? " · Diambil" : ready ? " · Siap" : ""), 18);
                line("Bayar di toko Rp" + shop.optLong("merchant_total"), 15);
                String readyAt = shop.optString("estimated_ready_at");
                if (!ready && !picked && !readyAt.isEmpty()) line("Perkiraan siap: " + readyAt, 15);
                if (storeStage && next && !picked) {
                    button("Navigasi ke toko", () -> navigate(shop.optJSONObject("point")));
                    if (!allConfirmed) line("Menunggu semua toko menerima pesanan.", 15);
                    else if (!arrived) button("Tiba di toko", () -> verifyLocation("arrive_store", sequence));
                    else if (ready) button("Makanan diambil", () -> verifyLocation("pick_store", sequence));
                    else line("Menunggu toko menandai makanan siap.", 15);
                    next = false;
                }
            }
            JSONObject destination = trip.optJSONObject("delivery");
            if (destination != null) line("Tujuan: " + destination.optString("address"), 16);
            line("Ongkir Rp" + trip.optLong("delivery_fee") + " · Tagih customer Rp" + trip.optLong("total"), 17);
            JSONObject estimate = trip.optJSONObject("delivery_estimate");
            if (estimate != null) line(estimate.optInt("travel_min") + "–" + estimate.optInt("travel_max")
                    + " menit dari toko pertama, di luar waktu persiapan", 15);
            if ("waiting_driver".equals(state)) {
                button("Terima perjalanan", () -> send("accept", 0, null, true));
                button("Tolak tawaran", () -> confirm("Tolak tawaran perjalanan ini?", "reject"));
            }
            if (storeStage && trip.optBoolean("can_cancel")) button("Lepas pesanan gabungan",
                    () -> confirm("Lepas dan batalkan pesanan dari semua toko?", "cancel"));
            if ("on_delivery".equals(state)) {
                button("Navigasi ke tujuan", () -> navigate(destination));
                button("Tiba di tujuan", () -> verifyLocation("arrive_delivery", 0));
            }
            if ("arrived_delivery".equals(state)) {
                if (trip.optBoolean("customer_received")) button("Selesaikan pesanan", () -> send("finish", 0, null, true));
                else line("Menunggu customer menekan Terima pesanan.", 16);
            }
        }
        button("Perbarui", () -> refresh(true));
        button(id.isEmpty() ? "Kembali" : "Daftar perjalanan", () -> {
            if (id.isEmpty()) finish();
            else { id = ""; trip = null; refresh(true); }
        });
    }
}
