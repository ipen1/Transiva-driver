package com.transiva.app;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ScrollView;

final class TripDetailsDismissLayout extends FrameLayout {
    private final FrameLayout surface;
    private final ScrollView scroll;
    private final Runnable close;
    private final int slop;
    private final int dismissDistance;
    private float downX, downY;
    private boolean eligible, dragging, settling, closing;

    TripDetailsDismissLayout(DriverTripDetailsActivity host, ScrollView scroll, Runnable close) {
        super(host);
        this.scroll = scroll;
        this.close = close;
        slop = ViewConfiguration.get(host).getScaledTouchSlop();
        dismissDistance = host.dp(96);
        surface = new FrameLayout(host);
        addView(surface, new LayoutParams(-1, -1));
    }

    void setSheet(View content) { surface.addView(content, new LayoutParams(-1, -1)); }

    void setProgress(View progress, LayoutParams params) { surface.addView(progress, params); }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        if (settling) return true;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getRawX();
                downY = event.getRawY();
                eligible = !scroll.canScrollVertically(-1) || isAboveScroll(downY);
                break;
            case MotionEvent.ACTION_MOVE:
                if (!eligible) break;
                float dy = event.getRawY() - downY;
                float dx = Math.abs(event.getRawX() - downX);
                if (dy > slop && dy > dx * 1.25f) {
                    dragging = true;
                    move(event);
                    return true;
                }
                if (dx > slop || dy < -slop) eligible = false;
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                eligible = false;
                break;
        }
        return super.onInterceptTouchEvent(event);
    }

    private boolean isAboveScroll(float rawY) {
        int[] location = new int[2];
        scroll.getLocationOnScreen(location);
        return rawY < location[1];
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (settling) return true;
        if (!dragging) return super.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                move(event);
                break;
            case MotionEvent.ACTION_UP:
                move(event);
                settle(surface.getTranslationY() >= Math.min(dismissDistance, getHeight() * .24f));
                break;
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_POINTER_DOWN:
                settle(false);
                break;
        }
        return true;
    }

    private void move(MotionEvent event) {
        surface.setTranslationY(Math.max(0, Math.min(getHeight(), event.getRawY() - downY - slop)));
    }

    void dismiss() {
        if (!closing) settle(true);
    }

    private void settle(boolean dismiss) {
        dragging = false;
        eligible = false;
        settling = true;
        closing = dismiss;
        surface.animate().withEndAction(null).cancel();
        surface.animate().translationY(dismiss ? getHeight() : 0).setDuration(dismiss ? 185 : 155)
                .setInterpolator(new DecelerateInterpolator()).withEndAction(() -> {
                    settling = false;
                    if (dismiss) close.run();
                }).start();
    }
}
