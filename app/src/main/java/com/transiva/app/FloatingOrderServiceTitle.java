package com.transiva.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.view.View;
import android.widget.TextView;

/** A single accent sweep when a newly rendered service title becomes visible. */
final class FloatingOrderServiceTitle extends TextView {
    private final int accent;
    private final int highlight;
    private final Matrix offset = new Matrix();
    private LinearGradient sheen;
    private ValueAnimator sweep;
    private float progress;
    private boolean played;

    FloatingOrderServiceTitle(Context context, String name, int accent, int highlight) {
        super(context);
        this.accent = accent;
        this.highlight = highlight;
        setText(name);
        setTextColor(accent);
        setTextSize(20);
        setTypeface(null, Typeface.BOLD);
        setMaxLines(2);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (played || getWindowVisibility() != View.VISIBLE || DevicePerformanceProfile.get(getContext()).reduceMapMotion
                || (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled())) return;
        played = true;
        sweep = ValueAnimator.ofFloat(-0.6f, 1.3f);
        sweep.setDuration(1250);
        sweep.addUpdateListener(animator -> {
            progress = (float) animator.getAnimatedValue();
            invalidate();
        });
        sweep.start();
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        if (width > 0) sheen = new LinearGradient(0, 0, Math.max(1, width * .42f), 0,
                new int[]{accent, highlight, accent}, null, Shader.TileMode.CLAMP);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (sweep != null && sweep.isRunning() && sheen != null) {
            offset.setTranslate(getWidth() * progress, 0);
            sheen.setLocalMatrix(offset);
            getPaint().setShader(sheen);
        }
        super.onDraw(canvas);
        getPaint().setShader(null);
    }

    @Override protected void onDetachedFromWindow() {
        if (sweep != null) sweep.cancel();
        super.onDetachedFromWindow();
    }
}
