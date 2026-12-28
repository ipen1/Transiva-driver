package com.transiva.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputType;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class E2eeRecovery {
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private final Activity host;
    private final TextView banner;
    private final Runnable refresh;
    private E2eeApi owner;
    private JSONObject route,room;
    private String replacement="";
    private boolean changed, busy;

    E2eeRecovery(Activity host,TextView banner,Runnable refresh) {
        this.host=host;
        this.banner=banner;
        this.refresh=refresh;
        banner.setOnClickListener(view -> open());
    }

    void update(E2eeApi owner,JSONObject route,JSONObject room,String replacement,boolean changed) {
        this.owner=owner;
        this.route=route;
        this.room=room;
        this.replacement=replacement;
        this.changed=changed;
        banner.setClickable((replacement!=null && !replacement.isEmpty()) || changed
                || (room!=null && room.optJSONObject("peer_key")!=null));
    }

    boolean needsTransfer() { return replacement!=null && !replacement.isEmpty(); }

    void open() {
        if (busy || owner==null || !owner.isCurrent()) return;
        if (replacement!=null && !replacement.isEmpty()) {
            E2eeApi account=owner;
            String previous=replacement;
            transferDialog(host, () -> credential(account,previous,"password"),
                    () -> credential(account,previous,"pin")).show();
        } else if (room!=null && room.optJSONObject("peer_key")!=null) {
            showCodes();
        }
    }

    // A native message and list compete for the same content panel.
    // Separate action buttons remain available with the explanatory text.
    static AlertDialog transferDialog(Activity host,Runnable password,Runnable pin) {
        return new AlertDialog.Builder(host).setTitle("Pindahkan chat ke HP ini")
                .setMessage("Verifikasi akun untuk mengganti kunci chat perangkat ini. Riwayat lama tidak dipindahkan. Kontak perlu memeriksa kode keamanan baru.")
                .setPositiveButton("Sandi akun",(dialog,which) -> password.run())
                .setNeutralButton("PIN Transiva",(dialog,which) -> pin.run())
                .setNegativeButton("Batal",null).create();
    }

    private void credential(E2eeApi account,String previous,String method) {
        if (busy || owner!=account || !account.isCurrent() || !previous.equals(replacement)) {
            Toast.makeText(host,"Status perangkat berubah. Buka ulang verifikasi.",Toast.LENGTH_SHORT).show();
            return;
        }
        EditText input=new EditText(host);
        boolean pin="pin".equals(method);
        input.setSingleLine(true);
        input.setInputType(pin ? InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHint(pin?"PIN Transiva yang sudah dibuat":"Kata sandi akun");
        new AlertDialog.Builder(host).setTitle(pin?"Verifikasi PIN Transiva":"Verifikasi kata sandi akun").setView(input)
                .setPositiveButton("Pindahkan",(dialog,which) -> {
                    String password=input.getText().toString();
                    input.setText("");
                    if (owner!=account || !account.isCurrent() || !previous.equals(replacement)) {
                        Toast.makeText(host,"Status perangkat berubah. Buka ulang verifikasi.",Toast.LENGTH_SHORT).show();
                        return;
                    }
                    run(account,local -> account.request(new JSONObject(local.identity.toString())
                            .put("action","recover").put("previous_fingerprint",previous)
                            .put("method",method).put("credential",password)),() -> {
                        replacement="";
                        Toast.makeText(host,"Perangkat terverifikasi. Menyinkronkan chat aman…",Toast.LENGTH_LONG).show();
                        refresh.run();
                    });
                }).setNegativeButton("Batal",null).show();
    }

    private void showCodes() {
        E2eeApi account=owner;
        JSONObject currentRoom=room;
        JSONObject context=route;
        String peer=currentRoom.optString("peer");
        JSONObject nextKey=currentRoom.optJSONObject("peer_key");
        boolean needsApproval=changed;
        run(account,local -> {
            JSONObject pinned=local.pin(peer);
            return new JSONObject().put("self",E2eeProtocol.fingerprint(local.identity))
                    .put("peer",E2eeProtocol.fingerprint(nextKey))
                    .put("old",pinned==null?"":E2eeProtocol.fingerprint(pinned));
        },result -> {
            longText(result,needsApproval,() -> run(account,local -> {
                JSONObject latest=account.request(new JSONObject(context.toString()).put("action","probe"));
                JSONObject key=latest.optJSONObject("peer_key");
                if (key==null || !peer.equals(latest.optString("peer")) ||
                        !currentRoom.optString("room").equals(latest.optString("room")) ||
                        !result.optString("peer").equals(E2eeProtocol.fingerprint(key))) {
                    throw new SecurityException("Kode kontak berubah lagi. Buka kembali info keamanan.");
                }
                local.replacePin(peer,result.optString("old"),key);
                return latest;
            },refresh));
        });
    }

    private void longText(JSONObject result,boolean review,Runnable approve) {
        String own=group(result.optString("self"));
        String peer=group(result.optString("peer"));
        AlertDialog.Builder dialog=new AlertDialog.Builder(host)
                .setTitle(review?"Identitas perangkat kontak berubah":"Kode keamanan chat")
                .setMessage("Kode perangkat ini\n"+own+"\n\nKode kontak\n"+peer+
                        "\n\nCocokkan kode melalui saluran yang kamu percaya.")
                .setNegativeButton("Tutup",null);
        if (review) dialog.setPositiveButton("Terima perangkat baru",(d,w) -> approve.run());
        dialog.show();
    }

    private static String group(String value) {
        return value.toUpperCase(Locale.US).replaceAll("(.{4})(?!$)","$1 ");
    }

    private interface Task { JSONObject call(E2eeLocalStore local) throws Exception; }
    private interface Completed { void show(JSONObject result); }

    private void run(E2eeApi account,Task task,Runnable completed) {
        run(account,task,result -> completed.run());
    }

    private void run(E2eeApi account,Task task,Completed completed) {
        if (busy || !account.isCurrent()) return;
        busy=true;
        IO.execute(() -> {
            JSONObject result=null;
            String error=null;
            try (E2eeLocalStore local=new E2eeLocalStore(host,account.uid)) {
                account.requireCurrent();
                result=task.call(local);
            } catch (Exception failure) {
                error=failure instanceof E2eeApi.HttpFailure || failure instanceof SecurityException
                        ? failure.getMessage() : "Verifikasi belum berhasil. Coba lagi.";
            }
            JSONObject answer=result;
            String reason=error;
            host.runOnUiThread(() -> {
                busy=false;
                if (host.isFinishing() || host.isDestroyed() || !banner.isAttachedToWindow() || !account.isCurrent()) return;
                if (answer!=null) completed.show(answer);
                else Toast.makeText(host,reason,Toast.LENGTH_LONG).show();
            });
        });
    }
}
