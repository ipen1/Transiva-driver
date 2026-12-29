package com.transiva.app;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

final class E2eeSync {
    private static final Object SYNC_LOCK = new Object();
    private static String lastCleanOwner="";
    private static long lastCleanAt;
    private static final long COALESCE_MS=1500L;
    private E2eeSync() {}

    static JSONObject register(E2eeApi api,E2eeLocalStore local) throws Exception {
        return E2eeIdentityEngine.enroll(api,local);
    }

    static boolean flush(E2eeApi api,E2eeLocalStore local) throws Exception {
        boolean deferred=false;
        for (int round=0;round<3;round++) {
            java.util.List<JSONObject> queue=local.pending();
            if (queue.isEmpty()) return deferred || local.hasOutgoing();
            for (JSONObject item:queue) {
                String room=item.getString("room"),id=item.getString("id"),author=item.getString("author");
                try {
                    JSONObject result=api.request(item.getJSONObject("payload"));
                    if (id.equals(result.optString("id"))) local.sent(room,id,author);
                    else if (result.has("enabled") && !result.optBoolean("enabled")) local.failed(room,id,author);
                    else throw new IllegalStateException("Pengiriman belum terkonfirmasi.");
                } catch (E2eeApi.HttpFailure error) {
                    if (error.status==429 || "E2EE_DEVICE_PROOF".equals(error.code)
                            || (error.status==409 && error.getMessage().startsWith("Antrean penerima penuh"))) {
                        local.deferSend(room,id,author,30000L);
                        deferred=true;
                    } else if (error.status==403 || error.status==404 || error.status==409 || error.status==422) {
                        local.failed(room,id,author);
                    } else throw error;
                } catch (java.io.IOException unavailable) {
                    if (api.online()) deferred |= !local.networkSendFailed(room,id,author);
                    else {
                        local.deferSend(room,id,author,30000L);
                        deferred=true;
                    }
                }
            }
        }
        return deferred || local.hasOutgoing();
    }

    static boolean sync(Context context) throws Exception {
        return sync(context, new E2eeApi(context));
    }

    static boolean sync(Context context, E2eeApi api) throws Exception {
        return sync(context,api,false);
    }

