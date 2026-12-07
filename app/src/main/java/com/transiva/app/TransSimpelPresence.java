package com.transiva.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;

/** Local app lock. Server availability depends on the driver's online switch and FCM registration. */
final class TransSimpelPresence {
    private static volatile DriverSessionOwner unlocked;
    private static boolean shouldReauthenticate;

    private TransSimpelPresence() {}

    static void unlock(Context context) {
        if (unlocked != null) unlocked.close();
        unlocked = DriverSessionOwner.capture(context);
        shouldReauthenticate = false;
        DriverBubbleController.onAppReopened();
    }

    static void lock() {
        shouldReauthenticate = true;
        if (unlocked != null) unlocked.close();
        unlocked = null;
    }

    static boolean isUnlocked() {
        DriverSessionOwner owner = unlocked;
        return owner != null && owner.current();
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
        DashboardOfferForeground.copySimpelRequest(activity.getIntent(), pin);
        activity.startActivity(pin);
        return true;
    }
}
