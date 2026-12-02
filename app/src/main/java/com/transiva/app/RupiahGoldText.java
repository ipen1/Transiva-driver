package com.transiva.app;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ReplacementSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class RupiahGoldText {
    private static final Pattern MONEY = Pattern.compile("(?i)(?<![\\p{L}0-9])Rp\\.?[ \\u00a0\\u202f]*[0-9]+(?:[.,][0-9]+)*");
    private static final WeakHashMap<View, Boolean> ROOTS = new WeakHashMap<>();

    private static final WeakHashMap<TextView, Boolean> PLAIN_COLOR = new WeakHashMap<>();

    private RupiahGoldText() {}

    static void usePlainColor(TextView label) {
        PLAIN_COLOR.put(label, Boolean.TRUE);
    }

    static void install(Activity activity) {
        install(activity.getWindow().getDecorView());
    }

    static void install(View root) {
        if (ROOTS.put(root, Boolean.TRUE) != null) return;
        WeakHashMap<TextView, Boolean> observed = new WeakHashMap<>();
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> observe(root, observed));
        observe(root, observed);
    }

    private static void observe(View view, WeakHashMap<TextView, Boolean> observed) {
        if (view instanceof TextView && !(view instanceof EditText)) {
            TextView text = (TextView) view;
            if (PLAIN_COLOR.containsKey(text) || observed.put(text, Boolean.TRUE) != null) return;
            text.addTextChangedListener(new TextWatcher() {
                private boolean applying;

                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}

                @Override public void afterTextChanged(Editable value) {
                    if (applying) return;
                    applying = true;
                    try {
                        highlight(text);
                    } finally {
                        applying = false;
                    }
                }
            });
            highlight(text);
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) observe(group.getChildAt(i), observed);
        }
    }

    private static void highlight(TextView label) {
        CharSequence content = label.getText();
        Matcher amounts = MONEY.matcher(content);
        Spanned existing = content instanceof Spanned ? (Spanned) content : null;
        GoldSpan[] spans = existing == null ? new GoldSpan[0]
                : existing.getSpans(0, content.length(), GoldSpan.class);
        int matched = 0;
        SpannableString styled = null;
        while (amounts.find()) {
            if (styled == null && (matched >= spans.length
                    || existing.getSpanStart(spans[matched]) != amounts.start()
                    || existing.getSpanEnd(spans[matched]) != amounts.end())) {
                styled = new SpannableString(content);
                for (GoldSpan span : spans) styled.removeSpan(span);
                amounts.reset();
                continue;
            }
            if (styled != null) {
                styled.setSpan(new GoldSpan(label.getContext()), amounts.start(), amounts.end(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            matched++;
        }
        if (styled == null && matched != spans.length) {
            styled = new SpannableString(content);
            for (GoldSpan span : spans) styled.removeSpan(span);
            amounts.reset();
            while (amounts.find()) styled.setSpan(new GoldSpan(label.getContext()), amounts.start(),
                    amounts.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (styled != null) label.setText(styled, TextView.BufferType.SPANNABLE);
    }

    private static final class GoldSpan extends ReplacementSpan {
        private static final int[] DARK_GOLD = {0xffffdfa0, 0xffffedb9, 0xffe8a945};
        private static final int[] LIGHT_GOLD = {0xff74501e, 0xff865d22, 0xff684514};
        private static final float[] STOPS = {0f, .37f, 1f};
        private final Context context;
        private final Paint ink = new Paint();
        private LinearGradient gradient;
        private float gradientTop, gradientBottom;
        private boolean brightGradient;

        GoldSpan(Context context) { this.context = context; }

        @Override public int getSize(Paint paint, CharSequence text, int start, int end,
                                     Paint.FontMetricsInt metrics) {
            if (metrics != null) paint.getFontMetricsInt(metrics);
            return (int) Math.ceil(paint.measureText(text, start, end));
        }

        @Override public void draw(Canvas canvas, CharSequence text, int start, int end, float x,
                                   int top, int baseline, int bottom, Paint paint) {
            // Some screens deliberately use white text on blue even in the light theme.
            boolean bright = DriverAppSettings.isDarkMode(context) || androidx.core.graphics.ColorUtils.calculateLuminance(paint.getColor()) > .52f;
            float upper = baseline + paint.ascent() * .83f;
            float lower = baseline + paint.descent() * .12f;
            if (gradient == null || gradientTop != upper || gradientBottom != lower
                    || brightGradient != bright) {
                gradient = new LinearGradient(0, upper, 0, Math.max(upper + 1, lower),
                        bright ? DARK_GOLD : LIGHT_GOLD, STOPS, Shader.TileMode.CLAMP);
                gradientTop = upper;
                gradientBottom = lower;
                brightGradient = bright;
            }
            ink.set(paint);
            ink.setShader(gradient);
            canvas.drawText(text, start, end, x, baseline, ink);
        }
    }
}
