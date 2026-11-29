package com.transiva.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;

/** Colors and compact controls shared by the map trip screens and active order tabs. */
final class TripChrome {
    static final int BLUE = 0xff105ac0;
    static final int PEARL = 0xfff7faff;
    static final int NAVY = 0xff102b4e;
    static final int NIGHT_INK = 0xffd8e7fa;

    private TripChrome() {}

    static int ink(Context context) {
        return DriverThemeTokens.isDark(context) ? NIGHT_INK : NAVY;
    }

    static Drawable icon(Context context, int resource, int sizeDp, int ink) {
        Drawable icon = context.getDrawable(resource).mutate();
        int size = DriverResponsiveUi.dp(context, sizeDp);
        icon.setBounds(0, 0, size, size);
        icon.setColorFilter(ink, PorterDuff.Mode.SRC_IN);
        return icon;
    }

    static Drawable control(Context context, int fill, int border, int radiusDp, int insetDp) {
        int radius = DriverResponsiveUi.dp(context, radiusDp);
        GradientDrawable surface = DriverNavigationUi.roundRect(fill, radius);
        if (border != 0) surface.setStroke(DriverResponsiveUi.dp(context, 1), border);
        int ripple = fill == BLUE ? 0x3df7faff : 0x2578baff;
        RippleDrawable button = new RippleDrawable(ColorStateList.valueOf(ripple), surface, null);
        return insetDp == 0 ? button : new InsetDrawable(button, DriverResponsiveUi.dp(context, insetDp));
    }
}
