package com.transiva.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.transiva.app.driver.ui.DriverBottomNavigation;
import com.transiva.app.driver.data.DriverDashboardRepositoryImpl;
import com.transiva.app.driver.domain.DriverDashboardRepository;
import com.transiva.app.driver.domain.DriverDashboardState;

public class DriverEarningsActivity extends DriverEarningsActivityLayer1 {
    private DriverUiScope uiScope;
    private TextView walletSync;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        DriverSystemBars.setStatusBarColor(this, 
                Color.parseColor("#0B7CFF")
        );

        DriverSystemBars.setNavigationBarColor(this, 
                Color.parseColor("#071426")
        );

        session = new SessionManager(this);
        dashboardRepository = new DriverDashboardRepositoryImpl(session);

        if (!validDriverSession()) {
            redirectLogin();
            return;
        }

        uiScope=new DriverUiScope(this);
        setContentView(buildScreen());
        DriverAppSettings.apply(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        screenVisible = true;

        // Tampilkan cache terlebih dahulu agar UI tidak kosong, kemudian langsung
        // sinkronkan dengan endpoint dashboard yang juga dipakai halaman utama.
        if(uiScope==null||!uiScope.alive())return;
        renderCachedBalance();
        realtimeHandler.removeCallbacks(realtimeRefresh);
        realtimeHandler.post(realtimeRefresh);
    }

    @Override
    protected void onPause() {
        screenVisible = false;
        realtimeHandler.removeCallbacks(realtimeRefresh);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if(uiScope!=null)uiScope.close();
        screenVisible = false;
        realtimeHandler.removeCallbacksAndMessages(null);
        if (dashboardRepository != null) dashboardRepository.destroy();
        super.onDestroy();
    }

    protected void renderCachedBalance() {
        if (balanceText != null) {
            balanceText.setText(rupiah(parseLong(session.getBalance())));
        }
    }

