package com.transiva.app;

import android.app.Activity;
import android.content.Intent;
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
    private DriverUiScope scope;
    private LinearLayout rows;
    private boolean busy;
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
        TextView title = text("Antrean order", 20, true);
        toolbar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));
        ScrollView scroll = new ScrollView(this);
        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(dp(16), dp(12), dp(16), dp(20));
        rows.addView(text("Memuat antrean…", 14, false));
        scroll.addView(rows);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        DriverAppSettings.apply(this);
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        fetch();
    }

    @Override protected void onStop() {
        visible = false;
        main.removeCallbacks(refresh);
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
        if (!visible || busy) return;
        busy = true;
        if (!scope.execute(() -> {
            JSONObject offers = null;
            JSONArray contacts = null;
            long requestedAt = System.currentTimeMillis();
            try {
                offers = post("driver_floating_orders.php", new JSONObject());
            } catch (Exception ignored) { }
            try {
                contacts = post("transsend_contact.php", new JSONObject().put("action", "list")).optJSONArray("contacts");
            } catch (Exception ignored) { }
            JSONObject response = offers;
            JSONArray requests = contacts;
            scope.post(() -> {
                busy = false;
                if (!visible) return;
                if (response != null && response.optBoolean("success")) {
                    DriverBubbleOrders.reconcile(this, response.optJSONArray("offers"), requestedAt);
                }
                render(response, requests);
                main.postDelayed(refresh, 3000);
            });
        })) {
            busy = false;
            main.postDelayed(refresh, 3000);
        }
    }

    private void render(JSONObject response, JSONArray contacts) {
        JSONArray offers = response == null ? null : response.optJSONArray("offers");
        int active = response == null ? 0 : response.optInt("active_count");
        JSONArray groups = response == null ? null : response.optJSONArray("group_trips");
        java.util.Set<String> groupIds = new java.util.HashSet<>();
        if (groups != null) for (int i = 0; i < groups.length(); i++) {
            String id = DriverOrderCardContent.groupId(groups.optJSONObject(i));
            if (!id.isEmpty()) groupIds.add(id);
        }
        JSONArray visibleOffers = new JSONArray();
        if (offers != null) for (int i = 0; i < offers.length(); i++) {
            JSONObject order = offers.optJSONObject(i);
            if (order == null || groupIds.contains(DriverOrderCardContent.groupId(order))) continue;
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
        String current = active + ":" + (offers == null ? "unavailable" : visibleOffers) + ":" + groups + ":" + contacts;
        if (current.equals(snapshot)) return;
        snapshot = current;
        rows.removeAllViews();
        heading("Order mengambang", 0);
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

        heading("Trans Simpel & TransSend", 14);
        int pending = 0;
        if (contacts != null) for (int i = 0; i < contacts.length(); i++) {
            JSONObject item = contacts.optJSONObject(i);
            if (item == null) continue;
            boolean waiting = item.optBoolean("waiting_driver");
            if (!waiting && !"pending".equals(item.optString("state"))) continue;
            String service = "trans_simpel".equals(item.optString("service")) ? "Trans Simpel" : "TransSend";
            String detail = CallPeerIdentity.first(item.optString("peer_name"), "Pelanggan");
            JSONObject brief = item.optJSONObject("tiva_brief");
            if (brief != null) {
                String title = brief.optString("title");
                long total = brief.optLong("authorized_total");
                if (!title.isEmpty()) detail += "\n" + title;
                if (total > 0) detail += " · " + money(total);
                String preview = brief.optString("detail").trim();
                if (!preview.isEmpty()) detail += "\n" + preview;
            }
            if (waiting) detail += "\nMenunggu slot perjalanan";
            listLink(service, detail, true, () -> startActivity(new Intent(this, DriverTransSendContactsActivity.class)
                    .putExtra("focus_contact", item.optString("id"))));
            pending++;
        }
        String requests = contacts == null ? "Permintaan belum bisa dimuat."
                : pending == 0 ? "Belum ada permintaan baru" : pending + " permintaan";
        listLink("Daftar permintaan", requests, false,
                () -> startActivity(new Intent(this, DriverTransSendContactsActivity.class)));
    }

    private void addOffer(JSONObject order, boolean reserve) {
        boolean queued = order.optBoolean("queued");
        boolean dark = DriverThemeTokens.isDark(this);
        String group = DriverOrderCardContent.groupId(order);
        DriverOrderCardContent content = new DriverOrderCardContent(order);
        int color = serviceColor(content.service, dark);
        int tint = androidx.core.graphics.ColorUtils.blendARGB(DriverThemeTokens.surface(this), color, dark ? .12f : .065f);
        LinearLayout card = column();
        card.setPadding(dp(13), dp(12), dp(13), dp(12));
        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{tint, DriverThemeTokens.surface(this), DriverThemeTokens.surface(this)});
        background.setCornerRadius(dp(18));
        background.setStroke(dp(1), androidx.core.graphics.ColorUtils.blendARGB(DriverThemeTokens.border(this), color, .22f));
        card.setBackground(background);
        card.setElevation(dp(2));

        LinearLayout header = pair(255);
        int shine = androidx.core.graphics.ColorUtils.blendARGB(color, dark ? Color.WHITE : 0xff192645, .34f);
        LinearLayout serviceBlock = column();
        serviceBlock.addView(new FloatingOrderServiceTitle(this, content.service, color, shine));
        header.addView(serviceBlock);
        int position = order.optInt("queue_position");
        boolean groupInProgress = !group.isEmpty() && !"waiting_driver".equals(order.optString("state"));
        String status = queued ? (position > 0 ? "Antrean ke-" + position : "Dalam antrean")
                : groupInProgress ? "Dalam perjalanan" : "Tawaran baru";
        TextView chip = text(status, 11, true);
        chip.setTextColor(color);
        chip.setPadding(dp(9), dp(5), dp(9), dp(5));
        chip.setBackground(surface(tint, 0, 10));
        header.addView(chip);
        card.addView(header);

        addPoint(card, "Jemput", DriverOrderCardContent.pickup(order), 0xff16ae99, true);
        addPoint(card, "Tujuan", DriverOrderCardContent.destination(order), color, false);
        addContent(card, content, true);
        TextView details = DriverOrderCardActions.control(this, "Detail pesanan  ›");
        details.setOnClickListener(v -> showDetails(order, content));
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(-1, -2);
        detailParams.topMargin = dp(8);
        card.addView(details, detailParams);
        View rule = new View(this);
        rule.setBackgroundColor(DriverThemeTokens.divider(this));
        LinearLayout.LayoutParams ruleParams = new LinearLayout.LayoutParams(-1, dp(1));
        ruleParams.topMargin = dp(10);
        ruleParams.bottomMargin = dp(8);
        card.addView(rule, ruleParams);

        LinearLayout footer = pair(258);
        LinearLayout fare = column();
        fare.addView(muted("Ongkir", 12));
        fare.addView(text(money(order.optLong("price")), 22, true));
        if (order.optLong("boost_amount") > 0) {
            fare.addView(muted(money(order.optLong("boost_base")) + " → " + money(order.optLong("price")), 12));
        }
        footer.addView(fare);
        if (!group.isEmpty()) {
            footer.addView(DriverOrderCardActions.group(this, group));
        } else if (queued) {
            TextView waiting = muted("Menunggu slot perjalanan", 12);
            waiting.setMaxWidth(dp(130));
            footer.addView(waiting);
        } else {
            TextView action = text(reserve ? "Terima antrean" : "Terima order", 13, true);
            action.setTextColor(Color.WHITE);
            action.setGravity(Gravity.CENTER);
            action.setPadding(dp(13), dp(8), dp(13), dp(8));
            action.setMinHeight(dp(48));
            action.setBackground(ripple(serviceColor(content.service, false), 0, 12));
            action.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host,
                        android.view.accessibility.AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setClassName("android.widget.Button");
                }
            });
            action.setOnClickListener(v -> accept(order));
            footer.addView(action);
        }
        card.addView(footer);
        addCard(card);
    }

    private void addContent(LinearLayout parent, DriverOrderCardContent content, boolean compact) {
        if (content.lines.isEmpty() && content.note.isEmpty()) return;
        LinearLayout body = column();
        body.setPadding(dp(10), dp(8), dp(10), dp(8));
        body.setBackground(surface(DriverThemeTokens.surfaceAlt(this), 0, 12));
        int limit = compact ? Math.min(3, content.lines.size()) : content.lines.size();
        if (limit > 0) {
            body.addView(muted(content.heading, 12));
            for (int i = 0; i < limit; i++) {
                TextView line = text(content.lines.get(i), 14, false);
                if (compact) {
                    line.setMaxLines(2);
                    line.setEllipsize(TextUtils.TruncateAt.END);
                }
                body.addView(line);
            }
            if (limit < content.lines.size()) body.addView(muted("+" + (content.lines.size() - limit) + " lainnya", 12));
        }
        if (!content.note.isEmpty()) {
            TextView label = muted("Catatan pelanggan", 12);
            if (limit > 0) label.setPadding(0, dp(6), 0, 0);
            body.addView(label);
            TextView noteView = text(content.note, 14, false);
            if (compact) {
                noteView.setMaxLines(2);
                noteView.setEllipsize(TextUtils.TruncateAt.END);
            }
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
        addContent(detail, content, false);
        long price = order.optLong("price");
        if (price > 0) {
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
        params.bottomMargin = dp(8);
        rows.addView(text(label, 17, true), params);
    }

    private void listLink(String title, String detail, boolean service, Runnable open) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setPadding(dp(13), dp(9), dp(12), dp(9));
        row.setBackground(ripple(DriverThemeTokens.surface(this), DriverThemeTokens.border(this), 13));
        LinearLayout copy = column();
        if (service) {
            boolean dark = DriverThemeTokens.isDark(this);
            int color = serviceColor(title, dark);
            copy.addView(new FloatingOrderServiceTitle(this, title, color,
                    androidx.core.graphics.ColorUtils.blendARGB(color, dark ? Color.WHITE : 0xff192645, .34f)));
        } else copy.addView(text(title, 15, true));
        TextView description = muted(detail, 12);
        description.setMaxLines(4);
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
        params.bottomMargin = dp(8);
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
            try {
                JSONObject result = post("driver_accept_order_native.php", new JSONObject()
                        .put("id", order.optInt("id")).put("source", order.optString("source"))
                        .put("action_token", order.optString("offer_action_token")).put("reserve_floating", true));
                if (result.optBoolean("success")) {
                    scope.owner.runIfCurrent(() -> DriverBubbleOrders.resolve(this,
                            order.optString("id"), order.optString("source")));
                }
                message=result.optString("message","Muat ulang daftar order.");
            } catch (Exception error) {
                message="Pesanan belum terkonfirmasi. Muat ulang dan coba lagi.";
            }
            String outcome=message;
            scope.post(() -> {
                accepting=false;
                android.widget.Toast.makeText(this,outcome,android.widget.Toast.LENGTH_SHORT).show();
                fetch();
            });
        });
        if (!submitted) {
            accepting=false;
            fetch();
        }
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
