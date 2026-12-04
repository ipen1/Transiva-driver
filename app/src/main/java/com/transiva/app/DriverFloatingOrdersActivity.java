package com.transiva.app;

import android.app.Activity;
import android.content.Intent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.text.TextUtils;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;

public final class DriverFloatingOrdersActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable refresh = this::fetch;
    private final Runnable refreshContacts = this::fetchContacts;
    private final Runnable expiry = this::render;
    private final Runnable signalRefresh = this::fetchNow;
    private final BroadcastReceiver signals = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (DashboardOfferForeground.ACTION_SIMPEL_REQUEST.equals(intent.getAction())) {
                requestContacts();
            } else if (orderSignal(intent.getStringExtra("type"))) {
                main.removeCallbacks(signalRefresh);
                main.postDelayed(signalRefresh, 120L);
            }
        }
    };
    private static boolean orderSignal(String type) {
        return type != null && (type.contains("order") || type.contains("offer")
                || "trip_assigned".equals(type) || "food_group_trip".equals(type));
    }

    private DriverUiScope scope;
    private LinearLayout rows;
    private ScrollView scroll;
    private JSONObject orders;
    private JSONArray contacts;
    private boolean busy, refreshPending, contactsBusy, contactsPending;
    private long offersRevision;
    private boolean accepting;
    private boolean visible;
    private String snapshot = "";

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        scope = new DriverUiScope(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(DriverThemeTokens.background(this));
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setBackgroundColor(DriverThemeTokens.surface(this));
        TextView back = text("‹", 27, true);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("Kembali");
        back.setBackground(ripple(Color.TRANSPARENT, 0, 12));
        back.setOnClickListener(v -> finish());
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = text("Antrean order", 17, true);
        toolbar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));
        scroll = new ScrollView(this);
        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(dp(10), dp(6), dp(10), dp(12));
        rows.addView(text("Memuat antrean…", 14, false));
        scroll.addView(rows);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        DriverAppSettings.apply(this);
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        IntentFilter filter = new IntentFilter(TransivaFirebaseService.ACTION_DRIVER_DATA_CHANGED);
        filter.addAction(DashboardOfferForeground.ACTION_SIMPEL_REQUEST);
        androidx.core.content.ContextCompat.registerReceiver(this, signals, filter,
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
        render();
        fetchNow();
        requestContacts();
    }

    @Override protected void onStop() {
        visible = false;
        unregisterReceiver(signals);
        main.removeCallbacksAndMessages(null);
        super.onStop();
    }

    @Override protected void onDestroy() {
        scope.close();
        super.onDestroy();
    }

    private JSONObject post(String endpoint, JSONObject payload) throws Exception {
        return DriverMessageApi.post(new SessionManager(this), DriverApiConfig.BASE_URL + endpoint, payload, scope.owner);
    }

    private void fetch() {
        if (!visible) return;
        if (busy || accepting) {
            refreshPending = true;
            return;
        }
        busy = true;
        refreshPending = false;
        long revision = offersRevision;
        if (!scope.execute(() -> {
            long requestedAt = System.currentTimeMillis();
            JSONObject reply = queueSnapshot("driver_floating_orders.php", new JSONObject());
            scope.post(() -> {
                busy = false;
                if (!visible) return;
                if (reply != null && revision == offersRevision) {
                    orders = reply;
                    DriverBubbleOrders.reconcile(this, reply.optJSONArray("offers"), requestedAt);
                }
                render();
                boolean again = refreshPending;
                refreshPending = false;
                main.removeCallbacks(refresh);
                main.postDelayed(refresh, again ? 0L : 3000L);
            });
        })) {
            busy = false;
            main.postDelayed(refresh, 3000L);
        }
    }

    private JSONObject queueSnapshot(String endpoint, JSONObject payload) {
        try {
            JSONObject response = DriverMessageApi.postQueueSnapshot(
                    DriverApiConfig.BASE_URL + endpoint, payload, scope.owner);
            return response.optBoolean("success") ? response : null;
        } catch (Exception unavailable) {
            return null;
        }
    }

    private void requestContacts() {
        main.removeCallbacks(refreshContacts);
        fetchContacts();
    }

    private void fetchContacts() {
        if (!visible) return;
        if (contactsBusy) {
            contactsPending = true;
            return;
        }
        contactsBusy = true;
        contactsPending = false;
        if (!scope.execute(() -> {
            JSONArray latest = null;
            try {
                JSONObject reply = queueSnapshot("transsend_contact.php", new JSONObject().put("action", "list"));
                if (reply != null) latest = reply.optJSONArray("contacts");
            } catch (org.json.JSONException invalid) {
                // The next snapshot can recover independently of the order list.
            }
            JSONArray received = latest;
            scope.post(() -> {
                contactsBusy = false;
                if (!visible) return;
                if (received != null) contacts = received;
                render();
                boolean again = contactsPending;
                contactsPending = false;
                main.postDelayed(refreshContacts, again ? 0L : 6000L);
            });
        })) {
            contactsBusy = false;
            main.postDelayed(refreshContacts, 6000L);
        }
    }

    private void render() {
        main.removeCallbacks(expiry);
        if (!visible) return;
        JSONArray offers = orders == null ? null : orders.optJSONArray("offers");
        int active = orders == null ? 0 : orders.optInt("active_count");
        JSONArray groups = orders == null ? null : orders.optJSONArray("group_trips");
        long now = System.currentTimeMillis();
        long nextExpiry = Long.MAX_VALUE;
        java.util.Set<String> groupIds = new java.util.HashSet<>();
        if (groups != null) for (int i = 0; i < groups.length(); i++) {
            String id = DriverOrderCardContent.groupId(groups.optJSONObject(i));
            if (!id.isEmpty()) groupIds.add(id);
        }
        JSONArray visibleOffers = new JSONArray();
        if (offers != null) for (int i = 0; i < offers.length(); i++) {
            JSONObject order = offers.optJSONObject(i);
            if (order == null || groupIds.contains(DriverOrderCardContent.groupId(order))) continue;
            long epoch = order.optLong("offer_expires_epoch");
            String clock = order.optString("offer_expired_at");
            long remaining = epoch > 0 ? epoch * 1000L - now : clock.isEmpty() ? Long.MAX_VALUE
                    : PushExpiryPolicy.remainingMillis(java.util.Collections.singletonMap("offer_expired_at", clock), now, false);
            if (remaining <= 0) continue;
            nextExpiry = Math.min(nextExpiry, remaining);
            JSONObject display = new JSONObject();
            for (String field : new String[]{"id", "source", "order_type", "service_name", "queued",
                    "queue_position", "pickup_address", "delivery_address", "destination_address",
                    "price", "boost_amount", "boost_base", "offer_action_token", "order_id", "order_reference",
                    "group_trip_id", "note", "customer_note", "order_note", "item_name", "item_category",
                    "shopping_plan", "items", "stores", "is_trans_simpel"}) {
                try { display.putOpt(field, order.opt(field)); }
                catch (org.json.JSONException invalidField) { continue; }
            }
            visibleOffers.put(display);
        }
        JSONArray liveContacts = contacts == null ? null : new JSONArray();
        if (contacts != null) for (int i = 0; i < contacts.length(); i++) {
            JSONObject contact = contacts.optJSONObject(i);
            if (contact == null) continue;
            boolean waiting = contact.optBoolean("waiting_driver");
            if (!waiting && !"pending".equals(contact.optString("state"))) continue;
            long expires = contact.optLong("expires_epoch");
            if (!waiting && expires > 0) {
                long remaining = expires * 1000L - now;
                if (remaining <= 0) continue;
                nextExpiry = Math.min(nextExpiry, remaining);
            }
            liveContacts.put(contact);
        }
        if (nextExpiry < Long.MAX_VALUE) main.postDelayed(expiry, nextExpiry + 10L);
        String current = active + ":" + (offers == null ? "unavailable" : visibleOffers) + ":" + groups + ":" + liveContacts;
        if (current.equals(snapshot)) return;
        snapshot = current;
        int scrollY = scroll.getScrollY();
        rows.removeAllViews();
        int offerCount = visibleOffers.length() + groupIds.size();
        heading(offerCount == 0 ? "Order mengambang" : "Order mengambang · " + offerCount, 0);
        if (offers == null) listLink("Tawaran belum bisa dimuat", "Ketuk untuk coba lagi", false, this::fetchNow);
        else if (visibleOffers.length() == 0 && (groups == null || groups.length() == 0)) {
            rows.addView(muted("Belum ada tawaran atau order dalam antrean.", 14));
        }
        else for (int i = 0; i < visibleOffers.length(); i++) {
            JSONObject order = visibleOffers.optJSONObject(i);
            int limit = "pickup_orders".equals(order.optString("source")) ? 1 : 2;
            addOffer(order, active >= limit);
        }

        if (groups != null) for (int i = 0; i < groups.length(); i++) {
            JSONObject group = groups.optJSONObject(i);
            if (group != null && !DriverOrderCardContent.groupId(group).isEmpty()) addOffer(group, false);
        }

        heading("Trans Simpel & TransSend", 9);
        int pending = 0;
        if (liveContacts != null) for (int i = 0; i < liveContacts.length(); i++) {
            JSONObject item = liveContacts.optJSONObject(i);
            boolean waiting = item.optBoolean("waiting_driver");
            String service = "trans_simpel".equals(item.optString("service")) ? "Trans Simpel" : "TransSend";
            String detail = CallPeerIdentity.first(item.optString("peer_name"), "Pelanggan");
            JSONObject brief = item.optJSONObject("tiva_brief");
            if (brief != null) {
                String title = brief.optString("title");
                long authorizedTotal = brief.optLong("authorized_total");
                if (!title.isEmpty()) detail += "\n" + title;
                if (authorizedTotal > 0) detail += " · " + money(authorizedTotal);
                String preview = brief.optString("detail").trim();
                if (!preview.isEmpty()) detail += "\n" + preview;
            }
            if (waiting) detail += "\nMenunggu slot perjalanan";
            listLink(service, detail, true, () -> startActivity(new Intent(this, DriverTransSendContactsActivity.class)
                    .putExtra("focus_contact", item.optString("id"))));
            pending++;
        }
        String requests = liveContacts == null ? "Memuat permintaan…"
                : pending == 0 ? "Belum ada permintaan baru" : pending + " permintaan";
        listLink("Daftar permintaan", requests, false,
                () -> startActivity(new Intent(this, DriverTransSendContactsActivity.class)));
        scroll.post(() -> scroll.scrollTo(0, scrollY));
    }

    private void addOffer(JSONObject order, boolean reserve) {
        boolean queued = order.optBoolean("queued");
        boolean dark = DriverThemeTokens.isDark(this);
        String group = DriverOrderCardContent.groupId(order);
        DriverOrderCardContent content = new DriverOrderCardContent(order);
        int color = serviceColor(content.service, dark);
        int tint = androidx.core.graphics.ColorUtils.blendARGB(DriverThemeTokens.surface(this), color, dark ? .12f : .065f);
        LinearLayout card = column();
        card.setPadding(dp(10), dp(7), dp(10), dp(6));
        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{tint, DriverThemeTokens.surface(this), DriverThemeTokens.surface(this)});
        background.setCornerRadius(dp(14));
        background.setStroke(dp(1), androidx.core.graphics.ColorUtils.blendARGB(DriverThemeTokens.border(this), color, .22f));
        card.setBackground(background);
        card.setElevation(dp(1));

        LinearLayout header = pair(178);
        int shine = androidx.core.graphics.ColorUtils.blendARGB(color, dark ? Color.WHITE : 0xff192645, .34f);
        LinearLayout serviceBlock = column();
        FloatingOrderServiceTitle name = new FloatingOrderServiceTitle(this, content.service, color, shine);
        name.setTextSize(15);
        serviceBlock.addView(name);
        header.addView(serviceBlock);
        int position = order.optInt("queue_position");
        boolean groupInProgress = !group.isEmpty() && !"waiting_driver".equals(order.optString("state"));
        String status = queued ? (position > 0 ? "Antrean ke-" + position : "Dalam antrean")
                : groupInProgress ? "Dalam perjalanan" : "Tawaran baru";
        TextView chip = text(status, 11, true);
        chip.setTextColor(color);
        chip.setPadding(dp(6), dp(3), dp(6), dp(3));
        chip.setBackground(surface(tint, 0, 10));
        header.addView(chip);
        card.addView(header);

        addRoutePreview(card, "Jemput", DriverOrderCardContent.pickup(order));
        addRoutePreview(card, "Tujuan", DriverOrderCardContent.destination(order));
        String summary = CallPeerIdentity.first(content.lines.isEmpty() ? "" : content.lines.get(0), content.note);
        if (!summary.isEmpty()) {
            TextView preview = muted(summary.replaceAll("[\\r\\n]+", " · "), 11);
            preview.setSingleLine(true);
            preview.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(preview);
        }

        LinearLayout footer = pair(245);
        footer.addView(text(money(order.optLong("price")), 16, true));
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        TextView details = DriverOrderCardActions.control(this, "Detail");
        details.setTextSize(12);
        details.setPadding(dp(8), 0, dp(8), 0);
        details.setOnClickListener(v -> showDetails(order, content));
        actions.addView(details);
        if (!group.isEmpty()) {
            TextView open = DriverOrderCardActions.control(this, "Buka grup");
            open.setOnClickListener(v -> DriverOrderCardActions.openGroup(this, group));
            LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-2, -2);
            gap.setMarginStart(dp(4));
            actions.addView(open, gap);
        } else if (!queued) {
            TextView action = text(reserve ? "Antrekan" : "Terima", 12, true);
            action.setContentDescription(reserve ? "Terima ke antrean" : "Terima order");
            action.setTextColor(Color.WHITE);
            action.setGravity(Gravity.CENTER);
            action.setPadding(dp(9), 0, dp(9), 0);
            action.setMinHeight(dp(44));
            action.setBackground(ripple(serviceColor(content.service, false), 0, 12));
            action.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host,
                        android.view.accessibility.AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setClassName("android.widget.Button");
                }
            });
            action.setOnClickListener(v -> accept(order));
            LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-2, -2);
            gap.setMarginStart(dp(4));
            actions.addView(action, gap);
        }
        footer.addView(actions);
        card.addView(footer);
        addCard(card);
    }

    private void addRoutePreview(LinearLayout card, String label, String address) {
        TextView route = text(label + " · " + CallPeerIdentity.first(address, "Alamat belum tersedia"), 12, false);
        route.setSingleLine(true);
        route.setEllipsize(TextUtils.TruncateAt.END);
        route.setPadding(0, dp(2), 0, 0);
        card.addView(route);
    }

    private void addContent(LinearLayout parent, DriverOrderCardContent content) {
        if (content.lines.isEmpty() && content.note.isEmpty()) return;
        LinearLayout body = column();
        body.setPadding(dp(10), dp(8), dp(10), dp(8));
        body.setBackground(surface(DriverThemeTokens.surfaceAlt(this), 0, 12));
        int limit = content.lines.size();
        if (limit > 0) {
            body.addView(muted(content.heading, 12));
            for (int i = 0; i < limit; i++) {
                TextView line = text(content.lines.get(i), 14, false);
                body.addView(line);
            }
        }
        if (!content.note.isEmpty()) {
            TextView label = muted("Catatan pelanggan", 12);
            if (limit > 0) label.setPadding(0, dp(6), 0, 0);
            body.addView(label);
            TextView noteView = text(content.note, 14, false);
            body.addView(noteView);
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(6);
        parent.addView(body, params);
    }

    private void showDetails(JSONObject order, DriverOrderCardContent content) {
        LinearLayout detail = column();
        detail.setPadding(dp(16), 0, dp(16), dp(10));
        int color = serviceColor(content.service, DriverThemeTokens.isDark(this));
        addPoint(detail, "Jemput", DriverOrderCardContent.pickup(order), 0xff16ae99, true);
        addPoint(detail, "Tujuan", DriverOrderCardContent.destination(order), color, false);
        addContent(detail, content);
        long price = order.optLong("price");
        if (price > 0) {
            if (order.optLong("boost_amount") > 0) {
                detail.addView(muted(money(order.optLong("boost_base")) + " → " + money(price), 12));
            }
            TextView fare = text("Ongkir · " + money(price), 15, true);
            fare.setPadding(0, dp(11), 0, 0);
            detail.addView(fare);
        }
        String group = DriverOrderCardContent.groupId(order);
        String reference = CallPeerIdentity.first(group, DriverOrderCardContent.reference(order));
        if (!reference.isEmpty()) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.topMargin = dp(12);
            detail.addView(DriverOrderCardActions.reference(this, reference), params);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(detail);
        PremiumDialogs.builder(this).setTitle("Detail pesanan · " + content.service)
                .setView(scroll).setPositiveButton("Tutup", null).show();
    }

    private static int serviceColor(String service, boolean dark) {
        switch (service) {
            case "TransFood": return dark ? 0xffffba83 : 0xffa63e12;
            case "TransShop": return dark ? 0xff7ce2c3 : 0xff086451;
            case "TransSend": return dark ? 0xff86dbf2 : 0xff076685;
            case "TransCar": return dark ? 0xffbfcaff : 0xff4246a2;
            case "Trans Simpel": return dark ? 0xffe1baff : 0xff743a9d;
            default: return dark ? 0xff9dcaff : 0xff075bb8;
        }
    }

    private void addPoint(LinearLayout card, String caption, String address, int color, boolean first) {
        LinearLayout row = new LinearLayout(this);
        row.setBaselineAligned(false);
        android.widget.FrameLayout track = new android.widget.FrameLayout(this);
        if (first) {
            View stem = new View(this);
            stem.setBackgroundColor(DriverThemeTokens.border(this));
            android.widget.FrameLayout.LayoutParams stemParams = new android.widget.FrameLayout.LayoutParams(
                    dp(2), -1, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            stemParams.topMargin = dp(14);
            track.addView(stem, stemParams);
        }
        View dot = new View(this);
        dot.setBackground(surface(color, 0, 8));
        android.widget.FrameLayout.LayoutParams dotParams = new android.widget.FrameLayout.LayoutParams(
                dp(8), dp(8), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        dotParams.topMargin = dp(8);
        track.addView(dot, dotParams);
        row.addView(track, new LinearLayout.LayoutParams(dp(22), -1));
        LinearLayout labels = column();
        labels.setPadding(dp(4), dp(3), 0, dp(5));
        labels.addView(muted(caption, 12));
        labels.addView(text(CallPeerIdentity.first(address, "Alamat belum tersedia"), 14, false));
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        if (first) params.topMargin = dp(7);
        card.addView(row, params);
    }

    private void heading(String label, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        params.bottomMargin = dp(5);
        rows.addView(text(label, 17, true), params);
    }

    private void listLink(String title, String detail, boolean service, Runnable open) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(46));
        row.setPadding(dp(10), dp(5), dp(10), dp(5));
        row.setBackground(ripple(DriverThemeTokens.surface(this), DriverThemeTokens.border(this), 13));
        LinearLayout copy = column();
        if (service) {
            boolean dark = DriverThemeTokens.isDark(this);
            int color = serviceColor(title, dark);
            copy.addView(new FloatingOrderServiceTitle(this, title, color,
                    androidx.core.graphics.ColorUtils.blendARGB(color, dark ? Color.WHITE : 0xff192645, .34f)));
        } else copy.addView(text(title, 15, true));
        TextView description = muted(detail, 12);
        description.setMaxLines(2);
        description.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(description);
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        TextView chevron = text("›", 22, true);
        chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(chevron);
        row.setOnClickListener(v -> open.run());
        addCard(row);
    }

    private void addCard(View card) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(5);
        rows.addView(card, params);
    }

    private LinearLayout pair(int normalWidthDp) {
        LinearLayout row = new LinearLayout(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                float fontScale = getResources().getConfiguration().fontScale;
                boolean stacked = View.MeasureSpec.getSize(widthSpec) < dp(normalWidthDp * Math.max(1, fontScale));
                setOrientation(stacked ? VERTICAL : HORIZONTAL);
                View first = getChildAt(0);
                View second = getChildAt(1);
                LayoutParams leading = (LayoutParams) first.getLayoutParams();
                leading.width = stacked ? -1 : 0;
                leading.weight = stacked ? 0 : 1;
                LayoutParams trailing = (LayoutParams) second.getLayoutParams();
                trailing.width = -2;
                trailing.height = -2;
                trailing.gravity = stacked ? Gravity.START : Gravity.CENTER_VERTICAL;
                trailing.topMargin = stacked ? dp(4) : 0;
                trailing.setMarginStart(stacked ? 0 : dp(8));
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        row.setBaselineAligned(false);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private LinearLayout column() {
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.VERTICAL);
        return group;
    }

    private GradientDrawable surface(int fill, int border, int radius) {
        GradientDrawable shape = DriverNavigationUi.roundRect(fill, dp(radius));
        if (border != 0) shape.setStroke(dp(1), border);
        return shape;
    }

    private RippleDrawable ripple(int fill, int border, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x338abfff), surface(fill, border, radius),
                surface(Color.WHITE, 0, radius));
    }

    private void fetchNow() {
        main.removeCallbacks(refresh);
        fetch();
    }

    private void accept(JSONObject order) {
        if (accepting) return;
        accepting = true;
        main.removeCallbacks(refresh);
        boolean submitted=scope.execute(() -> {
            String message;
            JSONObject confirmed = null;
            try {
                JSONObject result = post("driver_accept_order_native.php", new JSONObject()
                        .put("id", order.optInt("id")).put("source", order.optString("source"))
                        .put("action_token", order.optString("offer_action_token")).put("reserve_floating", true));
                if (result.optBoolean("success")) {
                    confirmed = result;
                    scope.owner.runIfCurrent(() -> DriverBubbleOrders.resolve(this,
                            order.optString("id"), order.optString("source")));
                }
                message=result.optString("message","Muat ulang daftar order.");
            } catch (Exception error) {
                message="Pesanan belum terkonfirmasi. Muat ulang dan coba lagi.";
            }
            String outcome=message;
            JSONObject accepted = confirmed;
            scope.post(() -> {
                accepting=false;
                if (accepted != null) applyAccepted(order, accepted);
                android.widget.Toast.makeText(this,outcome,android.widget.Toast.LENGTH_SHORT).show();
                fetchNow();
            });
        });
        if (!submitted) {
            accepting=false;
            fetch();
        }
    }

    private void applyAccepted(JSONObject selected, JSONObject result) {
        offersRevision++;
        JSONArray current = orders == null ? null : orders.optJSONArray("offers");
        if (current == null) return;
        for (int i = 0; i < current.length(); i++) {
            JSONObject offer = current.optJSONObject(i);
            if (offer == null || !selected.optString("source").equals(offer.optString("source"))
                    || !selected.optString("id").equals(offer.optString("id"))) continue;
            if (result.optBoolean("queued")) {
                try {
                    offer.put("queued", true).put("queue_position", result.optInt("queue_position"));
                    offer.remove("offer_expires_epoch");
                    offer.remove("offer_expired_at");
                } catch (org.json.JSONException ignored) {
                    current.remove(i);
                }
            } else current.remove(i);
            break;
        }
        render();
    }

    private String money(long amount) {
        return "Rp" + java.text.NumberFormat.getIntegerInstance(new java.util.Locale("id","ID")).format(amount);
    }

    private TextView muted(String value, int sp) {
        TextView label = text(value, sp, false);
        label.setTextColor(DriverThemeTokens.textSecondary(this));
        return label;
    }

    private TextView text(CharSequence value, int sp, boolean bold) {
        TextView text=new TextView(this);
        text.setText(value);
        text.setTextSize(sp);
        text.setTextColor(DriverThemeTokens.textPrimary(this));
        if (bold) text.setTypeface(null, Typeface.BOLD);
        return text;
    }
    private int dp(float value) { return DriverResponsiveUi.dp(this,value); }
}
