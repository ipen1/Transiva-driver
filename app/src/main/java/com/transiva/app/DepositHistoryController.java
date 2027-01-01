package com.transiva.app;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.net.Uri;
import org.json.JSONArray;
import org.json.JSONObject;

/** Deposit history presentation, using the screen's original authenticated request guard. */
final class DepositHistoryController {
    private final DepositTopUpScreen host;

    DepositHistoryController(DepositTopUpScreen host) { this.host = host; }

    void show() {
        String[] methods = {"QRIS", "Virtual Account", "Manual"};
        String[] keys = {"qris", "va", "manual"};
        new AlertDialog.Builder(host).setTitle("Riwayat deposit")
                .setItems(methods, (dialog, index) -> historyPage(keys[index], methods[index], ""))
                .setNegativeButton("Tutup", null).show();
    }

    private void historyPage(String method, String title, String before) {
        host.run("Memuat riwayat deposit…", "history?method=" + method + "&before=" + Uri.encode(before), null, null, data -> {
            if (!data.optBoolean("success")) {
                host.feedback(DepositTopUpScreen.message(data, "Riwayat belum dapat dimuat."), false);
                return;
            }
            JSONArray items = data.optJSONArray("deposits");
            StringBuilder entries = new StringBuilder();
            for (int i = 0; items != null && i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) continue;
                if (entries.length() > 0) entries.append("\n\n");
                entries.append("Referensi ").append(item.optString("deposit_id")).append("  ·  ")
                        .append(DepositTopUpScreen.money(item.optInt("amount"))).append("\n").append("manual".equals(method) && "PENDING".equals(item.optString("status")) ? "Menunggu verifikasi admin" : DepositTopUpScreen.stateLabel(item.optString("status")));
                if (!item.isNull("created_at") && !item.optString("created_at").isEmpty()) entries.append("  ·  ").append(item.optString("created_at"));
                if (!item.optString("reason").isEmpty()) entries.append("\n").append(item.optString("reason"));
            }
            host.feedback("", false);
            AlertDialog.Builder dialog = new AlertDialog.Builder(host).setTitle("Riwayat " + title)
                    .setMessage(entries.length() == 0 ? "Belum ada transaksi." : entries.toString())
                    .setNegativeButton("Tutup", null);
            if (entries.length() > 0 && !"manual".equals(method)) {
                dialog.setNeutralButton("Cek tagihan", (d, which) -> chooseHistoricalInvoice(items));
            } else if (entries.length() > 0) {
                dialog.setNeutralButton("Salin rincian", (d, which) -> {
                    ClipboardManager clipboard = host.getSystemService(ClipboardManager.class);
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
        new AlertDialog.Builder(host).setTitle("Pilih referensi tagihan")
                .setItems(ids.toArray(new String[0]), (dialog, position) -> checkHistoricalInvoice(ids.get(position)))
                .setNegativeButton("Kembali", null).show();
    }

    private void checkHistoricalInvoice(String id) {
        host.run("Memeriksa tagihan…", "status", DepositTopUpScreen.body("order_id", id), null, data -> {
            JSONObject result = data.optJSONObject("deposit");
            if (!data.optBoolean("success") || result == null) {
                host.feedback(DepositTopUpScreen.message(data, "Status belum dapat diperiksa."), false);
                return;
            }
            host.setBalance(data);
            host.feedback("", false);
            new AlertDialog.Builder(host).setTitle("Status tagihan").setMessage(id + "\n" +
                    (data.optBoolean("provider_check_pending") ? "Sedang diverifikasi penyedia" :
                            DepositTopUpScreen.stateLabel(result.optString("status"))) + "\n" + DepositTopUpScreen.money(result.optInt("amount")))
                    .setPositiveButton("Tutup", null).show();
        });
    }

}
