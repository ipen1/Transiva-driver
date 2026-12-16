package com.transiva.app;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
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

public class DriverManualDepositActivity extends Activity {
    private DriverUiScope uiScope;
    private static final String BASE_URL = "https://transiva.my.id/";
    private static final int MIN_DEPOSIT = 10000;
    private static final int REQ_PROOF = 7302;
    private static final int TIMEOUT = 25000;

    private LinearLayout root, manualCard;
    private ProgressBar progress;
    private EditText amountInput;
    private TextView statusText, proofNameText;
    private Button manualSubmitButton;
    private ImageView manualQr;
    private TextView manualQrStatus;
    private boolean checkingQr, eligible, uploading;
    private Uri proofUri;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        uiScope = new DriverUiScope(this);
        build();
    }

    private void build() {
        try {
            DriverSystemBars.setStatusBarColor(this, DriverThemeTokens.background(this));
            DriverSystemBars.setNavigationBarColor(this, DriverThemeTokens.background(this));
            
        } catch (Exception ignored) {}

        FrameLayout page = new FrameLayout(this);
        page.setBackgroundColor(DriverThemeTokens.color(this, "#F7FAFF"));
        ScrollView scroll = new ScrollView(this);
        page.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(10), dp(12), dp(20));
        scroll.addView(root, new ScrollView.LayoutParams(-1, -2));
        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(52), dp(52));
        plp.gravity = Gravity.CENTER;
        page.addView(progress, plp);
        setContentView(page);
        DriverAppSettings.apply(this);

        top();
        manualDepositCard();
    }

    private void top() {
        LinearLayout r = new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(0,0,0,dp(16));
        root.addView(r, new LinearLayout.LayoutParams(-1,-2));
        TextView back = text("‹",34,"#0B3A78",true); back.setGravity(Gravity.CENTER); back.setBackground(round("#FFFFFF",18)); back.setOnClickListener(v->finish());
        r.addView(back,new LinearLayout.LayoutParams(dp(44),dp(44)));
        LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); c.setPadding(dp(12),0,0,0); r.addView(c,new LinearLayout.LayoutParams(0,-2,1));
        c.addView(text("Deposit Manual",22,"#0B3A78",true));
        c.addView(text("Saldo masuk setelah bukti diverifikasi admin",12,"#64748B",false));
    }

    private void manualDepositCard() {
        manualCard = card(); manualCard.setPadding(dp(12),dp(11),dp(12),dp(11)); add(manualCard,0,0,0,0);
        manualCard.addView(text("1. Masukkan nominal",17,"#0B3A78",true));
        TextView sub=text("Minimal Rp10.000. Masukkan nominal yang sama saat membayar.",12,"#64748B",false); sub.setPadding(0,dp(5),0,dp(12)); manualCard.addView(sub);
        amountInput = new EditText(this);
        amountInput.setSingleLine();
        amountInput.setHint("Rp 50.000");
        amountInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        new DepositPresentation(this, DriverThemeTokens.isDark(this)).amountField(amountInput);
        manualCard.addView(amountInput, new LinearLayout.LayoutParams(-1, -2));
        statusText = text("", 12, "#475569", false);
        manualCard.addView(statusText);
        TextView scan = text("Pindai QRIS Transiva dan masukkan nominal deposit.",12,"#334155",true);
        manualCard.addView(text("2. Bayar lewat QRIS", 16, "#0B3A78", true));
        manualCard.addView(scan);
        ImageView barcode = new ImageView(this);
        barcode.setContentDescription("QRIS statis untuk deposit manual Transiva");
        barcode.setBackgroundColor(0xffffffff);
        barcode.setPadding(dp(8), dp(8), dp(8), dp(8));
        barcode.setScaleType(ImageView.ScaleType.FIT_CENTER);
        barcode.setVisibility(View.GONE);
        LinearLayout.LayoutParams qrParams = new LinearLayout.LayoutParams(-1, dp(225));
        qrParams.topMargin = dp(8);
        manualCard.addView(barcode, qrParams);
        TextView imageStatus = text("Memuat QRIS manual…",12,"#64748B",false);
        manualCard.addView(imageStatus);
        manualQr = barcode;
        manualQrStatus = imageStatus;
        manualCard.addView(text("3. Unggah bukti pembayaran", 16, "#0B3A78", true));
        Button chooseProofButton = outline("Pilih Bukti Pembayaran");
        LinearLayout.LayoutParams proofButtonParams = new LinearLayout.LayoutParams(-1, dp(50));
        proofButtonParams.setMargins(0, dp(12), 0, 0);
        manualCard.addView(chooseProofButton, proofButtonParams);
        chooseProofButton.setOnClickListener(v -> pickProof());
        proofNameText=text("Belum ada bukti dipilih",11,"#64748B",false); proofNameText.setPadding(0,dp(7),0,0); manualCard.addView(proofNameText);
        manualSubmitButton=button("Kirim Bukti Deposit"); LinearLayout.LayoutParams mp=new LinearLayout.LayoutParams(-1,dp(54)); mp.setMargins(0,dp(12),0,0); manualCard.addView(manualSubmitButton,mp); manualSubmitButton.setOnClickListener(v->submitManualDeposit());
    }

    @Override protected void onResume() {
        super.onResume();
        if (!uploading) loadManualQr(manualQr, manualQrStatus);
    }

    private void loadManualQr(ImageView barcode, TextView imageStatus) {
        if (checkingQr) return;
        checkingQr = true;
        eligible = false;
        barcode.setVisibility(View.GONE);
        imageStatus.setVisibility(View.VISIBLE);
        imageStatus.setText("Memeriksa pengajuan manual…");
        imageStatus.setOnClickListener(null);
        if (!uiScope.execute(() -> {
            HttpURLConnection connection = null;
            Bitmap decoded = null;
            try {
                connection = com.transiva.app.driver.data.DriverConnectionRepository.open(
                        BASE_URL + "server/manual_deposit_history.php?eligibility=1");
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(10000);
                uiScope.owner.pin(connection);
                JSONObject result = checkedJson(read(connection.getInputStream()));
                if (!result.optBoolean("success")) throw new java.io.IOException("Status deposit belum dapat diperiksa");
                if (!result.optBoolean("can_pay")) {
                    JSONObject pending = result.optJSONObject("pending");
                    uiScope.post(() -> {
                        checkingQr = false;
                        imageStatus.setText("Pengajuan #" + (pending == null ? "—" : pending.optString("deposit_id"))
                                + " menunggu verifikasi. Jika sudah membayar lagi, simpan bukti dan hubungi bantuan Transiva.");
                        imageStatus.setOnClickListener(v -> loadManualQr(barcode, imageStatus));
                    });
                    return;
                }
            } catch (Exception error) {
                uiScope.post(() -> manualQrRetry(barcode, imageStatus));
                return;
            } finally {
                if (connection != null) { uiScope.owner.release(connection); connection.disconnect(); }
            }
            connection = null;
            try {
                connection = com.transiva.app.driver.data.DriverConnectionRepository.open(BASE_URL + "assets/qris.jpg");
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(8000);
                if (connection.getResponseCode() == 200) {
                    try (InputStream stream = connection.getInputStream();
                         java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream()) {
                        byte[] chunk = new byte[8192];
                        for (int count; (count = stream.read(chunk)) != -1;) {
                            if (buffer.size() + count > 3 * 1024 * 1024) throw new java.io.IOException("QR terlalu besar");
                            buffer.write(chunk, 0, count);
                        }
                        byte[] bytes = buffer.toByteArray();
                        BitmapFactory.Options options = new BitmapFactory.Options();
                        options.inJustDecodeBounds = true;
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                        int max = Math.max(options.outWidth, options.outHeight);
                        if (max > 0) {
                            options.inSampleSize = 1;
                            while (max / options.inSampleSize > 1600) options.inSampleSize *= 2;
                            options.inJustDecodeBounds = false;
                            decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                        }
                    }
                }
            } catch (Exception ignored) {
                // The existing proof upload remains available.
            } finally {
                if (connection != null) connection.disconnect();
            }
            final Bitmap qr = decoded;
            uiScope.post(() -> {
                if (qr == null) {
                    manualQrRetry(barcode, imageStatus);
                    return;
                }
                checkingQr = false;
                eligible = true;
                barcode.setImageBitmap(qr);
                barcode.setVisibility(View.VISIBLE);
                imageStatus.setVisibility(View.GONE);
            });
        })) manualQrRetry(barcode, imageStatus);
    }

    private void manualQrRetry(ImageView barcode, TextView imageStatus) {
        checkingQr = false;
        imageStatus.setVisibility(View.VISIBLE);
        imageStatus.setText("Status pengajuan atau QRIS belum tersedia. Ketuk untuk coba lagi.");
        imageStatus.setOnClickListener(view -> loadManualQr(barcode, imageStatus));
    }

    private void pickProof() {
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT); i.addCategory(Intent.CATEGORY_OPENABLE); i.setType("image/*"); startActivityForResult(i,REQ_PROOF);
    }

    private String displayName(Uri uri) {
        try(Cursor c=getContentResolver().query(uri,null,null,null,null)){ if(c!=null&&c.moveToFirst()){ int x=c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if(x>=0)return c.getString(x); } }catch(Exception ignored){} return "Bukti transfer dipilih";
    }

    private void submitManualDeposit() {
        int amount=parse(amountInput.getText().toString());
        if(amount<MIN_DEPOSIT || amount>5000000){info("Nominal Tidak Valid","Masukkan Rp10.000 sampai Rp5.000.000.");return;}
        if (proofUri == null) {
            info("Bukti Transfer", "Pilih foto bukti transfer terlebih dahulu.");
            return;
        }
        final Uri proof = proofUri;
        PremiumDialogs.builder(this).setTitle("Konfirmasi deposit manual")
                .setMessage("Pastikan bukti menunjukkan pembayaran " + rupiah(amount) + ".")
                .setNegativeButton("Periksa lagi", null)
                .setPositiveButton("Kirim bukti", (d,w) -> sendManualDeposit(amount, proof)).show();
    }

    private void sendManualDeposit(int amount, Uri uri) {
        if (!manualSubmitButton.isEnabled()) return;
        if (!eligible) { info("Pengajuan belum dapat dibuat", "Periksa status QRIS dan pengajuan sebelumnya."); return; }
        uploading = true;
        setBusy(true,"Mengirim deposit manual..."); manualSubmitButton.setEnabled(false);
        if (!uiScope.execute(() -> {
            try {
                JSONObject j=uploadManual(amount,uri); boolean ok=j.optBoolean("success",false); String msg=j.optString("message",ok?"Deposit dikirim":"Deposit gagal");
                uiScope.post(() -> {
                    uploading = false;
                    manualSubmitButton.setEnabled(true);
                    setBusy(false, msg);
                    if (ok) {
                        proofUri = null;
                        proofNameText.setText("Belum ada bukti dipilih");
                        amountInput.setText("");
                        loadManualQr(manualQr, manualQrStatus);
                        info("Deposit Terkirim", "Pengajuan #" + j.optString("deposit_id")
                                + " menunggu verifikasi admin. Lihat Riwayat deposit manual untuk mengecek status.");
                    } else info("Deposit Manual", msg);
                });
            } catch (Exception error) {
                uiScope.post(() -> {
                    uploading = false;
                    manualSubmitButton.setEnabled(true);
                    String message = error instanceof ProofTooLarge ? "Ukuran bukti maksimal 5 MB."
                            : "Gagal mengirim deposit manual. Periksa koneksi dan riwayat pengajuan.";
                    setBusy(false, message);
                    info("Deposit Manual", message);
                });
            }
        })) {
            uploading = false;
            manualSubmitButton.setEnabled(true);
            setBusy(false, "Sistem sedang sibuk. Coba lagi.");
        }
    }

    private static final class ProofTooLarge extends java.io.IOException {}

    private JSONObject uploadManual(int amount,Uri uri)throws Exception {
        String boundary="----Transiva"+System.currentTimeMillis(); HttpURLConnection c=null;
        try {
            c=com.transiva.app.driver.data.DriverConnectionRepository.open(BASE_URL+"server/uploadDeposit.php"); c.setRequestMethod("POST"); c.setConnectTimeout(TIMEOUT); c.setReadTimeout(TIMEOUT); c.setDoOutput(true);
            c.setRequestProperty("Accept","application/json"); uiScope.owner.pin(c); c.setRequestProperty("Content-Type","multipart/form-data; boundary="+boundary);
            String crlf="\r\n"; OutputStream out=c.getOutputStream();
            out.write(("--"+boundary+crlf+"Content-Disposition: form-data; name=\"amount\""+crlf+crlf+amount+crlf).getBytes(StandardCharsets.UTF_8));
            out.write(("--" + boundary + crlf + "Content-Disposition: form-data; name=\"proof\"; filename=\"proof.bin\""
                    + crlf + "Content-Type: application/octet-stream" + crlf + crlf).getBytes(StandardCharsets.UTF_8));
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new java.io.IOException("Bukti pembayaran tidak bisa dibaca.");
                byte[] buffer = new byte[8192];
                long sent = 0;
                for (int count; (count = in.read(buffer)) != -1; ) {
                    sent += count;
                    if (sent > 5L * 1024L * 1024L) throw new ProofTooLarge();
                    out.write(buffer, 0, count);
                }
            }
            out.write((crlf+"--"+boundary+"--"+crlf).getBytes(StandardCharsets.UTF_8)); out.flush(); out.close();
            int code=c.getResponseCode(); InputStream is=(code>=200&&code<300)?c.getInputStream():c.getErrorStream(); String raw=read(is); return raw.trim().isEmpty()?new JSONObject():checkedJson(raw);
        } finally {if(c!=null){uiScope.owner.release(c);c.disconnect();}}
    }

    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data) {
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode==REQ_PROOF && resultCode==RESULT_OK && data!=null && data.getData()!=null){
            proofUri=data.getData();
            try{getContentResolver().takePersistableUriPermission(proofUri,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}
            if(proofNameText!=null) proofNameText.setText(displayName(proofUri));
        }
    }

    private String read(InputStream in)throws Exception{if(in==null)return"";BufferedReader r=new BufferedReader(new InputStreamReader(in,StandardCharsets.UTF_8));StringBuilder s=new StringBuilder();String l;while((l=r.readLine())!=null)s.append(l);r.close();return s.toString();}
    private void setBusy(boolean busy, String message) {
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        setStatus(message);
    }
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
