package com.transiva.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.UUID;

public class DriverTopUpActivity extends Activity {
    private DriverUiScope uiScope;
    private static final String BASE_URL = "https://transiva.my.id/";
    private static final String DUITKU_API = BASE_URL + "server/driver_duitku_deposit.php?action=";
    private static final int MIN_DEPOSIT = 10000;
    private static final int TIMEOUT = 25000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout root, activeCard, depositCard;
    private ProgressBar progress;
    private EditText amountInput;
    private TextView balanceText, statusText, activeAmount, activeOrder, activeHint, cooldownText;
    private Button payButton, payVa, copyVa, continueButton, cancelButton;
    private String vaNumber = "", activeMethod = "qris";
    private String activeOrderId = "", activePaymentUrl = "";
    private boolean automaticAvailable;
    private int activeAmountValue = 0, cooldownSeconds = 0;
    private Runnable cooldownTicker;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        uiScope=new DriverUiScope(this);
        build();
        if (b != null) {
            activeOrderId = b.getString("active_deposit_id", "");
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("active_deposit_id", activeOrderId);
    }

    @Override protected void onResume() {
        super.onResume();
        if (activeOrderId.isEmpty()) loadState(true);
        else checkActivePayment(0);
    }

    @Override protected void onPause() {
        super.onPause();
        main.removeCallbacksAndMessages(null);
    }

    private ScrollView depositScroll;

