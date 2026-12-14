package com.transiva.app;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.View;

final class TripUnreadBadge extends Drawable {
    private final View host;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int count;

    TripUnreadBadge(View host) {
        this.host = host;
        ink.setTypeface(Typeface.DEFAULT_BOLD);
        ink.setTextAlign(Paint.Align.CENTER);
    }

    void setCount(int value) {
        if (count == value) return;
        count = value;
        invalidateSelf();
    }

    @Override public void draw(Canvas canvas) {
        if (count <= 0) return;
        float density = host.getResources().getDisplayMetrics().density;
        String label = count > 99 ? "99+" : String.valueOf(count);
        ink.setTextSize(9 * density);
        float height = 15 * density;
        float width = Math.max(height, ink.measureText(label) + 5 * density);
        float top = getBounds().top + 3 * density;
        float left = host.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                ? getBounds().left + 3 * density : getBounds().right - width - 3 * density;
        ink.setColor(0xff8c1936);
        canvas.drawRoundRect(left, top, left + width, top + height, height / 2, height / 2, ink);
        ink.setColor(0xffffffff);
        canvas.drawText(label, left + width / 2, top + (height - ink.ascent() - ink.descent()) / 2, ink);
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
