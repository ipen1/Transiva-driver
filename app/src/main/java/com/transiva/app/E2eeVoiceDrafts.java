package com.transiva.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class E2eeVoiceDrafts {
    interface Sender { void queue(JSONObject message,String id) throws Exception; }

    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private final Activity host;
    private final Intent context;
    private final String kind;
    private final Sender sender;
    private final Runnable rendered;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Button retry;
    private volatile boolean active;
    private volatile String canonicalRoom="";
    private boolean working;
    private E2eeApi account;
    private File unsaved;
    private long unsavedDuration;
    private JSONArray unsavedWaveform;

    E2eeVoiceDrafts(Activity host,LinearLayout page,ScrollView scroll,Intent context,String kind,
                   Sender sender,Runnable rendered) {
        this.host=host;
        this.context=context;
        this.kind=kind;
        this.sender=sender;
        this.rendered=rendered;
        retry=new Button(host);
        retry.setAllCaps(false);
        retry.setText("Coba kirim voice note");
        retry.setTextSize(12);
        retry.setVisibility(View.GONE);
        page.addView(retry,Math.max(0,page.indexOfChild(scroll)+1),
                new LinearLayout.LayoutParams(-1,-2));
        retry.setOnClickListener(view -> send(unsaved,unsavedDuration,unsavedWaveform,() -> {}));
        retry.setOnLongClickListener(view -> {
            if (!working) new android.app.AlertDialog.Builder(host).setTitle("Hapus draf pesan suara?")
                    .setPositiveButton("Hapus",(dialog,which)->discard()).setNegativeButton("Batal",null).show();
            return true;
        });
    }

    void attach() { active=true; refresh(); }
    void detach() { active=false; }

    void useRoom(String room) {
        if (!room.isEmpty() && !room.equals(canonicalRoom)) {
            canonicalRoom=room;
            refresh();
        }
    }

    private String provisionalRoom() throws Exception {
        return E2eeProtocol.hexHash(E2eeApi.route(context,kind).toString());
    }

    private String room() throws Exception {
        String canonical=canonicalRoom;
        return canonical.isEmpty()?provisionalRoom():E2eeProtocol.hexHash(canonical);
    }

    private File nextDraft(E2eeLocalStore local) throws Exception {
        File draft=local.voiceDraft(room());
        return draft!=null?draft:local.voiceDraft(provisionalRoom());
    }

    private synchronized E2eeApi session() {
        if (account==null) account=new E2eeApi(host);
        account.requireCurrent();
        return account;
    }

    private void refresh() {
        IO.execute(() -> {
            boolean available=false;
            try {
                E2eeApi owner=session();
                try (E2eeLocalStore local=new E2eeLocalStore(host,owner.uid)) {
                    available=owner.isCurrent() && nextDraft(local)!=null;
                }
            } catch (Exception unavailable) { /* Existing drafts can be reloaded on re-entry. */ }
            boolean saved=available;
            main.post(() -> update(saved));
        });
    }

    private void update(boolean saved) {
        if (active) {
            retry.setVisibility(saved || unsaved!=null?View.VISIBLE:View.GONE);
            retry.setEnabled(!working);
        }
    }

    void send(File recording,long duration,JSONArray waveform,Runnable complete) {
        send(recording,duration,waveform,complete,null);
    }

    void retryFailed(JSONObject message) {
        send(null,0,null,() -> {},message);
    }

    private void send(File recording,long duration,JSONArray waveform,Runnable complete,JSONObject failed) {
        if (working) { complete.run(); return; }
        if (recording!=null && unsaved!=null && !recording.equals(unsaved)) {
            recording.delete();
            Toast.makeText(host,"Selesaikan draf suara yang tertunda terlebih dahulu.",Toast.LENGTH_SHORT).show();
            complete.run();
            return;
        }
        E2eeApi owner;
        try { owner=session(); } catch (Exception unavailable) { complete.run(); return; }
        working=true;
        retry.setEnabled(false);
        IO.execute(() -> {
            boolean persisted=recording==null, queued=false, remaining=false;
            String detail="Draf suara belum terkirim. Coba lagi.";
            try (E2eeLocalStore local=new E2eeLocalStore(host,owner.uid)) {
                owner.requireCurrent();
                String room=room();
                File draft;
                if (recording!=null) {
                    JSONObject message=read(recording,duration,waveform);
                    owner.requireCurrent();
                    draft=local.saveVoiceDraft(room,UUID.randomUUID().toString().replace("-",""),message);
                    persisted=true;
                    recording.delete();
                } else if (failed!=null) {
                    String source=failed.getString("secure_room");
                    String original=failed.getString("secure_message_id");
                    if (!owner.uid.equals(failed.optString("author")) || !original.matches("[a-f0-9]{32}")) {
                        throw new SecurityException("Draf bukan milik sesi ini.");
                    }
                    String id=E2eeProtocol.hexHash("voice-retry:"+source+":"+owner.uid+":"+original).substring(0,32);
                    if (local.contains(source,id,owner.uid)) {
                        queued=true;
                        draft=null;
                    } else {
                        byte[] bytes=local.attachment(source,original,owner.uid);
                        if (bytes==null) throw new IllegalStateException("Rekaman lama tidak tersedia.");
                        JSONObject message=new JSONObject().put("type","voice").put("data",E2eeProtocol.b64(bytes))
                                .put("duration",failed.optLong("duration")).put("waveform",failed.optJSONArray("waveform"));
                        draft=local.saveVoiceDraft(room,id,message);
                    }
                } else draft=nextDraft(local);
                if (draft!=null && active) {
                    try {
                        JSONObject packet=local.readVoiceDraft(draft);
                        sender.queue(packet.getJSONObject("message"),packet.getString("id"));
                        queued=true;
                        draft.delete();
                    } catch (Exception retryLater) {
                        remaining=true;
                    }
                }
                remaining|=nextDraft(local)!=null;
            } catch (Exception failure) {
                if (failure instanceof IllegalArgumentException) detail=failure.getMessage();
                else if (!persisted) detail="Penyimpanan draf belum tersedia. Coba lagi sebelum menutup chat.";
            }
            boolean sent=queued, saved=remaining, kept=persisted;
            String notice=detail;
            main.post(() -> {
                working=false;
                complete.run();
                if (!owner.isCurrent()) {
                    if (!kept && recording!=null) recording.delete();
                    return;
                }
                if (recording!=null) {
                    unsaved=kept?null:recording;
                    unsavedDuration=duration;
                    unsavedWaveform=waveform;
                }
                update(saved);
                if (!active || host.isFinishing()) return;
                if (sent) rendered.run();
                else if (failed!=null || saved || unsaved!=null) Toast.makeText(host,notice,Toast.LENGTH_SHORT).show();
            });
        });
    }

    private void discard() {
        E2eeApi owner;
        try { owner=session(); } catch (Exception unavailable) { return; }
        IO.execute(() -> {
            try (E2eeLocalStore store=new E2eeLocalStore(host,owner.uid)) {
                owner.requireCurrent();
                File draft=nextDraft(store);
                if (draft!=null) draft.delete();
            } catch (Exception ignored) {}
            main.post(() -> {
                if (unsaved!=null) unsaved.delete();
                unsaved=null;
                refresh();
            });
        });
    }

    private static JSONObject read(File file,long duration,JSONArray waveform) throws Exception {
        try (FileInputStream input=new FileInputStream(file);ByteArrayOutputStream output=new ByteArrayOutputStream()) {
            byte[] buffer=new byte[8192];
            for (int n;(n=input.read(buffer))!=-1;) {
                if (output.size()+n>E2eeProtocol.MAX_ATTACHMENT)
                    throw new IllegalArgumentException("Rekaman melebihi batas ukuran chat aman.");
                output.write(buffer,0,n);
            }
            if (output.size()==0) throw new IllegalArgumentException("Rekaman kosong.");
            return new JSONObject().put("type","voice").put("duration",duration).put("waveform",waveform)
                    .put("data",E2eeProtocol.b64(output.toByteArray()));
        }
    }
}
