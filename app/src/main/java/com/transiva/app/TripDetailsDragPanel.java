package com.transiva.app;

import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Moves a real order preview with the finger before handing off to the full detail screen. */
final class TripDetailsDragPanel {
    private final DriverTripActivity host;
    private final FrameLayout map;
    private LinearLayout panel;
    private boolean settling;

    TripDetailsDragPanel(DriverTripActivity host, FrameLayout map) {
        this.host = host;
        this.map = map;
    }

    View handle() {
        FrameLayout touch = new FrameLayout(host);
        touch.setLayoutParams(new LinearLayout.LayoutParams(-1, host.dp(13)));
        View grip = new View(host);
        grip.setBackground(TripChrome.control(host, DriverThemeTokens.border(host), 0, 4, 0));
        touch.addView(grip, new FrameLayout.LayoutParams(host.dp(32), host.dp(4), Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        touch.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return touch;
    }

    private boolean start() {
        if (settling || host.order == null || NavigationTargetPolicy.terminal(host.order) || map.getHeight() == 0) return false;
        host.tripInteraction(false, true);
        panel = new LinearLayout(host);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(host.dp(18), host.dp(10), host.dp(18), host.dp(16));
        panel.setBackground(TripChrome.control(host, DriverThemeTokens.surface(host),
                DriverThemeTokens.border(host), 18, 0));
        panel.setElevation(host.dp(14));
        panel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        TextView handle = new TextView(host);
        handle.setBackground(TripChrome.control(host, DriverThemeTokens.border(host), 0, 4, 0));
        LinearLayout.LayoutParams grip = new LinearLayout.LayoutParams(host.dp(34), host.dp(4));
        grip.gravity = Gravity.CENTER_HORIZONTAL;
        grip.bottomMargin = host.dp(9);
        panel.addView(handle, grip);
        panel.addView(host.text("Detail perjalanan", 18, "#0B3A78", true));
        add("Jemput", host.pickupAddress());
        add("Pengantaran", host.deliveryAddress());
        DriverTripFareBadge.Breakdown fare = DriverTripFareBadge.Breakdown.from(host.order, host.isFoodOrder());
        if (fare.valid) add(fare.unapplied > 0 ? "Estimasi total" : "Total pesanan", host.rupiah(fare.total));
        FrameLayout.LayoutParams overlay = new FrameLayout.LayoutParams(-1, -1, Gravity.BOTTOM);
        map.addView(panel, overlay);
        move(0);
        return true;
    }

    private void add(String label, String value) {
        TextView caption = host.text(label, 12, "#64748B", true);
        caption.setPadding(0, host.dp(9), 0, 0);
        panel.addView(caption);
        TextView content = host.text(value, 15, "#0B3A78", true);
        content.setMaxLines(2);
        content.setEllipsize(android.text.TextUtils.TruncateAt.END);
        panel.addView(content);
    }

    private void move(float distance) {
        if (panel != null && !settling) panel.setTranslationY(Math.max(0, map.getHeight() - Math.max(0, distance)));
    }

    private void release(boolean cancelled) {
        if (panel == null || settling) return;
        float distance = map.getHeight() - panel.getTranslationY();
        float threshold = Math.min(host.dp(104), map.getHeight() * .28f);
        boolean open = !cancelled && distance >= threshold;
        settling = true;
        panel.animate().translationY(open ? 0 : map.getHeight()).setDuration(open ? 200 : 150)
                .setInterpolator(new DecelerateInterpolator()).withEndAction(() -> {
                    if (open && host.order != null && !NavigationTargetPolicy.terminal(host.order)
                            && !host.isFinishing() && !host.isDestroyed()) {
                        host.openPremiumDetails(true);
                        return;
                    }
                    reset();
                }).start();
    }

    void reset() {
        if (panel == null) return;
        panel.animate().withEndAction(null).cancel();
        map.removeView(panel);
        panel = null;
        settling = false;
        host.tripInteraction(false, false);
    }

    static class Dock extends FrameLayout {
        private final TripDetailsDragPanel drag;
        private final View statusSwipe;
        private final int slop;
        private float downX, downY;
        private boolean eligible, dragging;

        Dock(DriverTripActivity host, TripDetailsDragPanel drag, View statusSwipe) {
            super(host);
            this.drag = drag;
            this.statusSwipe = statusSwipe;
            slop = ViewConfiguration.get(host).getScaledTouchSlop();
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getX();
                    downY = event.getY();
                    dragging = false;
                    eligible = statusSwipe.getHeight() == 0 || downY < statusSwipe.getTop();
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!eligible) break;
                    float up = downY - event.getY();
                    float sideways = Math.abs(event.getX() - downX);
                    if (up > slop && up > sideways * 1.25f) {
                        dragging = drag.start();
                        if (dragging) {
                            drag.move(up - slop);
                            return true;
                        }
                    } else if (sideways > slop || up < -slop) {
                        eligible = false;
                    }
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_UP:
                    eligible = false;
                    break;
            }
            return super.onInterceptTouchEvent(event);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (!dragging && event.getActionMasked() == MotionEvent.ACTION_MOVE && onInterceptTouchEvent(event))
                return true;
            if (!dragging) return super.onTouchEvent(event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_MOVE:
                    drag.move(downY - event.getY() - slop);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_POINTER_DOWN:
                    drag.release(event.getActionMasked() != MotionEvent.ACTION_UP);
                    dragging = false;
                    eligible = false;
                    break;
            }
            return true;
        }
    }
}
