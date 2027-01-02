package com.transiva.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Toast;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.io.OutputStream;

/** Native QRIS rendering and Storage Access Framework export, without storage permissions. */
final class DepositQrController {
    private static final int SAVE_QR = 913;
    private final Activity host;
    private String renderedQr = "", downloadQr = "", downloadOrder = "";
    private Bitmap qrBitmap;
    private long downloadDeadline;
    private ImageView qrImage;

    DepositQrController(Activity host) { this.host = host; }

    void attach(LinearLayout parent) {
        qrImage = new ImageView(host);
        qrImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrImage.setBackgroundColor(Color.WHITE);
        qrImage.setContentDescription("Kode QRIS pembayaran");
        int size = Math.min(dp(310), Math.max(dp(120), host.getResources().getDisplayMetrics().widthPixels - dp(72)));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(size, size);
        params.gravity = Gravity.CENTER_HORIZONTAL;
        params.topMargin = dp(12);
        parent.addView(qrImage, params);
    }

    interface Checked { void accept(org.json.JSONObject data); }
    interface Verify { void check(String id, Checked success, Runnable fail); }
    void restore(Bundle state) { downloadOrder=state.getString("download_order",""); downloadQr = state.getString("download_qr", ""); downloadDeadline=state.getLong("download_deadline",0); }
    void saveState(Bundle state) { state.putString("download_order",downloadOrder); state.putString("download_qr", downloadQr); state.putLong("download_deadline",downloadDeadline); }
    boolean hasCode() { return qrBitmap != null; }

    void update(String code) {
        if (!code.equals(renderedQr)) {
            renderedQr = code;
            qrBitmap = createQr(code);
            qrImage.setImageBitmap(qrBitmap);
        }
        qrImage.setVisibility(hasCode() ? View.VISIBLE : View.GONE);
    }

    private static Bitmap createQr(String code) {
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

    boolean requestDownload(String orderId,long secondsRemaining) {
        if (!hasCode()||secondsRemaining<=0) return false;
        downloadDeadline=android.os.SystemClock.elapsedRealtime()+secondsRemaining*1000L;
        downloadQr = renderedQr; downloadOrder=orderId;
        Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        save.setType("image/png");
        save.addCategory(Intent.CATEGORY_OPENABLE);
        save.putExtra(Intent.EXTRA_TITLE, "Transiva-QRIS-" + orderId + ".png");
        try { host.startActivityForResult(save, SAVE_QR); return true; }
        catch (ActivityNotFoundException error) { downloadQr = ""; return false; }
    }

    void onActivityResult(int requestCode, int resultCode, Intent data, Verify verify) {
        if (requestCode != SAVE_QR) return;
        String code = downloadQr, order=downloadOrder;
        downloadQr = ""; downloadOrder="";
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return;
        if(downloadDeadline<=android.os.SystemClock.elapsedRealtime()){Toast.makeText(host,"QRIS sudah kedaluwarsa. Buat tagihan baru.",Toast.LENGTH_LONG).show();return;}
        Uri location = data.getData();
        if(order.isEmpty()||code.isEmpty()){report(false);return;}
        verify.check(order, response -> {
            if(host.isFinishing()||host.isDestroyed())return;
            org.json.JSONObject item=response.optJSONObject("deposit");
            if(!response.optBoolean("success")||response.optBoolean("provider_check_pending")||item==null
                    ||!order.equals(item.optString("order_id"))||!"PENDING".equals(item.optString("status"))
                    ||!code.equals(item.optString("qr_text"))||item.optLong("expires_unix")<=item.optLong("server_unix")){
                Toast.makeText(host,"QRIS sudah berubah atau belum dapat diverifikasi. Periksa status dahulu.",Toast.LENGTH_LONG).show();return;
            }
            long deadline=android.os.SystemClock.elapsedRealtime()+Math.min(600L,item.optLong("expires_unix")-item.optLong("server_unix"))*1000L;
            Bitmap cached=code.equals(renderedQr)?qrBitmap:null;
            boolean accepted = DriverNetworkExecutor.execute(() -> {
                Bitmap bitmap=cached!=null?cached:createQr(code); boolean saved=false;
                if(android.os.SystemClock.elapsedRealtime()<deadline&&!host.isDestroyed()){
                    try(OutputStream stream=host.getContentResolver().openOutputStream(location)){
                        saved=bitmap!=null&&stream!=null&&bitmap.compress(Bitmap.CompressFormat.PNG,100,stream);
                    }catch(Exception ignored){}
                }
                boolean success=saved;host.runOnUiThread(()->report(success));
            }); if (!accepted) report(false);
        }, () -> report(false));
    }

    private void report(boolean success) {
        if (!host.isFinishing() && !host.isDestroyed())
            Toast.makeText(host, success ? "QRIS berhasil disimpan" : "QRIS gagal disimpan", Toast.LENGTH_SHORT).show();
    }

    private int dp(int n) { return Math.round(n * host.getResources().getDisplayMetrics().density); }
}
