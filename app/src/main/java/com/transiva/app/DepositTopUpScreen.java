package com.transiva.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.UUID;

abstract class DepositTopUpScreen extends Activity {
    private static final int MIN_AMOUNT = 10000;
    private static final int MIN_VA = 50000;
    private static final int MAX_AMOUNT = 5000000;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable ticker = this::tick;
    private SharedPreferences requests;
    private String requestSlot;
    private JSONObject pending;
    private JSONObject invoice;
    private boolean busy;
    private boolean resumed;
    private boolean available;
    private long cooldownUntil;
    private long expiryDeadline;
    private boolean providerPending;
    private DepositPresentation presentation;
    private String method = "";
    private ScrollView scroll;
    private LinearLayout root, form, invoiceCard;
    private TextView balance, notice, invoiceText, methodTitle, channels;
    private EditText amount;
    private Button qris, va, manual, quote, refresh, history, retry, copy, pay, archive, status;
    private ProgressBar progress;

    protected abstract boolean darkMode();
    protected abstract void applyAppearance();
    protected abstract String balanceLabel();
    protected abstract Class<? extends Activity> manualActivity();
    protected abstract void checkout(Uri uri, String method);
    protected abstract void startRequest(String action, JSONObject body, String key,
                                         Result result, Runnable failed);

