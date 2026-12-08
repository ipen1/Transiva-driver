package com.transiva.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.TextView;

final class SimpelChatBubble {
    private SimpelChatBubble() {}

    static GradientDrawable background(Context context, boolean mine, boolean dark) {
        float density=context.getResources().getDisplayMetrics().density;
        float round=16*density, tail=5*density;
        GradientDrawable shape=new GradientDrawable();
        shape.setCornerRadii(new float[]{round,round,round,round,
                mine?tail:round,mine?tail:round,mine?round:tail,mine?round:tail});
        shape.setColor(mine?0xFF174DB6:dark?0xFF243750:0xFFE8F0FC);
        if (!mine) shape.setStroke(Math.max(1,Math.round(density)),dark?0xFF344B68:0xFFD8E5F7);
        return shape;
    }

    static void reveal(View view) {
        if (Build.VERSION.SDK_INT>=26 && !ValueAnimator.areAnimatorsEnabled()) return;
        view.setAlpha(0f);
        view.setScaleX(.98f);
        view.setScaleY(.98f);
        view.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(190).setInterpolator(new DecelerateInterpolator()).start();
    }
}
