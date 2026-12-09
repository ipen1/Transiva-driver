package com.transiva.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.text.TextUtils;
import java.util.ArrayList;
import java.util.List;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.Locale;

public class DriverReceiptHistoryActivity extends Activity {
    private DriverUiScope uiScope;
    private final DriverPremiumUi ui = new DriverPremiumUi(this);
    private static final String API_URL = "https://transiva.my.id/server/getDriverReceipts.php";
    private static final int TIMEOUT_MS = 20000;

    private LinearLayout listBox;
    private ProgressBar progressBar;
    private SessionManager session;
    private String username = "";
    private JSONArray receipts = new JSONArray();
    private String filter = "Semua";
    private String directionFilter = "Semua arah";
    private int visibleCount=10;
    private boolean loading=false;
    private LinearLayout filters;
    private LinearLayout directions;
    private TextView loadMore;
    private ScrollView mainScroll;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setupBars();
        session = new SessionManager(this);
        try { username = firstNonEmpty(session.getUsername(), session.getName()); } catch (Exception ignored) {}
        uiScope=new DriverUiScope(this);
        buildUi();
        loadReceipts();
    }

    private void setupBars() {
        try {
            DriverSystemBars.setStatusBarColor(this, DriverThemeTokens.background(this));
            DriverSystemBars.setNavigationBarColor(this, DriverThemeTokens.background(this));
            
        } catch (Exception ignored) {}
    }

    private void buildUi() {
        FrameLayout page = new FrameLayout(this);
        page.setBackgroundColor(DriverThemeTokens.color(this, "#F3F8FF"));
        ScrollView scroll = new ScrollView(this); mainScroll=scroll;
        page.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(4), dp(14), dp(18));
        scroll.addView(root, new ScrollView.LayoutParams(-1, -2));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout back = new LinearLayout(this);
        back.setGravity(Gravity.CENTER);
        back.addView(ui.icon(R.drawable.ic_driver_premium_back, ui.accentInk()),
                new LinearLayout.LayoutParams(dp(20), dp(20)));
        back.setContentDescription("Kembali");
        ui.ripple(back);
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(42), dp(44)));
        header.addView(text("Riwayat transaksi", 18, "#0B3A78", true),
                new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout refresh = new LinearLayout(this);
        refresh.setGravity(Gravity.CENTER);
        refresh.addView(ui.icon(R.drawable.ic_driver_premium_refresh, ui.accentInk()),
                new LinearLayout.LayoutParams(dp(21), dp(21)));
        refresh.setContentDescription("Muat ulang riwayat transaksi");
        ui.ripple(refresh);
        refresh.setOnClickListener(v -> loadReceipts());
        header.addView(refresh, new LinearLayout.LayoutParams(dp(44), dp(44)));
        root.addView(header);

        filters = addFilterStrip(root, 2);
        directions = addFilterStrip(root, 0);
        buildFilters();
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(5), 0, 0);
        root.addView(listBox, lp);

        loadMore=text("Muat 10 transaksi berikutnya ↓",13,"#0B7CFF",true);
        loadMore.setGravity(Gravity.CENTER);loadMore.setPadding(dp(8),dp(12),dp(8),dp(12));
        loadMore.setVisibility(View.GONE);
        loadMore.setOnClickListener(v->{visibleCount+=10;renderCached();});
        root.addView(loadMore);
        progressBar = new ProgressBar(this);
        progressBar.setVisibility(View.GONE);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(52), dp(52));
        plp.gravity = Gravity.CENTER;
        page.addView(progressBar, plp);
        setContentView(page);
        DriverAppSettings.apply(this);
    }

    private LinearLayout addFilterStrip(LinearLayout root, int topMargin) {
        LinearLayout row = new LinearLayout(this);
        android.widget.HorizontalScrollView scroll = new android.widget.HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(row);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(topMargin);
        root.addView(scroll, params);
        return row;
    }

    private void buildFilters() {
        filters.removeAllViews();
        for (String method : new String[]{"Semua", "Tunai", "Non-tunai", "QRIS"}) {
            addFilter(filters, method, method.equals(filter), true, () -> filter = method);
        }
        directions.removeAllViews();
        for (String direction : new String[]{"Semua arah", "Masuk", "Keluar"}) {
            addFilter(directions, direction, direction.equals(directionFilter), false, () -> directionFilter = direction);
        }
    }

    private void addFilter(LinearLayout row, String label, boolean selected, boolean primary, Runnable update) {
        TextView chip = ui.chip(label, selected, primary);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.setMarginEnd(dp(5));
        row.addView(chip, params);
        chip.setOnClickListener(v -> {
            update.run();
            visibleCount = 10;
            buildFilters();
            renderCached();
        });
    }

    private void loadReceipts(){
        if(loading)return;
        if(username.length()==0){
            showInfo("Data Driver","Data driver tidak ditemukan. Silakan login ulang.");
            if(receipts.length()==0)renderEmpty("🧾","Data driver tidak ditemukan","Silakan login ulang.");
            return;
        }
        loading=true;
        if(receipts.length()==0)progressBar.setVisibility(View.VISIBLE);
        uiScope.execute(()->{
            String body="";
            try{body=get(API_URL+"?v="+System.currentTimeMillis());}catch(Exception ignored){}
            final String result=body;
            uiScope.post(()->{
                loading=false;progressBar.setVisibility(View.GONE);
                if(result.isEmpty()){
                    if(receipts.length()==0)renderEmpty("⚠️","Gagal Memuat Riwayat","Periksa koneksi lalu coba lagi.");
                    else android.widget.Toast.makeText(this,"Sinkronisasi gagal, data terakhir tetap ditampilkan",android.widget.Toast.LENGTH_SHORT).show();
                    return;
                }
                try{
                    JSONObject res=new JSONObject(result);
                    if(!res.optBoolean("success",false)){
                        if(receipts.length()==0)renderEmpty("⚠️","Gagal Memuat Riwayat",res.optString("message","Coba lagi."));
                        return;
                    }
                    JSONArray next=res.optJSONArray("receipts");if(next==null)next=new JSONArray();
                    if(!next.toString().equals(receipts.toString())){
                        receipts=next;renderCached();
                    }else if(listBox.getChildCount()==0)renderCached();
                }catch(Exception e){
                    if(receipts.length()==0)renderEmpty("⚠️","Response tidak valid","Periksa koneksi server.");
                }
            });
        });
    }
    private boolean matchesFilter(JSONObject item) {
        if (!"Semua".equals(filter) && !filter.equals(channel(item))) return false;
        if ("Semua arah".equals(directionFilter)) return true;
        boolean incoming = "Masuk".equals(directionFilter);
        if (!"wallet".equalsIgnoreCase(item.optString("entry_kind"))) {
            return incoming || value(item, "total_potongan") > 0;
        }
        return incoming == "in".equalsIgnoreCase(item.optString("direction"));
    }

    private JSONArray groupedReceipts(){
        List<DriverTransactionGrouping.Entry> rows=new ArrayList<>();
        for(int i=0;i<receipts.length();i++){
            JSONObject item=receipts.optJSONObject(i);if(item==null)item=new JSONObject();
            JSONObject nested=nestedReceipt(item),order=nested.optJSONObject("order");
            DriverTransactionGrouping.Entry entry=new DriverTransactionGrouping.Entry(!"wallet".equalsIgnoreCase(item.optString("entry_kind")),
                    item.optString("type"),item.optString("reference"),item.optString("order_code"),
                    item.optString("order_id"),order==null?"":order.optString("order_id"));
            entry.resolvedOrder=item.optString("order_reference");
            rows.add(entry);
        }
        JSONArray result=new JSONArray();
        for(DriverTransactionGrouping.Group group:DriverTransactionGrouping.group(rows)){
            try{
                JSONObject original=receipts.optJSONObject(group.primary);if(original==null)continue;
                JSONObject item=new JSONObject(original.toString());
                JSONArray ledger=new JSONArray();
                double credit=0,debit=0,fee=0;long newestId=Long.MIN_VALUE;
                JSONObject newest=null;
                for(int index:group.members){
                    JSONObject w=receipts.optJSONObject(index);if(w==null)continue;
                    ledger.put(w);
                    double amount=Math.max(0,w.optDouble("amount",0));
                    if("in".equalsIgnoreCase(w.optString("direction")))credit+=amount;else debit+=amount;
                    if("app_fee".equalsIgnoreCase(w.optString("type")))fee+=amount;
                    if(newest==null||w.optLong("id",0)>newestId){newest=w;newestId=w.optLong("id",0);}
                }
                if(ledger.length()>0)item.put("grouped_wallet_entries",ledger);
                String orderRef=firstNonEmpty(item.optString("order_reference"),
                        DriverTransactionGrouping.orderKey(item.optString("type"),item.optString("reference")));
                if("wallet".equalsIgnoreCase(item.optString("entry_kind")) && !orderRef.isEmpty()){
                    item.put("grouped_order_wallet",true);
                    item.put("order_reference",orderRef);
                    item.put("wallet_credit",credit).put("wallet_debit",debit).put("wallet_fee",fee);
                    item.put("amount",Math.abs(credit-debit)).put("direction",credit>=debit?"in":"out");
                    if(newest!=null)item.put("balance_after",newest.optDouble("balance_after",0));
                }
                result.put(item);
            }catch(Exception ignored){
                result.put(receipts.optJSONObject(group.primary));
                for(int index:group.members)if(index!=group.primary)result.put(receipts.optJSONObject(index));
            }
        }
        return result;
    }
    private JSONObject nestedReceipt(JSONObject item){
        JSONObject nested=item.optJSONObject("receipt_json");if(nested!=null)return nested;
        try{return new JSONObject(item.optString("receipt_json","{}"));}catch(Exception ignored){return new JSONObject();}
    }
    private double value(JSONObject item,String key){
        if(item.has(key)&&!item.isNull(key))return item.optDouble(key,0);
        return nestedReceipt(item).optDouble(key,0);
    }
    private TextView referenceText(String full){
        TextView t=text("No. order · "+DriverTransactionGrouping.shortReference(full),12,"#64748B",false);
        t.setSingleLine(true);t.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        t.setContentDescription("Nomor order lengkap: "+full);return t;
    }
    private void renderCached(){
        int scrollY=mainScroll.getScrollY();listBox.removeAllViews();
        int shown=0,total=0;
        String lastDay = "";
        JSONArray display=groupedReceipts();
        for(int i=0;i<display.length();i++){
            JSONObject item=display.optJSONObject(i);
            if(item==null||!matchesFilter(item))continue;
            total++;
            if (shown < visibleCount) {
                String raw = item.optString("created_at", "");
                String day = raw.length() >= 10 ? DriverPremiumUi.date(raw.substring(0, 10)) : "";
                if (!day.isEmpty() && !day.equals(lastDay)) {
                    TextView heading = text(day, 13, "#0B3A78", true);
                    heading.setPadding(0, dp(2), 0, dp(7));
                    listBox.addView(heading);
                }
                lastDay = day;
                listBox.addView(receiptCard(item));
                shown++;
            }
        }
        if(total==0)renderEmpty("🧾","Tidak ada transaksi","Belum ada transaksi untuk filter ini.");
        loadMore.setVisibility(total>shown?View.VISIBLE:View.GONE);
        mainScroll.post(()->mainScroll.scrollTo(0,scrollY));
    }

    private String channel(JSONObject item){
        JSONObject detail=nestedReceipt(item);
        JSONObject order=detail.optJSONObject("order");
        return DriverWalletPresentation.payment(firstNonEmpty(item.optString("payment_channel"),
                detail.optString("payment_method"),order==null?"":order.optString("payment_method")));
    }

    private void addReceiptHeading(LinearLayout card, JSONObject item, String title, int resource) {
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = ui.icon(resource, ui.accentInk());
        icon.setPadding(dp(6), dp(6), dp(6), dp(6));
        icon.setBackground(ui.surface(DriverThemeTokens.surfaceAlt(this), android.graphics.Color.TRANSPARENT, 9));
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(32),dp(32));
        iconLp.setMarginEnd(dp(8));
        header.addView(icon, iconLp);
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.addView(text(title, 15, "#0B3A78", true));
        labels.addView(text(DriverPremiumUi.time(firstNonEmpty(item.optString("created_at"), "—")), 11, "#64748B", false));
        header.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        String method = channel(item);
        if (!method.isEmpty()) header.addView(ui.paymentBadge(method));
        card.addView(header);
    }

    private void addReceiptFooter(LinearLayout card, String label) {
        card.addView(ui.line());
        LinearLayout footer = ui.disclosure(label, 0);
        footer.setMinimumHeight(dp(30));
        footer.setFocusable(false);
        footer.setForeground(null);
        card.addView(footer);
    }

    private View receiptCard(JSONObject item) {
        boolean walletEntry = "wallet".equalsIgnoreCase(item.optString("entry_kind"));
        if (walletEntry) return walletCard(item);

        LinearLayout c = card();
        c.setPadding(dp(12), dp(8), dp(12), dp(5));
        ui.ripple(c);
        c.setOnClickListener(v -> openDetail(item));

        JSONObject detail = nestedReceipt(item);
        boolean food = item.optInt("is_food", detail.optInt("is_food")) == 1;
        String title = firstNonEmpty(item.optString("service_type"), detail.optString("service_type"),
                food ? "TransFood" : "TransRide");
        if ("Transbike".equalsIgnoreCase(title)) title = "TransRide";
        addReceiptHeading(c, item, title, food ? R.drawable.ic_driver_premium_food : R.drawable.ic_driver_premium_ride);
        c.addView(transactionDivider());
        double gross=value(item,"total_pendapatan"),cuts=value(item,"total_potongan");
        JSONArray mutations=item.optJSONArray("grouped_wallet_entries");
        double recordedFee=0;boolean hasRecordedFee=false;
        if(mutations!=null)for(int i=0;i<mutations.length();i++){
            JSONObject w=mutations.optJSONObject(i);
            if(w!=null&&"app_fee".equalsIgnoreCase(w.optString("type"))){hasRecordedFee=true;recordedFee+=w.optDouble("amount",0);}
        }
        if(hasRecordedFee&&Math.abs(recordedFee-cuts)>0.5){
            c.addView(text("Nominal fee di mutasi berbeda dari nota. Periksa rincian.",12,"#DC2626",true));
            c.addView(row("Fee tercatat di saldo","− "+rupiah(recordedFee),"#DC2626",true));
        }
        c.addView(row("Nilai order",rupiah(gross),"#0F172A",false));
        c.addView(row("Potongan total order","− "+rupiah(cuts),"#DC2626",true));
        if(detail.optLong("fee_reserved")>0&&detail.has("fee_net_wallet_change_at_finish")){
            double delta = detail.optDouble("fee_net_wallet_change_at_finish");
            if (Double.isFinite(delta)) {
                String sign = delta > 0 ? "− " : delta < 0 ? "+ " : "";
                String ink = delta > 0 ? "#DC2626" : delta < 0 ? "#16A34A" : "#64748B";
                c.addView(row("Selisih saat selesai", sign + rupiah(Math.abs(delta)), ink, false));
            }
        }
        double net=item.has("driver_net")?item.optDouble("driver_net"):detail.has("driver_net")?detail.optDouble("driver_net"):Math.max(0,value(item,"ongkir")-cuts);
        c.addView(row("Pendapatan driver",rupiah(net),"#16A34A",true));
        c.addView(row("Saldo setelah order",rupiah(value(item,"sisa_saldo")),"#0F172A",false));
        addReceiptFooter(c, "Lihat nota");
        return c;
    }

    private View walletCard(JSONObject item) {
        String direction = item.optString("direction", "out").toLowerCase(Locale.US);
        boolean incoming = "in".equals(direction);
        String counterpart = firstNonEmpty(item.optString("counterparty_username"), "Driver tidak diketahui");
        double amount = item.optDouble("amount", 0);
        double fee = item.optDouble("admin_fee", 0);

        LinearLayout c = card();
        c.setPadding(dp(12), dp(8), dp(12), dp(5));
        ui.ripple(c);
        c.setOnClickListener(v -> openDetail(item));

        String reference=firstNonEmpty(item.optString("reference"),"TRANSFER");
        boolean grouped=item.optBoolean("grouped_order_wallet",false);
        String type=item.optString("type");
        String title=grouped?"Mutasi saldo order":"transfer_in".equals(type)?"Transfer masuk"
                :"transfer_out".equals(type)?"Transfer keluar":DriverWalletPresentation.title(type);
        addReceiptHeading(c, item, title, R.drawable.ic_driver_premium_receipt);
        c.addView(referenceText(grouped?item.optString("order_reference"):reference));
        c.addView(transactionDivider());
        if(grouped){
            c.addView(row("Kredit pada riwayat","+ "+rupiah(item.optDouble("wallet_credit")),"#16A34A",false));
            c.addView(row("Fee aplikasi","− "+rupiah(item.optDouble("wallet_fee")),"#DC2626",false));
            c.addView(row("Mutasi bersih tercatat",amount==0?rupiah(0):(incoming?"+ ":"− ")+rupiah(amount),incoming?"#16A34A":"#DC2626",true));
        }else{
            c.addView(row("Nominal",(incoming?"+ ":"− ")+rupiah(amount),incoming?"#16A34A":"#DC2626",true));
            if("transfer_in".equals(type)||"transfer_out".equals(type))c.addView(stackedRow(incoming?"Diterima dari":"Dikirim ke",counterpart));
            if(fee>0)c.addView(row("Biaya admin","− "+rupiah(fee),"#DC2626",false));
        }
        c.addView(row("Saldo setelah transaksi",rupiah(item.optDouble("balance_after",0)),"#0F172A",false));

        addReceiptFooter(c, "Lihat rincian mutasi");
        return c;
    }

    private View transactionDivider() {
        return ui.line();
    }

    private void openDetail(JSONObject item) {
        try {
            Intent i = new Intent(this, DriverReceiptDetailActivity.class);
            i.putExtra("receipt_json", item.toString());
            startActivity(i);
        } catch (Exception e) {
            showInfo("Nota", "Nota tidak ditemukan.");
        }
    }

    private LinearLayout stackedRow(String label,String value){
        LinearLayout r=new LinearLayout(this);r.setOrientation(LinearLayout.VERTICAL);r.setPadding(0,dp(5),0,dp(5));
        r.addView(text(label,12,"#64748B",false));
        TextView v=text(value,14,"#0B3A78",true);v.setTextIsSelectable(true);r.addView(v,new LinearLayout.LayoutParams(-1,-2));return r;
    }
    private LinearLayout row(String label, String value, String valueColor, boolean big) {
        LinearLayout r = new LinearLayout(this);r.setGravity(Gravity.CENTER_VERTICAL);
        TextView l = text(label,12,"#64748B",false);
        r.addView(l,new LinearLayout.LayoutParams(0,-2,1));
        TextView v=ui.amount(value,big?13:12,ink(valueColor));v.setGravity(Gravity.END);v.setPadding(dp(8),0,0,0);
        r.addView(v,new LinearLayout.LayoutParams(-2,-2));
        r.setPadding(0,dp(2),0,dp(2));return r;
    }

    private void renderEmpty(String icon, String title, String sub) {
        listBox.removeAllViews();
        listBox.addView(emptyBox(icon, title, sub));
    }

    private View emptyBox(String icon, String title, String sub) {
        LinearLayout c = card();
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(18), dp(26), dp(18), dp(26));
        TextView ic = text(icon, 38, "#0B7CFF", true);
        ic.setGravity(Gravity.CENTER);
        c.addView(ic);
        TextView t = text(title, 18, "#0B3A78", true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(8), 0, 0);
        c.addView(t);
        if (sub != null && sub.length() > 0) {
            TextView s = text(sub, 13, "#64748B", false);
            s.setGravity(Gravity.CENTER);
            s.setPadding(0, dp(5), 0, 0);
            c.addView(s);
        }
        return c;
    }

    private String get(String link) throws Exception {
        HttpURLConnection c = com.transiva.app.driver.data.DriverConnectionRepository.open(link);
        c.setConnectTimeout(TIMEOUT_MS);
        c.setReadTimeout(TIMEOUT_MS);
        c.setRequestMethod("GET");
        c.setRequestProperty("Accept", "application/json");
        uiScope.owner.pin(c);
        InputStream is = c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream();
        String r = read(is);
        uiScope.owner.check();uiScope.owner.release(c);c.disconnect();
        return r;
    }
    private String read(InputStream is) throws Exception {
        if (is == null) return "";
        BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
        br.close();
        return sb.toString();
    }
    private String enc(String v) { try { return URLEncoder.encode(v == null ? "" : v, "UTF-8"); } catch (Exception e) { return ""; } }
    private void showInfo(String title, String msg) { try { PremiumDialogs.builder(this).setTitle(title).setMessage(msg).setPositiveButton("OK", null).show(); } catch (Exception ignored) {} }
    private LinearLayout card() {
        LinearLayout card = ui.card();
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(9);
        card.setLayoutParams(params);
        return card;
    }

    private int ink(String color) {
        if ("#16A34A".equals(color)) return ui.positiveInk();
        if ("#DC2626".equals(color)) return ui.negativeInk();
        return DriverThemeTokens.textColor(this, color);
    }

    private TextView text(String value, int size, String color, boolean bold) {
        return ui.text(value, size, ink(color), bold);
    }
    private String rupiah(double v) { return "Rp " + NumberFormat.getNumberInstance(new Locale("id", "ID")).format((long) v); }
    private String firstNonEmpty(String... vals) { if (vals == null) return ""; for (String v: vals) if (v != null && v.trim().length() > 0 && !"null".equalsIgnoreCase(v.trim())) return v.trim(); return ""; }
    private int dp(int v) { return (int)(v * getResources().getDisplayMetrics().density + 0.5f); }
    @Override protected void onDestroy(){if(uiScope!=null)uiScope.close();super.onDestroy();}
}
