package com.transiva.app;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.text.NumberFormat;
import java.util.Locale;

public class DriverReceiptDetailActivity extends Activity {
    private final DriverPremiumUi ui = new DriverPremiumUi(this);
    private LinearLayout root;
    private JSONObject data;
    private JSONObject receipt;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setupBars();
        loadReceipt();
        buildUi();
    }

    private void setupBars() {
        try {
            DriverSystemBars.setStatusBarColor(this, DriverThemeTokens.background(this));
            DriverSystemBars.setNavigationBarColor(this, DriverThemeTokens.background(this));
            
        } catch (Exception ignored) {}
    }

    private void loadReceipt() {
        try { data = new JSONObject(getIntent().getStringExtra("receipt_json")); } catch (Exception ignored) {}
        try { receipt = new JSONObject(data != null ? data.optString("receipt_json", "{}") : "{}"); } catch (Exception ignored) {}
        if(data!=null && data.optJSONObject("receipt_json")!=null)receipt=data.optJSONObject("receipt_json");
        if (receipt == null) receipt = new JSONObject();
    }

    private void buildUi() {
        FrameLayout page = new FrameLayout(this);
        page.setBackgroundColor(DriverThemeTokens.color(this, "#F3F8FF"));
        ScrollView scroll = new ScrollView(this);
        page.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(8), dp(14), dp(20));
        scroll.addView(root, new ScrollView.LayoutParams(-1, -2));
        render();
        setContentView(page);
        DriverAppSettings.apply(this);
    }

    private void render() {
        root.removeAllViews();
        if (data == null) {
            LinearLayout c = card();
            c.setGravity(Gravity.CENTER);
            c.setPadding(dp(18), dp(28), dp(18), dp(28));
            c.addView(centerText("🧾", 42, "#0B7CFF", true));
            c.addView(centerText("Nota tidak ditemukan", 19, "#0B3A78", true));
            TextView sub = centerText("Silakan kembali ke riwayat transaksi.", 13, "#64748B", false);
            sub.setPadding(0, dp(6), 0, dp(12));
            c.addView(sub);
            Button back = outlineButton("Kembali");
            back.setOnClickListener(v -> finish());
            c.addView(back, new LinearLayout.LayoutParams(-1, dp(48)));
            root.addView(c);
            return;
        }

        if(data.optBoolean("grouped_order_wallet",false)){renderGroupedWallet();return;}
        if ("wallet".equalsIgnoreCase(data.optString("entry_kind"))) {
            renderWalletDetail();
            return;
        }

        root.addView(appBar("Nota Driver"));
        JSONObject receiptOrder = receipt.optJSONObject("order");
        String method = DriverWalletPresentation.payment(firstNonEmpty(data.optString("payment_channel"),
                receipt.optString("payment_method"), receiptOrder == null ? "" : receiptOrder.optString("payment_method")));
        String reference = firstNonEmpty(data.optString("order_code"), data.optString("order_id"), "—");
        LinearLayout summary = sectionCard();
        LinearLayout metadata = new LinearLayout(this);
        metadata.setGravity(Gravity.CENTER_VERTICAL);
        String created = firstNonEmpty(data.optString("created_at"), "—");
        metadata.addView(text(DriverPremiumUi.dateTime(created), 12, "#64748B", false),
                new LinearLayout.LayoutParams(0, -2, 1));
        boolean dark = DriverThemeTokens.isDark(this);
        TextView complete = ui.badge("Selesai", ui.positiveInk(), dark ? 0xFF173E35 : 0xFFE3F7ED);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(-2, -2);
        statusLp.setMarginEnd(dp(5));
        metadata.addView(complete, statusLp);
        if (!method.isEmpty()) metadata.addView(ui.paymentBadge(method));
        summary.addView(metadata);

        TextView orderReference = text(reference, 11, "#64748B", false);
        orderReference.setTextIsSelectable(true);
        orderReference.setPadding(0, dp(6), 0, 0);
        LinearLayout orderMeta = new LinearLayout(this);
        orderMeta.setOrientation(LinearLayout.VERTICAL);
        String service = firstNonEmpty(data.optString("service_type"), receipt.optString("service_type"));
        if (!service.isEmpty()) {
            TextView serviceName = text(service, 13, "#0B3A78", true);
            serviceName.setPadding(0, dp(5), 0, 0);
            orderMeta.addView(serviceName);
        }
        orderMeta.addView(orderReference);
        summary.addView(orderMeta);
        root.addView(summary);

        double cuts = num("total_potongan");
        boolean explicitNet = hasNumber("driver_net");
        if (explicitNet || hasNumber("ongkir")) {
            LinearLayout net = sectionCard();
            net.setBackground(roundGradient("#086443", "#074936", dp(16)));
            net.addView(text("Pendapatan bersih driver", 12, "#D9FBE9", true));
            TextView amount = text(rupiah(explicitNet ? num("driver_net") : Math.max(0, num("ongkir") - cuts)),
                    28, "#FFFFFF", true);
            amount.setPadding(0, dp(4), 0, 0);
            net.addView(amount);
            root.addView(net);
        }

        String deliveryMode = firstNonEmpty(receipt.optString("delivery_mode"), data.optString("delivery_mode"), "standard").toLowerCase(Locale.US);
        boolean hasDeliveryMode = firstNonEmpty(receipt.optString("delivery_mode"), data.optString("delivery_mode")).length() > 0;
        boolean isFood = data.optInt("is_food", receipt.optInt("is_food", 0)) == 1 || hasDeliveryMode;
        String deliveryLabel = firstNonEmpty(receipt.optString("delivery_label"), data.optString("delivery_label"), deliveryMode.equals("hemat") ? "Pengantaran Hemat" : "Pengantaran Standar");

        LinearLayout income = sectionCard();
        income.addView(text("Rincian order", 15, "#0B3A78", true));
        if (isFood) income.addView(text(deliveryLabel, 11, "#64748B", false));
        double voucherDiscount = num("voucher_discount");
        double pointDiscount = num("point_discount");
        double totalDiscount = Math.max(num("total_discount"),voucherDiscount+pointDiscount);
        double promoSubsidy = num("promo_subsidy");
        double customerContribution = num("customer_contribution");

        income.addView(row("Ongkir dasar", rupiah(Math.max(0,num("ongkir")-num("waiting_fee")-num("stop_fee"))), "#0F172A", false));
        if(num("stop_fee")>0)income.addView(row("Persinggahan",rupiah(num("stop_fee")),"#0F172A",false));
        if(num("waiting_fee")>0)income.addView(row("Waktu tunggu",rupiah(num("waiting_fee")),"#047857",true));
        if (totalDiscount > 0) {
            income.addView(row(isFood ? "Total dibayar customer" : "Dibayar customer", rupiah(customerContribution), "#0F172A", false));
            if(voucherDiscount>0)income.addView(row("Voucher customer", "- " + rupiah(voucherDiscount), "#DC2626", false));
            if(pointDiscount>0)income.addView(row("Poin Transiva", "- " + rupiah(pointDiscount), "#DC2626", false));
            income.addView(row("Subsidi Transiva", "+ " + rupiah(promoSubsidy), "#16A34A", true));
        }
        if (num("merchant_order") > 0) income.addView(row("Order merchant", rupiah(num("merchant_order")), "#0F172A", false));
        income.addView(divider());
        income.addView(row("Total order", rupiah(num("total_pendapatan")), "#0B3A78", true));
        root.addView(income);
        if (totalDiscount > 0) {
            LinearLayout protectedBox = sectionCard();
            protectedBox.setBackground(roundStroke("#ECFDF5", "#86EFAC", dp(15), 1));
            protectedBox.addView(text("Pendapatan dilindungi", 16, "#047857", true));
            TextView protectedText = text(isFood
                    ? "Voucher TransFood ditanggung Transiva. Nilai order merchant dan ongkir driver tetap dilindungi."
                    : "Diskon customer ditanggung Transiva dan tidak mengurangi ongkir normal driver.", 13, "#059669", false);
            protectedText.setPadding(0, dp(5), 0, 0);
            protectedBox.addView(protectedText);
            root.addView(protectedBox);
        }

        JSONObject feeRule = receipt.optJSONObject("fee_rule");
        if (feeRule == null) feeRule = data.optJSONObject("fee_rule");
        String rate = feeRule == null ? "" : "percent".equals(feeRule.optString("fee_type"))
                ? NumberFormat.getNumberInstance(Locale.forLanguageTag("id-ID")).format(feeRule.optDouble("fee_value", 0)) + "%"
                : rupiah(feeRule.optDouble("fee_value", 0));
        boolean appFeeKnown = hasNumber("app_fee");
        double appFee = appFeeKnown ? num("app_fee") : cuts;
        LinearLayout cut = sectionCard();
        cut.setBackground(roundStroke("#B42318", "#B42318", dp(15), 0));
        cut.addView(rowOnRed(appFeeKnown ? "Potongan aplikasi" : "Total potongan", "− " + rupiah(appFee)));
        if (!rate.isEmpty() || num("commission_base") > 0) {
            String base = num("commission_base") > 0 ? "Dasar " + rupiah(num("commission_base")) : "";
            String caption = rate.isEmpty() ? base : base.isEmpty() ? rate : rate + " · " + base;
            cut.addView(text(caption, 11, "#FFF0F0", false));
        }
        if (appFeeKnown && num("merchant_grossup_fee") > 0) {
            cut.addView(rowOnRed("Biaya merchant", "− " + rupiah(num("merchant_grossup_fee"))));
        }
        if (hasNumber("total_potongan") && Math.abs(cuts - appFee) > 0.5) {
            cut.addView(rowOnRed("Total potongan", "− " + rupiah(cuts)));
        }
        root.addView(cut);

        LinearLayout balance = sectionCard();
        balance.addView(row("Saldo setelah order", rupiah(num("sisa_saldo")), "#0B3A78", true));
        boolean reserved = num("fee_reserved") > 0 && hasNumber("fee_net_wallet_change_at_finish");
        if (reserved) {
            double difference = num("fee_net_wallet_change_at_finish");
            balance.addView(row("Selisih saat selesai", feeDifference(difference),
                    difference < 0 ? "#16A34A" : difference > 0 ? "#DC2626" : "#64748B", false));
        }
        root.addView(balance);

        LinearLayout mutations = sectionCard();
        mutations.addView(row("Saldo sebelum selesai", rupiah(num("saldo_sebelum")), "#0B3A78", false));
        if (reserved) {
            mutations.addView(row("Cadangan saat ambil order", "− " + rupiah(num("fee_reserved")), "#64748B", false));
            mutations.addView(row("Cadangan dikembalikan", "+ " + rupiah(num("fee_reserved")), "#16A34A", false));
            mutations.addView(row("Debit potongan akhir", "− " + rupiah(num("fee_charged_at_finish")), "#DC2626", true));
        }
        appendLedger(mutations);
        addDisclosure("Lihat rincian mutasi", "Tutup rincian mutasi", mutations);

        JSONObject waitingData = receipt.optJSONObject("smart_waiting");
        if (waitingData == null) waitingData = data.optJSONObject("smart_waiting");
        if (waitingData != null && num("waiting_fee") > 0) {
            LinearLayout waitingCard = sectionCard();
            SmartWaitingTextView waiting = new SmartWaitingTextView(this);
            waiting.bind(waitingData);
            waitingCard.addView(waiting);
            addDisclosure("Lihat rincian waktu tunggu", "Tutup rincian waktu tunggu", waitingCard);
        }
    }

    private View appBar(String title) {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(2), 0, dp(12), 0);
        bar.setBackground(ui.hero());
        TextView back = text("‹", 27, "#FFFFFF", true);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("Kembali");
        ui.ripple(back);
        back.setOnClickListener(v -> finish());
        bar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        bar.addView(text(title, 17, "#FFFFFF", true));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(8);
        bar.setLayoutParams(params);
        return bar;
    }

    private void addDisclosure(String closed, String open, LinearLayout details) {
        LinearLayout card = sectionCard();
        card.setPadding(dp(12), 0, dp(12), 0);
        TextView link = ui.text(closed + "  ›", 13, ui.accentInk(), true);
        link.setMinHeight(dp(48));
        link.setGravity(Gravity.CENTER_VERTICAL);
        ui.ripple(link);
        link.setOnClickListener(v -> {
            boolean expand = details.getVisibility() != View.VISIBLE;
            details.setVisibility(expand ? View.VISIBLE : View.GONE);
            link.setText(expand ? open + "  ⌃" : closed + "  ›");
        });
        details.setVisibility(View.GONE);
        root.addView(card);
        card.addView(link);
        root.addView(details);
    }

    private View rowOnRed(String label, String amount) {
        return amountRow(label, amount, 0xFFFFF0F0, Color.WHITE, true);
    }

    private String feeDifference(double difference) {
        if (difference == 0) return rupiah(0);
        return (difference > 0 ? "− " : "+ ") + rupiah(Math.abs(difference));
    }

    private boolean hasNumber(String key) {
        return !Double.isNaN(data.optDouble(key, receipt.optDouble(key, Double.NaN)));
    }

    private void renderWalletDetail() {
        root.addView(appBar("Rincian Mutasi"));
        String direction = data.optString("direction", "out").toLowerCase(Locale.US);
        boolean incoming = "in".equals(direction);
        String walletType = data.optString("type", "").toLowerCase(Locale.US);
        boolean promoSubsidy = "promo_subsidy".equals(walletType);
        boolean qrisIncome = "qris_order_income".equals(walletType);
        boolean deposit = "deposit".equals(walletType);
        boolean appFeeEntry = DriverIncomeSummary.isAppFee(walletType,data.optString("reference"));
        boolean escrowRelease = "escrow_release".equals(walletType);
        String counterpart = firstNonEmpty(data.optString("counterparty_username"), "Driver tidak diketahui");
        double amount = data.optDouble("amount", 0);
        double fee = data.optDouble("admin_fee", 0);

        String walletTitle = deposit ? "Deposit QRIS Duitku" : qrisIncome ? "Pembayaran QRIS"
                : promoSubsidy ? "Subsidi Voucher Transiva" : appFeeEntry ? "Potongan aplikasi"
                : escrowRelease ? "Pembayaran customer" : DriverWalletPresentation.title(walletType);
        if ("transfer_in".equals(walletType)) walletTitle = "Transfer masuk";
        if ("transfer_out".equals(walletType)) walletTitle = "Transfer keluar";
        addMutationHero(walletTitle, amount, incoming);

        LinearLayout metadata = sectionCard();
        TextView reference = text(firstNonEmpty(data.optString("reference"), "—"), 13, "#0B3A78", true);
        reference.setTextIsSelectable(true);
        metadata.addView(reference);
        metadata.addView(text(DriverPremiumUi.dateTime(firstNonEmpty(data.optString("created_at"), "—")), 12, "#64748B", false));
        root.addView(metadata);

        LinearLayout party = sectionCard();
        if ("transfer_in".equals(walletType) || "transfer_out".equals(walletType)) {
            party.addView(row(incoming ? "Diterima dari" : "Dikirim ke", counterpart, "#0B3A78", true));
        }
        if (fee > 0) party.addView(row("Biaya Admin", "- " + rupiah(fee), "#DC2626", false));
        String note = firstNonEmpty(data.optString("note"));
        if (note.length() > 0) party.addView(row("Catatan", note, "#334155", false));
        if (party.getChildCount() > 0) root.addView(party);

        LinearLayout bal = sectionCard();
        bal.setBackground(roundStroke("#F8FBFF", "#B9DBFF", dp(15), 1));
        bal.addView(row("Saldo Sebelum", rupiah(data.optDouble("balance_before", 0)), "#0F172A", false));
        bal.addView(row("Saldo Setelah", rupiah(data.optDouble("balance_after", 0)), "#0B7CFF", true));
        root.addView(bal);
        addGroupedLedger();
    }

    private void addMutationHero(String title, double amount, boolean incoming) {
        LinearLayout hero = sectionCard();
        if (amount == 0) hero.setBackground(ui.hero());
        else if (incoming) hero.setBackground(roundGradient("#086443", "#074936", dp(16)));
        else hero.setBackground(roundGradient("#AB251C", "#842019", dp(16)));
        hero.addView(text(title, 13, "#FFFFFF", true));
        String displayed = amount == 0 ? rupiah(0) : (incoming ? "+ " : "− ") + rupiah(Math.abs(amount));
        TextView value = text(displayed, 27, "#FFFFFF", true);
        value.setPadding(0, dp(4), 0, 0);
        hero.addView(value);
        root.addView(hero);
    }

    private double num(String key) {
        return data.optDouble(key, receipt.optDouble(key, 0));
    }

    private LinearLayout sectionCard() {
        LinearLayout c = card();
        c.setPadding(dp(12), dp(10), dp(12), dp(10));
        return c;
    }

    private LinearLayout row(String label, String value, String valueColor, boolean total) {
        int ink = ink(valueColor);
        if (!value.startsWith("Rp") && !value.startsWith("− Rp") && !value.startsWith("- Rp")
                && !value.startsWith("+ Rp") && value.length() > 27) {
            LinearLayout block = new LinearLayout(this);
            block.setOrientation(LinearLayout.VERTICAL);
            block.setPadding(0, dp(4), 0, dp(4));
            block.addView(text(label, 12, "#64748B", total));
            TextView detail = ui.text(value, 13, ink, true);
            detail.setTextIsSelectable(true);
            block.addView(detail);
            return block;
        }
        return amountRow(label, value, DriverThemeTokens.textSecondary(this), ink, total);
    }

    private LinearLayout amountRow(String label, String value, int labelInk, int valueInk, boolean total) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(4), 0, dp(4));
        row.addView(ui.text(label, 12, labelInk, total), new LinearLayout.LayoutParams(0, -2, 1));
        TextView amount = ui.text(value, total ? 16 : 13, valueInk, true);
        amount.setGravity(Gravity.END);
        amount.setMaxWidth(dp(180));
        amount.setTextIsSelectable(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.setMarginStart(dp(8));
        row.addView(amount, params);
        return row;
    }

    private void addGroupedLedger() {
        LinearLayout box = sectionCard();
        if (appendLedger(box)) addDisclosure("Lihat rincian mutasi", "Tutup rincian mutasi", box);
    }

    private boolean appendLedger(LinearLayout box) {
        org.json.JSONArray ledger = data.optJSONArray("grouped_wallet_entries");
        if (ledger == null || ledger.length() == 0) return false;
        if (box.getChildCount() > 0) box.addView(divider());
        box.addView(text("Mutasi saldo dalam order ini", 14, "#0B3A78", true));
        for (int i = 0; i < ledger.length(); i++) {
            JSONObject entry = ledger.optJSONObject(i);
            if (entry == null) continue;
            boolean incoming = "in".equalsIgnoreCase(entry.optString("direction"));
            String title = DriverWalletPresentation.title(entry.optString("type"));
            if (i > 0) box.addView(divider());
            box.addView(row(title, (incoming ? "+ " : "− ") + rupiah(entry.optDouble("amount")),
                    incoming ? "#16A34A" : "#DC2626", true));
            box.addView(row("Saldo setelah mutasi", rupiah(entry.optDouble("balance_after")), "#0B3A78", false));
            box.addView(row("Referensi", entry.optString("reference", "—"), "#64748B", false));
        }
        return true;
    }

    private void renderGroupedWallet(){
        root.addView(appBar("Rincian Mutasi"));
        addMutationHero("Perubahan saldo order", data.optDouble("amount", 0),
                "in".equalsIgnoreCase(data.optString("direction")));
        LinearLayout box=sectionCard();
        box.addView(row("Nomor order lengkap",data.optString("order_reference"),"#0B3A78",false));
        String mode=DriverWalletPresentation.payment(data.optString("payment_channel"));
        if(!mode.isEmpty())box.addView(row("Pembayaran",mode,"#0B3A78",true));
        box.addView(row("Waktu",data.optString("created_at"),"#64748B",false));
        box.addView(row("Dana masuk saldo","+ "+rupiah(data.optDouble("wallet_credit")),"#16A34A",false));
        box.addView(row("Fee aplikasi","− "+rupiah(data.optDouble("wallet_fee")),"#DC2626",false));
        box.addView(row("Saldo setelah transaksi",rupiah(data.optDouble("balance_after")),"#0B7CFF",true));
        box.addView(text("Perubahan saldo hanya mencakup dana yang melewati Transiva Pay. Pembayaran tunai diterima langsung dari customer.",12,"#64748B",false));
        root.addView(box);addGroupedLedger();
    }

    private View divider() {
        return ui.line();
    }

    private LinearLayout card() {
        LinearLayout card = ui.card();
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(8);
        card.setLayoutParams(params);
        return card;
    }
    private TextView centerText(String s, int sp, String color, boolean bold) { TextView t = text(s, sp, color, bold); t.setGravity(Gravity.CENTER); return t; }
    private int ink(String color) {
        if ("#16A34A".equals(color) || "#047857".equals(color) || "#059669".equals(color)) return ui.positiveInk();
        if ("#DC2626".equals(color) || "#B91C1C".equals(color)) return ui.negativeInk();
        return DriverThemeTokens.textColor(this, color);
    }

    private TextView text(String value, int size, String color, boolean bold) {
        return ui.text(value, size, ink(color), bold);
    }
    private Button outlineButton(String s) { Button b = new Button(this); b.setText(s); b.setAllCaps(false); b.setTextColor(DriverThemeTokens.color(this, "#0B7CFF")); b.setTextSize(14); b.setTypeface(Typeface.DEFAULT_BOLD); b.setBackground(roundStroke("#FFFFFF", "#9DCAFF", dp(17), 1)); return b; }
    private GradientDrawable roundStroke(String c, String s, int r, int w) { GradientDrawable g = new GradientDrawable(); boolean dark = DriverThemeTokens.isDark(this);
        if (dark && ("#ECFDF5".equals(c) || "#FFF7F7".equals(c) || "#F8FBFF".equals(c))) {
            c = "#F2F7FF";
            s = "#D9E2EE";
        }
        g.setColor(DriverThemeTokens.color(this, c)); g.setCornerRadius(r); if (w > 0) g.setStroke(dp(w), DriverThemeTokens.color(this, s)); return g; }
    private GradientDrawable roundGradient(String a, String b, int r) { GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{DriverThemeTokens.color(this, a), DriverThemeTokens.color(this, b)}); g.setCornerRadius(r); return g; }
    private String rupiah(double v) { return "Rp " + NumberFormat.getNumberInstance(new Locale("id", "ID")).format((long) v); }
    private String firstNonEmpty(String... vals) { if (vals == null) return ""; for (String v: vals) if (v != null && v.trim().length() > 0 && !"null".equalsIgnoreCase(v.trim())) return v.trim(); return ""; }
    private int dp(int v) { return (int)(v * getResources().getDisplayMetrics().density + 0.5f); }
}