    private void build() {
        try {
            DriverSystemBars.setStatusBarColor(this, DriverThemeTokens.background(this));
            DriverSystemBars.setNavigationBarColor(this, DriverThemeTokens.background(this));
            
        } catch (Exception ignored) {}

        FrameLayout page = new FrameLayout(this);
        page.setBackgroundColor(DriverThemeTokens.color(this, "#F7FAFF"));
        ScrollView scroll = new ScrollView(this);
        depositScroll = scroll;
        page.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(18), dp(16), dp(30));
        scroll.addView(root, new ScrollView.LayoutParams(-1, -2));
        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(52), dp(52));
        plp.gravity = Gravity.CENTER;
        page.addView(progress, plp);
        setContentView(page);
        DriverAppSettings.apply(this);

        top();
        balanceCard();
        activeTransactionCard();
        depositCard();
    }

    private void top() {
        LinearLayout r = new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(0,0,0,dp(16));
        root.addView(r, new LinearLayout.LayoutParams(-1,-2));
        TextView back = text("‹",34,"#0B3A78",true); back.setGravity(Gravity.CENTER); back.setBackground(round("#FFFFFF",18)); back.setOnClickListener(v->finish());
        r.addView(back,new LinearLayout.LayoutParams(dp(44),dp(44)));
        LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); c.setPadding(dp(12),0,0,0); r.addView(c,new LinearLayout.LayoutParams(0,-2,1));
        c.addView(text("Deposit Driver",22,"#0B3A78",true));
        c.addView(text("Tambah saldo Transpay",12,"#64748B",false));
    }

    private void balanceCard() {
        LinearLayout c = card(); c.setPadding(dp(18),dp(16),dp(18),dp(16)); c.setBackground(new DepositPresentation(this, DriverThemeTokens.isDark(this)).balance()); add(c,0,0,0,14);
        TextView title = text("Saldo Driver",13,"#EAF4FF",true);
        title.setTextColor(0xffdbeaff);
        c.addView(title);
        balanceText = text("Memuat saldo...",26,"#FFFFFF",true); balanceText.setTextColor(0xffffffff); balanceText.setPadding(0,dp(6),0,0); c.addView(balanceText);
    }

    private void activeTransactionCard() {
        activeCard = card(); activeCard.setPadding(dp(16),dp(16),dp(16),dp(16)); activeCard.setVisibility(View.GONE); add(activeCard,0,0,0,14);
        TextView badge = text("Tagihan Aktif",13,"#0E9F6E",true); activeCard.addView(badge);
        activeAmount = text("Rp 0",26,"#0B3A78",true); activeAmount.setPadding(0,dp(6),0,0); activeCard.addView(activeAmount);
        activeOrder = text("Order ID -",11,"#64748B",false); activeOrder.setPadding(0,dp(4),0,0); activeCard.addView(activeOrder);
        activeHint = text("Pembayaran belum selesai. Anda dapat keluar dari halaman pembayaran dan melanjutkannya kapan saja.",12,"#475569",false); activeHint.setPadding(0,dp(10),0,dp(12)); activeCard.addView(activeHint);

        continueButton = button("Lanjutkan Pembayaran"); continueButton.setOnClickListener(v->openActivePayment()); activeCard.addView(continueButton,new LinearLayout.LayoutParams(-1,dp(52)));
        cancelButton = outline("Batalkan Deposit"); cancelButton.setTextColor(DriverThemeTokens.color(this, "#D92D20")); cancelButton.setBackground(stroke("#FFF7F7","#F2B8B5",18,1));
        copyVa = outline("Salin nomor VA");
        copyVa.setOnClickListener(v -> copyVirtualAccount());
        activeCard.addView(copyVa, new LinearLayout.LayoutParams(-1, dp(48)));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1,dp(50)); clp.setMargins(0,dp(9),0,0); activeCard.addView(cancelButton,clp); cancelButton.setOnClickListener(v->confirmCancel());
    }

    private void depositCard() {
        depositCard = card(); depositCard.setPadding(dp(16),dp(16),dp(16),dp(16)); add(depositCard,0,0,0,14);
        DepositPresentation presentation = new DepositPresentation(this, DriverThemeTokens.isDark(this));
        depositCard.addView(text("Nominal Isi Saldo", 18, "#0B3A78", true));
        TextView sub = text("Masukkan nominal untuk QRIS atau VA.", 13, "#64748B", false);
        sub.setPadding(0, dp(5), 0, dp(12));
        depositCard.addView(sub);
        amountInput = new EditText(this);
        amountInput.setSingleLine(true);
        amountInput.setHint("Rp 50.000");
        amountInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        amountInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
        presentation.amountField(amountInput);
        depositCard.addView(amountInput, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout q1 = new LinearLayout(this); q1.setOrientation(LinearLayout.HORIZONTAL); LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(-1,-2); qlp.setMargins(0,dp(12),0,0); depositCard.addView(q1,qlp); quick(q1,20000); quick(q1,50000); quick(q1,100000);
        LinearLayout q2 = new LinearLayout(this); q2.setOrientation(LinearLayout.HORIZONTAL); LinearLayout.LayoutParams q2lp = new LinearLayout.LayoutParams(-1,-2); q2lp.setMargins(0,dp(8),0,0); depositCard.addView(q2,q2lp); quick(q2,200000); quick(q2,500000); quick(q2,1000000);
        TextView methods = text("Metode Deposit", 16, "#0B3A78", true);
        methods.setPadding(0, dp(14), 0, 0);
        depositCard.addView(methods);
        payButton = presentation.addMethod(depositCard, DepositPresentation.Method.QRIS, () -> createPayment("qris"));
        payVa = presentation.addMethod(depositCard, DepositPresentation.Method.VA, () -> createPayment("va"));
        payButton.setEnabled(false);
        payVa.setEnabled(false);
        presentation.addMethod(depositCard, DepositPresentation.Method.MANUAL,
                () -> startActivity(new Intent(this, DriverManualDepositActivity.class)));
        cooldownText = text("",12,"#B45309",true); cooldownText.setGravity(Gravity.CENTER); cooldownText.setPadding(0,dp(10),0,0); cooldownText.setVisibility(View.GONE); depositCard.addView(cooldownText);
        Button refresh = outline("Muat Ulang Status");
        refresh.setOnClickListener(v -> { if (activeOrderId.isEmpty()) loadState(true); else checkActivePayment(0); });
        LinearLayout.LayoutParams refreshParams = new LinearLayout.LayoutParams(-1, -2);
        refreshParams.topMargin = dp(8);
        depositCard.addView(refresh, refreshParams);
        statusText = text("Pilih nominal lalu lanjutkan pembayaran.",12,"#64748B",false); statusText.setGravity(Gravity.CENTER); statusText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); statusText.setPadding(dp(12),dp(12),dp(12),dp(4)); depositCard.addView(statusText);
    }

    private void quick(LinearLayout p,int a) {
        Button b = outline(rupiah(a)); b.setTextSize(11); b.setOnClickListener(v->amountInput.setText(String.valueOf(a)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,dp(42),1); if(p.getChildCount()>0) lp.setMargins(dp(7),0,0,0); p.addView(b,lp);
    }

    private void loadState(boolean showBusy) {
        if (showBusy) progress.setVisibility(View.VISIBLE);
        setDepositEnabled(false);
        if (!uiScope.execute(() -> {
            try {
                JSONObject result = getJson(DUITKU_API + "active");
                uiScope.post(() -> {
                    progress.setVisibility(View.GONE);
                    if (result.optBoolean("success")) {
                        balanceText.setText(rupiah(result.optDouble("balance")));
                        applyActiveState(result);
                    } else {
                        automaticAvailable = false;
                        setStatus(result.optString("message", "Status Duitku belum tersedia. Coba muat ulang."));
                    }
                });
            } catch (Exception error) {
                uiScope.post(() -> {
                    progress.setVisibility(View.GONE);
                    setStatus("Tidak dapat memperbarui status deposit.");
                });
            }
        })) {
            progress.setVisibility(View.GONE);
            setStatus("Sistem sedang sibuk. Coba muat ulang.");
        }
    }

    private void applyActiveState(JSONObject response) {
        JSONObject a = response.optJSONObject("active");
        automaticAvailable = response.optBoolean("available");
        cooldownSeconds = response.optInt("cooldown_seconds",0);
        if(a != null && ("PENDING".equalsIgnoreCase(a.optString("status")) || "CREATING".equalsIgnoreCase(a.optString("status")))) {
            showInvoice(a);
            setDepositEnabled(false);
            setStatus("Selesaikan transaksi aktif sebelum membuat deposit otomatis baru.");
        } else {
            activeOrderId=""; activePaymentUrl=""; activeAmountValue=0; activeCard.setVisibility(View.GONE); setDepositEnabled(cooldownSeconds<=0);
            if (!automaticAvailable) setStatus(response.optString("message", "Deposit otomatis belum tersedia."));
        }
        startCooldown(cooldownSeconds);
    }

    private void setDepositEnabled(boolean enabled) {
        boolean allowAutomatic = enabled && automaticAvailable;
        payButton.setEnabled(allowAutomatic);
        payVa.setEnabled(allowAutomatic);
    }

    private void startCooldown(int seconds) {
        if(cooldownTicker != null) main.removeCallbacks(cooldownTicker);
        cooldownSeconds = Math.max(0,seconds);
        if(cooldownSeconds<=0){ cooldownText.setVisibility(View.GONE); if(activeOrderId.isEmpty()) setDepositEnabled(true); return; }
        cooldownText.setVisibility(View.VISIBLE); setDepositEnabled(false);
        cooldownTicker = new Runnable(){ @Override public void run(){
            if(cooldownSeconds<=0){ cooldownText.setVisibility(View.GONE); if(activeOrderId.isEmpty()) setDepositEnabled(true); setStatus("Anda dapat membuat deposit baru."); return; }
            cooldownText.setText("Deposit baru tersedia dalam 00:"+String.format(Locale.US,"%02d",cooldownSeconds)); cooldownSeconds--; main.postDelayed(this,1000);
        }};
        uiScope.post(cooldownTicker);
    }

    private void createPayment(String method) {
        if (!automaticAvailable || !activeOrderId.isEmpty() || !payButton.isEnabled()) return;
        int amount=parse(amountInput.getText().toString()); if(amount<MIN_DEPOSIT || amount>5000000){info("Nominal Tidak Valid","Masukkan Rp10.000 sampai Rp5.000.000.");return;}
        if ("va".equals(method) && amount < 50000) {
            info("Nominal Tidak Valid", "Minimal deposit Virtual Account Rp50.000.");
            return;
        }
        setBusy(true,"Menyiapkan transaksi...");
        if (!uiScope.execute(() -> {
            try {
                JSONObject req=new JSONObject(); req.put("amount",amount).put("method",method);
                JSONObject j=postJson(DUITKU_API+"create",req,UUID.randomUUID().toString());
                boolean ok=j.optBoolean("success",false); String msg=j.optString("message","Gagal membuat deposit"); int cd=j.optInt("cooldown_seconds",0);
                uiScope.post(() -> {
                    setBusy(false,msg);
                    if(!ok){ if(cd>0) startCooldown(cd); info("Deposit",msg); loadState(false); return; }
                    showInvoice(j);
                    setDepositEnabled(false);
                    if (!vaNumber.isEmpty() || activePaymentUrl.isEmpty()) {
                        depositScroll.post(() -> depositScroll.smoothScrollTo(0, 0));
                    } else {
                        openPayment(activePaymentUrl);
                    }
                });
            } catch(Exception e) { uiScope.post(() -> { setBusy(false,"Koneksi bermasalah"); info("Koneksi","Gagal menghubungi server pembayaran."); }); }
        })) setBusy(false,"Sistem sedang sibuk. Coba lagi.");
    }

    private void showInvoice(JSONObject invoice) {
        activeOrderId = invoice.optString("order_id");
        activePaymentUrl = invoice.optString("redirect_url");
        activeAmountValue = invoice.optInt("amount");
        activeMethod = invoice.optString("method", "qris");
        vaNumber = invoice.optString("va_number");
        activeAmount.setText(rupiah(activeAmountValue));
        String name = "va".equals(activeMethod) ? invoice.optString("bank", "Virtual Account") : "QRIS";
        activeOrder.setText(name + "\n" + activeOrderId);
        activeHint.setText(!vaNumber.isEmpty() ? "Nomor VA: " + vaNumber + "\nTransfer sesuai nominal tagihan."
                : activePaymentUrl.isEmpty() ? "Tagihan sedang disiapkan. Cek kembali statusnya."
                : "Lanjutkan pembayaran atau arsipkan tagihan yang belum dibayar.");
        copyVa.setVisibility(vaNumber.isEmpty() ? View.GONE : View.VISIBLE);
        continueButton.setText(activePaymentUrl.isEmpty() ? "Cek Status" : "Lanjutkan Pembayaran");
        activeCard.setVisibility(View.VISIBLE);
    }

    private void copyVirtualAccount() {
        android.content.ClipboardManager clipboard = getSystemService(android.content.ClipboardManager.class);
        if (clipboard != null) {
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Virtual Account", vaNumber));
            setStatus("Nomor Virtual Account disalin.");
        }
    }

    private void openActivePayment() {
        if(activePaymentUrl==null||activePaymentUrl.trim().isEmpty()){ checkActivePayment(0); return; }
        openPayment(activePaymentUrl);
    }

    private void openPayment(String url) {
        Intent intent = new Intent(this, DriverDuitkuPaymentActivity.class);
        intent.putExtra("payment_url", url);
        intent.putExtra("deposit_method", activeMethod);
        startActivity(intent);
    }

    private void checkActivePayment(int attempt) {
        if(activeOrderId.isEmpty()){ loadState(false); return; }
        final String order = activeOrderId;
        setStatus(attempt==0?"Memeriksa status pembayaran…":"Menunggu konfirmasi pembayaran…");
        uiScope.execute(() -> {
            try {
                JSONObject b=new JSONObject(); b.put("order_id",order); JSONObject j=postJson(DUITKU_API+"status",b,null); JSONObject d=j.optJSONObject("deposit"); String st=d==null?"":d.optString("status",""); int balance=j.optInt("balance",0);
                uiScope.post(() -> {
                    if (!order.equals(activeOrderId)) return;
                    if (j.optBoolean("success")) balanceText.setText(rupiah(balance));
                    if("PAID".equalsIgnoreCase(st) && d != null && !d.isNull("credited_at") && !d.optString("credited_at").isEmpty()){ activeOrderId=""; activePaymentUrl=""; setStatus("✅ Deposit berhasil. Saldo sudah masuk otomatis."); loadState(false); info("Deposit Berhasil","Pembayaran sudah terkonfirmasi dan saldo driver telah ditambahkan."); }
                    else if("CANCELLED".equalsIgnoreCase(st)||"EXPIRED".equalsIgnoreCase(st)||"FAILED".equalsIgnoreCase(st)){ loadState(false); }
                    else if(attempt<3) main.postDelayed(() -> checkActivePayment(attempt+1),2500);
                    else loadState(false);
                });
            } catch(Exception e){ uiScope.post(() -> loadState(false)); }
        });
    }

    private void confirmCancel() {
        if(activeOrderId.isEmpty()) return;
        PremiumDialogs.builder(this)
                .setTitle("Arsipkan Tagihan?")
                .setMessage("Arsipkan hanya jika tagihan belum dibayar. Pembayaran yang sudah dilakukan tetap diperiksa.")
                .setNegativeButton("Kembali",null)
                .setPositiveButton("Batalkan Deposit",(d,w)->cancelActive())
                .show();
    }

    private void cancelActive() {
        final String order=activeOrderId;
        setBusy(true,"Membatalkan transaksi..."); cancelButton.setEnabled(false);
        uiScope.execute(() -> {
            try {
                JSONObject b=new JSONObject(); b.put("order_id",order); JSONObject j=postJson(DUITKU_API+"cancel",b,UUID.randomUUID().toString()); boolean ok=j.optBoolean("success",false); String msg=j.optString("message","Gagal membatalkan deposit"); int cd=j.optInt("cooldown_seconds",0);
                uiScope.post(() -> {
                    cancelButton.setEnabled(true); setBusy(false,msg);
                    if(ok){ activeOrderId=""; activePaymentUrl=""; activeCard.setVisibility(View.GONE); startCooldown(cd); loadState(false); info("Tagihan Diarsipkan","Deposit baru dapat dibuat setelah 1 menit."); }
                    else { info("Tidak Dapat Dibatalkan",msg); checkActivePayment(0); }
                });
            } catch(Exception e){ uiScope.post(() -> { cancelButton.setEnabled(true); setBusy(false,"Koneksi bermasalah"); info("Koneksi","Gagal membatalkan transaksi."); }); }
        });
    }

    private JSONObject getJson(String u)throws Exception{return request("GET",u,null,null);}
    private JSONObject postJson(String u,JSONObject body,String idem)throws Exception{return request("POST",u,body,idem);}
    private JSONObject request(String method,String u,JSONObject body,String idem)throws Exception{
        HttpURLConnection c=null; try{
            c=com.transiva.app.driver.data.DriverConnectionRepository.open(u); c.setRequestMethod(method); c.setConnectTimeout(TIMEOUT); c.setReadTimeout(TIMEOUT); c.setRequestProperty("Accept","application/json");
            uiScope.owner.pin(c); if(idem!=null&&!idem.isEmpty())c.setRequestProperty("Idempotency-Key",idem);
            if(body!=null){ c.setDoOutput(true); c.setRequestProperty("Content-Type","application/json; charset=utf-8"); byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8); try(OutputStream out=c.getOutputStream()){out.write(bytes);} }
            int code=c.getResponseCode(); InputStream is=(code>=200&&code<300)?c.getInputStream():c.getErrorStream(); String raw=read(is); return raw.trim().isEmpty()?new JSONObject():checkedJson(raw);
        } finally { if(c!=null){uiScope.owner.release(c);c.disconnect();} }
    }
    private String read(InputStream in)throws Exception{if(in==null)return"";BufferedReader r=new BufferedReader(new InputStreamReader(in,StandardCharsets.UTF_8));StringBuilder s=new StringBuilder();String l;while((l=r.readLine())!=null)s.append(l);r.close();return s.toString();}
    private void setBusy(boolean b,String m){progress.setVisibility(b?View.VISIBLE:View.GONE);if(payButton!=null)setDepositEnabled(!b&&activeOrderId.isEmpty()&&cooldownSeconds<=0);setStatus(m);}
    private void setStatus(String s){if(statusText!=null)statusText.setText(s);}
    private int parse(String v){try{return Integer.parseInt(v.replace(".","").replace(",","").trim());}catch(Exception e){return 0;}}
    private String rupiah(double v){NumberFormat nf=NumberFormat.getCurrencyInstance(new Locale("id","ID"));nf.setMaximumFractionDigits(0);return nf.format(v).replace("Rp","Rp ");}
    private LinearLayout card(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);v.setBackground(stroke("#FFFFFF","#E2ECF8",22,1));v.setElevation(dp(2));return v;}
    private void add(View v,int l,int t,int r,int b){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(dp(l),dp(t),dp(r),dp(b));root.addView(v,lp);}
    private TextView text(String s,int sp,String color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(sp);t.setTextColor(DriverThemeTokens.color(this, color));if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);return t;}
    private Button button(String s){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextColor(DriverThemeTokens.onAccent(this));b.setTypeface(Typeface.DEFAULT_BOLD);b.setBackground(gradient("#086BFF","#2EA2FF",18));return b;}
    private Button outline(String s){Button b=button(s);b.setTextColor(DriverThemeTokens.color(this, "#0B7CFF"));b.setBackground(stroke("#FFFFFF","#9DCAFF",18,1));return b;}
    private GradientDrawable round(String c,int r){GradientDrawable g=new GradientDrawable();g.setColor(DriverThemeTokens.color(this, c));g.setCornerRadius(dp(r));return g;}
    private GradientDrawable stroke(String c,String s,int r,int w){GradientDrawable g=round(c,r);g.setStroke(dp(w),DriverThemeTokens.color(this, s));return g;}
    private GradientDrawable gradient(String a,String b,int r){GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{DriverThemeTokens.color(this, a),DriverThemeTokens.color(this, b)});g.setCornerRadius(dp(r));return g;}
    private int dp(int v){return(int)(v*getResources().getDisplayMetrics().density+.5f);}
    private void info(String t,String m){try{PremiumDialogs.builder(this).setTitle(t).setMessage(m).setPositiveButton("OK",null).show();}catch(Exception ignored){}}
    @Override protected void onDestroy(){if(uiScope!=null)uiScope.close();super.onDestroy();}
    private JSONObject checkedJson(String raw) throws Exception {uiScope.owner.check();return new JSONObject(raw);}
}
