package com.transiva.app;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import com.transiva.app.driver.domain.DriverDashboardRepository;

import java.text.NumberFormat;
import java.util.Locale;
abstract class DriverEarningsActivityLayer1 extends Activity {

    protected static final long REFRESH_INTERVAL_MS = 30000L;

    protected SessionManager session;
    protected TextView balanceText;
    protected TextView todayEarningText;
    protected TextView pendingDepositText;
    protected TextView pendingWithdrawText;
    protected DriverDashboardRepository dashboardRepository;
    protected final Handler realtimeHandler = new Handler(Looper.getMainLooper());
    protected boolean refreshInFlight = false;
    protected boolean screenVisible = false;

    protected final Runnable realtimeRefresh = new Runnable() {
        @Override
        public void run() {
            if (!screenVisible) return;
            loadRealtimeWallet();
            realtimeHandler.postDelayed(this, WaveLoadGuard.jitter(DriverPollingCoordinator.interval(DriverEarningsActivityLayer1.this, REFRESH_INTERVAL_MS)));
        }
    };

    protected TextView text(
            String value,
            int size,
            String color,
            boolean bold
    ) {
        TextView view =
                new TextView(this);

        view.setText(value);
        view.setTextSize(size);

        view.setTextColor(DriverThemeTokens.textColor(this,color));

        view.setIncludeFontPadding(false);

        if (bold) {
            view.setTypeface(
                    Typeface.DEFAULT,
                    Typeface.BOLD
            );
        }

        return view;
    }

    protected String rupiah(
            long amount
    ) {
        NumberFormat format =
                NumberFormat.getCurrencyInstance(
                        new Locale(
                                "id",
                                "ID"
                        )
                );

        format.setMaximumFractionDigits(0);
        format.setMinimumFractionDigits(0);

        return format.format(amount);
    }

    protected long parseLong(
            String value
    ) {
        try {
            return Long.parseLong(
                    clean(value)
                            .replaceAll(
                                    "[^0-9-]",
                                    ""
                            )
            );
        } catch (Exception ignored) {
            return 0L;
        }
    }

    protected String clean(
            String value
    ) {
        if (value == null) {
            return "";
        }

        value = value.trim();

        return "null".equalsIgnoreCase(value)
                ? ""
                : value;
    }

    protected int dp(
            int value
    ) {
        return Math.round(
                value
                        * getResources()
                        .getDisplayMetrics()
                        .density
        );
    }
    // Cross-layer contracts keep the split type-safe without duplicating state.
    protected abstract void renderCachedBalance();
    protected abstract void loadRealtimeWallet();
    protected abstract boolean validDriverSession();
    protected abstract void redirectLogin();
    protected abstract View buildScreen();

}
