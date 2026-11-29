package com.transiva.app;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The trip dock presents the same waiting session as the detailed receipt. */
final class TripWaitingPanel extends LinearLayout {
    private final LinearLayout info;
    private final SmartWaitingTextView clock;
    private final SmartWaitingSwitch control;
    private final TextView amount;
    private final TextView phase;
    private final TextView status;
    private final TextView details;

    TripWaitingPanel(SmartWaitingTextView clock, SmartWaitingSwitch control, Runnable showDetails) {
        super(clock.getContext());
        this.clock = clock;
        this.control = control;
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(6), dp(1), dp(1), dp(5));

        info = new LinearLayout(getContext());
        info.setOrientation(VERTICAL);
        info.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("Waktu tunggu", 13, DriverThemeTokens.textPrimary(getContext()));
        info.addView(title);
        amount = text("", 12, DriverThemeTokens.textSecondary(getContext()));
        info.addView(amount);
        details = text("Lihat rincian ›", 11,
                DriverThemeTokens.isDark(getContext()) ? 0xffa9cfff : 0xff075ac8);
        details.setTypeface(Typeface.DEFAULT_BOLD);
        info.addView(details);
        status = text("", 11, DriverThemeTokens.textSecondary(getContext()));
        status.setVisibility(GONE);
        info.addView(status);
        info.setMinimumHeight(dp(48));
        info.setOnClickListener(v -> showDetails.run());
        info.setContentDescription("Lihat rincian waktu tunggu");
        addView(info, new LayoutParams(0, -2, 1));

        LinearLayout timer = new LinearLayout(getContext());
        timer.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout numbers = new LinearLayout(getContext());
        numbers.setOrientation(VERTICAL);
        numbers.setGravity(Gravity.CENTER);
        numbers.setPadding(dp(5), 0, dp(5), 0);
        clock.setTextSize(22);
        clock.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        clock.setGravity(Gravity.CENTER);
        clock.setPadding(0, 0, 0, 0);
        clock.setIncludeFontPadding(false);
        numbers.addView(clock);
        phase = text("", 11, DriverThemeTokens.textSecondary(getContext()));
        phase.setGravity(Gravity.CENTER);
        numbers.addView(phase);
        timer.addView(numbers, new LayoutParams(-2, -2));
        control.useTripDockStyle();
        timer.addView(control, new LayoutParams(-2, -2));
        addView(timer, new LayoutParams(-2, -2));
    }

    void render(boolean hasSessions, boolean active, String digits, String caption, String fee) {
        setVisibility(hasSessions || control.getVisibility() == VISIBLE ? VISIBLE : GONE);
        info.setClickable(hasSessions);
        String announcement = fee.isEmpty() ? "Lihat rincian waktu tunggu" : fee + ". Lihat rincian waktu tunggu";
        if (hasSessions && !announcement.contentEquals(
                info.getContentDescription() == null ? "" : info.getContentDescription())) {
            info.setContentDescription(announcement);
        } else if (!hasSessions && info.getContentDescription() != null) {
            info.setContentDescription(null);
        }
        String controlStatus = control.tripStatus();
        if (!controlStatus.contentEquals(status.getText())) status.setText(controlStatus);
        status.setVisibility(controlStatus.isEmpty() ? GONE : VISIBLE);
        if (!fee.contentEquals(amount.getText())) amount.setText(fee);
        amount.setVisibility(hasSessions ? VISIBLE : GONE);
        details.setVisibility(hasSessions ? VISIBLE : GONE);
        if (!caption.contentEquals(phase.getText())) phase.setText(caption);
        phase.setVisibility(hasSessions ? VISIBLE : GONE);
        if (!digits.contentEquals(clock.getText())) clock.setText(digits);
        clock.setVisibility(active ? VISIBLE : GONE);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        float needed = details.getPaint().measureText("Lihat rincian ›")
                + clock.getPaint().measureText("000:00")
                + details.getPaint().measureText("●  OFF") + dp(57);
        boolean stacked = width < needed;
        int orientation = stacked ? VERTICAL : HORIZONTAL;
        if (getOrientation() != orientation) {
            setOrientation(orientation);
            LayoutParams infoParams = (LayoutParams) info.getLayoutParams();
            infoParams.width = stacked ? -1 : 0;
            infoParams.weight = stacked ? 0 : 1;
            ((LayoutParams) getChildAt(1).getLayoutParams()).gravity = Gravity.END;
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    private TextView text(String label, int size, int color) {
        Context context = getContext();
        TextView view = new TextView(context);
        view.setText(label);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        return view;
    }

    private int dp(int value) {
        return DriverResponsiveUi.dp(getContext(), value);
    }
}
