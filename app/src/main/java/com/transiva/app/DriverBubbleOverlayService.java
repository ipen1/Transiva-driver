package com.transiva.app;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;

/**
 * Lightweight Messenger-style overlay companion.
 * Does not own GPS/polling and deliberately is NOT a second foreground service.
 */
public final class DriverBubbleOverlayService extends Service {
    private static final String PENDING_PREF = "transiva_bubble_pending";
    private static final long DEFAULT_PREVIEW_MS = 4200L;
    private static volatile DriverBubbleOverlayService instance;

    private WindowManager wm;
    private FrameLayout bubbleRoot;
    private TextView badge;
    private TextView mentionBadge;
    private TextView preview;
    private TextView closeTarget;
    private WindowManager.LayoutParams bubbleLp;
    private WindowManager.LayoutParams previewLp;
    private WindowManager.LayoutParams closeLp;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Runnable hidePreview;
    private String lastType = "";
    private String lastOrderId = "";
    private String lastRoomId = "";
    private long lastMentionId = 0L;
    private boolean lastWasOffer;
    private String lastOfferSource = "";
    private long nextOfferSync;
    private boolean syncingOffers;
    private final Runnable badgeTick = this::renderBadge;
    private SharedPreferences unreadPreferences;
    private final SharedPreferences.OnSharedPreferenceChangeListener unreadListener =
            (preferences, key) -> refreshBadge();

    static void refreshBadge() {
        DriverBubbleOverlayService service = instance;
        if (service != null) service.main.post(service::renderBadge);
    }

    private void renderBadge() {
        main.removeCallbacks(badgeTick);
        if (bubbleRoot == null) return;
        int orders = DriverBubbleOrders.count(this);
        syncAvailableOffers(orders > 0);
        int messages = DriverMessageUnreadRepository.totalUnread(this);
        int mentions = DriverGlobalChatStore.getUnreadMentions(this);
        int merchant = DriverMessageUnreadRepository.merchantUnreadCount(this, "");
        int total = orders + messages + merchant;
        mentionBadge.setVisibility(mentions > 0 ? View.VISIBLE : View.GONE);
        mentionBadge.setContentDescription(mentions + " tag baru di Driver Lounge");
        badge.setText(total > 99 ? "99+" : String.valueOf(total));
        badge.setVisibility(total > 0 ? View.VISIBLE : View.GONE);
        bubbleRoot.setContentDescription(total > 0 ? "Transiva Driver, " + total + " notifikasi baru" : "Transiva Driver");

        boolean stillUnread = true;
        if (lastWasOffer) stillUnread = DriverBubbleOrders.contains(this, lastOrderId, lastOfferSource);
        else if (lastType.contains("mention")) stillUnread = mentions > 0;
        else if ("merchant_driver_chat".equals(lastType)) {
            stillUnread = DriverMessageUnreadRepository.merchantUnreadCount(this, lastRoomId) > 0;
        } else if (lastType.contains("chat") || lastType.contains("message")) {
            stillUnread = DriverMessageUnreadRepository.isUnread(this, lastOrderId, lastRoomId);
        }
        if (!stillUnread) {
            hidePreviewNow();
            lastWasOffer = false;
            lastType = "";
        }
        main.postDelayed(badgeTick, orders > 0 ? 1000L : 15_000L);
    }

    private void syncAvailableOffers(boolean hasOrders) {
        if (!DriverBubbleController.eligible(this) || TransivaDriverApplication.offerMonitorResumed()) return;
        long elapsed = android.os.SystemClock.elapsedRealtime();
        if (syncingOffers || elapsed < nextOfferSync || SmartTrafficV103.remaining("driver_order_signal.php")>0) return;
        SessionManager session = new SessionManager(this);
        DriverSessionOwner owner = DriverSessionOwner.capture(this);
        if (!owner.current()) return;
        long requestedAt = System.currentTimeMillis();
        nextOfferSync = elapsed + (hasOrders ? 5_000 : 15_000);
        syncingOffers = true;
        if (!DriverNetworkExecutor.execute(() -> {
            org.json.JSONArray offers = null;
            try {
                org.json.JSONObject reply = DriverMessageApi.get(session,
                        DriverApiConfig.BASE_URL + "driver_order_signal.php", owner);
                if (reply.optBoolean("success")) offers = reply.optJSONArray("offers");
            } catch (Exception ignored) {
                // Keep the current count until a successful snapshot or expiry.
            }
            org.json.JSONArray latest = offers;
            main.post(() -> {
                syncingOffers = false;
                if (instance == this) owner.runIfCurrent(() ->
                        DriverBubbleOrders.reconcile(this, latest, requestedAt));
            });
        })) syncingOffers = false;
    }

