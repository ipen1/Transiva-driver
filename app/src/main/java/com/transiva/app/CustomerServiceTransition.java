package com.transiva.app;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;

/** An in-window service transition while the access check completes. */
final class CustomerServiceTransition extends View {
    private static final long MINIMUM_MS=260;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final long started=SystemClock.uptimeMillis();
    private ValueAnimator progress;
    private float angle;

    static CustomerServiceTransition show(Activity host) {
        ViewGroup root=host.findViewById(android.R.id.content);
        CustomerServiceTransition effect=new CustomerServiceTransition(host);
        if (root!=null) root.addView(effect,new FrameLayout.LayoutParams(-1,-1));
        return effect;
    }

    private CustomerServiceTransition(Activity host) {
        super(host);
        setClickable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setAlpha(0);
    }

    long remaining() {
        return Math.max(0,MINIMUM_MS-(SystemClock.uptimeMillis()-started));
    }

    void dismiss() {
        if (getParent() instanceof ViewGroup) ((ViewGroup)getParent()).removeView(this);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (Build.VERSION.SDK_INT>=26 && !ValueAnimator.areAnimatorsEnabled()) {
            setAlpha(1);
            return;
        }
        animate().alpha(1f).setDuration(140).start();
        progress=ValueAnimator.ofFloat(0f,360f);
        progress.setDuration(850);
        progress.setRepeatCount(ValueAnimator.INFINITE);
        progress.setInterpolator(new LinearInterpolator());
        progress.addUpdateListener(value -> { angle=(float)value.getAnimatedValue();invalidate(); });
        progress.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (progress!=null) progress.cancel();
        animate().cancel();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        float d=getResources().getDisplayMetrics().density;
        float cx=getWidth()/2f, cy=getHeight()/2f;
        canvas.drawColor(0x240a1932);
        paint.setColor(0x25071c3a);
        canvas.drawRoundRect(cx-33*d,cy-29*d,cx+33*d,cy+37*d,22*d,22*d,paint);
        paint.setShader(new LinearGradient(cx-31*d,cy-31*d,cx+31*d,cy+31*d,
                new int[]{0xff173967,0xff0e78d6},null,Shader.TileMode.CLAMP));
        canvas.drawRoundRect(cx-31*d,cy-31*d,cx+31*d,cy+31*d,20*d,20*d,paint);
        paint.setShader(null);
        paint.setStrokeWidth(2.5f*d);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(0x65d4efff);
        canvas.drawCircle(cx,cy,13*d,paint);
        paint.setColor(0xffecf8ff);
        canvas.drawArc(new RectF(cx-13*d,cy-13*d,cx+13*d,cy+13*d),angle,112,false,paint);
        paint.setStyle(Paint.Style.FILL);
    }
}
