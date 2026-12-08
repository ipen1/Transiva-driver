package com.transiva.app;

import android.app.Activity;
import android.content.Intent;
import org.json.JSONObject;
import java.util.Locale;

final class DriverWalletPresentation {
    private DriverWalletPresentation() {}

    static String payment(String value) {
        switch(value.toLowerCase(Locale.ROOT)){
            case "qris": return "QRIS";
            case "balance": case "saldo": case "wallet": case "transpay":
            case "transiva_pay": case "transivapay": case "non_cash": return "Non-tunai";
            case "cash": case "tunai": case "cod": return "Tunai";
            default: return "";
        }
    }

    static String title(String type) {
        switch(type){
            case "driver_fee_hold": return "Cadangan biaya order";
            case "driver_fee_refund": return "Pengembalian cadangan";
            case "app_fee": return "Potongan akhir order";
            case "driver_tip_received": return "Tip dari customer";
            case "qris_order_income": return "Pembayaran QRIS";
            case "escrow_release": return "Pembayaran TransPay";
            case "promo_subsidy": return "Subsidi promo";
            case "deposit": case "topup": return "Isi saldo";
            case "withdraw": return "Penarikan saldo";
            case "withdraw_refund": return "Pengembalian penarikan";
            case "admin_credit": case "admin_debit": return "Penyesuaian saldo";
            default: return "Mutasi saldo";
        }
    }

    static boolean showShortfall(Activity activity, JSONObject response) {
        if(response==null||!"DRIVER_FEE_BALANCE_REQUIRED".equals(response.optString("code")))return false;
        if(activity.isFinishing()||activity.isDestroyed())return true;
        PremiumDialogs.builder(activity).setTitle("Saldo untuk potongan akhir")
            .setMessage(response.optString("message"))
            .setNegativeButton("Nanti",null)
            .setPositiveButton("Isi saldo",(dialog,which)->activity.startActivity(new Intent(activity,DriverTopUpActivity.class)))
            .show();
        return true;
    }
}
