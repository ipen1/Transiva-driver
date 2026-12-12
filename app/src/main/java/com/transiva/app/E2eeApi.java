package com.transiva.app;

import android.content.Context;
import android.content.Intent;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

final class E2eeApi {
    static final String SCOPE = "customer";
    private static final String ENDPOINT = "https://transiva.my.id/server/chat_e2ee_native.php";
    static final class HttpFailure extends Exception {
        final int status;
        HttpFailure(int status,String message) {super(message);this.status=status;}
    }
    private final Context context;
    final String uid;
    private final String token;

    E2eeApi(Context context) {
        this.context=context.getApplicationContext();
        SessionManager session=new SessionManager(this.context);
        uid=session.getId();
        token=session.getToken();
        if (uid==null || !uid.matches("[1-9][0-9]*") || token==null || token.isEmpty()) {
            throw new IllegalStateException("Silakan masuk kembali.");
        }
    }

    boolean isCurrent() {
        SessionManager session = new SessionManager(context);
        return uid.equals(session.getId()) && token.equals(session.getToken());
    }

    void requireCurrent() {
        if (!isCurrent()) throw new SecurityException("Sesi chat sudah berubah.");
    }

    JSONObject request(JSONObject body) throws Exception {
        requireCurrent();
        HttpURLConnection connection=(HttpURLConnection)new URL(ENDPOINT).openConnection();
        connection.setInstanceFollowRedirects(false);
        boolean typing = "typing".equals(body.optString("action"));
        connection.setConnectTimeout(typing ? 2400 : 8500);
        connection.setReadTimeout(typing ? 3000 : 14000);
        connection.setRequestMethod("POST");
        connection.setDoOutput(true);
        connection.setUseCaches(false);
        connection.setRequestProperty("Content-Type","application/json; charset=utf-8");
        connection.setRequestProperty("Authorization","Bearer "+token);
        connection.setRequestProperty("X-App-Scope",SCOPE);
        connection.setRequestProperty("X-Device-UUID",DeviceIdentityManager.getInstallationUuid(context));
        try {
            byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream out=connection.getOutputStream()) {out.write(bytes);}
            int code=connection.getResponseCode();
            try (InputStream in=code>=200 && code<300 ? connection.getInputStream() : connection.getErrorStream();
                 ByteArrayOutputStream output=new ByteArrayOutputStream()) {
                if (in==null) throw new IllegalStateException("Layanan chat tidak tersedia.");
                byte[] buffer=new byte[8192];
                int n;
                while ((n=in.read(buffer))!=-1) {
                    if (output.size()+n>3300000) throw new IllegalStateException("Balasan chat terlalu besar.");
                    output.write(buffer,0,n);
                }
                requireCurrent();
                JSONObject json=new JSONObject(new String(output.toByteArray(),StandardCharsets.UTF_8));
                if (!json.optBoolean("success")) throw new HttpFailure(code,json.optString("message","Layanan chat aman belum tersedia."));
                return json;
            }
        } finally { connection.disconnect(); }
    }

    static JSONObject route(Intent intent,String kind) throws Exception {
        return new JSONObject().put("channel",kind)
                .put("room_id",intent.getBooleanExtra("assigned_order_chat",false) ? "" : pick(intent,"room_id",""))
                .put("order_id",pick(intent,"order_id",""))
                .put("order_db_id",pick(intent,"order_db_id",pick(intent,"id","")))
                .put("source",pick(intent,"order_source",pick(intent,"source","orders")));
    }

    private static String pick(Intent intent,String name,String fallback) {
        Object extra=intent.getExtras()==null ? null : intent.getExtras().get(name);
        return extra==null || extra.toString().trim().isEmpty() ? fallback : extra.toString().trim();
    }
}
