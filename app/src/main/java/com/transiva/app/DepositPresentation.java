package com.transiva.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

final class DepositPresentation {
    private final Context context;
    private final boolean dark;

    DepositPresentation(Context context, boolean dark) {
        this.context = context;
        this.dark = dark;
    }

    GradientDrawable balance() {
        return gradient(0xff112b4c, 0xff1d5394, 16);
    }

    void amountField(EditText input) {
        input.setTextColor(dark ? 0xffeff6ff : 0xff142c4c);
        input.setHintTextColor(dark ? 0xffa9bbd1 : 0xff596d86);
        input.setTextSize(18);
        input.setTypeface(Typeface.DEFAULT_BOLD);
        input.setPadding(dp(14), dp(8), dp(14), dp(8));
        input.setMinimumHeight(dp(52));
        GradientDrawable field = gradient(dark ? 0xff111d30 : 0xfff8fbff,
                dark ? 0xff111d30 : 0xfff8fbff, 14);
        field.setStroke(dp(1), dark ? 0xff4d6685 : 0xffcadbf0);
        input.setBackground(field);
    }

    Button addMethod(LinearLayout parent, Method method, Runnable action) {
        Button button = new Button(context);
        button.setAllCaps(false);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setTextSize(13);
        button.setPadding(dp(12), dp(5), dp(12), dp(5));
        button.setMinimumHeight(dp(52));
        button.setStateListAnimator(null);
        button.setBackgroundTintList(null);
        SpannableString copy = new SpannableString(method.title + "\n" + method.description);
        copy.setSpan(new StyleSpan(Typeface.BOLD), 0, method.title.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        copy.setSpan(new RelativeSizeSpan(1.23f), 0, method.title.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        button.setText(copy);
        int start = dark ? method.darkStart : method.start;
        int end = dark ? method.darkEnd : method.end;
        GradientDrawable surface = gradient(start, end, 15);
        surface.setStroke(dp(1), dark ? 0xff567092 : method.border);
        GradientDrawable disabled = gradient(dark ? 0xff263448 : 0xffeef1f5,
                dark ? 0xff263448 : 0xffeef1f5, 15);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled}, disabled);
        GradientDrawable selected=gradient(dark?0xff214470:0xffd9ebff,dark?0xff193254:0xffeff7ff,15);
        selected.setStroke(dp(2),dark?0xff8abaff:0xff1f65bf);
        states.addState(new int[]{android.R.attr.state_selected},new RippleDrawable(ColorStateList.valueOf(0x30718fc9),selected,null));
        states.addState(new int[0], new RippleDrawable(ColorStateList.valueOf(0x30718fc9), surface, null));
        button.setBackground(states);
        button.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{dark ? 0xffa9b8ca : 0xff51637a, dark ? 0xfff0f6ff : method.ink}));
        button.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(5);
        parent.addView(button, params);
        return button;
    }

    private GradientDrawable gradient(int start, int end, int radius) {
        GradientDrawable drawable = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{start, end});
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    enum Method {
        QRIS("QRIS", "Pindai kode · Min. Rp10.000",
                0xffeaf5ff, 0xffd5e9ff, 0xffabcef8, 0xff123a6e, 0xff1a385f, 0xff102747),
        VA("Virtual Account (VA)", "Transfer bank · Min. Rp50.000",
                0xffeff8ff, 0xffe4eefd, 0xffbacfee, 0xff223e6a, 0xff243753, 0xff192a42),
        MANUAL("Deposit Manual", "QRIS dan bukti bayar · Verifikasi Admin",
                0xfffff8e8, 0xfffff0cd, 0xffe8c982, 0xff62400c, 0xff44351f, 0xff30291f);

        final String title, description;
        final int start, end, border, ink, darkStart, darkEnd;

        Method(String title, String description, int start, int end, int border,
               int ink, int darkStart, int darkEnd) {
            this.title = title;
            this.description = description;
            this.start = start;
            this.end = end;
            this.border = border;
            this.ink = ink;
            this.darkStart = darkStart;
            this.darkEnd = darkEnd;
        }
    }
}
