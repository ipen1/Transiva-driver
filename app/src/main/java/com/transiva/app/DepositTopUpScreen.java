package com.transiva.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.Window;
import android.widget.ImageView;
import android.widget.Toast;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.common.BitMatrix;
import java.io.OutputStream;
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
    private static final long POLL_INTERVAL = 10000L;
    private static final int SAVE_QR = 913;
    private long nextPoll;
    private boolean formatting, autoPolling;
    private String renderedQr = "", downloadQr = "", dismissedId = "";
    private Bitmap qrBitmap;
    private ImageView qrImage;
    private Button download, methodPicker, newTopup;
    private LinearLayout wallet;
    private TextView invoiceState;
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
    private Button quote, refresh, history, retry, copy, pay, archive, status;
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
        if (state != null) {
            method = state.getString("method", "");
            downloadQr = state.getString("download_qr", "");
            dismissedId = state.getString("dismissed_id", "");
        }
        build(state == null ? "" : state.getString("amount", ""));
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("method", method);
        state.putString("download_qr", downloadQr);
        state.putString("dismissed_id", dismissedId);
        state.putString("amount", amount.getText().toString());
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        applyAppearance();
        nextPoll = SystemClock.elapsedRealtime() + POLL_INTERVAL;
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
        TextView title = label(toolbar, "Top Up Saldo", 19, true);
        title.setPadding(dp(10), 0, 0, 0);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        history = makeButton("Riwayat", false, this::chooseHistory);
        toolbar.addView(history, new LinearLayout.LayoutParams(-2, -2));
        wallet = card();
        wallet.setPadding(dp(18), dp(18), dp(18), dp(18));
        wallet.setBackground(presentation.balance());
        TextView walletTitle = label(wallet, balanceLabel(), 12, true);
        walletTitle.setTextColor(0xffdbeaff);
        balance = label(wallet, "Memuat saldo…", 30, true);
        balance.setTextColor(0xffffffff);

        invoiceCard = card();
        invoiceCard.setPadding(dp(16), dp(16), dp(16), dp(16));
        invoiceText = label(invoiceCard, "", 20, true);
        invoiceText.setGravity(Gravity.CENTER);
        qrImage = new ImageView(this);
        qrImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrImage.setBackgroundColor(Color.WHITE);
        qrImage.setContentDescription("Kode QRIS pembayaran");
        int qrSize = Math.min(dp(310), Math.max(dp(120), getResources().getDisplayMetrics().widthPixels - dp(72)));
        LinearLayout.LayoutParams qrParams = new LinearLayout.LayoutParams(qrSize, qrSize);
        qrParams.gravity = Gravity.CENTER_HORIZONTAL;
        qrParams.topMargin = dp(12);
        invoiceCard.addView(qrImage, qrParams);
        download = button(invoiceCard, "↓  Unduh QRIS", false, this::requestDownload);
        copy = button(invoiceCard, "Salin nomor VA", false, this::copyNumber);
        pay = button(invoiceCard, "Buka pembayaran Duitku", true, this::openInvoice);
        invoiceState = label(invoiceCard, "", 14, true);
        invoiceState.setGravity(Gravity.CENTER);
        invoiceState.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        invoiceState.setPadding(dp(10), dp(12), dp(10), dp(12));
        status = button(invoiceCard, "Periksa status", false, this::checkInvoice);
        archive = button(invoiceCard, "Batalkan Top Up", false, this::confirmArchive);
        archive.setTextColor(darkMode() ? 0xffffb5bc : 0xffaf2941);
        GradientDrawable cancelStyle = shape(darkMode() ? 0xff30212e : 0xfffff6f7);
        cancelStyle.setStroke(dp(1), darkMode() ? 0xff80505e : 0xffefced4);
        archive.setBackground(cancelStyle);
        newTopup = button(invoiceCard, "Top Up Lagi", true, () -> {
            dismissedId = invoice == null ? "" : invoice.optString("order_id");
            invoice = null;
            providerPending = false;
            render();
        });

        form = card();
        form.setPadding(dp(16), dp(14), dp(16), dp(16));
        label(form, "Metode top up", 14, true);
        methodPicker = button(form, "Pilih metode top up  ▾", false, this::chooseMethod);
        methodPicker.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        methodTitle = label(form, "Nominal top up", 14, true);
        methodTitle.setPadding(0, dp(16), 0, dp(7));
        amount = new EditText(this);
        amount.setSingleLine();
        amount.setInputType(InputType.TYPE_CLASS_NUMBER);
        amount.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789."));
        amount.setRawInputType(InputType.TYPE_CLASS_NUMBER);
        amount.setContentDescription("Nominal deposit dalam rupiah");
        presentation.amountField(amount);
        form.addView(amount, new LinearLayout.LayoutParams(-1, -2));
        channels = label(form, "", 12, false);
        channels.setVisibility(View.GONE);
        quote = button(form, "Lanjutkan Top Up", true, this::getQuote);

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
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable text) {
                if (formatting) return;
                String digits = text.toString().replaceAll("[^0-9]", "");
                if (digits.length() > 9) digits = digits.substring(0, 9);
                String formatted = digits.isEmpty() ? "" : NumberFormat.getIntegerInstance(new Locale("id", "ID")).format(Long.parseLong(digits));
                if (!formatted.equals(text.toString())) {
                    formatting = true;
                    text.replace(0, text.length(), formatted);
                    amount.setSelection(text.length());
                    formatting = false;
                }
                channels.setVisibility(View.GONE);
            }
        });
        amount.setText(savedAmount);
        select(method, false);
        render();
    }

    private Dialog sheet(String title, LinearLayout content, boolean bottom) {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = column();
        panel.setPadding(dp(18), dp(18), dp(18), dp(18));
        panel.setBackground(shape(darkMode() ? 0xff14243a : Color.WHITE));
        TextView heading = label(panel, title, 19, true);
        heading.setPadding(0, 0, 0, dp(12));
        ScrollView viewport = new ScrollView(this) {
            @Override protected void onMeasure(int width, int height) {
                int max = (int)(getResources().getDisplayMetrics().heightPixels * 0.65f);
                super.onMeasure(width, View.MeasureSpec.makeMeasureSpec(max, View.MeasureSpec.AT_MOST));
            }
        };
        viewport.setFillViewport(false);
        viewport.addView(content);
        panel.addView(viewport, new LinearLayout.LayoutParams(-1, -2));
        dialog.setContentView(panel);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(getResources().getDisplayMetrics().widthPixels - dp(24), -2);
            window.setGravity(bottom ? Gravity.BOTTOM : Gravity.CENTER);
        }
        return dialog;
    }

    private void chooseMethod() {
        LinearLayout choices = column();
        Dialog dialog = sheet("Metode top up", choices, true);
        button(choices, "QRIS", false, () -> { dialog.dismiss(); select("qris", false); });
        button(choices, "Transfer Bank · Virtual Account", false, () -> { dialog.dismiss(); select("va", false); });
        button(choices, "Deposit manual", false, () -> { dialog.dismiss(); startActivity(new Intent(this, manualActivity())); });
    }

    private void select(String choice, boolean reveal) {
        method = choice;
        methodPicker.setText("va".equals(choice) ? "Virtual Account  ▾" : "qris".equals(choice) ? "QRIS  ▾" : "Pilih metode top up  ▾");
        amount.setHint(choice.isEmpty() ? "Masukkan nominal" : "Min. " + money(minimum(choice)));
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
            JSONObject latest = data.optJSONObject("latest");
            boolean showLatest = latest != null && !dismissedId.equals(latest.optString("order_id"))
                    && (invoice != null || getIntent().getBooleanExtra("from_fcm", false));
            showInvoice(active != null ? active : showLatest ? latest : null, false);
            feedback(available ? retainedNotice : message(data, "Deposit otomatis belum tersedia."), false);
            if (pending != null) recoverPending(false);
            else if (verifyLive && active != null) checkInvoice(true);
        });
    }

    private void getQuote() {
        if (!available) return;
        if (method.isEmpty()) { chooseMethod(); return; }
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
            JSONArray options = methods == null ? null : methods.optJSONArray(selected);
            if (options == null || options.length() == 0) {
                feedback(("va".equals(selected) ? "Virtual Account" : "QRIS")
                        + " belum tersedia untuk " + money(value) + ". Pilih metode atau nominal lain.", true);
                return;
            }
            if ("qris".equals(selected)) {
                confirmChoice(selected, data.optInt("balance_credit", value), options.optJSONObject(0));
            } else {
                LinearLayout banks = column();
                Dialog dialog = sheet("Pilih bank", banks, true);
                for (int i = 0; i < options.length(); i++) {
                    JSONObject bank = options.optJSONObject(i);
                    if (bank == null) continue;
                    Button row = button(banks, bank.optString("label") + "   ›\n" + feeText(bank), false,
                            () -> { dialog.dismiss(); confirmChoice(selected, data.optInt("balance_credit", value), bank); });
                    row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                    row.setMinHeight(dp(60));
                }
            }
        });
    }

    private void confirmChoice(String chosen, int value, JSONObject option) {
        if (option == null) return;
        LinearLayout content = column();
        label(content, "Nominal", 13, false);
        label(content, money(value), 26, true);
        label(content, "Metode  ·  " + option.optString("label"), 15, true);
        label(content, feeText(option), 13, false);
        Dialog dialog = sheet("Konfirmasi Top Up", content, false);
        button(content, "Lanjutkan", true, () -> {
            dialog.dismiss();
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
        });
        button(content, "Batal", false, dialog::dismiss);
    }

    private void submitPending() {
        if (pending == null) return;
        final String key = pending.optString("request_key");
        run("Menyiapkan tagihan…", "create", pending, key, data -> {
            if (data.optBoolean("success") && !data.optString("order_id").isEmpty()) {
                clearPending();
                showInvoice(data, true);
                feedback("", false);
                if ("PAID".equals(data.optString("status"))) load(false, "");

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
        nextPoll = SystemClock.elapsedRealtime() + POLL_INTERVAL;
        long expiry = item == null ? 0 : item.optLong("expires_unix");
        long serverNow = item == null ? 0 : item.optLong("server_unix", System.currentTimeMillis() / 1000L);
        expiryDeadline = expiry == 0 ? 0 : SystemClock.elapsedRealtime() + Math.max(0, expiry - serverNow) * 1000L;
        tick();
        if (reveal) scroll.post(() -> scroll.smoothScrollTo(0, 0));
    }

    private void checkInvoice() {
        checkInvoice(false);
    }

    private void checkInvoice(boolean automatic) {
        if (invoice == null || busy) return;
        autoPolling = automatic;
        nextPoll = SystemClock.elapsedRealtime() + POLL_INTERVAL;
        String id = invoice.optString("order_id");
        run(automatic ? null : "Memeriksa tagihan…", "status", body("order_id", id, "automatic", automatic && !expired()), null, data -> {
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
        new AlertDialog.Builder(this).setTitle("Batalkan top up?")
                .setMessage("Batalkan hanya jika belum membayar. Tagihan ditutup di Transiva; pembayaran yang terlanjur berhasil tetap diverifikasi.")
                .setNegativeButton("Kembali", null)
                .setPositiveButton("Batalkan Top Up", (d,w) -> run("Membatalkan top up…", "cancel", body("order_id", id), null, data -> {
                    if (data.optBoolean("success")) load(false, "Top up dibatalkan.");
                    else { feedback(message(data, "Top up belum dapat dibatalkan."), false); checkInvoice(); }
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

    private void updateQr(String code) {
        if (!code.equals(renderedQr)) {
            renderedQr = code;
            qrBitmap = createQr(code);
            qrImage.setImageBitmap(qrBitmap);
        }
        qrImage.setVisibility(qrBitmap == null ? View.GONE : View.VISIBLE);
    }

    private Bitmap createQr(String code) {
        if (!code.matches("000201[ -~]{15,1494}")) return null;
        try {
            BitMatrix matrix = new QRCodeWriter().encode(code, BarcodeFormat.QR_CODE, 900, 900);
            int width = matrix.getWidth(), height = matrix.getHeight();
            int[] pixels = new int[width * height];
            for (int y = 0; y < height; y++)
                for (int x = 0; x < width; x++) pixels[y * width + x] = matrix.get(x, y) ? Color.BLACK : Color.WHITE;
            return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888);
        } catch (Exception error) { return null; }
    }

    private void requestDownload() {
        if (qrBitmap == null || !isLive() || !"PENDING".equals(invoice.optString("status"))) return;
        downloadQr = renderedQr;
        Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        save.setType("image/png");
        save.addCategory(Intent.CATEGORY_OPENABLE);
        save.putExtra(Intent.EXTRA_TITLE, "Transiva-QRIS-" + invoice.optString("order_id") + ".png");
        try { startActivityForResult(save, SAVE_QR); }
        catch (ActivityNotFoundException error) { downloadQr = ""; feedback("Penyimpanan file tidak tersedia.", false); }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != SAVE_QR) return;
        String code = downloadQr;
        downloadQr = "";
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri location = data.getData();
        new Thread(() -> {
            Bitmap bitmap = createQr(code);
            boolean saved = false;
            try (OutputStream stream = getContentResolver().openOutputStream(location)) {
                saved = bitmap != null && stream != null && bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream);
            } catch (Exception ignored) {}
            final boolean success = saved;
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) Toast.makeText(this, success ? "QRIS berhasil disimpan" : "QRIS gagal disimpan", Toast.LENGTH_SHORT).show();
            });
        }, "transiva-qr-save").start();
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
            autoPolling = false;
            if (resumed && !isFinishing() && !isDestroyed()) result.accept(data);
            render();
        }, () -> {
            busy = false;
            autoPolling = false;
            nextPoll = SystemClock.elapsedRealtime() + 20000L;
            feedback("Koneksi bermasalah. Muat ulang deposit untuk memeriksa permintaan sebelumnya.", true);
            render();
        });
    }

    private void render() {
        boolean live = isLive();
        boolean ready = !busy && available && !live && pending == null && secondsLeft(cooldownUntil) == 0;
        quote.setEnabled(ready);
        amount.setEnabled(!busy && pending == null);
        methodPicker.setEnabled(!busy && pending == null && !live);
        wallet.setVisibility(invoice == null || "PAID".equals(invoice.optString("status")) ? View.VISIBLE : View.GONE);
        form.setVisibility(invoice == null ? View.VISIBLE : View.GONE);
        refresh.setEnabled(!busy);
        refresh.setVisibility(invoice == null || notice.getVisibility() == View.VISIBLE ? View.VISIBLE : View.GONE);
        history.setEnabled(!busy);
        retry.setVisibility(pending == null ? View.GONE : View.VISIBLE);
        retry.setEnabled(!busy);
        progress.setVisibility(busy && !autoPolling ? View.VISIBLE : View.GONE);
        invoiceCard.setVisibility(invoice == null ? View.GONE : View.VISIBLE);
        if (invoice == null) updateQr("");
        if (invoice != null) {
            String state = live ? invoice.optString("status") : expired() ? "EXPIRED" : invoice.optString("status");
            String bank = "va".equals(invoice.optString("method")) ? invoice.optString("bank", "Virtual Account") : "QRIS";
            String number = invoice.optString("va_number");
            boolean payable = live && "PENDING".equals(state);
            long remaining = secondsLeft(expiryDeadline);
            String detail = money(invoice.optInt("amount")) + "\n" + bank;
            if (payable && !number.isEmpty()) detail += "\n" + number;
            invoiceText.setText(detail);
            String stateText = providerPending && !"PAID".equals(state) ? "Sedang diverifikasi penyedia" : stateLabel(state);
            if (live && expiryDeadline != 0) stateText += "  ·  " + clock(remaining);
            invoiceState.setText(stateText);
            invoiceState.setTextColor("PAID".equals(state) ? (darkMode() ? 0xff82e6b1 : 0xff08764a) :
                    "PENDING".equals(state) ? (darkMode() ? 0xffffd28a : 0xff9a5700) :
                    (darkMode() ? 0xffeaf4ff : 0xff17477e));
            invoiceState.setBackground(shape(darkMode() ? 0xff243c5a : "PAID".equals(state) ? 0xffe7f8ef : "PENDING".equals(state) ? 0xfffff4df : 0xffeaf3ff));
            updateQr(payable && "qris".equals(invoice.optString("method")) ? invoice.optString("qr_text") : "");
            copy.setVisibility(payable && !number.isEmpty() ? View.VISIBLE : View.GONE);
            download.setVisibility(payable && qrBitmap != null ? View.VISIBLE : View.GONE);
            download.setEnabled(!busy);
            pay.setVisibility(payable && qrBitmap == null && !invoice.optString("redirect_url").isEmpty() ? View.VISIBLE : View.GONE);
            boolean clearExpired = canClearExpired();
            archive.setText(clearExpired ? "Bersihkan tagihan kedaluwarsa" : "Batalkan Top Up");
            archive.setVisibility(live || clearExpired ? View.VISIBLE : View.GONE);
            newTopup.setVisibility(!live ? View.VISIBLE : View.GONE);
            newTopup.setEnabled(!busy && pending == null);
            copy.setEnabled(!busy);
            pay.setEnabled(!busy);
            archive.setEnabled(!busy);
            status.setEnabled(!busy);
        }
        long cooldown = secondsLeft(cooldownUntil);
        if (!available) quote.setText("Deposit otomatis belum tersedia");
        else if (live) quote.setText("Selesaikan tagihan aktif");
        else if (pending != null) quote.setText("Periksa permintaan sebelumnya");
        else if (cooldown > 0) quote.setText("Coba kembali dalam " + clock(cooldown));
        else quote.setText("Lanjutkan Top Up");
    }

    private void tick() {
        main.removeCallbacks(ticker);
        if (!resumed) return;
        render();
        boolean waiting = invoice != null && ("PENDING".equals(invoice.optString("status")) || "CREATING".equals(invoice.optString("status")));
        if (waiting && !busy && SystemClock.elapsedRealtime() >= nextPoll) checkInvoice(true);
        if (waiting || secondsLeft(cooldownUntil) > 0) main.postDelayed(ticker, 1000);
    }

    @Override protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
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
            case "CANCELLED": return "Dibatalkan";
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
        try { return Integer.parseInt(amount.getText().toString().replace(".", "")); }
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
        return "Rp " + NumberFormat.getIntegerInstance(new Locale("id", "ID")).format(value);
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
        button.setBackground(shape(prominent ? 0xff155fc8 : darkMode() ? 0xff243c5a : 0xffeaf3ff));
        button.setStateListAnimator(null);
        button.setBackgroundTintList(null);
        button.setMinimumHeight(dp(48));
        button.setMinHeight(dp(48));
        button.setMinimumWidth(0);
        button.setMinWidth(0);
        button.setTextSize(14);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setPadding(dp(9), dp(4), dp(9), dp(4));
        button.setOnClickListener(v -> click.run());
        return button;
    }

    private GradientDrawable shape(int fill) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(18));
        return shape;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
