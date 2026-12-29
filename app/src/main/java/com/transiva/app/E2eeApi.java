package com.transiva.app;

import android.content.Context;
import android.content.Intent;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;

final class E2eeApi {
    static final String SCOPE = "driver";
    private static final String ENDPOINT = "https://transiva.my.id/server/chat_e2ee_native.php";
    private static volatile boolean sendLaneV106;
    static final class HttpFailure extends Exception {
        final int status;
        final String code, ownFingerprint;
        HttpFailure(int status,JSONObject response) {
            super(response.optString("message","Layanan chat aman belum tersedia."));
            this.status=status;
            code=response.optString("code");
            ownFingerprint=response.optString("own_fingerprint");
        }
    }
    private final Context context;
    final String uid;
    private final String token;
    private volatile java.security.PrivateKey signingKey;
    private static final E2eeServerClock CLOCK=new E2eeServerClock();

    E2eeApi(Context context) {
        this.context=context.getApplicationContext();
        SessionManager session=new SessionManager(this.context);
        uid=session.getId();
        token=session.getToken();
        if (uid==null || !uid.matches("[1-9][0-9]*") || token==null || token.isEmpty()) {
            throw new IllegalStateException("Silakan masuk kembali.");
        }
    }

    String sessionTagV140() throws Exception {
        return uid+":"+E2eeProtocol.hexHash(token);
    }

    boolean online() { return E2eeChatControls.online(context); }

    boolean isStaff() { return token.startsWith("staff_"); }

    boolean isCurrent() {
        SessionManager session = new SessionManager(context);
        return uid.equals(session.getId()) && token.equals(session.getToken());
    }

    void requireCurrent() {
        if (!isCurrent()) throw new SecurityException("Sesi chat sudah berubah.");
    }

    JSONObject request(JSONObject body) throws Exception {
        requireCurrent();
        String action=body.optString("action");
        if (!isStaff() && !"availability".equals(action) && !"probe".equals(action) && !"typing".equals(action) && !CLOCK.fresh(android.os.SystemClock.elapsedRealtime())) {
            request(new JSONObject().put("action","availability"));
            requireCurrent();
        }
        HttpURLConnection connection=DriverHttpTransport.open(sendLaneV106 && "send".equals(action) ? "https://transiva.my.id/server/chat_e2ee_send_native.php" : ENDPOINT);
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
        String transfer=null;
        try {
            byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);
            if (!isStaff()) signRequest(connection,bytes);
            connection.setFixedLengthStreamingMode(bytes.length);
            transfer="send".equals(body.optString("action")) && bytes.length>32000
                    ? E2eeChatControls.transferKey(uid,body.optString("id")) : null;
            try (OutputStream out=connection.getOutputStream()) {
                for (int offset=0; offset<bytes.length;) {
                    int count=Math.min(32768,bytes.length-offset);
                    out.write(bytes,offset,count);
                    offset+=count;
                    if (transfer!=null) E2eeChatControls.transfer(transfer,Math.min(99,offset*100/bytes.length));
                }
            }
            int code=connection.getResponseCode();
            if(code==404 && "send".equals(action))sendLaneV106=false; // no retry of ambiguous send
            SmartTrafficV103.observe(connection,code,0);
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
                if (!json.optBoolean("success")) throw new HttpFailure(code,json);
                if("availability".equals(action))sendLaneV106=json.optBoolean("send_lane_v106",false);
                long epoch=json.optLong("server_epoch",0);
                CLOCK.observe(epoch,android.os.SystemClock.elapsedRealtime());
                return json;
            }
        } finally {
            if (transfer!=null) E2eeChatControls.transfer(transfer,null);
            connection.disconnect();
        }
    }

    private void signRequest(HttpURLConnection connection,byte[] body) throws Exception {
        java.security.PrivateKey key=signingKey;
        if (key==null) {
            java.security.KeyStore store=java.security.KeyStore.getInstance("AndroidKeyStore");
            store.load(null);
            key=(java.security.PrivateKey)store.getKey("transiva.e2ee.sign."+uid,null);
            if (key==null) return;
            signingKey=key;
        }
        long now=CLOCK.now(android.os.SystemClock.elapsedRealtime(),System.currentTimeMillis()/1000L);
        String time=Long.toString(now);
        String bodyHash=hex(java.security.MessageDigest.getInstance("SHA-256").digest(body));
        String signed="transiva-chat-device-v1\n"+time+"\n"+E2eeProtocol.hexHash(token)+"\n"+bodyHash;
        java.security.Signature proof=java.security.Signature.getInstance("SHA256withECDSA");
        proof.initSign(key);
        proof.update(signed.getBytes(StandardCharsets.UTF_8));
        connection.setRequestProperty("X-E2EE-Time",time);
        connection.setRequestProperty("X-E2EE-Proof",E2eeProtocol.b64(proof.sign()));
    }

    private static String hex(byte[] hash) {
        StringBuilder value=new StringBuilder(hash.length*2);
        for(byte b:hash) value.append(Character.forDigit((b>>4)&15,16)).append(Character.forDigit(b&15,16));
        return value.toString();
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
