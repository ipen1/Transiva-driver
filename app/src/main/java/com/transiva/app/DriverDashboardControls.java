package com.transiva.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.widget.ImageButton;
import android.widget.ImageView;

final class DriverDashboardControls {
    private DriverDashboardControls() {}

    static ImageButton icon(Context context, int icon, String label) {
        ImageButton button = new ImageButton(context);
        button.setContentDescription(label);
        style(context, button, icon);
        return button;
    }

    static void style(Context context, ImageButton button, int icon) {
        int color = DriverThemeTokens.isDark(context) ? 0xffe8f2ff : 0xff0b3a68;
        button.setImageTintList(null);
        button.setImageDrawable(TripChrome.icon(context, icon, 24, color));
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setPadding(0, 0, 0, 0);
        GradientDrawable background = DriverNavigationUi.roundRect(DriverThemeTokens.surface(context),
                DriverResponsiveUi.dp(context, 13));
        background.setStroke(DriverResponsiveUi.dp(context, 1), DriverThemeTokens.border(context));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x300961c7), background, null));
        button.setElevation(DriverResponsiveUi.dp(context, 4));
    }
}
