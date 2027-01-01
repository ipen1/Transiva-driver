package com.transiva.app;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Shared New Era dialog layout; scrolling is bounded for compact Android displays. */
final class DepositTopUpDialog {
    private DepositTopUpDialog() {}

    static Dialog show(DepositTopUpScreen host, String title, LinearLayout content, boolean bottom) {
        Dialog dialog = new Dialog(host);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = host.column();
        panel.setPadding(host.dp(18), host.dp(18), host.dp(18), host.dp(18));
        panel.setBackground(host.shape(host.darkMode() ? 0xff14243a : Color.WHITE));
        TextView heading = host.label(panel, title, 19, true);
        heading.setPadding(0, 0, 0, host.dp(12));
        ScrollView viewport = new ScrollView(host) {
            @Override protected void onMeasure(int width, int height) {
                int max = (int)(host.getResources().getDisplayMetrics().heightPixels * 0.65f);
                super.onMeasure(width, View.MeasureSpec.makeMeasureSpec(max, View.MeasureSpec.AT_MOST));
            }
        };
        viewport.setFillViewport(false);
        viewport.addView(content);
        panel.addView(viewport, new LinearLayout.LayoutParams(-1, -2));
        dialog.setContentView(panel);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(host.getResources().getDisplayMetrics().widthPixels - host.dp(24), -2);
            window.setGravity(bottom ? Gravity.BOTTOM : Gravity.CENTER);
        }
        return dialog;
    }

}