    static boolean sync(Context context, E2eeApi api, boolean urgentInbox) throws Exception {
        synchronized (SYNC_LOCK) {
            api.requireCurrent();
            try (E2eeLocalStore local=new E2eeLocalStore(context,api.uid)) {
                long now=android.os.SystemClock.elapsedRealtime();
                // No coalescing for FCM/urgent inbox, local writes, notices or paginated work.
                String sessionTag=api.sessionTagV140();
                if(!urgentInbox && sessionTag.equals(lastCleanOwner)
                        && now>=lastCleanAt && now-lastCleanAt<COALESCE_MS) {
                    try {
                        if(local.inboxCursor().isEmpty() && !local.hasOutgoing()
                                && local.pendingSeen().length()==0 && local.pendingNotices().isEmpty())return false;
                    } catch(Exception ignored) { /* Continue normal durable sync. */ }
                }
                // A failed outgoing message must not block independently received messages.
                Exception sendError=null;
                boolean notifyRetry=dispatchNotices(context,api,local);
                boolean sendRetry=false;
                if (!urgentInbox) {
                    try { sendRetry=flush(api,local); } catch (Exception error) { sendError=error; }
                }
                String cursor=local.inboxCursor();
                boolean resumed=!cursor.isEmpty();
                String fingerprint=E2eeProtocol.fingerprint(local.identity);
                int probeBudget=12;
                for (int page=0;page<(urgentInbox?8:4);page++) {
                    JSONObject query=new JSONObject().put("action","pull").put("cursor",cursor);
                    // Signed optional field: an older server ignores it, so flushRead remains fallback.
                    JSONArray piggyback=page==0?local.pendingSeen():new JSONArray();
                    if(piggyback.length()!=0)query.put("read_items_v140",piggyback);
                    JSONObject response=api.request(query);
                    JSONObject readResult=response.optJSONObject("read_result_v140");
                    if(readResult!=null){
                        // Do not defer retry here: the ACK below may make it readable this same cycle.
                        local.seenFinished(readResult.optJSONArray("items"),1);
                        local.seenFinished(readResult.optJSONArray("expired"),2);
                    }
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
                        JSONObject route=envelope.optJSONObject("route");
                        if (peer==null && route!=null && probeBudget>0) {
                            probeBudget--;
                            try { peer = pinIncoming(api,local,route,sender,room,envelope.optString("sender_fingerprint")); }
                            catch (Exception unavailable) { /* Wait for an authenticated room probe. */ }
                        }
                        if (peer==null || !E2eeProtocol.fingerprint(peer).equals(envelope.optString("sender_fingerprint"))) {
                            continue;
                        }
                        try {
                            byte[] payload=E2eeProtocol.open(envelope,peer,local.encryption);
                            JSONObject message=new JSONObject(new String(payload,StandardCharsets.UTF_8));
                            String type=message.optString("type");
                            if (!(type.equals("text") || type.equals("image") || type.equals("voice"))) continue;
                            api.requireCurrent();
                            if (route!=null && route.has("channel")) message.put("delivery_route",route);
                            local.save(room,id,sender,message,null);
                            read.put(sender+"-"+id);
                        } catch (Exception unreadable) {
                            // Retain the ciphertext in the mailbox until expiry; never acknowledge unverified data.
                        }
                    }
                    notifyRetry|=dispatchNotices(context,api,local);
                    if (read.length()!=0) api.request(new JSONObject().put("action","ack").put("items",read));
                    cursor=response.optString("next");
                    local.inboxCursor(cursor);
                    if (cursor.isEmpty()) break;
                }
                flushRead(api,local);
                if (urgentInbox) sendRetry=flush(api,local);
                if (sendError!=null) throw sendError;
                boolean more=notifyRetry || sendRetry || resumed || !cursor.isEmpty();
                if(!more){lastCleanOwner=sessionTag;lastCleanAt=android.os.SystemClock.elapsedRealtime();}
                return more;
            }
        }
    }

    private static boolean dispatchNotices(Context context,E2eeApi api,E2eeLocalStore local) throws Exception {
        java.util.List<JSONObject> queue;
        try { queue=local.pendingNotices(); }
        catch (Exception unavailable) { return true; }
        boolean more=queue.size()>=12;
        for (JSONObject notice:queue) {
            String author=notice.getString("author"),id=notice.getString("id"),room=notice.getString("room");
            JSONObject message=notice.getJSONObject("message");
            api.requireCurrent();
            boolean handled=local.seen(author,id);
            if (!handled) {
                try { handled=E2eeWorker.showMessage(context,api,message.getJSONObject("delivery_route"),room,id,message); }
                catch (RuntimeException unavailable) { /* Keep the notification for the next worker. */ }
            }
            if (handled) local.finishNotice(room,id,author);
            else more=true;
        }
        return more;
    }

    private static JSONObject pinIncoming(E2eeApi api,E2eeLocalStore local,JSONObject route,
                                          String sender,String room,String fingerprint) throws Exception {
        if (!route.has("channel")) return null;
        JSONObject policy = api.request(new JSONObject(route.toString()).put("action","probe"));
        JSONObject key=policy.optJSONObject("peer_key");
        if (!policy.optBoolean("enabled") || !api.uid.equals(policy.optString("self"))
                || !sender.equals(policy.optString("peer")) || !room.equals(policy.optString("room"))
                || key==null || !fingerprint.equals(E2eeProtocol.fingerprint(key))) return null;
        local.confirm(sender,key);
        return key;
    }

    static void flushRead(E2eeApi api,E2eeLocalStore local) throws Exception {
        JSONArray queued=local.pendingSeen();
        if (queued.length()==0) return;
        JSONObject result=api.request(new JSONObject().put("action","read").put("items",queued));
        local.seenFinished(result.optJSONArray("items"),1);
        local.seenFinished(result.optJSONArray("expired"),2);
        local.deferSeen(result.optJSONArray("retry"));
    }

    static void statuses(E2eeApi api,E2eeLocalStore local,String peer,java.util.List<JSONObject> messages) throws Exception {
        if (!peer.matches("[1-9][0-9]*")) return;
        java.util.Map<String,Long> candidates=new java.util.LinkedHashMap<>();
        for (JSONObject message:messages) {
            if (!api.uid.equals(message.optString("author"))) continue;
            String id=message.getString("id");
            int state=local.receipt(peer,id);
            message.put("receipt",state);
            if (state<3 && !message.optBoolean("pending") && !message.optBoolean("failed")) {
                long checkedAt=local.receiptChecked(peer,id),now=System.currentTimeMillis();
                if(checkedAt<=0 || now<checkedAt || now-checkedAt>=6000L)candidates.put(id,checkedAt);
            }
        }
        java.util.List<String> ids=new java.util.ArrayList<>(candidates.keySet());
        java.util.Collections.sort(ids,(a,b)->Long.compare(candidates.get(a),candidates.get(b)));
        JSONArray request=new JSONArray();
        for (int i=0;i<Math.min(ids.size(),40);i++) request.put(peer+"-"+ids.get(i));
        if (request.length()==0) return;
        JSONObject states;
        try {
            states=api.request(new JSONObject().put("action","receipts").put("items",request)).optJSONObject("states");
        } catch (Exception unavailable) { return; }
        if (states==null) return;
        long checked=System.currentTimeMillis();
        for (int i=0;i<request.length();i++) local.receiptChecked(peer,ids.get(i),checked);
        for (JSONObject message: messages) {
            if (!api.uid.equals(message.optString("author"))) continue;
            String id=message.getString("id");
            int state=states.optInt(peer+"-"+id);
            if (state==2 || state==3) {
                local.applyReceipt(peer,id,state);
                message.put("receipt",Math.max(state,message.optInt("receipt")));
            }
        }
    }

    static void queue(Context context, E2eeApi api, JSONObject route, JSONObject room, JSONObject message) throws Exception {
        queue(context,api,route,room,message,UUID.randomUUID().toString().replace("-",""));
    }

    static void queue(Context context,E2eeApi api,JSONObject route,JSONObject room,JSONObject message,String id) throws Exception {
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
