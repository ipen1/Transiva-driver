package com.transiva.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import com.transiva.app.driver.data.DriverApiClient;

import org.json.JSONObject;

/** Availability for selected-driver bookings only. Call from the main thread. */
final class TransSimpelPresence {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long HEARTBEAT_MS = 30_000L;
    private static final String ENDPOINT = "driver_trans_simpel_presence.php";
    private static DriverSessionOwner unlocked;
    private static boolean shouldReauthenticate;
    private static long lastEventMs;
    private static boolean activeRequested;

    private TransSimpelPresence() {}

    static void unlock(Context context) {
        if (unlocked != null) unlocked.close();
        unlocked = DriverSessionOwner.capture(context);
        shouldReauthenticate = false;
        DriverBubbleController.onAppReopened();
        refresh(context);
    }

    static void refresh(Context context) {
        if (!isUnlocked() || !DriverBubbleController.driverOnline(context)) return;
        activeRequested = true;
        publish(context, true);
    }

    static void lock(Context context) {
        shouldReauthenticate = true;
        if (unlocked != null) unlocked.close();
        unlocked = null;
        suspend(context);
    }

    static void suspend(Context context) {
        if (!activeRequested) return;
        activeRequested = false;
        publish(context, false);
    }

    static boolean isUnlocked() {
        return unlocked != null && unlocked.current();
    }

    static boolean requirePin(Activity activity) {
        if (isUnlocked() || activity.isFinishing()
                || activity instanceof SplashActivity || activity instanceof LoginActivity
                || activity instanceof PinActivity || activity instanceof TransivaCallUiActivity) return false;
        if (!shouldReauthenticate && !(activity instanceof DriverDashboardActivity)) return false;
        if (!new SessionManager(activity).isLoggedIn()) return false;
        Intent pin = new Intent(activity, PinActivity.class)
                .putExtra("native_role", "driver")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        activity.startActivity(pin);
        return true;
    }

    static void startHeartbeat(Runnable heartbeat) {
        MAIN.removeCallbacks(heartbeat);
        MAIN.post(heartbeat);
    }

    static void scheduleHeartbeat(Runnable heartbeat) {
        MAIN.postDelayed(heartbeat, HEARTBEAT_MS);
    }

    static void stopHeartbeat(Runnable heartbeat) {
        MAIN.removeCallbacks(heartbeat);
    }

    private static void publish(Context context, boolean active) {
        Context app = context.getApplicationContext();
        SessionManager session = new SessionManager(app);
        if (!session.isLoggedIn()) return;
        android.content.SharedPreferences clock = app.getSharedPreferences("trans_simpel_presence", Context.MODE_PRIVATE);
        long sequence = Math.max(System.currentTimeMillis(), Math.max(lastEventMs,
                clock.getLong("last_event_ms", 0)) + 1);
        lastEventMs = sequence;
        clock.edit().putLong("last_event_ms", sequence).apply();
        DriverApiClient api = new DriverApiClient(session, true);
        DriverNetworkExecutor.execute(() -> {
            try {
                api.post(ENDPOINT, new JSONObject().put("event_ms", sequence).put("active", active));
            } catch (Exception error) {
                NavigationDiagnostics.error(app, "TRANS_SIMPEL_PRESENCE_SYNC_FAILED", error);
            } finally {
                api.shutdown();
            }
        });
    }
}
