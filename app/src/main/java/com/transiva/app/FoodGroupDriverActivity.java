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
import android.widget.LinearLayout;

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
    private FoodGroupUi ui;
    private LinearLayout section;
    private boolean polling;
    private String issueReason;
    private Runnable deferredAction;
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
        ui = new FoodGroupUi(this, "Pesanan gabungan", this::backToList);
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

    @Override protected void onResume() { super.onResume(); ui.queueBadge.resume(); visible = true; render(); refresh(true); }
    @Override protected void onPause() {
        ui.queueBadge.pause();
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

    private void backToList() {
        if (id.isEmpty()) { finish(); return; }
        id = "";
        trip = null;
        render();
        refresh(true);
    }

    private void refresh(boolean showLoading) {
        if (visible) send(id.isEmpty() ? "list" : "get", 0, null, showLoading);
    }

    private void send(String action, int sequence, Location location, boolean showLoading) {
        if (busy) {
            if (showLoading && polling && deferredAction == null)
                deferredAction = () -> send(action, sequence, location, true);
            return;
        }
        polling = !showLoading;
        String requestId = id;
        JSONObject body = new JSONObject();
        try {
            body.put("action", action).put("id", id).put("sequence", sequence);
            if ("report_issue".equals(action)) body.put("reason", issueReason);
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
        boolean silent = polling;
        String previous = String.valueOf(trip) + trips + error;
        busy = false;
        polling = false;
        Runnable next = deferredAction;
        deferredAction = null;
        if (!id.equals(requestId)) { refresh(true); return; }
        error = failure;
        if (response != null && failure.isEmpty()) {
            if (requestId.isEmpty()) trips = response.optJSONArray("trips");
            else trip = response.optJSONObject("trip");
        }
        if (!visible) return;
        DriverWalletPresentation.showShortfall(this,response);
        if (!silent || !previous.equals(String.valueOf(trip) + trips + error)) render();
        if (next != null) { next.run(); return; }
        main.postDelayed(poll, 6000);
    }

    private void verifyLocation(String action, int sequence) {
        if (busy) {
            if (polling && deferredAction == null) deferredAction = () -> verifyLocation(action, sequence);
            return;
        }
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

    private void line(String value, int size) { ui.label(section, value, size, size >= 16); }

    private void button(String title, Runnable click) {
        ui.button(section, title, !busy || polling, click);
    }

    private String cash(long amount) {
        return "Rp" + java.text.NumberFormat.getIntegerInstance(new java.util.Locale("id", "ID")).format(amount);
    }

    private void report() {
        android.widget.EditText reason = new android.widget.EditText(this);
        reason.setHint("Ceritakan kendalanya");
        reason.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(240)});
        PremiumDialogs.builder(this).setTitle("Laporkan kendala").setView(reason)
                .setNegativeButton("Kembali", null).setPositiveButton("Kirim laporan", (d, w) -> {
                    issueReason = reason.getText().toString().trim();
                    send("report_issue", 0, null, true);
                }).show();
    }

    private void confirm(String message, String action) {
        PremiumDialogs.builder(this).setMessage(message).setNegativeButton("Kembali", null)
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
        int scrollY = ui.scroll.getScrollY();
        ui.clear();
        if ((busy && !polling) || !error.isEmpty()) {
            section = ui.card();
            if (busy && !polling) line("Memuat…", 14);
            line(error, 14);
        }
        section = ui.card();
        if (id.isEmpty()) {
            if (trips != null) for (int i = 0; i < trips.length(); i++) {
                JSONObject row = trips.optJSONObject(i);
                if (row == null) continue;
                if (i > 0) section = ui.card();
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
            JSONObject issue = trip.optJSONObject("issue");
            if (issue != null && "open".equals(issue.optString("status"))) line("Laporan #" + issue.optInt("id") + " menunggu Admin", 14);
            if (issue != null && "resolved".equals(issue.optString("status"))) line(issue.optString("resolution"), 14);
            if (java.util.Arrays.asList("driver_accepted","arrived_pickup","on_delivery","arrived_delivery").contains(state)) {
                button("Laporkan kendala", this::report);
            }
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
                boolean skipped = shop.optBoolean("skipped");
                section = ui.card();
                String shopStatus = skipped ? " · Dikeluarkan" : picked ? " · Diambil" : ready ? " · Siap" : "";
                ui.step(section, String.valueOf(sequence), shop.optString("name") + shopStatus,
                        skipped ? "" : "Bayar di toko " + cash(shop.optLong("merchant_total")));
                String readyAt = shop.optString("estimated_ready_at");
                if (!ready && !picked && !readyAt.isEmpty()) line("Perkiraan siap: " + readyAt, 15);
                if (storeStage && next && !picked && !skipped) {
                    line("Toko berikutnya", 13);
                    button("Navigasi ke toko", () -> navigate(shop.optJSONObject("point")));
                    if (!allConfirmed) line("Menunggu semua toko menerima pesanan.", 15);
                    else if (!arrived) ui.primary("", "Tiba di toko", !busy || polling, () -> verifyLocation("arrive_store", sequence));
                    else if (ready) ui.primary("", "Makanan diambil", !busy || polling, () -> verifyLocation("pick_store", sequence));
                    else line("Menunggu toko menandai makanan siap.", 15);
                    next = false;
                }
            }
            section = ui.card();
            JSONObject destination = trip.optJSONObject("delivery");
            if (destination != null) line("Tujuan: " + destination.optString("address"), 16);
            line("Ongkir " + cash(trip.optLong("delivery_fee")) + " · Tagih " + cash(trip.optLong("total")), 16);
            JSONObject estimate = trip.optJSONObject("delivery_estimate");
            if (trip.optBoolean("estimate_revised")) line("Rute disesuaikan. Ikuti navigasi untuk estimasi terbaru.", 14);
            else if (estimate != null) line(estimate.optInt("travel_min") + "–" + estimate.optInt("travel_max")
                    + " menit dari toko pertama, di luar waktu persiapan", 15);
            if ("waiting_driver".equals(state)) {
                ui.primary("", "Terima perjalanan", !busy || polling, () -> send("accept", 0, null, true));
                button("Tolak tawaran", () -> confirm("Tolak tawaran perjalanan ini?", "reject"));
            }
            if (storeStage && trip.optBoolean("can_cancel")) button("Lepas pesanan gabungan",
                    () -> confirm("Lepas dan batalkan pesanan dari semua toko?", "cancel"));
            if ("on_delivery".equals(state)) {
                button("Navigasi ke tujuan", () -> navigate(destination));
                ui.primary("", "Tiba di tujuan", !busy || polling, () -> verifyLocation("arrive_delivery", 0));
            }
            if ("arrived_delivery".equals(state)) {
                boolean received = trip.optBoolean("customer_received");
                if (received || "trans_simpel".equals(trip.optString("service"))) {
                    ui.primary("", received ? "Selesaikan pesanan" : "Menunggu konfirmasi",
                            received && (!busy || polling), () -> send("finish", 0, null, true));
                } else {
                    line("Menunggu customer menekan Terima pesanan.", 16);
                }
            }
        }
        button("Perbarui", () -> refresh(true));
        if (trip != null && !id.isEmpty()) {
            LinearLayout.LayoutParams reference = new LinearLayout.LayoutParams(-1, -2);
            reference.topMargin = ui.dp(8);
            ui.content.addView(DriverOrderCardActions.reference(this, id), reference);
        }
        ui.scroll.post(() -> ui.scroll.scrollTo(0, scrollY));
    }
}