    public static void publish(Context context, String type, String text,
                               String orderId, String roomId, long mentionId,
                               boolean newOrder, String source) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        if (!DriverBubbleController.enabled(app) || !DriverBubbleController.canOverlay(app)
                || !DriverBubbleController.driverOnline(app)) return;
        // Simpan event singkat terlebih dahulu. Jika proses baru saja dihidupkan
        // oleh FCM, event tetap dapat ditampilkan setelah service overlay hidup.
        try {
            app.getSharedPreferences(PENDING_PREF, MODE_PRIVATE).edit()
                    .putString("owner", DriverBubbleOrders.account(app))
                    .putString("type", safeStatic(type))
                    .putString("text", safeStatic(text))
                    .putString("order_id", safeStatic(orderId))
                    .putString("room_id", safeStatic(roomId))
                    .putLong("mention_id", mentionId)
                    .putBoolean("new_order", newOrder)
                    .putString("source", safeStatic(source))
                    .putBoolean("has_event", true)
                    .apply();
        } catch (Throwable ignored) {}

        DriverBubbleOverlayService s = instance;
        if (s != null) {
            s.main.post(() -> {
                if (newOrder) s.nextOfferSync = 0;
                s.consumePendingEvent();
            });
            return;
        }
        DriverBubbleController.start(app);
    }

    private static String safeStatic(String value) {
        return value == null ? "" : value.trim();
    }

    static void clearPending(Context context) {
        SharedPreferences pending = context.getSharedPreferences(PENDING_PREF, MODE_PRIVATE);
        if (pending.contains("type")) pending.edit().clear().apply();
    }

    @Override public void onCreate() {
        super.onCreate();
        instance = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (wm == null || !DriverBubbleController.eligible(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            if (bubbleRoot == null) createViews();
            SharedPreferences currentUnread = DriverMessageUnreadRepository.prefs(this);
            if (unreadPreferences != currentUnread) {
                if (unreadPreferences != null) unreadPreferences.unregisterOnSharedPreferenceChangeListener(unreadListener);
                unreadPreferences = currentUnread;
                unreadPreferences.registerOnSharedPreferenceChangeListener(unreadListener);
            }
            consumePendingEvent();
            renderBadge();
            return START_STICKY;
        } catch (WindowManager.BadTokenException | SecurityException error) {
            NavigationDiagnostics.error(this, "BUBBLE_WINDOW_FAILED", error);
            stopSelf();
            return START_NOT_STICKY;
        }
    }

    private void consumePendingEvent() {
        try {
            if (bubbleRoot == null || !DriverBubbleController.eligible(this)) return;
            SharedPreferences p = getSharedPreferences(PENDING_PREF, MODE_PRIVATE);
            if (!p.getBoolean("has_event", false)) return;
            if (!DriverBubbleOrders.account(this).equals(p.getString("owner", ""))) {
                p.edit().clear().apply();
                return;
            }
            String type = p.getString("type", "");
            String text = p.getString("text", "");
            String orderId = p.getString("order_id", "");
            String roomId = p.getString("room_id", "");
            long mentionId = p.getLong("mention_id", 0L);
            boolean newOrder = p.getBoolean("new_order", false);
            p.edit().putBoolean("has_event", false).apply();
            showEvent(type, text, orderId, roomId, mentionId, newOrder, p.getString("source", ""));
        } catch (Throwable ignored) {}
    }

    private void createViews() {
        if (wm == null || bubbleRoot != null) return;
        final int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        bubbleRoot = new FrameLayout(this);
        bubbleRoot.setClipChildren(false);
        ImageView icon = new ImageView(this);
        android.graphics.Bitmap bubbleBitmap = ResourceUpdateManager.loadBitmapOverride(this, "images/bubble_icon.png");
        if (bubbleBitmap == null) bubbleBitmap = ResourceUpdateManager.loadBitmapOverride(this, "images/bubble_icon.webp");
        if (bubbleBitmap != null) icon.setImageBitmap(bubbleBitmap);
        else icon.setImageResource(R.mipmap.ic_launcher);
        icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        icon.setBackground(circle("#FFFFFF", "#D7E8FF", 2));
        icon.setPadding(dp(3), dp(3), dp(3), dp(3));
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(dp(58), dp(58));
        iconLp.gravity = Gravity.CENTER;
        bubbleRoot.addView(icon, iconLp);

        badge = new TextView(this);
        badge.setText("1");
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(11);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(circle("#E53935", "#FFFFFF", 2));
        badge.setVisibility(View.GONE);
        FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(dp(27), dp(23), Gravity.TOP | Gravity.END);
        badgeLp.topMargin = dp(1);
        bubbleRoot.addView(badge, badgeLp);
        mentionBadge = new TextView(this);
        mentionBadge.setText("@");
        mentionBadge.setGravity(Gravity.CENTER);
        mentionBadge.setTextColor(Color.WHITE);
        mentionBadge.setTextSize(17);
        mentionBadge.setBackground(circle("#0A57B6", "#FFFFFF", 2));
        mentionBadge.setVisibility(View.GONE);
        mentionBadge.setOnClickListener(v -> openMentions());
        bubbleRoot.addView(mentionBadge, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.BOTTOM | Gravity.END));

        bubbleLp = new WindowManager.LayoutParams(dp(68), dp(68), type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        bubbleLp.gravity = Gravity.TOP | Gravity.LEFT;
        Point screen = screenSize();
        bubbleLp.x = clampPosition(dp(10), screen.x, bubbleLp.width);
        bubbleLp.y = clampPosition(dp(180), screen.y, bubbleLp.height);
        wm.addView(bubbleRoot, bubbleLp);

        preview = new TextView(this);
        preview.setTextColor(Color.WHITE);
        preview.setTextSize(13);
        preview.setGravity(Gravity.CENTER_VERTICAL);
        preview.setMaxLines(2);
        preview.setEllipsize(android.text.TextUtils.TruncateAt.END);
        preview.setPadding(dp(14), dp(9), dp(14), dp(9));
        preview.setBackground(round("#E91B2533", 18));
        previewLp = new WindowManager.LayoutParams(dp(245), WindowManager.LayoutParams.WRAP_CONTENT,
                type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT);
        previewLp.gravity = Gravity.TOP | Gravity.LEFT;
        previewLp.x = dp(80);
        previewLp.y = bubbleLp.y + dp(8);
        preview.setVisibility(View.GONE);
        wm.addView(preview, previewLp);

        closeTarget = new TextView(this);
        closeTarget.setText("×");
        closeTarget.setTextColor(Color.WHITE);
        closeTarget.setTextSize(34);
        closeTarget.setGravity(Gravity.CENTER);
        closeTarget.setBackground(circle("#D9D32F2F", "#55FFFFFF", 1));
        closeTarget.setVisibility(View.GONE);
        closeLp = new WindowManager.LayoutParams(dp(74), dp(74), type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT);
        closeLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        closeLp.y = dp(28);
        wm.addView(closeTarget, closeLp);

        installDrag();
        bubbleRoot.setOnClickListener(v -> openLastTarget());
    }

    private void installDrag() {
        bubbleRoot.setOnTouchListener(new View.OnTouchListener() {
            float downRawX, downRawY;
            float centerOffsetX, centerOffsetY;
            int startX, startY;
            boolean dragging;
            final int[] closeLocation = new int[2];

            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = e.getRawX(); downRawY = e.getRawY();
                        centerOffsetX = v.getWidth() / 2f - e.getX();
                        centerOffsetY = v.getHeight() / 2f - e.getY();
                        startX = bubbleLp.x; startY = bubbleLp.y; dragging = false;
                        closeTarget.setAlpha(.72f);
                        closeTarget.setVisibility(View.VISIBLE);
                        hidePreviewNow();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - downRawX;
                        float dy = e.getRawY() - downRawY;
                        if (Math.abs(dx) > dp(4) || Math.abs(dy) > dp(4)) dragging = true;
                        Point bounds = screenSize();
                        bubbleLp.x = clampPosition(startX + Math.round(dx), bounds.x, bubbleLp.width);
                        bubbleLp.y = clampPosition(startY + Math.round(dy), bounds.y, bubbleLp.height);
                        try { wm.updateViewLayout(bubbleRoot, bubbleLp); } catch (Throwable ignored) {}
                        boolean hit = dragging && isOverClose(e);
                        closeTarget.setAlpha(hit ? 1f : .72f);
                        return true;
                    case MotionEvent.ACTION_UP:
                        boolean close = dragging && isOverClose(e);
                        closeTarget.setVisibility(View.GONE);
                        if (close) {
                            hidePreviewNow();
                            bubbleRoot.setVisibility(View.GONE);
                            DriverBubbleController.dismiss(DriverBubbleOverlayService.this);
                            return true;
                        }
                        if (!dragging) v.performClick();
                        snapToEdge();
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        closeTarget.setVisibility(View.GONE);
                        snapToEdge();
                        return true;
                }
                return false;
            }

            private boolean isOverClose(MotionEvent e) {
                if (closeTarget.getWidth() == 0 || closeTarget.getHeight() == 0) return false;
                closeTarget.getLocationOnScreen(closeLocation);
                float targetX = closeLocation[0] + closeTarget.getWidth() / 2f;
                float targetY = closeLocation[1] + closeTarget.getHeight() / 2f;
                float bubbleX = e.getRawX() + centerOffsetX;
                float bubbleY = e.getRawY() + centerOffsetY;
                return Math.hypot(bubbleX - targetX, bubbleY - targetY)
                        <= closeTarget.getWidth() / 2f + dp(18);
            }
        });
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        main.post(() -> {
            if (bubbleRoot == null) return;
            hidePreviewNow();
            snapToEdge();
        });
    }

    private Point screenSize() {
        Point point = new Point();
        wm.getDefaultDisplay().getSize(point);
        return point;
    }

    private static int clampPosition(int value, int available, int size) {
        return Math.max(0, Math.min(value, available - size));
    }

    private void snapToEdge() {
        Point screen = screenSize();
        boolean left = bubbleLp.x + bubbleLp.width / 2 < screen.x / 2;
        int x = left ? dp(8) : screen.x - bubbleLp.width - dp(8);
        bubbleLp.x = clampPosition(x, screen.x, bubbleLp.width);
        bubbleLp.y = clampPosition(bubbleLp.y, screen.y, bubbleLp.height);
        try { wm.updateViewLayout(bubbleRoot, bubbleLp); } catch (IllegalArgumentException ignored) {}
    }

    private void positionPreview() {
        Point screen = screenSize();
        int gap = dp(6);
        int left = Math.max(0, bubbleLp.x - 2 * gap);
        int right = Math.max(0, screen.x - bubbleLp.x - bubbleLp.width - 2 * gap);
        int width = Math.min(dp(245), Math.max(left, right));
        boolean beside = width >= dp(125);
        previewLp.width = beside ? width : Math.max(1, Math.min(dp(245), screen.x - 2 * gap));
        int x = !beside ? bubbleLp.x
                : right >= left ? bubbleLp.x + bubbleLp.width + gap : bubbleLp.x - width - gap;
        preview.measure(View.MeasureSpec.makeMeasureSpec(previewLp.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int height = preview.getMeasuredHeight();
        int y = bubbleLp.y + dp(8);
        if (!beside) {
            y = bubbleLp.y + bubbleLp.height + gap;
            if (y + height > screen.y) y = bubbleLp.y - height - gap;
        }
        previewLp.x = clampPosition(x, screen.x, previewLp.width);
        previewLp.y = clampPosition(y, screen.y, height);
        try { wm.updateViewLayout(preview, previewLp); } catch (IllegalArgumentException ignored) {}
    }

    private void showEvent(String type, String text, String orderId, String roomId,
                           long mentionId, boolean newOrder, String source) {
        if (bubbleRoot == null || !DriverBubbleController.eligible(this)) return;
        lastWasOffer = newOrder;
        lastOfferSource = source;
        lastType = safe(type);
        lastOrderId = safe(orderId);
        lastRoomId = safe(roomId);
        lastMentionId = mentionId;
        renderBadge();
        if (lastType.isEmpty()) return;
        String message = safe(text);
        if (message.isEmpty()) return;
        preview.setText(message);
        positionPreview();
        preview.setAlpha(0f);
        preview.setVisibility(View.VISIBLE);
        preview.animate().alpha(1f).setDuration(160L).start();
        if (hidePreview != null) main.removeCallbacks(hidePreview);
        hidePreview = () -> {
            if (preview == null) return;
            preview.animate().alpha(0f).setDuration(180L).withEndAction(() -> {
                if (preview != null) preview.setVisibility(View.GONE);
            }).start();
        };
        long previewMs = DEFAULT_PREVIEW_MS;
        try {
            org.json.JSONObject cfg = ResourceUpdateManager.loadJsonOverride(this, "config/bubble.json");
            if (cfg != null) previewMs = Math.max(1800L, Math.min(8000L, cfg.optLong("preview_ms", DEFAULT_PREVIEW_MS)));
        } catch (Throwable ignored) {}
        main.postDelayed(hidePreview, previewMs);
    }

    private void openMentions() {
        Intent intent = new Intent(this, DriverGlobalChatActivity.class)
                .putExtra("jump_message_id", DriverGlobalChatStore.getLastMentionId(this))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try { startActivity(intent); } catch (android.content.ActivityNotFoundException ignored) { }
    }

    private void openLastTarget() {
        Intent i;
        if (lastType.contains("mention") || "driver_global_mention".equals(lastType)) {
            i = new Intent(this, DriverGlobalChatActivity.class);
            if (lastMentionId > 0) i.putExtra("jump_message_id", lastMentionId);
        } else if ("merchant_driver_chat".equals(lastType)) {
            i = new Intent(this, DriverMerchantChatActivity.class).putExtra("order_db_id", lastOrderId);
        } else if (lastType.contains("chat") || lastType.contains("message")) {
            i = new Intent(this, DriverChatRoomActivity.class);
            if (!lastOrderId.isEmpty()) i.putExtra("order_id", lastOrderId);
            if (!lastRoomId.isEmpty()) i.putExtra("room_id", lastRoomId);
            if ("pickup_orders".equals(lastOfferSource) || "pickup".equals(lastOfferSource)) {
                i.putExtra("order_source", "pickup_orders");
            }
        } else {
            i = new Intent(this, DriverDashboardActivity.class);
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try { startActivity(i); } catch (Throwable ignored) {}
    }

    private void hidePreviewNow() {
        if (hidePreview != null) main.removeCallbacks(hidePreview);
        if (preview != null) preview.setVisibility(View.GONE);
    }

    @Override public void onTaskRemoved(Intent rootIntent) {
        DriverBubbleController.dismiss(this);
        super.onTaskRemoved(rootIntent);
    }

    @Override public void onDestroy() {
        instance = null;
        main.removeCallbacksAndMessages(null);
        if (unreadPreferences != null) unreadPreferences.unregisterOnSharedPreferenceChangeListener(unreadListener);
        hidePreviewNow();
        remove(bubbleRoot); remove(preview); remove(closeTarget);
        bubbleRoot = null; preview = null; closeTarget = null;
        super.onDestroy();
    }

    private void remove(View v) { if (v == null || wm == null) return; try { wm.removeView(v); } catch (Throwable ignored) {} }
    @Nullable @Override public IBinder onBind(Intent intent) { return null; }
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private String safe(String s) { return s == null ? "" : s.trim(); }
    private GradientDrawable circle(String fill, String stroke, int sw) { GradientDrawable g = new GradientDrawable(); g.setShape(GradientDrawable.OVAL); g.setColor(Color.parseColor(fill)); g.setStroke(dp(sw), Color.parseColor(stroke)); return g; }
    private GradientDrawable round(String fill, int r) { GradientDrawable g = new GradientDrawable(); g.setColor(Color.parseColor(fill)); g.setCornerRadius(dp(r)); return g; }
}
