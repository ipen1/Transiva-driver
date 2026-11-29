package com.transiva.app;

import android.app.Activity;
import android.text.Editable;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class RupiahGoldText {
    private static final int GOLD = 0xffffe5a2;
    private static final int INK = 0xff3b260d;
    private static final Pattern MONEY = Pattern.compile("(?i)(?<![\\p{L}0-9])Rp\\.?[ \\u00a0]*[0-9]+(?:[.,][0-9]+)*");

    private RupiahGoldText() {}

    static void install(Activity activity) {
        View decor = activity.getWindow().getDecorView();
        WeakHashMap<TextView, Boolean> observed = new WeakHashMap<>();
        decor.getViewTreeObserver().addOnGlobalLayoutListener(() -> observe(decor, observed));
    }

    private static void observe(View view, WeakHashMap<TextView, Boolean> observed) {
        if (view instanceof TextView && !(view instanceof EditText)) {
            TextView text = (TextView) view;
            if (observed.put(text, Boolean.TRUE) == null) {
                text.addTextChangedListener(new TextWatcher() {
                    private boolean applying;
                    @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
                    @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
                    @Override public void afterTextChanged(Editable textValue) {
                        if (applying) return;
                        applying = true;
                        try { highlight(text); } finally { applying = false; }
                    }
                });
                highlight(text);
            }
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) observe(group.getChildAt(i), observed);
        }
    }

    private static void highlight(TextView label) {
        CharSequence text = label.getText();
        Matcher match = MONEY.matcher(text);
        if (!match.find()) return;
        if (text instanceof Spanned && ((Spanned) text).getSpans(0,text.length(),MoneyBackground.class).length > 0) return;
        Spannable styled = new SpannableString(text);
        do {
            styled.setSpan(new MoneyBackground(), match.start(), match.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            styled.setSpan(new ForegroundColorSpan(INK), match.start(), match.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        } while (match.find());
        label.setText(styled, TextView.BufferType.SPANNABLE);
    }

    private static final class MoneyBackground extends BackgroundColorSpan {
        MoneyBackground() { super(GOLD); }
    }
}
