package com.transiva.app;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.TextView;

final class TripSwipeControl extends FrameLayout {
    private final TextView label;
    private final TextView thumb;
    private final String instruction;
    private final Runnable submit;
    private java.util.function.Consumer<Boolean> interaction = ignored -> {};
    private final int touchSlop;
    private float startX, startY;
    private boolean moved;
    private boolean dragging;

    TripSwipeControl(Context context, String instruction, Runnable submit) {
        super(context);
        this.instruction = instruction;
        this.submit = submit;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setMinimumHeight(dp(48));
        label = new TextView(context);
        label.setGravity(Gravity.CENTER);
        label.setTextSize(13);
        label.setIncludeFontPadding(false);
        label.setMaxLines(2);
        label.setTypeface(null, Typeface.BOLD);
        label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        label.setPadding(0, dp(6), 0, dp(6));
        LayoutParams text = new LayoutParams(-1, -2, Gravity.CENTER_VERTICAL);
        text.leftMargin = dp(44);
        text.rightMargin = dp(8);
        addView(label, text);
        thumb = new TextView(context);
        thumb.setGravity(Gravity.CENTER);
        thumb.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 23);
        thumb.setTextColor(TripChrome.PEARL);
        thumb.setElevation(dp(2));
        thumb.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LayoutParams thumbParams = new LayoutParams(dp(36), dp(36), Gravity.LEFT | Gravity.CENTER_VERTICAL);
        thumbParams.leftMargin = dp(5);
        addView(thumb, thumbParams);
        setContentDescription(instruction);
        setFocusable(true);
        setOnClickListener(v -> {
            if (isEnabled()) PremiumDialogs.builder(context)
                    .setMessage(instruction.replaceFirst("^Geser untuk ", "") + "?")
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Konfirmasi", (d, w) -> { if (isEnabled()) submit.run(); }).show();
        });
        setEnabled(false);
    }

    void interaction(java.util.function.Consumer<Boolean> listener) { interaction = listener; }

    @Override public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        if (label == null) return;
        if (!enabled && dragging) resetDrag();
        label.setText(instruction);
        label.setTextColor(enabled ? TripChrome.ink(getContext()) : DriverThemeTokens.textSecondary(getContext()));
        boolean dark = DriverThemeTokens.isDark(getContext());
        android.graphics.drawable.GradientDrawable track = DriverNavigationUi.roundRect(
                dark ? (enabled ? 0xff1b2b40 : 0xff142235) : (enabled ? 0xffe5f1ff : 0xfff2f7ff), dp(28));
        track.setStroke(dp(1), dark ? 0xff324960 : 0xffc9dbee);
        setBackground(track);
        thumb.setText(enabled ? "›" : "🔒");
        thumb.setBackground(enabled ? TripChrome.action(getContext(), TripChrome.ActionColor.BLUE, 24)
                : DriverNavigationUi.roundRect(DriverThemeTokens.border(getContext()), dp(24)));
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) return true;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                thumb.animate().cancel();
                thumb.setTranslationX(0);
                startX = event.getX();
                startY = event.getY();
                moved = false;
                dragging = true;
                interaction.accept(true);
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging) return true;
                moved |= Math.abs(event.getX() - startX) > touchSlop || Math.abs(event.getY() - startY) > touchSlop;
                float travel = travel();
                float offset = Math.min(travel, Math.max(0, event.getX() - startX));
                thumb.setTranslationX(offset);
                label.setText(offset >= travel * .90f ? "Lepas untuk konfirmasi" : instruction);
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragging) return true;
                float dx = event.getX() - startX;
                float dy = event.getY() - startY;
                boolean confirmed = travel() > 0 && dx >= travel() * .90f;
                boolean tapped = !moved && Math.abs(dx) <= touchSlop && Math.abs(dy) <= touchSlop;
                resetDrag();
                if (confirmed && isEnabled()) submit.run();
                else if (tapped && isEnabled()) performClick();
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                if (!dragging) return true;
                resetDrag();
                return true;
            default:
                return true;
        }
    }

    @Override public boolean performClick() { return super.performClick(); }

    private void resetDrag() {
        dragging = false;
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
        thumb.animate().translationX(0).setDuration(150).start();
        label.setText(instruction);
        interaction.accept(false);
    }

    private float travel() { return Math.max(0, getWidth() - dp(46)); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
