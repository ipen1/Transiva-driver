package com.transiva.app;

import android.app.Activity;
import android.content.Context;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import java.util.WeakHashMap;

/** One owner of system bars, cutouts and IME insets for every driver Activity. */
public final class DriverResponsiveUi {
    public enum Profile { COMPACT, SMALL, NORMAL, LARGE, TABLET }
    private static final WeakHashMap<View, int[]> BASE_PADDING = new WeakHashMap<>();
    private static final String CHAT_BUBBLE = "transiva_chat_bubble";
    private static final String MERCHANT_CHAT_BUBBLE = "transiva_merchant_chat_bubble";
    private DriverResponsiveUi() { }

    public static int availableWidth(Context context) {
        if (context instanceof Activity) {
            View content = ((Activity) context).findViewById(android.R.id.content);
            if (content != null && content.getWidth() > 0)
                return Math.max(1, content.getWidth() - content.getPaddingLeft() - content.getPaddingRight());
        }
        return Math.max(1, Math.round(context.getResources().getConfiguration().screenWidthDp
                * context.getResources().getDisplayMetrics().density));
    }

    public static Profile profile(Context context) {
        int sw = Math.round(availableWidth(context) / context.getResources().getDisplayMetrics().density);
        if (sw <= 320) return Profile.COMPACT;
        if (sw <= 359) return Profile.SMALL;
        if (sw <= 411) return Profile.NORMAL;
        if (sw <= 599) return Profile.LARGE;
        return Profile.TABLET;
    }
    public static int dp(Context c, float value) { return Math.round(value * c.getResources().getDisplayMetrics().density); }
    public static float scale(Context c) {
        switch (profile(c)) {
            case COMPACT: return .86f;
            case SMALL: return .92f;
            case LARGE: return 1.06f;
            case TABLET: return 1.16f;
            default: return 1f;
        }
    }
    public static int adaptiveDp(Context c, int normalDp) { return Math.max(1, Math.round(normalDp * scale(c))); }

    public static void apply(Activity activity) {
        if (activity == null) return;
        DriverSystemBars.install(activity);
        activity.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        View content = activity.findViewById(android.R.id.content);
        if (content == null) return;
        // The trip detail surface owns its background so its drag can reveal the map.
        content.setBackgroundColor(activity instanceof DriverTripDetailsActivity
                ? android.graphics.Color.TRANSPARENT : DriverThemeTokens.background(activity));
        if (!BASE_PADDING.containsKey(content)) {
            int[] base = {content.getPaddingLeft(), content.getPaddingTop(), content.getPaddingRight(), content.getPaddingBottom()};
            BASE_PADDING.put(content, base);
            ViewCompat.setOnApplyWindowInsetsListener(content, createInsetsListener(activity, base));
            content.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (r - l != or - ol || b - t != ob - ot) ViewCompat.requestApplyInsets(v);
            });
            content.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                private int lastWidth;

                @Override public void onGlobalLayout() {
                    int width = availableWidth(activity);
                    if (width == lastWidth) return;
                    lastWidth = width;
                    resizeBubbles(activity, content, width);
                }
            });
        }
        ViewCompat.requestApplyInsets(content);
    }

    /** The same listener used by Android dispatch and direct compat-policy tests.
     * On API 29 and below, platform WindowInsets cannot carry a synthetic typed IME override.
     * Keep policy testing before that lossy conversion; test framework dispatch separately.
     */
    static androidx.core.view.OnApplyWindowInsetsListener createInsetsListener(Activity activity, int[] base) {
        return (v, insets) -> {
            boolean pip = Build.VERSION.SDK_INT >= 26 && activity.isInPictureInPictureMode();
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            int maxWidth = fullWidth(activity) ? 0 : dp(activity, 840);
            int[] p = DriverWindowGeometry.padding(base, bars.left, bars.top, bars.right, bars.bottom,
                    ime.bottom, pip, v.getWidth(), maxWidth);
            if (v.getPaddingLeft() != p[0] || v.getPaddingTop() != p[1]
                    || v.getPaddingRight() != p[2] || v.getPaddingBottom() != p[3])
                v.setPadding(p[0], p[1], p[2], p[3]);
            DriverSystemBars.updateInsets(activity, insets.getInsets(WindowInsetsCompat.Type.systemBars()), pip);
            // Padding owns the complete safe rectangle. Zero typed values alone do not
            // consume legacy stable/system window flags. API 26 can then dispatch to
            // children and infer IME again from the root's visible frame.
            return WindowInsetsCompat.CONSUMED;
        };
    }

    static void configureChatBubble(Activity activity, TextView bubble, boolean merchant) {
        bubble.setTag(merchant ? MERCHANT_CHAT_BUBBLE : CHAT_BUBBLE);
        sizeChatBubble(activity, bubble, availableWidth(activity));
    }

    private static void sizeChatBubble(Activity activity, TextView bubble, int width) {
        Object tag = bubble.getTag();
        boolean merchant = MERCHANT_CHAT_BUBBLE.equals(tag);
        if (!merchant && !CHAT_BUBBLE.equals(tag)) return;
        int maxWidth = Math.min(dp(activity, merchant ? 420 : 520),
                Math.max(1, Math.round(width * (merchant ? .74f : .75f))));
        if (bubble.getMaxWidth() != maxWidth) bubble.setMaxWidth(maxWidth);
    }

    private static void resizeBubbles(Activity activity, View view, int width) {
        if (view instanceof TextView) sizeChatBubble(activity, (TextView) view, width);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) resizeBubbles(activity, group.getChildAt(i), width);
        }
    }

    static ScrollView mapPanelScroll(Context context, float maxHeightRatio) {
        return new ScrollView(context) {
            @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                if (View.MeasureSpec.getMode(heightMeasureSpec) == View.MeasureSpec.AT_MOST) {
                    int limit = Math.round(View.MeasureSpec.getSize(heightMeasureSpec) * maxHeightRatio);
                    heightMeasureSpec = View.MeasureSpec.makeMeasureSpec(limit, View.MeasureSpec.AT_MOST);
                }
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            }
        };
    }

    private static boolean fullWidth(Activity activity) {
        return activity instanceof TransivaCallUiActivity || activity instanceof DriverNavigationActivity
                || activity instanceof DriverLocationActivity || activity instanceof ChatCameraActivity;
    }
}