    protected interface Result { void accept(JSONObject data); }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        SessionManager session = new SessionManager(this);
        String identity = session.getUserId();
        requestSlot = TextUtils.isEmpty(identity) ? session.getUsername() : identity;
        requests = getSharedPreferences("transpay_deposit_requests", MODE_PRIVATE);
        pending = readPending();
        if (state != null) method = state.getString("method", "");
        build(state == null ? "" : state.getString("amount", ""));
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("method", method);
        state.putString("amount", amount.getText().toString());
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        applyAppearance();
        load(true, "");
        tick();
    }

    @Override protected void onPause() {
        resumed = false;
        main.removeCallbacks(ticker);
        super.onPause();
    }

    private void build(String savedAmount) {
        presentation = new DepositPresentation(this, darkMode());
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(darkMode() ? 0xff091625 : 0xfff3f8fe);
        root = column();
        root.setPadding(dp(12), dp(8), dp(12), dp(18));
        root.setFocusableInTouchMode(true);
        scroll.addView(root);
        setContentView(scroll);

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));
        Button back = makeButton("‹", false, this::finish);
        back.setContentDescription("Kembali");
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(48), -2));
        TextView title = label(toolbar, "Isi Saldo", 18, true);
        title.setPadding(dp(10), 0, 0, 0);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        history = makeButton("Riwayat", false, this::chooseHistory);
        toolbar.addView(history, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout wallet = card();
        wallet.setBackground(presentation.balance());
        TextView walletTitle = label(wallet, balanceLabel(), 12, true);
        walletTitle.setTextColor(0xffdbeaff);
        balance = label(wallet, "Memuat saldo…", 24, true);
        balance.setTextColor(0xffffffff);

        invoiceCard = card();
        invoiceText = label(invoiceCard, "", 16, true);
        copy = button(invoiceCard, "Salin nomor VA", false, this::copyNumber);
        pay = button(invoiceCard, "Lanjutkan pembayaran", true, this::openInvoice);
        status = button(invoiceCard, "Cek status tagihan", false, this::checkInvoice);
        archive = button(invoiceCard, "Arsipkan tagihan", false, this::confirmArchive);

        LinearLayout methods = card();
        label(methods, "Metode deposit", 15, true);
        qris = presentation.addMethod(methods, DepositPresentation.Method.QRIS, () -> select("qris", true));
        va = presentation.addMethod(methods, DepositPresentation.Method.VA, () -> select("va", true));
        manual = presentation.addMethod(methods, DepositPresentation.Method.MANUAL,
                () -> startActivity(new Intent(this, manualActivity())));

        form = card();
        methodTitle = label(form, "", 15, true);
        amount = new EditText(this);
        amount.setSingleLine();
        amount.setInputType(InputType.TYPE_CLASS_NUMBER);
        amount.setText(savedAmount);
        amount.setContentDescription("Nominal deposit dalam rupiah");
        presentation.amountField(amount);
        form.addView(amount, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout presets = new LinearLayout(this);
        form.addView(presets);
        for (int value : new int[]{50000, 100000, 200000}) {
            Button option = makeButton(money(value), false, () -> amount.setText(String.valueOf(value)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.topMargin = dp(8);
            if (presets.getChildCount() != 0) lp.setMarginStart(dp(4));
            presets.addView(option, lp);
        }
        channels = label(form, "", 13, false);
        channels.setVisibility(View.GONE);
        channels.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        quote = button(form, "Periksa ketersediaan", true, this::getQuote);

        LinearLayout activity = card();
        notice = label(activity, "", 13, false);
        notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        activity.addView(progress, new LinearLayout.LayoutParams(-1, dp(8)));
        retry = button(activity, "Lanjutkan permintaan sebelumnya", true, this::retryPending);
        refresh = button(activity, "Muat ulang deposit", false, () -> load(true, ""));
        
        amount.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                channels.setVisibility(View.GONE);
            }
            @Override public void afterTextChanged(android.text.Editable text) {}
        });
        select(method, false);
        render();
    }

    private void select(String choice, boolean reveal) {
        method = choice;
        form.setVisibility(choice.isEmpty() ? View.GONE : View.VISIBLE);
        methodTitle.setText("va".equals(choice) ? "Nominal Virtual Account" : "Nominal QRIS");
        amount.setHint("Min. " + money(minimum(choice)));
        amount.setError(null);
        if (reveal) scroll.post(() -> scroll.smoothScrollTo(0, form.getTop()));
    }

    private void load(boolean verifyLive, String retainedNotice) {
        run("Memuat deposit…", "active", null, null, data -> {
            if (!data.optBoolean("success")) {
                feedback(message(data, "Deposit belum dapat dimuat."), false);
                return;
            }
            setBalance(data);
            available = data.optBoolean("available");
            cooldownUntil = SystemClock.elapsedRealtime() + 1000L * Math.max(0, data.optInt("cooldown_seconds"));
            JSONObject active = data.optJSONObject("active");
            showInvoice(active == null ? data.optJSONObject("latest") : active, false);
            feedback(available ? retainedNotice : message(data, "Deposit otomatis belum tersedia."), false);
            if (pending != null) recoverPending(false);
            else if (verifyLive && active != null) checkInvoice();
        });
    }

    private void getQuote() {
        if (!available) return;
        final int value = parseAmount();
        final String selected = method;
        if (value < minimum(selected) || value > MAX_AMOUNT) {
            amount.requestFocus();
            amount.setError("Masukkan " + money(minimum(selected)) + " sampai " + money(MAX_AMOUNT) + ".");
            return;
        }
        run("Memeriksa metode untuk " + money(value) + "…", "methods", body("amount", value), null, data -> {
            if (!data.optBoolean("success")) {
                feedback(message(data, "Metode pembayaran belum dapat diperiksa."), true);
                return;
            }
            JSONObject methods = data.optJSONObject("methods");
            if (methods != null && parseAmount() == value) {
                String vaStatus = value < MIN_VA ? "minimal " + money(MIN_VA) : availability(methods.optJSONArray("va"));
                channels.setText(money(value) + "  ·  QRIS " + availability(methods.optJSONArray("qris"))
                        + "\nVirtual Account " + vaStatus);
                channels.setVisibility(View.VISIBLE);
            }
            JSONArray options = methods == null ? null : methods.optJSONArray(selected);
            if (options == null || options.length() == 0) {
                feedback(("va".equals(selected) ? "Virtual Account" : "QRIS")
                        + " belum tersedia untuk " + money(value) + ". Pilih metode atau nominal lain.", true);
                return;
            }
            if ("qris".equals(selected)) {
                confirmChoice(selected, data.optInt("balance_credit", value), options.optJSONObject(0));
            } else {
                String[] banks = new String[options.length()];
                for (int i = 0; i < banks.length; i++) {
                    JSONObject bank = options.optJSONObject(i);
                    banks[i] = bank.optString("label") + "  ·  " + feeText(bank);
                }
                new AlertDialog.Builder(this).setTitle("Pilih bank Virtual Account")
                        .setItems(banks, (d, i) -> confirmChoice(selected,
                                data.optInt("balance_credit", value), options.optJSONObject(i)))
                        .setNegativeButton("Kembali", null).show();
            }
        });
    }

    private void confirmChoice(String chosen, int value, JSONObject option) {
        if (option == null) return;
        new AlertDialog.Builder(this).setTitle(option.optString("label"))
                .setMessage("Saldo yang masuk " + money(value) + "\n" + feeText(option)
                        + "\nRincian total pembayaran mengikuti halaman pembayaran.")
                .setNegativeButton("Kembali", null)
                .setPositiveButton("Buat tagihan", (d, w) -> {
                    if (busy || pending != null || isLive()) return;
                    JSONObject payload = body("method", chosen, "amount", value, "channel", option.optString("channel"),
                            "quoted_fee", option.opt("fee") == null ? JSONObject.NULL : option.opt("fee"),
                            "request_key", UUID.randomUUID().toString());
                    if (requestSlot.isEmpty() || !requests.edit().putString(requestSlot, payload.toString()).commit()) {
                        feedback("Permintaan belum tersimpan. Masuk kembali dan coba lagi.", true);
                        return;
                    }
                    pending = payload;
                    submitPending();
                }).show();
    }

    private void submitPending() {
        if (pending == null) return;
        final String key = pending.optString("request_key");
        run("Menyiapkan tagihan…", "create", pending, key, data -> {
            if (data.optBoolean("success") && !data.optString("order_id").isEmpty()) {
                clearPending();
                showInvoice(data, true);
                feedback("", false);
                if ("qris".equals(data.optString("method")) && pay.getVisibility() == View.VISIBLE) openInvoice();
            } else {
                boolean review = "CREATE_REVIEW_REQUIRED".equals(data.optString("code"));
                feedback(message(data, "Respons pembayaran belum lengkap. Periksa tagihan dulu."), true);
                recoverPending(review);
            }
        });
    }

    private void recoverPending(boolean clearIfMissing) {
        if (pending == null) return;
        run(null, "recover", body("request_key", pending.optString("request_key")), null, data -> {
            if (!data.optBoolean("success")) {
                feedback(message(data, "Permintaan belum bisa diperiksa."), false);
                return;
            }
            JSONObject item = data.optJSONObject("deposit");
            if (item != null) {
                clearPending();
                showInvoice(item, false);
            } else if (clearIfMissing) {
                clearPending();
                load(false, notice.getText().toString());
            } else {
                feedback("Permintaan sebelumnya belum punya tagihan. Ketuk Lanjutkan untuk mengirim ulang permintaan yang sama.", false);
            }
        });
    }

    private void retryPending() {
        if (pending == null) return;
        run("Memeriksa permintaan sebelumnya…", "recover", body("request_key", pending.optString("request_key")), null, data -> {
            if (!data.optBoolean("success")) {
                feedback(message(data, "Permintaan sebelumnya belum dapat diperiksa."), false);
                return;
            }
            JSONObject item = data.optJSONObject("deposit");
            if (item == null) submitPending();
            else {
                clearPending();
                showInvoice(item, true);
            }
        });
    }

    private void showInvoice(JSONObject item, boolean reveal) {
        invoice = item;
        providerPending = false;
        long expiry = item == null ? 0 : item.optLong("expires_unix");
        long serverNow = item == null ? 0 : item.optLong("server_unix", System.currentTimeMillis() / 1000L);
        expiryDeadline = expiry == 0 ? 0 : SystemClock.elapsedRealtime() + Math.max(0, expiry - serverNow) * 1000L;
        tick();
        if (reveal) scroll.post(() -> scroll.smoothScrollTo(0, invoiceCard.getTop()));
    }

    private void checkInvoice() {
        if (invoice == null) return;
        String id = invoice.optString("order_id");
        run("Memeriksa tagihan…", "status", body("order_id", id), null, data -> {
            JSONObject item = data.optJSONObject("deposit");
            if (!data.optBoolean("success") || item == null) {
                feedback(message(data, "Status tagihan belum dapat diperiksa."), false);
                return;
            }
            setBalance(data);
            showInvoice(item, false);
            providerPending = data.optBoolean("provider_check_pending");
            feedback("", false);
        });
    }

    private void confirmArchive() {
        if (canClearExpired()) {
            new AlertDialog.Builder(this).setTitle("Bersihkan tagihan kedaluwarsa?")
                    .setMessage("Tagihan kedaluwarsa disembunyikan dari layar deposit. Rinciannya tetap tersedia di Riwayat.")
                    .setNegativeButton("Kembali", null)
                    .setPositiveButton("Bersihkan", (dialog, which) -> run("Membersihkan tagihan…", "clear_expired",
                            new JSONObject(), null, data -> {
                                if (data.optBoolean("success")) load(false, "Tagihan kedaluwarsa dibersihkan.");
                                else feedback(message(data, "Tagihan belum dapat dibersihkan."), false);
                            })).show();
            return;
        }
        if (!isLive()) return;
        String id = invoice.optString("order_id");
        new AlertDialog.Builder(this).setTitle("Arsipkan tagihan?")
                .setMessage("Gunakan untuk tagihan yang belum dibayar. Jika sudah transfer, cek status atau hubungi bantuan Transiva.")
                .setNegativeButton("Kembali", null)
                .setPositiveButton("Arsipkan", (d,w) -> run("Mengarsipkan tagihan…", "cancel", body("order_id", id), null, data -> {
                    if (data.optBoolean("success")) load(false, "Tagihan diarsipkan.");
                    else feedback(message(data, "Tagihan belum dapat diarsipkan."), false);
                })).show();
    }

    private void openInvoice() {
        if (!isLive() || !"PENDING".equals(invoice.optString("status"))) return;
        Uri uri = Uri.parse(invoice.optString("redirect_url"));
        if (!trustedCheckout(uri)) {
            feedback("Halaman pembayaran belum tersedia. Ketuk Cek status tagihan.", false);
            return;
        }
        try { checkout(uri, invoice.optString("method")); }
        catch (ActivityNotFoundException error) { feedback("Browser pembayaran belum tersedia di perangkat ini.", false); }
    }

    static boolean trustedCheckout(Uri uri) {
        if (!"https".equals(uri.getScheme()) || uri.getUserInfo() != null || uri.getPort() != -1) return false;
        String host = uri.getHost();
        return "passport.duitku.com".equals(host) || "app.duitku.com".equals(host) || "api.duitku.com".equals(host)
                || "sandbox.duitku.com".equals(host) || "app-sandbox.duitku.com".equals(host) || "api-sandbox.duitku.com".equals(host);
    }

    private void copyNumber() {
        if (!isLive() || !"PENDING".equals(invoice.optString("status"))) return;
        String number = invoice.optString("va_number");
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        if (clipboard != null && !number.isEmpty()) {
            clipboard.setPrimaryClip(ClipData.newPlainText("Virtual Account", number));
            feedback("Nomor VA disalin.", false);
        }
    }

    private void chooseHistory() {
        String[] methods = {"QRIS", "Virtual Account", "Manual"};
        String[] keys = {"qris", "va", "manual"};
        new AlertDialog.Builder(this).setTitle("Riwayat deposit")
                .setItems(methods, (dialog, index) -> historyPage(keys[index], methods[index], ""))
                .setNegativeButton("Tutup", null).show();
    }

    private void historyPage(String method, String title, String before) {
        run("Memuat riwayat deposit…", "history?method=" + method + "&before=" + Uri.encode(before), null, null, data -> {
            if (!data.optBoolean("success")) {
                feedback(message(data, "Riwayat belum dapat dimuat."), false);
                return;
            }
            JSONArray items = data.optJSONArray("deposits");
            StringBuilder entries = new StringBuilder();
            for (int i = 0; items != null && i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) continue;
                if (entries.length() > 0) entries.append("\n\n");
                entries.append("Referensi ").append(item.optString("deposit_id")).append("  ·  ")
                        .append(money(item.optInt("amount"))).append("\n").append("manual".equals(method) && "PENDING".equals(item.optString("status")) ? "Menunggu verifikasi admin" : stateLabel(item.optString("status")));
                if (!item.isNull("created_at") && !item.optString("created_at").isEmpty()) entries.append("  ·  ").append(item.optString("created_at"));
                if (!item.optString("reason").isEmpty()) entries.append("\n").append(item.optString("reason"));
            }
            feedback("", false);
            AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle("Riwayat " + title)
                    .setMessage(entries.length() == 0 ? "Belum ada transaksi." : entries.toString())
                    .setNegativeButton("Tutup", null);
            if (entries.length() > 0 && !"manual".equals(method)) {
                dialog.setNeutralButton("Cek tagihan", (d, which) -> chooseHistoricalInvoice(items));
            } else if (entries.length() > 0) {
                dialog.setNeutralButton("Salin rincian", (d, which) -> {
                    ClipboardManager clipboard = getSystemService(ClipboardManager.class);
                    if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText("Riwayat deposit", entries));
                });
            }
            String next = data.isNull("next_before") ? "" : data.optString("next_before");
            if (!next.isEmpty()) dialog.setPositiveButton("Lebih lama", (d, which) -> historyPage(method, title, next));
            dialog.show();
        });
    }

    private void chooseHistoricalInvoice(JSONArray items) {
        java.util.ArrayList<String> ids = new java.util.ArrayList<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) continue;
            String id = item.optString("deposit_id");
            if (id.matches("(CTD|DTD)-[a-f0-9]{24}")) ids.add(id);
        }
        if (ids.isEmpty()) return;
        new AlertDialog.Builder(this).setTitle("Pilih referensi tagihan")
                .setItems(ids.toArray(new String[0]), (dialog, position) -> checkHistoricalInvoice(ids.get(position)))
                .setNegativeButton("Kembali", null).show();
    }

    private void checkHistoricalInvoice(String id) {
        run("Memeriksa tagihan…", "status", body("order_id", id), null, data -> {
            JSONObject result = data.optJSONObject("deposit");
            if (!data.optBoolean("success") || result == null) {
                feedback(message(data, "Status belum dapat diperiksa."), false);
                return;
            }
            setBalance(data);
            feedback("", false);
            new AlertDialog.Builder(this).setTitle("Status tagihan").setMessage(id + "\n" +
                    (data.optBoolean("provider_check_pending") ? "Sedang diverifikasi penyedia" :
                            stateLabel(result.optString("status"))) + "\n" + money(result.optInt("amount")))
                    .setPositiveButton("Tutup", null).show();
        });
    }

    private void run(String note, String action, JSONObject payload, String key, Result result) {
        if (busy) return;
        busy = true;
        if (note != null) feedback(note, false);
        render();
        startRequest(action, payload, key, data -> {
            busy = false;
            if (resumed) result.accept(data);
            render();
        }, () -> {
            busy = false;
            feedback("Koneksi bermasalah. Muat ulang deposit untuk memeriksa permintaan sebelumnya.", true);
            render();
        });
    }

    private void render() {
        boolean live = isLive();
        boolean ready = !busy && available && !live && pending == null && secondsLeft(cooldownUntil) == 0;
        quote.setEnabled(ready);
        amount.setEnabled(!busy && pending == null);
        qris.setSelected("qris".equals(method));
        va.setSelected("va".equals(method));
        qris.setEnabled(!busy);
        va.setEnabled(!busy);
        manual.setEnabled(!busy);
        refresh.setEnabled(!busy);
        history.setEnabled(!busy);
        retry.setVisibility(pending == null ? View.GONE : View.VISIBLE);
        retry.setEnabled(!busy);
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        invoiceCard.setVisibility(invoice == null ? View.GONE : View.VISIBLE);
        if (invoice != null) {
            String state = live ? invoice.optString("status") : expired() ? "EXPIRED" : invoice.optString("status");
            String bank = "va".equals(invoice.optString("method")) ? invoice.optString("bank", "Virtual Account") : "QRIS";
            String number = invoice.optString("va_number");
            boolean payable = live && "PENDING".equals(state);
            long remaining = secondsLeft(expiryDeadline);
            String detail = (providerPending ? "Sedang diverifikasi penyedia" : stateLabel(state)) + "\n" + bank + "  ·  " + money(invoice.optInt("amount"))
                    + "\n" + invoice.optString("order_id");
            if (live && expiryDeadline != 0) detail += "\nBerlaku " + clock(remaining);
            if (payable && !number.isEmpty()) detail += "\nNomor VA " + number;
            invoiceText.setText(detail);
            copy.setVisibility(payable && !number.isEmpty() ? View.VISIBLE : View.GONE);
            pay.setVisibility(payable && !invoice.optString("redirect_url").isEmpty() ? View.VISIBLE : View.GONE);
            boolean clearExpired = canClearExpired();
            archive.setText(clearExpired ? "Bersihkan tagihan kedaluwarsa" : "Arsipkan tagihan");
            archive.setVisibility(live || clearExpired ? View.VISIBLE : View.GONE);
            copy.setEnabled(!busy);
            pay.setEnabled(!busy);
            archive.setEnabled(!busy);
            status.setEnabled(!busy);
        }
        long cooldown = secondsLeft(cooldownUntil);
        if (!available) quote.setText("Deposit otomatis belum tersedia");
        else if (live) quote.setText("Selesaikan atau arsipkan tagihan aktif");
        else if (pending != null) quote.setText("Periksa permintaan sebelumnya");
        else if (cooldown > 0) quote.setText("Coba kembali dalam " + clock(cooldown));
        else quote.setText("Periksa ketersediaan");
    }

    private void tick() {
        main.removeCallbacks(ticker);
        if (!resumed) return;
        render();
        if (isLive() || secondsLeft(cooldownUntil) > 0) main.postDelayed(ticker, 1000);
    }

    private boolean isLive() {
        if (invoice == null || expired()) return false;
        String state = invoice.optString("status");
        return "CREATING".equals(state) || "PENDING".equals(state);
    }

    private boolean canClearExpired() {
        return invoice != null && (expired() || "EXPIRED".equals(invoice.optString("status")));
    }

    private boolean expired() {
        if (invoice == null || expiryDeadline == 0 || secondsLeft(expiryDeadline) > 0) return false;
        String state = invoice.optString("status");
        return "CREATING".equals(state) || "PENDING".equals(state);
    }

    private static String stateLabel(String state) {
        switch (state) {
            case "CREATING": return "Sedang disiapkan";
            case "PENDING": return "Menunggu pembayaran";
            case "PAID": return "Saldo masuk";
            case "EXPIRED": return "Kedaluwarsa";
            case "CANCELLED": return "Diarsipkan";
            case "REJECTED": return "Ditolak";
            case "FAILED": return "Gagal dibuat";
            default: return "Status belum tersedia";
        }
    }

    private void setBalance(JSONObject data) {
        if (data.has("balance")) balance.setText(money(data.optInt("balance")));
    }

    private void feedback(String text, boolean reveal) {
        notice.setText(text);
        notice.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        if (reveal) scroll.post(() -> notice.requestRectangleOnScreen(
                new android.graphics.Rect(0, 0, notice.getWidth(), notice.getHeight())));
    }

    private JSONObject readPending() {
        if (requestSlot.isEmpty()) return null;
        try { return new JSONObject(requests.getString(requestSlot, "")); }
        catch (JSONException invalid) { return null; }
    }

    private void clearPending() {
        requests.edit().remove(requestSlot).apply();
        pending = null;
    }

    private int parseAmount() {
        try { return Integer.parseInt(amount.getText().toString()); }
        catch (NumberFormatException invalid) { return 0; }
    }

    private int minimum(String value) { return "va".equals(value) ? MIN_VA : MIN_AMOUNT; }
    private long secondsLeft(long until) { return Math.max(0, (until - SystemClock.elapsedRealtime() + 999) / 1000); }
    private String clock(long seconds) { return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60); }
    private String availability(JSONArray options) {
        return options == null || options.length() == 0 ? "belum tersedia" : "tersedia";
    }

    private String feeText(JSONObject option) {
        return option.isNull("fee") ? "Biaya akan ditampilkan saat pembayaran" : "Biaya kanal " + money(option.optInt("fee"));
    }
    private String message(JSONObject data, String fallback) { return data.optString("message", fallback); }
    private String money(int value) {
        return "Rp" + NumberFormat.getIntegerInstance(new Locale("id", "ID")).format(value);
    }

    private static JSONObject body(Object... pairs) {
        JSONObject result = new JSONObject();
        try {
            for (int i = 0; i < pairs.length; i += 2) result.put((String)pairs[i], pairs[i+1]);
        } catch (JSONException invalid) { throw new IllegalArgumentException(invalid); }
        return result;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout card() {
        LinearLayout layout = column();
        layout.setPadding(dp(12), dp(9), dp(12), dp(9));
        layout.setBackground(shape(darkMode() ? 0xff14243a : 0xffffffff));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        root.addView(layout, lp);
        return layout;
    }

    private TextView label(LinearLayout parent, String text, int size, boolean bold) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(size);
        label.setPadding(0, dp(3), 0, dp(3));
        label.setTextColor(darkMode() ? 0xffeaf4ff : 0xff142c4c);
        if (bold) label.setTypeface(Typeface.DEFAULT_BOLD);
        parent.addView(label);
        return label;
    }

    private Button button(LinearLayout parent, String text, boolean prominent, Runnable click) {
        Button button = makeButton(text, prominent, click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        parent.addView(button, lp);
        return button;
    }

    private Button makeButton(String text, boolean prominent, Runnable click) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(text);
        button.setTextColor(prominent || darkMode() ? 0xfff3f8ff : 0xff17477e);
        button.setBackground(shape(prominent ? 0xff145abc : darkMode() ? 0xff243c5a : 0xffeaf3ff));
        button.setMinimumHeight(dp(48));
        button.setMinHeight(dp(48));
        button.setMinimumWidth(0);
        button.setMinWidth(0);
        button.setTextSize(13);
        button.setPadding(dp(9), dp(4), dp(9), dp(4));
        button.setOnClickListener(v -> click.run());
        return button;
    }

    private GradientDrawable shape(int fill) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(14));
        return shape;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
