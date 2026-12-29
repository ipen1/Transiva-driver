package com.transiva.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.transiva.app.driver.domain.DriverDashboardState;

/** Owns dashboard polling/countdown lifecycle so Activity only renders UI. */
public final class DashboardRefreshController {
    public interface Host {
        Context context();
        DriverDashboardState state();
        void refreshDashboard();
        void tickOfferCountdown();
    }

    private static final long IDLE_REFRESH_MS = 60_000L;
    private static final long ACTIVE_REFRESH_MS = 15_000L;
    private static final long OFFER_REFRESH_MS = 8_000L;
    private static final long COUNTDOWN_TICK_MS = 1_000L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Host host;
    private boolean running;
    private boolean eventRequested;

    public DashboardRefreshController(Host host) {
        this.host = host;
    }

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (!running) return;
            boolean event=eventRequested;eventRequested=false;
            if(event || (SmartTrafficV103.remaining("driver_dashboard_native.php")==0 && networkAvailable()))host.refreshDashboard();
            main.postDelayed(this, SmartTrafficV103.interval("driver_dashboard_native.php",WaveLoadGuard.jitter(adaptiveRefreshMs())));
        }
    };

    private final Runnable countdown = new Runnable() {
        @Override public void run() {
            if (!running) return;
            host.tickOfferCountdown();
            main.postDelayed(this, COUNTDOWN_TICK_MS);
        }
    };

    public void start() {
        running = true;
        eventRequested=false;
        main.removeCallbacks(refresh);
        main.removeCallbacks(countdown);
        main.postDelayed(refresh, SmartTrafficV103.interval("driver_dashboard_native.php",WaveLoadGuard.jitter(adaptiveRefreshMs())));
        main.post(countdown);
    }

    public void stop() {
        running = false;
        eventRequested=false;
        main.removeCallbacks(refresh);
        main.removeCallbacks(countdown);
    }

    public void scheduleSoon(long delayMs) {
        if (!running) return;
        main.removeCallbacks(refresh);
        eventRequested=true;
        main.postDelayed(refresh, Math.max(0L, delayMs));
    }

    public void destroy() {
        stop();
        main.removeCallbacksAndMessages(null);
    }

    private boolean networkAvailable() {
        try {
            android.net.ConnectivityManager cm=(android.net.ConnectivityManager)host.context().getSystemService(Context.CONNECTIVITY_SERVICE);
            if(cm==null)return true;
            android.net.Network active=cm.getActiveNetwork();
            if(active==null)return false;
            android.net.NetworkCapabilities caps=cm.getNetworkCapabilities(active);
            return caps==null||caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch(RuntimeException unavailable){return true;}
    }
    long adaptiveRefreshMs() {
        DriverDashboardState state = host.state();
        long base = IDLE_REFRESH_MS;
        if (state != null) {
            if (state.offers != null && !state.offers.isEmpty()) base = OFFER_REFRESH_MS;
            else if (state.activeOrders != null && !state.activeOrders.isEmpty()) base = ACTIVE_REFRESH_MS;
        }
        return DriverPollingCoordinator.interval(host.context(), base);
    }
}
