package com.transiva.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class E2eeEntry {
    static final ExecutorService IO=Executors.newFixedThreadPool(2);
    private E2eeEntry() {}

    static void show(Activity activity,Intent original,String kind) {
        Intent open=new Intent(activity,E2eeActivity.class);
        if (original.getExtras()!=null) open.putExtras(original.getExtras());
        open.putExtra("channel",kind);
        activity.startActivity(open);
    }

    static void attach(Activity host,LinearLayout container,String kind,Runnable secureMode) {
        Button shortcut=new Button(host);
        shortcut.setText("Chat terenkripsi");
        shortcut.setAllCaps(false);
        shortcut.setVisibility(View.GONE);
        shortcut.setOnClickListener(view->show(host,host.getIntent(),kind));
        container.addView(shortcut,new LinearLayout.LayoutParams(-1,-2));
        IO.execute(() -> {
            boolean enabled=false;
            try {
                E2eeApi api=new E2eeApi(host);
                JSONObject route=E2eeApi.route(host.getIntent(),kind);
                String key=E2eeProtocol.hexHash(route.toString());
                try {
                    JSONObject status=api.request(new JSONObject(route.toString()).put("action","probe"));
                    enabled=status.optBoolean("enabled");
                    if (enabled) {
                        try (E2eeLocalStore store=new E2eeLocalStore(host,api.uid)) {
                            try {
                                E2eeSync.register(api,store);
                                status.put("registered_device",E2eeProtocol.fingerprint(store.identity));
                            } catch (Exception error) {
                                // Opening the secure screen still works and displays the enrollment error.
                            }
                            store.saveRoom(key,status);
                        }
                    }
                } catch (Exception offline) {
                    try (E2eeLocalStore store=new E2eeLocalStore(host,api.uid)) {
                        JSONObject cached=store.room(key);
                        enabled=cached!=null && cached.optBoolean("enabled");
                    }
                }
            } catch (Exception error) { return; }
            if (!enabled) return;
            host.runOnUiThread(() -> {
                if (host.isDestroyed()||host.isFinishing()) return;
                secureMode.run();
                shortcut.setVisibility(View.VISIBLE);
                E2eeWorker.refresh(host,true);
            });
        });
    }

    static void openBarber(Activity activity,long order,Runnable legacy) {
        Intent context=new Intent().putExtra("order_id",Long.toString(order));
        IO.execute(() -> {
            try {
                E2eeApi api=new E2eeApi(activity);
                JSONObject route=E2eeApi.route(context,"barber");
                boolean enabled=api.request(route.put("action","probe")).optBoolean("enabled");
                activity.runOnUiThread(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    if (enabled) show(activity,context,"barber");
                    else legacy.run();
                });
            } catch (Exception error) {
                activity.runOnUiThread(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    new AlertDialog.Builder(activity).setMessage("Status chat belum dapat diperiksa. Buka kembali saat koneksi stabil.")
                            .setPositiveButton("Tutup",null).show();
                });
            }
        });
    }
}