    protected void loadRealtimeWallet() {
        if (refreshInFlight || dashboardRepository == null || !screenVisible) return;
        refreshInFlight = true;
        if(walletSync!=null)walletSync.setText("Memperbarui saldo…");

        dashboardRepository.loadDashboard(new DriverDashboardRepository.DashboardCallback() {
            @Override
            public void onSuccess(DriverDashboardState state) {
                uiScope.post(() -> {
                    refreshInFlight = false;
                    if (!screenVisible || state == null) return;

                    if(walletSync!=null)walletSync.setText("Saldo diperbarui • "+new java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault()).format(new java.util.Date()));
                    balanceText.setText(rupiah(state.balance));
                    if (todayEarningText != null) todayEarningText.setText(rupiah(state.todayEarning));
                    if (pendingDepositText != null) pendingDepositText.setText(rupiah(state.pendingDeposit));
                    if (pendingWithdrawText != null) pendingWithdrawText.setText(rupiah(state.pendingWithdraw));

                    // Simpan saldo terbaru supaya halaman withdraw/profile yang masih
                    // membaca SessionManager juga langsung memperoleh angka terbaru.
                    session.put("balance", String.valueOf(state.balance));
                });
            }

            @Override
            public void onError(int httpCode, String code, String message) {
                uiScope.post(() -> {
                    refreshInFlight = false;
                    if(!screenVisible)return;
                    if(walletSync!=null)walletSync.setText("Data terakhir • pembaruan gagal. Ketuk untuk mencoba lagi.");
                    if (httpCode == 401 || httpCode == 403
                            || "UNAUTHORIZED".equalsIgnoreCase(code)
                            || "SESSION_EXPIRED".equalsIgnoreCase(code)) {
                        redirectLogin();
                    }
                });
            }
        });
    }

    protected boolean validDriverSession() {
        return session != null
                && session.isLoggedIn()
                && "driver".equals(
                session.normalizeRole(
                        session.getRole()
                )
        )
                && !clean(
                session.getToken()
        ).isEmpty();
    }

    protected void redirectLogin() {
        Intent intent =
                new Intent(
                        this,
                        LoginActivity.class
                );

        intent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
        );

        startActivity(intent);
        finish();
    }

    protected View buildScreen() {
        DriverPremiumUi ui = new DriverPremiumUi(this);
        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackgroundColor(DriverThemeTokens.background(this));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), dp(12), dp(14), dp(20));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        content.addView(text("Transaksi", 22, "#0B3A78", true));
        walletSync = text("Saldo terakhir • menunggu pembaruan", 12, "#64748B", false);
        walletSync.setMinHeight(dp(34));
        walletSync.setGravity(Gravity.CENTER_VERTICAL);
        ui.ripple(walletSync);
        walletSync.setOnClickListener(v -> loadRealtimeWallet());
        content.addView(walletSync);

        LinearLayout wallet = ui.card();
        wallet.setBackground(ui.hero());
        wallet.setPadding(dp(14), dp(12), dp(14), dp(10));
        TextView balanceLabel = text("Saldo Driver", 13, "#EAF5FF", true);
        balanceLabel.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_driver_premium_wallet, 0, 0, 0);
        balanceLabel.setCompoundDrawablePadding(dp(8));
        balanceLabel.setGravity(Gravity.CENTER_VERTICAL);
        wallet.addView(balanceLabel);

        balanceText = ui.amount(rupiah(parseLong(session.getBalance())), 31, Color.WHITE);
        LinearLayout.LayoutParams balanceLp = new LinearLayout.LayoutParams(-1, -2);
        balanceLp.setMargins(0, dp(4), 0, dp(7));
        wallet.addView(balanceText, balanceLp);

        LinearLayout actions = new LinearLayout(this);
        addWalletAction(ui, actions, R.drawable.ic_driver_premium_deposit, "Deposit", DriverTopUpActivity.class);
        addWalletAction(ui, actions, R.drawable.ic_driver_premium_withdraw, "Tarik Saldo", DriverWithdrawActivity.class);
        addWalletAction(ui, actions, R.drawable.ic_driver_premium_transfer, "Transfer", DriverTransferActivity.class);
        wallet.addView(actions);
        content.addView(wallet);

        LinearLayout stats = ui.card();
        stats.setOrientation(LinearLayout.HORIZONTAL);
        stats.setPadding(dp(5), dp(10), dp(5), dp(10));
        todayEarningText = addWalletMetric(ui, stats, "Hari ini", ui.positiveInk());
        pendingDepositText = addWalletMetric(ui, stats, "Deposit tertunda", DriverThemeTokens.textPrimary(this));
        pendingWithdrawText = addWalletMetric(ui, stats, "Penarikan tertunda", DriverThemeTokens.textPrimary(this));
        content.addView(stats, sectionParams());

        LinearLayout history = ui.card();
        history.setOrientation(LinearLayout.HORIZONTAL);
        history.setGravity(Gravity.CENTER_VERTICAL);
        history.setMinimumHeight(dp(54));
        ImageView receipt = new ImageView(this);
        receipt.setImageResource(R.drawable.ic_driver_premium_receipt);
        receipt.setColorFilter(ui.accentInk());
        receipt.setPadding(dp(7), dp(7), dp(7), dp(7));
        receipt.setBackground(ui.surface(DriverThemeTokens.surfaceAlt(this), Color.TRANSPARENT, 10));
        history.addView(receipt, new LinearLayout.LayoutParams(dp(38), dp(38)));

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams labelsLp = new LinearLayout.LayoutParams(0, -2, 1);
        labelsLp.setMarginStart(dp(9));
        history.addView(labels, labelsLp);
        labels.addView(text("Riwayat Transaksi", 15, "#0B3A78", true));
        TextView subtitle = text("Lihat mutasi dan bukti transaksi", 11, "#64748B", false);
        subtitle.setPadding(0, dp(3), 0, 0);
        labels.addView(subtitle);
        history.addView(ui.icon(R.drawable.ic_driver_premium_next, ui.accentInk()),
                new LinearLayout.LayoutParams(dp(18),dp(18)));
        ui.ripple(history);
        history.setOnClickListener(v -> startActivity(new Intent(this, DriverReceiptHistoryActivity.class)));
        content.addView(history, sectionParams());

        shell.addView(DriverBottomNavigation.build(this, DriverBottomNavigation.ActiveItem.EARNINGS),
                new LinearLayout.LayoutParams(-1, -2));
        return shell;
    }

    private LinearLayout.LayoutParams sectionParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(10);
        return params;
    }

    private void addWalletAction(DriverPremiumUi ui, LinearLayout parent, int actionIcon,
                                 String label, Class<? extends Activity> destination) {
        LinearLayout action = new LinearLayout(this);
        action.setOrientation(LinearLayout.VERTICAL);
        action.setGravity(Gravity.CENTER);
        action.setPadding(dp(4), dp(4), dp(4), dp(4));
        action.setMinimumHeight(dp(58));
        if (parent.getChildCount() > 0) {
            View divider = new View(this);
            divider.setBackgroundColor(0x42FFFFFF);
            LinearLayout.LayoutParams dividerLp = new LinearLayout.LayoutParams(dp(1), dp(34));
            dividerLp.gravity = Gravity.CENTER_VERTICAL;
            parent.addView(divider, dividerLp);
        }
        ImageView icon = ui.icon(actionIcon, Color.WHITE);
        icon.setBackground(ui.surface(0x38FFFFFF, Color.TRANSPARENT, 9));
        action.addView(icon, new LinearLayout.LayoutParams(dp(34), dp(31)));
        TextView caption = text(label, 12, "#FFFFFF", true);
        caption.setPadding(0, dp(5), 0, 0);
        caption.setGravity(Gravity.CENTER);
        action.addView(caption);
        ui.ripple(action);
        action.setOnClickListener(view -> startActivity(new Intent(this, destination)));
        parent.addView(action, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private TextView addWalletMetric(DriverPremiumUi ui, LinearLayout parent, String label, int ink) {
        if (parent.getChildCount() > 0) {
            View divider = new View(this);
            divider.setBackgroundColor(DriverThemeTokens.divider(this));
            parent.addView(divider, new LinearLayout.LayoutParams(dp(1), -1));
        }
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        column.setPadding(dp(4), 0, dp(4), 0);
        TextView amount = ui.amount("Rp0", 14, ink);
        amount.setGravity(Gravity.CENTER);
        column.addView(amount);
        TextView caption = text(label, 11, "#64748B", false);
        caption.setGravity(Gravity.CENTER);
        caption.setPadding(0, dp(4), 0, 0);
        column.addView(caption);
        parent.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
        return amount;
    }
}
