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
    private static final String[] SECTION_TITLES = {"Tawaran pesanan", "Sudah diterima", "Riwayat penawaran", "Order gabungan"};
    private final LinearLayout[] offerRows = new LinearLayout[SECTION_TITLES.length];
    private final TextView[] sectionTitles = new TextView[SECTION_TITLES.length];
    private TextView previousPage;
    private TextView nextPage;
    private int page;
    private long serverClockAt;
    private long serverClockSeenAt;
    private JSONArray groupSnapshot;
    private LinearLayout contactRows;
    private TextView offerEmpty;
    private View emptyTile;
    private final java.util.Map<String, View> cards = new java.util.HashMap<>();
    private final java.util.Map<String, String> cardSnapshots = new java.util.HashMap<>();
    private final java.util.Set<String> expanded = new java.util.HashSet<>();
    private JSONObject orders;
    private JSONArray contacts;
    private boolean busy, refreshPending, contactsBusy, contactsPending;
    private long offersRevision;
    private String acceptingKey = "";
    private final java.util.Set<String> verifyingKeys = new java.util.HashSet<>();
    private boolean visible;
    private String contactSnapshot = "";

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
        ScrollView scroll = new ScrollView(this);
        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(dp(14),dp(10),dp(14),dp(12));
        heading("Order mengambang", 0);
        LinearLayout empty=new LinearLayout(this);
        empty.setGravity(Gravity.CENTER_VERTICAL);
        empty.setPadding(dp(9),dp(7),dp(9),dp(7));
        empty.setMinimumHeight(dp(48));
        empty.setBackground(ripple(DriverThemeTokens.surface(this),DriverThemeTokens.border(this),13));
        empty.addView(icon(R.drawable.ic_map_layers,DriverThemeTokens.textMuted(this)),
                new LinearLayout.LayoutParams(dp(36),dp(36)));
        offerEmpty=muted("Memuat antrean…",13);
        empty.addView(offerEmpty,new LinearLayout.LayoutParams(0,-2,1));
        empty.setOnClickListener(v -> fetchNow());
        emptyTile=empty;
        rows.addView(empty);
        for (int i = 0; i < SECTION_TITLES.length; i++) {
            sectionTitles[i] = heading(SECTION_TITLES[i], 6);
            offerRows[i] = column();
            rows.addView(offerRows[i]);
        }
        LinearLayout pager = new LinearLayout(this);
        previousPage = pageControl("‹ Sebelumnya", -1);
        nextPage = pageControl("Selanjutnya ›", 1);
        pager.addView(previousPage);
        pager.addView(nextPage);
        rows.addView(pager);
        heading("Trans Simpel & TransSend", 9);
        contactRows = column();
        rows.addView(contactRows);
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

    private void fetch() {
        if (!visible) return;
        if (busy) {
            refreshPending = true;
            return;
        }
        busy = true;
        refreshPending = false;
        long revision = offersRevision;
        int requestedPage = page;
        if (!scope.execute(() -> {
            long requestedAt = System.currentTimeMillis();
            JSONObject reply = null;
            try {
                reply = queueSnapshot("driver_floating_orders.php", new JSONObject().put("history_page", requestedPage));
            } catch (org.json.JSONException ignored) { }
            JSONObject latest = reply;
            scope.post(() -> {
                busy = false;
                if (!visible) return;
                if (latest != null && revision == offersRevision && requestedPage == page) {
                    orders = latest;
                    verifyingKeys.clear();
                    serverClockAt = latest.optLong("server_time_ms");
                    serverClockSeenAt = android.os.SystemClock.elapsedRealtime();
                    JSONArray groups = latest.optJSONArray("group_trips");
                    if (groups != null) groupSnapshot = groups;
                    DriverBubbleOrders.reconcile(this, latest.optJSONArray("offers"), requestedAt, serverClockAt);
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

    private static final String[] CARD_FIELDS = {
            "id", "source", "order_type", "service_name", "queued", "queue_position", "queue_wait_position", "queue_room_id", "floating_state",
            "pickup_address", "delivery_address", "destination_address", "customer_name", "accepted_driver_name",
            "price", "boost_amount", "boost_base", "order_id", "order_reference",
            "group_trip_id", "state", "note", "customer_note", "order_note", "item_name", "item_category",
            "shopping_plan", "items", "stores", "is_trans_simpel", "payment_label", "distance_km",
            "ecosystem", "family_name", "merchant_name", "package_size", "fragile", "receiver_name", "redacted"
    };

    private static String cardKey(JSONObject order) {
        String group = DriverOrderCardContent.groupId(order);
        return group.isEmpty() ? order.optString("source") + ":" + order.optString("id") : group;
    }

    private JSONArray floatingOrders() {
        if (orders == null) return null;
        JSONArray list = orders.optJSONArray("floating_orders");
        return list != null ? list : orders.optJSONArray("offers");
    }

    private void render() {
        main.removeCallbacks(expiry);
        if (!visible) return;
        JSONArray offers = floatingOrders();
        JSONArray groups = groupSnapshot;
        int active = orders == null ? 0 : orders.optInt("active_count");
        long localNow = System.currentTimeMillis();
        long now = serverClockAt > 0 ? serverClockAt + android.os.SystemClock.elapsedRealtime() - serverClockSeenAt : localNow;
        long nextExpiry = Long.MAX_VALUE;
        java.util.Map<String, JSONObject> visibleOrders = new java.util.TreeMap<>();
        if (offers != null) for (int i = 0; i < offers.length(); i++) {
            JSONObject order = offers.optJSONObject(i);
            if (order != null) visibleOrders.put(cardKey(order), order);
        }
        if (groups != null) for (int i = 0; i < groups.length(); i++) {
            JSONObject group = groups.optJSONObject(i);
            if (group != null && !DriverOrderCardContent.groupId(group).isEmpty()) {
                visibleOrders.put(cardKey(group), group);
            }
        }

        previousPage.setVisibility(page > 0 ? View.VISIBLE : View.GONE);
        nextPage.setVisibility(orders != null && orders.optInt("history_page") == page
                && orders.optBoolean("history_more") ? View.VISIBLE : View.GONE);
        emptyTile.setVisibility(visibleOrders.isEmpty() ? View.VISIBLE : View.GONE);
        offerEmpty.setText(offers == null ? "Ketuk untuk muat antrean" : "Belum ada tawaran atau order dalam antrean.");
        emptyTile.setClickable(offers == null);
        for (String key : new java.util.HashSet<>(cards.keySet())) {
            if (visibleOrders.containsKey(key)) continue;
            detach(cards.remove(key));
            cardSnapshots.remove(key);
            expanded.remove(key);
        }

        int[] positions = new int[SECTION_TITLES.length];
        for (java.util.Map.Entry<String, JSONObject> entry : visibleOrders.entrySet()) {
            String key = entry.getKey();
            JSONObject order = entry.getValue();
            int limit = "pickup_orders".equals(order.optString("source")) ? 1 : 2;
            boolean reserve = "queue".equals(order.optString("floating_action", active >= limit ? "queue" : "accept"));
            String state = order.optString("floating_state", order.optBoolean("queued") ? "taken" : "available");
            if ("available".equals(state) && DriverOrderCardContent.groupId(order).isEmpty()) {
                long epoch = order.optLong("offer_expires_epoch");
                String clock = order.optString("offer_expired_at");
                long remaining = epoch > 0 ? epoch * 1000L - now : clock.isEmpty() ? Long.MAX_VALUE
                        : PushExpiryPolicy.remainingMillis(java.util.Collections.singletonMap("offer_expired_at", clock), now, false);
                if (remaining <= 0) state = "searching";
                else nextExpiry = Math.min(nextExpiry, remaining);
            }
            JSONArray display = new JSONArray();
            for (String field : CARD_FIELDS) display.put(order.opt(field));
            int section = !DriverOrderCardContent.groupId(order).isEmpty() ? 3
                    : order.optBoolean("redacted") ? 2
                    : "taken".equals(state) ? 1 : 0;
            boolean secondTrip = active == 1 && !reserve;
            String fingerprint = state + ":" + reserve + ":" + secondTrip + ":" + (acceptingKey.equals(key) || verifyingKeys.contains(key)) + ":" + display;
            View card = cards.get(key);
            if (!fingerprint.equals(cardSnapshots.get(key))) {
                if (card != null) detach(card);
                card = offerCard(order, key, state, reserve, secondTrip);
                cards.put(key, card);
                cardSnapshots.put(key, fingerprint);
            }
            LinearLayout parent = offerRows[section];
            int index = positions[section]++;
            if (card.getParent() != parent || parent.indexOfChild(card) != index) {
                detach(card);
                parent.addView(card, index, cardLayout());
            }
        }
        for (int i = 0; i < SECTION_TITLES.length; i++) {
            sectionTitles[i].setText(SECTION_TITLES[i] + " · " + positions[i]);
            sectionTitles[i].setVisibility(positions[i] > 0 ? View.VISIBLE : View.GONE);
        }
        JSONArray liveContacts = contacts == null ? null : new JSONArray();
        if (contacts != null) for (int i = 0; i < contacts.length(); i++) {
            JSONObject contact = contacts.optJSONObject(i);
            if (contact == null) continue;
            boolean waiting = contact.optBoolean("waiting_driver");
            if (!waiting && !"pending".equals(contact.optString("state"))) continue;
            long expires = contact.optLong("expires_epoch");
            if (!waiting && expires > 0) {
                long remaining = expires * 1000L - localNow;
                if (remaining <= 0) continue;
                nextExpiry = Math.min(nextExpiry, remaining);
            }
            liveContacts.put(contact);
        }
        if (nextExpiry < Long.MAX_VALUE) main.postDelayed(expiry, nextExpiry + 10L);
        String currentContacts = String.valueOf(liveContacts);
        if (currentContacts.equals(contactSnapshot)) return;
        contactSnapshot = currentContacts;
        contactRows.removeAllViews();
        int pending = 0;
        if (liveContacts != null) for (int i = 0; i < liveContacts.length(); i++) {
            JSONObject item = liveContacts.optJSONObject(i);
            boolean waiting = item.optBoolean("waiting_driver");
            String service = "trans_simpel".equals(item.optString("service")) ? "Trans Simpel" : "TransSend";
            String details=CallPeerIdentity.first(item.optString("peer_name"),"Pelanggan");
            JSONObject brief=item.optJSONObject("tiva_brief");
            long fare=0;
            if (brief!=null) {
                String title=brief.optString("title");
                if (!title.isEmpty()) details+=" · "+title;
                fare=brief.optLong("authorized_total");
            }
            if (waiting) details+="\nMenunggu slot perjalanan";
            listLink(service,details,true,fare,() -> startActivity(new Intent(this,DriverTransSendContactsActivity.class)
                    .putExtra("focus_contact",item.optString("id"))));
            pending++;
        }
        String requests = liveContacts == null ? "Memuat permintaan…"
                : pending == 0 ? "Belum ada permintaan baru" : pending + " permintaan";
        listLink("Daftar permintaan", requests, false, 0,
                () -> startActivity(new Intent(this, DriverTransSendContactsActivity.class)));
    }

    private TextView pageControl(String caption, int step) {
        TextView control = DriverOrderCardActions.control(this, caption);
        control.setOnClickListener(v -> {
            page = Math.max(0, page + step);
            nextPage.setVisibility(View.GONE);
            fetchNow();
        });
        return control;
    }

    private static void detach(View view) {
        if (view.getParent() instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) view.getParent()).removeView(view);
        }
    }

    private View offerCard(JSONObject order, String key, String state, boolean reserve, boolean secondTrip) {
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
        int position = order.optInt("queue_wait_position");
        boolean groupInProgress = !group.isEmpty() && !"waiting_driver".equals(order.optString("state"));
        boolean taken = "taken".equals(state) || queued || groupInProgress;
        String status = queued ? (position > 0 ? "Urutan tunggu " + position : "Dalam antrean")
                : taken ? "Sudah diterima driver" : "available".equals(state) ? "Tawaran baru" : "Mencari driver";
        TextView chip = text(status, 11, true);
        chip.setTextColor(color);
        chip.setPadding(dp(6), dp(3), dp(6), dp(3));
        chip.setBackground(surface(tint, 0, 10));
        header.addView(chip);
        card.addView(header);

        addIdentityPreview(card, "Pemesan", order.optString("customer_name"));
        addIdentityPreview(card, queued ? "Diantrekan oleh" : "Driver", order.optString("accepted_driver_name"));
        if (order.optBoolean("redacted")) return card;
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
        LinearLayout detail = new DriverFloatingOrderDetails(this).render(order, content, color);
        boolean isExpanded = expanded.contains(key);
        detail.setVisibility(isExpanded ? View.VISIBLE : View.GONE);
        TextView details = DriverOrderCardActions.control(this, isExpanded ? "Tutup ▴" : "Detail ▾");
        details.setTextSize(12);
        details.setPadding(dp(8), 0, dp(8), 0);
        details.setOnClickListener(v -> {
            boolean open = expanded.add(key);
            if (!open) expanded.remove(key);
            detail.setVisibility(open ? View.VISIBLE : View.GONE);
            details.setText(open ? "Tutup ▴" : "Detail ▾");
        });
        actions.addView(details);
        if (!group.isEmpty()) {
            TextView open = DriverOrderCardActions.control(this, "Buka grup");
            open.setOnClickListener(v -> DriverOrderCardActions.openGroup(this, group));
            LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-2, -2);
            gap.setMarginStart(dp(4));
            actions.addView(open, gap);
        } else if (taken) {
            TextView label = queued && !order.optString("queue_room_id").isEmpty()
                    ? DriverOrderCardActions.control(this, "Chat") : text("Sudah diambil", 11, true);
            if (queued && !order.optString("queue_room_id").isEmpty()) {
                label.setOnClickListener(v -> startActivity(new Intent(this, DriverChatRoomActivity.class)
                        .putExtra("order_id", CallPeerIdentity.first(order.optString("order_reference"), order.optString("order_id")))
                        .putExtra("order_db_id", order.optString("id")).putExtra("order_source", order.optString("source"))
                        .putExtra("room_id", order.optString("queue_room_id")).putExtra("order_status", "floating_queued")
                        .putExtra("order_type", content.service).putExtra("participant_name", order.optString("customer_name"))));
            }
            actions.addView(label);
        } else if ("available".equals(state) || "searching".equals(state)) {
            boolean submitting = acceptingKey.equals(key) || verifyingKeys.contains(key);
            TextView action = text(submitting ? "Memastikan…" : reserve ? "Antrekan" : "Terima", 12, true);
            action.setEnabled(!submitting);
            action.setContentDescription(submitting ? "Memastikan pesanan" : reserve ? "Terima ke antrean"
                    : secondTrip ? "Terima, jadikan orderan kedua" : "Terima order");
            if (secondTrip && !submitting) card.addView(muted("Jadikan orderan kedua", 11));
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
            action.setOnClickListener(v -> {
                JSONArray latest = floatingOrders();
                if (latest == null) return;
                for (int i = 0; i < latest.length(); i++) {
                    JSONObject candidate = latest.optJSONObject(i);
                    if (candidate != null && key.equals(cardKey(candidate))) {
                        accept(candidate);
                        break;
                    }
                }
            });
            LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-2, -2);
            gap.setMarginStart(dp(4));
            actions.addView(action, gap);
        }
        footer.addView(actions);
        card.addView(footer);
        card.addView(detail);
        return card;
    }

    private void addIdentityPreview(LinearLayout card, String label, String name) {
        if (!name.trim().isEmpty()) addRoutePreview(card, label, name);
    }

    private void addRoutePreview(LinearLayout card, String label, String address) {
        TextView route = text(label + " · " + CallPeerIdentity.first(address, "Alamat belum tersedia"), 12, false);
        route.setSingleLine(true);
        route.setEllipsize(TextUtils.TruncateAt.END);
        route.setPadding(0, dp(2), 0, 0);
        card.addView(route);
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

    private TextView heading(String label, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        params.bottomMargin = dp(5);
        TextView title = text(label, 17, true);
        rows.addView(title, params);
        return title;
    }

    private void listLink(String title, String detail, boolean service, long fare, Runnable open) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(46));
        row.setPadding(dp(10), dp(5), dp(10), dp(5));
        row.setBackground(ripple(DriverThemeTokens.surface(this), DriverThemeTokens.border(this), 13));
        boolean dark=DriverThemeTokens.isDark(this);
        int accent=service ? serviceColor(title,dark) : DriverThemeTokens.accent(this);
        android.widget.ImageView emblem=icon(service && "Trans Simpel".equals(title)
                ? R.drawable.ic_simpel_scooter : R.drawable.ic_simpel_requests,accent);
        emblem.setBackground(surface(service ? (dark ? 0xff282039 : 0xfff2ebfc) : DriverThemeTokens.surfaceAlt(this),0,9));
        LinearLayout.LayoutParams emblemSize=new LinearLayout.LayoutParams(dp(36),dp(36));
        emblemSize.setMarginEnd(dp(9));
        row.addView(emblem,emblemSize);
        LinearLayout copy = column();
        if (service) {
            int color = accent;
            copy.addView(new FloatingOrderServiceTitle(this, title, color,
                    androidx.core.graphics.ColorUtils.blendARGB(color, dark ? Color.WHITE : 0xff192645, .34f)));
        } else copy.addView(text(title, 15, true));
        TextView description = muted(detail, 12);
        description.setMaxLines(2);
        description.setEllipsize(TextUtils.TruncateAt.END);
        if (!service && !detail.startsWith("Belum") && !detail.startsWith("Memuat")) description.setTextColor(accent);
        copy.addView(description);
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        if (fare>0) {
            TextView price=text(money(fare),13,true);
            price.setTextColor(dark ? 0xffffcd80 : 0xff865013);
            price.setPadding(dp(7),0,dp(6),0);
            row.addView(price);
        }
        TextView chevron = text("›", 22, true);
        chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(chevron);
        row.setOnClickListener(v -> open.run());
        contactRows.addView(row, cardLayout());
    }

    private android.widget.ImageView icon(int resource,int tint) {
        android.widget.ImageView view=new android.widget.ImageView(this);
        view.setImageResource(resource);
        view.setColorFilter(tint);
        view.setPadding(dp(8),dp(8),dp(8),dp(8));
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }

    private LinearLayout.LayoutParams cardLayout() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(5);
        return params;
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
        if (!acceptingKey.isEmpty() || verifyingKeys.contains(cardKey(order))) return;
        acceptingKey = cardKey(order);
        render();
        boolean submitted=scope.execute(() -> {
            String message;
            JSONObject confirmed = null;
            boolean uncertain = false;
            try {
                JSONObject result = DriverMessageApi.postQueueAccept(
                        DriverApiConfig.BASE_URL + "driver_accept_order_native.php", new JSONObject()
                        .put("id", order.optLong("id")).put("source", order.optString("source"))
                        .put("action_token", order.optString("offer_action_token")).put("reserve_floating", true)
                        .put("refresh_floating_offer", true), scope.owner);
                if (result.optBoolean("success")) {
                    confirmed = result;
                    scope.owner.runIfCurrent(() -> DriverBubbleOrders.resolve(this,
                            order.optString("id"), order.optString("source"),
                            result.optLong("offer_batch_no", order.optLong("batch_no"))));
                }
                message=result.optString("message","Muat ulang daftar order.");
            } catch (Exception error) {
                uncertain = true;
                message="Koneksi terlambat. Memeriksa status pesanan…";
            }
            String outcome=message;
            JSONObject accepted = confirmed;
            boolean verify = uncertain;
            scope.post(() -> {
                if (verify) {
                    verifyingKeys.add(acceptingKey);
                    offersRevision++;
                }
                acceptingKey = "";
                if (accepted != null) applyAccepted(order, accepted);
                else render();
                android.widget.Toast.makeText(this,outcome,android.widget.Toast.LENGTH_SHORT).show();
                fetchNow();
            });
        });
        if (!submitted) {
            acceptingKey = "";
            render();
            fetch();
        }
    }

    private void applyAccepted(JSONObject selected, JSONObject result) {
        offersRevision++;
        JSONArray current = floatingOrders();
        if (current == null) return;
        for (int i = 0; i < current.length(); i++) {
            JSONObject offer = current.optJSONObject(i);
            if (offer == null || !selected.optString("source").equals(offer.optString("source"))
                    || !selected.optString("id").equals(offer.optString("id"))) continue;
            try {
                SessionManager session = new SessionManager(this);
                offer.put("floating_state", "taken")
                        .put("queued", result.optBoolean("queued"))
                        .put("queue_position", result.optInt("queue_position"))
                        .put("queue_wait_position", result.optInt("queue_wait_position"))
                        .put("queue_room_id", result.optString("queue_room_id"))
                        .put("accepted_driver_name", CallPeerIdentity.first(session.getName(), session.getUsername()));
                offer.remove("offer_action_token");
                if (!result.optBoolean("queued") && result.has("active_count")) {
                    orders.put("active_count", result.optInt("active_count"));
                    if (session.get("current_order_id").isEmpty()) {
                        session.put("current_order_source", offer.optString("source"));
                        session.put("current_order_id", offer.optString("id"));
                    }
                }
            } catch (org.json.JSONException invalid) {
                // The next authoritative snapshot restores the card state.
            }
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
