package com.transiva.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONObject;

/** Checks the authenticated account before opening a service entry point. */
final class CustomerServiceAccess {
    private final Activity host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private CustomerLifecycleNetworkScope activeCheck;
    private CustomerServiceTransition transition;
    private String activeService = "";

    CustomerServiceAccess(Activity host) { this.host = host; }

    static String serviceFor(Intent intent) {
        if (intent == null || intent.getComponent() == null) return "";
        String target = intent.getComponent().getClassName();
        String prefix = CustomerServiceAccess.class.getPackage().getName() + ".";
        if (!target.startsWith(prefix)) return "";
        switch (target.substring(prefix.length())) {
            case "TransRideActivity": return "ride";
            case "PassengerCarActivity": return "car";
            case "RepeatRideOrderActivity": return RepeatOrderData.fromIntent(intent).isCar() ? "car" : "ride";
            case "TransPickupActivity":
            case "TransSendCourierDirectoryActivity": return "send";
            case "TransShopLegacyActivity": return "titip";
            case "TransFoodActivity":
            case "RepeatFoodOrderActivity": return "food";
            case "TransShopActivity":
            case "TransShopCatalogActivity":
            case "TransShopCategoriesActivity":
            case "TransShopStoreActivity":
            case "TransShopProductActivity": return "shop";
            case "TransBarberActivity": return "barber";
            case "TransBarberProfileActivity": return intent.getIntExtra("outlet", 0) > 0 ? "barber" : "";
            default: return "";
        }
    }

    void cancel() {
        if (activeCheck != null) activeCheck.destroy();
        activeCheck = null;
        activeService = "";
        if (transition!=null) transition.dismiss();
        transition=null;
    }

    void open(String service, Runnable launch) {
        if (host.isFinishing() || host.isDestroyed()) return;
        if (activeCheck != null && service.equals(activeService)) return;
        cancel();
        SessionManager session = new SessionManager(host);
        if (!session.isLoggedIn()) {
            message("Akses layanan", "Masuk ke akun Customer untuk membuka layanan.");
            return;
        }

        CustomerTransportSession owner = CustomerTransportSession.capture(host);
        CustomerLifecycleNetworkScope scope = new CustomerLifecycleNetworkScope();
        activeCheck = scope;
        activeService = service;
        transition = CustomerServiceTransition.show(host);
        scope.execute(() -> {
            JSONObject result = new JSONObject();
            try {
                result = TransivaHttpRepository.getJsonOnce(host,
                        ApiConfig.server("customer_service_access.php") + "?service=" + service,
                        7000, owner);
            } catch (Exception ignored) {}
            JSONObject response = result;
            main.post(() -> finishTransition(scope, owner, service, response, launch));
        }, () -> main.post(() -> finishTransition(scope, owner, service, new JSONObject(), launch)));
    }

    private void finishTransition(CustomerLifecycleNetworkScope scope,CustomerTransportSession owner,
                                  String service,JSONObject response,Runnable launch) {
        if (activeCheck!=scope || transition==null) return;
        main.postDelayed(() -> deliver(scope,owner,service,response,launch),transition.remaining());
    }

    private void deliver(CustomerLifecycleNetworkScope scope, CustomerTransportSession owner,
                         String service, JSONObject response, Runnable launch) {
        if (activeCheck != scope) return;
        cancel();
        if (host.isFinishing() || host.isDestroyed() || !owner.matches(host)) return;
        if (!response.optBoolean("success") || !service.equals(response.optString("service"))
                || !response.has("allowed")) {
            new TransivaAlertDialogBuilder(host).setTitle("Akses belum bisa diperiksa")
                    .setMessage("Coba lagi untuk memeriksa akses layanan.")
                    .setPositiveButton("Coba lagi", (d, w) -> open(service, launch))
                    .setNegativeButton("Tutup", null).show();
        } else if (response.optBoolean("allowed")) {
            launch.run();
        } else {
            message("Layanan sedang dalam pengembangan",
                    "Saat ini layanan hanya dapat diakses oleh penguji yang terdaftar.");
        }
    }

    private void message(String title, String body) {
        new TransivaAlertDialogBuilder(host).setTitle(title).setMessage(body)
                .setPositiveButton("Tutup", null).show();
    }
}
