package com.transiva.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.WeakHashMap;

/** Inline registration status. A server acknowledgement is scoped to the current session. */
final class FcmReadinessBanner {
    private static final String TAG = "dashboard_fcm_status";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final WeakHashMap<Activity,Runnable> TICKS = new WeakHashMap<>();

    static View create(DriverDashboardActivity host) {
        DriverPremiumUi ui = new DriverPremiumUi(host);
        TextView badge = ui.text("●  FCM · Menyiapkan",13,DriverThemeTokens.textPrimary(host),true);
        badge.setTag(TAG);
        badge.setGravity(Gravity.CENTER_VERTICAL);
        badge.setPaddingRelative(ui.dp(12),ui.dp(5),ui.dp(12),ui.dp(5));
        badge.setMinHeight(ui.dp(38));
        badge.setMaxWidth(ui.dp(208));
        badge.setElevation(ui.dp(4));
        ui.ripple(badge);
        badge.setOnClickListener(v -> host.startActivity(new Intent(host,FcmRegistrationDiagnosticsActivity.class)));
        return badge;
    }

    static void attach(Activity host) {
        if (!(host instanceof DriverDashboardActivity)) return;
        detach(host);
        View root = host.findViewById(android.R.id.content);
        TextView badge = root == null ? null : root.findViewWithTag(TAG);
        if (badge==null) return;
        Runnable task = new Runnable() {
            @Override public void run() {
                if (host.isFinishing() || host.isDestroyed()) return;
                update(host,badge);
                MAIN.postDelayed(this,3000L);
            }
        };
        TICKS.put(host,task);
        task.run();
    }

    static void detach(Activity host) {
        Runnable task = TICKS.remove(host);
        if (task!=null) MAIN.removeCallbacks(task);
    }

    private static void update(Activity host,TextView badge) {
        JSONObject state=FcmTokenCoordinator.diagnostics(host);
        boolean dark=DriverThemeTokens.isDark(host);
        boolean disabled=state.optBoolean("verification_build");
        boolean blocked=!CallDeliveryTrace.notificationBlockReason(host,TransivaFirebaseServiceLayer1.CH_NEW_ORDER).isEmpty();
        boolean session=state.optBoolean("session_ready");
        boolean registered=state.optBoolean("current_session_acknowledged");
        String error=state.optString("last_error");
        int http=state.optInt("last_http");
        boolean terminal=!error.isEmpty()&&!FcmRegistrationPolicy.retryable(http,error);
        String title;
        int ink,fill;
        if (disabled || blocked || !session || (!registered && terminal)) {
            title=disabled?"Nonaktif di build ini":blocked?"Notifikasi diblokir":!session?"Sesi belum siap":"Registrasi gagal";
            ink=dark?0xfffda8a8:0xffa92222;
            fill=dark?0xff40262d:0xffffecec;
        } else if (registered) {
            title="Terdaftar";
            ink=dark?0xff96edb8:0xff14613b;
            fill=dark?0xff19392e:0xffe9f8ef;
        } else {
            title=error.isEmpty()?"Menyiapkan":"Menunggu sinkronisasi";
            ink=dark?0xffffd584:0xff754406;
            fill=dark?0xff403321:0xfffff5dc;
        }
        String text="●  FCM · "+title;
        if (text.contentEquals(badge.getText()) && badge.getBackground()!=null) return;
        badge.setText(text);
        badge.setTextColor(ink);
        badge.setContentDescription("Status FCM: "+title+". Ketuk untuk membuka diagnostik notifikasi.");
        badge.setBackground(new DriverPremiumUi(host).surface(fill,0,12));
    }
}
