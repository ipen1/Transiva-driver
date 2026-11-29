package com.transiva.app;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.app.Activity;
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
        Button back = new Button(this);
        back.setAllCaps(false);
        back.setText("‹  Antrean order");
        back.setOnClickListener(v -> finish());
        root.addView(back);
        ScrollView scroll = new ScrollView(this);
        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(dp(14), dp(8), dp(14), dp(18));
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
        String current = active + ":" + offers + ":" + contacts;
        if (current.equals(snapshot)) return;
        snapshot = current;
        rows.removeAllViews();
        rows.addView(text("Order mengambang", 20, true));
        if (offers == null) rows.addView(text("Tawaran belum bisa dimuat.", 13, false));
        else if (offers.length() == 0) rows.addView(text("Belum ada tawaran atau order dalam antrean.", 13, false));
        else for (int i = 0; i < offers.length(); i++) {
            JSONObject order = offers.optJSONObject(i);
            if (order == null) continue;
            int limit = "pickup_orders".equals(order.optString("source")) ? 1 : 2;
            boolean queued = order.optBoolean("queued");
            String detail = CallPeerIdentity.first(order.optString("service_name"), order.optString("order_type"), "Order")
                    + " #" + order.optString("id") + "\n" + order.optString("pickup_address")
                    + "\n→ " + order.optString("delivery_address", order.optString("destination_address"));
            long amount = order.optLong("boost_amount");
            if (amount > 0) detail += "\n" + money(order.optLong("boost_base")) + " → " + money(order.optLong("price"));
            else detail += "\n" + money(order.optLong("price"));
            boolean reserve = active >= limit;
            addRow(detail, queued ? "Antrean ke-" + order.optInt("queue_position") : reserve ? "Terima antrean" : "Terima",
                    queued ? null : () -> accept(order));
        }
        rows.addView(text("Trans Simpel & TransSend", 19, true));
        int pending = 0;
        if (contacts != null) for (int i=0; i<contacts.length(); i++) {
            JSONObject item=contacts.optJSONObject(i);
            if (item==null) continue;
            boolean waiting=item.optBoolean("waiting_driver");
            if (!waiting && !"pending".equals(item.optString("state"))) continue;
            String service="trans_simpel".equals(item.optString("service")) ? "Trans Simpel" : "TransSend";
            String detail=service + "\n" + CallPeerIdentity.first(item.optString("peer_name"), "Pelanggan");
            JSONObject brief=item.optJSONObject("tiva_brief");
            if (brief!=null) {
                String title=brief.optString("title");
                long total=brief.optLong("authorized_total");
                if (!title.isEmpty()) detail+="\n"+title;
                if (total>0) detail+=" · "+money(total);
            }
            if (waiting) detail+="\nMenunggu slot perjalanan";
            addRow(detail, waiting ? "Buka" : "Tinjau",
                    () -> startActivity(new Intent(this, DriverTransSendContactsActivity.class)
                            .putExtra("focus_contact", item.optString("id"))));
            pending++;
        }
        if (pending==0) rows.addView(text(contacts==null?"Permintaan belum bisa dimuat.":"Belum ada permintaan baru.",13,false));
        addRow("Daftar permintaan", "Buka",
                () -> startActivity(new Intent(this, DriverTransSendContactsActivity.class)));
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

    private void addRow(String label, String action, Runnable click) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10),dp(6),dp(8),dp(6));
        row.setBackground(DriverNavigationUi.roundRect(DriverThemeTokens.surface(this),dp(14)));
        TextView description = text(label, 14, false);
        row.addView(description,new LinearLayout.LayoutParams(0,-2,1));
        Button button=new Button(this);
        button.setText(action);
        button.setAllCaps(false);
        button.setTextSize(12);
        button.setMaxWidth(dp(130));
        button.setMinHeight(dp(48));
        button.setEnabled(click!=null);
        if (click!=null) button.setOnClickListener(v->click.run());
        row.addView(button,new LinearLayout.LayoutParams(-2,-2));
        LinearLayout.LayoutParams cell=new LinearLayout.LayoutParams(-1,-2);
        cell.bottomMargin=dp(6);
        rows.addView(row,cell);
    }

    private String money(long amount) {
        return "Rp" + java.text.NumberFormat.getIntegerInstance(new java.util.Locale("id","ID")).format(amount);
    }

    private TextView text(String value, int sp, boolean bold) {
        TextView text=new TextView(this);
        text.setText(value);
        text.setTextSize(sp);
        text.setTextColor(DriverThemeTokens.textPrimary(this));
        if(bold)text.setTypeface(null,android.graphics.Typeface.BOLD);
        text.setPadding(0,dp(5),0,dp(5));
        return text;
    }
    private int dp(int value) { return DriverResponsiveUi.dp(this,value); }
}
