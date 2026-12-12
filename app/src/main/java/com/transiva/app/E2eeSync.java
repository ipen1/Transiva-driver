package com.transiva.app;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

final class E2eeSync {
    private static final Object SYNC_LOCK = new Object();
    private E2eeSync() {}

    static JSONObject register(E2eeApi api,E2eeLocalStore local) throws Exception {
        return api.request(new JSONObject(local.identity.toString()).put("action","register"));
    }

    static void flush(E2eeApi api,E2eeLocalStore local) throws Exception {
        for (JSONObject item:local.pending()) {
            try {
                JSONObject result=api.request(item.getJSONObject("payload"));
                if (!item.getString("id").equals(result.optString("id"))) {
                    if (result.has("enabled") && !result.optBoolean("enabled")) {
                        local.failed(item.getString("room"),item.getString("id"),item.getString("author"));
                        continue;
                    }
                    throw new IllegalStateException("Pengiriman belum terkonfirmasi.");
                }
                local.sent(item.getString("room"),item.getString("id"),item.getString("author"));
            } catch (E2eeApi.HttpFailure error) {
                if (error.status==403 || error.status==404 || error.status==422
                        || (error.status==409 && !error.getMessage().startsWith("Antrean penerima penuh"))) {
                    local.failed(item.getString("room"),item.getString("id"),item.getString("author"));
                } else throw error;
            }
        }
    }

    static int sync(Context context) throws Exception {
        return sync(context, new E2eeApi(context));
    }

    static int sync(Context context, E2eeApi api) throws Exception {
        synchronized (SYNC_LOCK) {
            api.requireCurrent();
            try (E2eeLocalStore local=new E2eeLocalStore(context,api.uid)) {
                // A failed outgoing message must not block independently received messages.
                Exception sendError=null;
                try { flush(api,local); } catch (Exception error) { sendError=error; }
                String cursor="";
                int waiting=0;
                String fingerprint=E2eeProtocol.fingerprint(local.identity);
                for (int page=0;page<20;page++) {
                    JSONObject response=api.request(new JSONObject().put("action","pull").put("cursor",cursor));
                    JSONArray items=response.getJSONArray("items");
                    JSONArray read=new JSONArray();
                    for (int i=0;i<items.length();i++) {
                        JSONObject envelope=items.getJSONObject(i);
                        String sender=envelope.optString("sender");
                        String id=envelope.optString("id");
                        String room=envelope.optString("room");
                        if (!sender.matches("[1-9][0-9]*") || !id.matches("[a-f0-9]{32}") || room.isEmpty()
                                || !api.uid.equals(envelope.optString("recipient")) || !fingerprint.equals(envelope.optString("recipient_fingerprint"))) continue;
                        JSONObject peer=local.pin(sender);
                        if (peer==null || !E2eeProtocol.fingerprint(peer).equals(envelope.optString("sender_fingerprint"))) {
                            waiting++;
                            continue;
                        }
                        try {
                            byte[] payload=E2eeProtocol.open(envelope,peer,local.encryption);
                            JSONObject message=new JSONObject(new String(payload,StandardCharsets.UTF_8));
                            String type=message.optString("type");
                            if (!(type.equals("text") || type.equals("image") || type.equals("voice"))) continue;
                            api.requireCurrent();
                            local.save(room,id,sender,message,null);
                            read.put(sender+"-"+id);
                        } catch (Exception unreadable) {
                            // Retain the ciphertext in the mailbox until expiry; never acknowledge unverified data.
                            waiting++;
                        }
                    }
                    if (read.length()!=0) api.request(new JSONObject().put("action","ack").put("items",read));
                    cursor=response.optString("next");
                    if (cursor.isEmpty()) break;
                }
                if (sendError!=null) throw sendError;
                return waiting;
            }
        }
    }

    static void queue(Context context, E2eeApi api, JSONObject route, JSONObject room, JSONObject message) throws Exception {
        api.requireCurrent();
        try (E2eeLocalStore local=new E2eeLocalStore(context,api.uid)) {
            String ownFingerprint=E2eeProtocol.fingerprint(local.identity);
            if (!ownFingerprint.equals(room.optString("registered_device"))) {
                throw new SecurityException("Identitas perangkat ini belum terdaftar.");
            }
            String peer=room.getString("peer");
            JSONObject pinned=local.pin(peer);
            if (pinned==null) throw new SecurityException("Verifikasi kode keamanan sebelum mengirim.");
            JSONObject current=room.optJSONObject("peer_key");
            String fingerprint=E2eeProtocol.fingerprint(pinned);
            if (current!=null && !fingerprint.equals(E2eeProtocol.fingerprint(current))) {
                throw new SecurityException("Kode keamanan kontak berubah. Pengiriman dihentikan.");
            }
            String id=UUID.randomUUID().toString().replace("-","");
            String roomId=room.getString("room");
            JSONObject envelope=new JSONObject().put("sender",api.uid).put("recipient",peer).put("room",roomId)
                    .put("id",id).put("sender_fingerprint",ownFingerprint)
                    .put("recipient_fingerprint",fingerprint);
            JSONObject content = new JSONObject(message.toString()).put("client_time", System.currentTimeMillis());
            E2eeProtocol.seal(envelope,pinned,local.signing,content.toString().getBytes(StandardCharsets.UTF_8));
            JSONObject request=new JSONObject(route.toString()).put("action","send").put("id",id)
                    .put("ciphertext",envelope.getString("ciphertext")).put("signature",envelope.getString("signature"))
                    .put("peer_fingerprint",fingerprint).put("expected_room",roomId).put("expected_peer",peer);
            api.requireCurrent();
            local.save(roomId,id,api.uid,content,request);
        }
    }
}
