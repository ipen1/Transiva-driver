package com.transiva.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ScrollView;
import android.widget.TextView;

final class ChatRoomUi {
    static final int SECURE_RECEIPT_ID = View.generateViewId();
    private static final long FOLLOW_WINDOW_MS = 1200;
    private static final java.util.Map<ScrollView, View.OnLayoutChangeListener> FOLLOWERS =
            new java.util.WeakHashMap<>();

    private static final java.util.Set<View> LOCAL_ROWS = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    private ChatRoomUi() {}

    static void keepLocal(View row) { LOCAL_ROWS.add(row); }

    static boolean isLocal(View row) { return LOCAL_ROWS.contains(row); }

    static TextView security(Context context) {
        TextView banner = new TextView(context);
        banner.setTextSize(11);
        banner.setGravity(Gravity.CENTER);
        banner.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        banner.setTextColor(0xff184263);
        banner.setPadding(dp(context,12),dp(context,7),dp(context,12),dp(context,7));
        GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xffedf5ff,0xfffbf8ef});
        fill.setCornerRadius(dp(context,14));
        fill.setStroke(dp(context,1),0xffd4e2f0);
        banner.setBackground(fill);
        return banner;
    }

    static void secureLabel(TextView banner, String label, boolean secured) {
        if (label.contentEquals(banner.getText()) && Boolean.valueOf(secured).equals(banner.getTag())) return;
        banner.setTag(secured);
        Drawable icon = secured ? new LockIcon(banner.getContext()) : null;
        banner.setCompoundDrawablePadding(dp(banner.getContext(),7));
        banner.setCompoundDrawablesRelativeWithIntrinsicBounds(icon,null,null,null);
        banner.setText(label);
    }

    static void followLatest(ScrollView scroll) {
        if (scroll == null || scroll.getChildCount() == 0) return;
        View content=scroll.getChildAt(0);
        View.OnLayoutChangeListener previous=FOLLOWERS.remove(scroll);
        if (previous!=null) content.removeOnLayoutChangeListener(previous);
        Runnable move=() -> {
            if (!scroll.isAttachedToWindow()) return;
            scroll.scrollTo(0, Math.max(0, content.getBottom() + scroll.getPaddingBottom() - scroll.getHeight()));
        };
        View.OnLayoutChangeListener follower=(v,l,t,r,b,ol,ot,or,ob) -> {
            if (b-t != ob-ot) scroll.post(move);
        };
        FOLLOWERS.put(scroll,follower);
        content.addOnLayoutChangeListener(follower);
        scroll.post(move);
        scroll.postOnAnimation(move);
        scroll.postDelayed(() -> {
            content.removeOnLayoutChangeListener(follower);
            if (FOLLOWERS.get(scroll)==follower) FOLLOWERS.remove(scroll);
        },FOLLOW_WINDOW_MS);
    }

    static int dp(Context context,int value) {
        return Math.round(value*context.getResources().getDisplayMetrics().density);
    }

    private static final class LockIcon extends Drawable {
        private final int size;
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);

        LockIcon(Context context) { size=dp(context,14); }
        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }

        @Override public void draw(Canvas canvas) {
            canvas.save();
            canvas.translate(getBounds().left,getBounds().top);
            canvas.scale(getBounds().width()/16f,getBounds().height()/16f);
            paint.setColor(0xff24769e);
            paint.setStrokeWidth(1.6f);
            paint.setStyle(Paint.Style.STROKE);
            canvas.drawRoundRect(2.6f,7f,13.4f,14.5f,2f,2f,paint);
            canvas.drawArc(4.7f,1.5f,11.3f,11.4f,180,180,false,paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(8,10.8f,1,paint);
            canvas.restore();
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
