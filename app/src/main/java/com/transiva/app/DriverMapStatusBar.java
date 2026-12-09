package com.transiva.app;

import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.NumberFormat;
import java.util.Locale;

final class DriverMapStatusBar {
    private final DriverDashboardActivity host;
    private final TextView status;
    private final TextView balance;
    private final android.widget.ImageView walletIcon, avatar;
    private final TextView warning;
    private ValueAnimator pulse;
    private boolean resumed;
    private boolean ready;
    private boolean critical;
    private boolean avatarRequested;

    DriverMapStatusBar(DriverDashboardActivity host, LinearLayout row) {
        this.host = host;
        DriverPremiumUi ui=new DriverPremiumUi(host);
        avatar=new android.widget.ImageView(host);
        avatar.setBackground(ui.surface(DriverThemeTokens.surfaceAlt(host),0,50));
        avatar.setClipToOutline(true);
        avatar.setImageResource(android.R.drawable.ic_menu_myplaces);
        android.widget.FrameLayout avatarFrame=ui.avatarFrame(avatar);
        avatarFrame.setContentDescription("Buka Akun Driver");
        avatarFrame.setOnClickListener(v->host.startActivity(new android.content.Intent(host,DriverProfileActivity.class)));
        LinearLayout.LayoutParams avatarSize=new LinearLayout.LayoutParams(dp(29),dp(29));
        avatarSize.setMarginEnd(dp(6));
        row.addView(avatarFrame,avatarSize);
        bindAvatar();
        TextView title = host.text("Transiva Driver", 16, "#0B3A78", true);
        title.setTextColor(DriverThemeTokens.textPrimary(host));
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout wallet = new LinearLayout(host);
        wallet.setGravity(Gravity.CENTER);
        wallet.setPadding(dp(8), 0, dp(8), 0);
        walletIcon = new android.widget.ImageView(host);
        walletIcon.setImageResource(R.drawable.ic_dashboard_wallet);
        android.widget.LinearLayout.LayoutParams walletIconSize = new android.widget.LinearLayout.LayoutParams(dp(17), dp(17));
        walletIconSize.setMarginEnd(dp(5));
        wallet.addView(walletIcon, walletIconSize);
        balance = host.text("—", 12, "#64748B", true);
        balance.setSingleLine(true);
        wallet.addView(balance);
        warning = host.text("!", 11, "#FFFFFF", true);
        warning.setGravity(Gravity.CENTER);
        warning.setBackground(pill(0xffb42318, 0xffb42318));
        LinearLayout.LayoutParams icon = new LinearLayout.LayoutParams(dp(16), dp(16));
        icon.setMarginStart(dp(4));
        wallet.addView(warning, icon);
        warning.setVisibility(android.view.View.GONE);
        LinearLayout.LayoutParams walletSize = new LinearLayout.LayoutParams(-2, dp(28));
        walletSize.setMarginEnd(dp(6));
        row.addView(wallet, walletSize);

        status = host.text("Status", 12, "#FFFFFF", true);
        status.setGravity(Gravity.CENTER);
        status.setMinWidth(dp(62));
        status.setPadding(dp(8), 0, dp(8), 0);
        status.setBackground(pill(0xff64748b, 0xff64748b));
        status.setEnabled(false);
        status.setOnClickListener(view -> {
            if (ready && host.onlineSwitch.isEnabled()) host.onlineSwitch.performClick();
        });
        row.addView(status, new LinearLayout.LayoutParams(-2, dp(44)));
    }

    private void bindAvatar() {
        String media=DriverProfileMediaCache.resolve(host,host.session,"driver_photo",host.session.getDriverPhoto());
        if (!media.isEmpty()) showAvatar(media);
        else if (!avatarRequested && host.dashboardScope!=null) {
            avatarRequested=DriverProfileMediaCache.fetchAvatar(host,host.session,host.dashboardScope,this::showAvatar);
        }
    }

    private void showAvatar(String media) {
        String url=DriverProfileMediaCache.absoluteUrl(media);
        if (!url.isEmpty() && !url.equals(avatar.getTag())) RemoteImageLoader.loadCenterCrop(avatar,url,0);
    }

    void present(boolean online, long amount) {
        ready = true;
        int color = online ? 0xff095cb9 : 0xffb42330;
        status.setText(online ? "● Online" : "● Offline");
        status.setContentDescription(online ? "Online. Ketuk untuk offline" : "Offline. Ketuk untuk online");
        status.setBackground(new android.graphics.drawable.InsetDrawable(
                new RippleDrawable(ColorStateList.valueOf(0x44ffffff), pill(color, color), null), 0, dp(8), 0, dp(8)));
        updateEnabled();

        critical = amount <= 5000;
        boolean dark = DriverThemeTokens.isDark(host);
        int ink = amount < 10000 ? (dark ? 0xffffaaa7 : 0xffa11e19)
                : amount < 20000 ? (dark ? 0xffffd173 : 0xff815600) : (dark ? 0xff91f0bb : 0xff116744);
        int fill = amount < 10000 ? (dark ? 0xff4b2028 : 0xffffedec)
                : amount < 20000 ? (dark ? 0xff4b371c : 0xfffff2c9) : (dark ? 0xff173d31 : 0xffe7f8ee);
        String amountText = "Rp" + NumberFormat.getIntegerInstance(new Locale("id", "ID")).format(amount);
        balance.setText(amountText);
        balance.setTextColor(ink);
        balance.setContentDescription("Saldo " + amountText + (critical ? ", saldo kritis" : ""));
        walletIcon.setImageTintList(ColorStateList.valueOf(ink));
        ((LinearLayout) balance.getParent()).setBackground(DriverNavigationUi.roundRect(fill, dp(15)));
        warning.setVisibility(critical ? android.view.View.VISIBLE : android.view.View.GONE);
        updatePulse();
    }

    void updateEnabled() {
        boolean enabled = ready && host.onlineSwitch.isEnabled();
        status.setEnabled(enabled);
        status.setAlpha(enabled ? 1f : .65f);
    }

    void setResumed(boolean value) {
        if (value) bindAvatar();
        resumed = value;
        updatePulse();
    }

    private void updatePulse() {
        if (!resumed || !critical || DevicePerformanceProfile.get(host).reduceMapMotion) {
            if (pulse != null) pulse.cancel();
            pulse = null;
            warning.setAlpha(1f);
            balance.setAlpha(1f);
        } else if (pulse == null) {
            pulse = ValueAnimator.ofFloat(1f, .30f);
            pulse.setDuration(650);
            pulse.setRepeatCount(ValueAnimator.INFINITE);
            pulse.setRepeatMode(ValueAnimator.REVERSE);
            pulse.addUpdateListener(value -> {
                float alpha = (float) value.getAnimatedValue();
                warning.setAlpha(alpha);
                balance.setAlpha(.55f + .45f * alpha);
            });
            pulse.start();
        }
    }

    private GradientDrawable pill(int fill, int border) {
        GradientDrawable drawable = DriverNavigationUi.roundRect(fill, dp(16));
        drawable.setStroke(dp(1), border);
        return drawable;
    }

    private int dp(float value) { return DriverResponsiveUi.dp(host, value); }
}
