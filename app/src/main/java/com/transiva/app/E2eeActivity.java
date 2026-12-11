package com.transiva.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.media.MediaDataSource;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.List;

public final class E2eeActivity extends Activity {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable poll=()->refresh(false);
    private TextView status;
    private EditText input;
    private LinearLayout rows;
    private ScrollView scroll;
    private Button verify, send, photo, voice;
    private JSONObject route, room;
    private boolean busy, ready, active;
    private volatile int historyLimit=30;
    private long nextProbe;
    private MediaRecorder recorder;
    private File recording;
    private MediaPlayer player;
    private final Runnable finishRecording=()->stopVoice(true);

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        File[] stale=getCacheDir().listFiles((d,n)->n.startsWith("secure-voice-") && n.endsWith(".m4a"));
        if (stale!=null) for (File file:stale) {
            if (file.lastModified()<System.currentTimeMillis()-300000) file.delete();
        }
        try { route=E2eeApi.route(getIntent(),getIntent().getStringExtra("channel")); }
        catch (Exception error) { finish(); return; }
        LinearLayout page=new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(12),dp(10),dp(12),dp(10));
        page.setBackgroundColor(Color.WHITE);
        Button back=button("Kembali");
        back.setOnClickListener(v->finish());
        page.addView(back);
        TextView title=new TextView(this);
        title.setText("Chat terenkripsi");
        title.setTextColor(Color.rgb(12,52,97));
        title.setTextSize(21);
        page.addView(title);
        status=new TextView(this);
        status.setTextColor(Color.DKGRAY);
        status.setText("Memeriksa perangkat…");
        page.addView(status);
        verify=button("Verifikasi kode keamanan");
        verify.setOnClickListener(v->verifyPeer());
        page.addView(verify);
        Button older=button("Riwayat sebelumnya");
        older.setOnClickListener(v->{ historyLimit+=30; refresh(false); });
        page.addView(older);
        scroll=new ScrollView(this);
        rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows);
        page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout attachments=new LinearLayout(this);
        photo=button("Foto"); voice=button("Rekam suara");
        attachments.addView(photo);attachments.addView(voice);page.addView(attachments);
        photo.setOnClickListener(v-> {
            Intent picker=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
            try {startActivityForResult(picker,10);} catch (Exception e) {status.setText("Pemilih foto tidak tersedia.");}
        });
        voice.setOnClickListener(v-> {if (recorder!=null) stopVoice(true); else startVoice();});
        LinearLayout composer=new LinearLayout(this);
        input=new EditText(this);input.setHint("Pesan…");input.setMaxLines(3);
        input.setTextColor(Color.BLACK);composer.addView(input,new LinearLayout.LayoutParams(0,-2,1));
        send=button("Kirim");composer.addView(send);page.addView(composer);
        send.setOnClickListener(v-> {
            String text=input.getText().toString().trim();
            if (text.isEmpty()) return;
            if (text.length()>4000) {status.setText("Pesan maksimal 4.000 karakter.");return;}
            try {submit(new JSONObject().put("type","text").put("text",text),true);}
            catch (Exception error) {status.setText("Pesan belum siap.");}
        });
        enable(false);
        setContentView(page);
        DriverResponsiveUi.apply(this);
    }

    @Override protected void onResume() {super.onResume();active=true;refresh(true);}
    @Override protected void onPause() {active=false;main.removeCallbacks(poll);stopVoice(false);super.onPause();}
    @Override protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        stopVoice(false);
        if (player!=null) player.release();
        super.onDestroy();
    }

    private void refresh(boolean probe) {
        if (!active || busy) return;
        busy=true;
        boolean probeNow=probe || android.os.SystemClock.elapsedRealtime()>nextProbe;
        if (probeNow) nextProbe=android.os.SystemClock.elapsedRealtime()+60000;
        E2eeEntry.IO.execute(()-> {
            String note="Riwayat tersimpan di perangkat.";
            boolean trusted=false;
            JSONObject current=null;
            List<JSONObject> history=java.util.Collections.emptyList();
            String uid="";
            try {
                E2eeApi api=new E2eeApi(this);uid=api.uid;
                try (E2eeLocalStore local=new E2eeLocalStore(this,uid)) {
                    String lookup=E2eeProtocol.hexHash(route.toString());
                    current=local.room(lookup);
                    if (probeNow || current==null || (probe && current.optJSONObject("peer_key")==null)) {
                        try {
                            JSONObject next=api.request(new JSONObject(route.toString()).put("action","probe"));
                            if (next.optBoolean("enabled")) {
                                String fingerprint=E2eeProtocol.fingerprint(local.identity);
                                if (current!=null && fingerprint.equals(current.optString("registered_device"))) {
                                    next.put("registered_device",fingerprint);
                                } else {
                                    try {
                                        E2eeSync.register(api,local);
                                        next.put("registered_device",fingerprint);
                                    } catch (E2eeApi.HttpFailure error) {
                                        if (error.status==409) note="Kunci perangkat berbeda dari akun yang terdaftar.";
                                        else throw error;
                                    }
                                }
                            }
                            local.saveRoom(lookup,next);
                            current=next;
                        } catch (Exception error) {note="Offline atau layanan belum tersedia. Riwayat lokal tetap dapat dibaca.";}
                    }
                    if (current!=null && current.optBoolean("enabled")) {
                        JSONObject advertised=current.optJSONObject("peer_key");
                        JSONObject pinned=local.pin(current.getString("peer"));
                        trusted=pinned!=null && (advertised==null || E2eeProtocol.fingerprint(advertised).equals(E2eeProtocol.fingerprint(pinned)));
                        boolean registered=E2eeProtocol.fingerprint(local.identity).equals(current.optString("registered_device"));
                        trusted=trusted && registered;
                        if (!registered) note="Identitas perangkat belum terdaftar. Hubungi dukungan jika berganti perangkat.";
                        else if (advertised==null && pinned==null) note="Minta lawan chat membuka chat aman untuk mendaftarkan perangkat.";
                        else if (!trusted) note="Bandingkan kode keamanan sebelum membuka atau mengirim pesan.";
                        try {
                            int waiting=E2eeSync.sync(this);
                            if (waiting>0) note="Ada pesan menunggu verifikasi kode keamanan.";
                        } catch (Exception ignored) { if (trusted) note="Belum tersambung. Pesan baru akan menunggu di perangkat."; }
                        history=local.messages(current.getString("room"),historyLimit);
                    } else if (current!=null) note="Chat aman belum aktif untuk percakapan ini.";
                }
            } catch (Exception error) {note="Chat aman belum bisa dibuka. Periksa sesi atau kunci perangkat.";}
            JSONObject nextRoom=current;
            List<JSONObject> messages=history;
            boolean permitted=trusted && current!=null && current.optBoolean("writable");
            String display=note, account=uid;
            main.post(()-> {
                busy=false;
                if (!active || isDestroyed()) return;
                room=nextRoom;
                status.setText(display);
                verify.setEnabled(room!=null && room.optJSONObject("peer_key")!=null);
                enable(permitted);
                render(messages,account);
                main.removeCallbacks(poll);
                main.postDelayed(poll,12000);
            });
        });
    }

    private void verifyPeer() {
        JSONObject current=room;
        if (current==null) return;
        JSONObject peer=current.optJSONObject("peer_key");
        if (peer==null) return;
        E2eeEntry.IO.execute(()-> {
            try {
                E2eeApi api=new E2eeApi(this);
                try (E2eeLocalStore local=new E2eeLocalStore(this,api.uid)) {
                    String mine=group(E2eeProtocol.fingerprint(local.identity));
                    String theirs=group(E2eeProtocol.fingerprint(peer));
                    main.post(()-> {
                        if (!active || isDestroyed()) return;
                        new AlertDialog.Builder(this).setTitle("Bandingkan kode keamanan")
                                .setMessage("Bandingkan melalui telepon atau secara langsung. Kode perangkat Anda harus sama dengan kode lawan chat yang terlihat di perangkat mereka, dan sebaliknya.\n\nPerangkat Anda\n"+mine+"\n\nLawan chat\n"+theirs)
                                .setNegativeButton("Batal",null).setPositiveButton("Kedua kode cocok",(d,w)-> {
                                    E2eeEntry.IO.execute(()-> {
                                        try (E2eeLocalStore store=new E2eeLocalStore(this,api.uid)) {
                                            store.confirm(current.getString("peer"),peer);
                                            main.post(()->refresh(true));
                                        } catch (Exception error) {
                                            main.post(()->status.setText("Identitas kontak berubah; pengiriman tetap dihentikan."));
                                        }
                                    });
                                }).show();
                    });
                }
            } catch (Exception error) { main.post(()->status.setText("Kode keamanan belum tersedia.")); }
        });
    }

    private String group(String value) {return value.replaceAll("(.{8})(?!$)","$1 ");}

    private void submit(JSONObject message,boolean clear) {
        JSONObject current=room;
        if (!ready || current==null) return;
        busy=true;
        enable(false);
        E2eeEntry.IO.execute(()-> {
            try {
                String note=E2eeSync.queue(this,route,current,message);
                E2eeWorker.refresh(this,true);
                main.post(()-> {
                    if (clear) input.setText("");
                    status.setText(note);
                });
            } catch (Exception error) {
                main.post(()->status.setText("Pesan belum tersimpan. Periksa kode keamanan dan coba kembali."));
            } finally {main.post(()-> {busy=false; refresh(false);});}
        });
    }

    private void render(List<JSONObject> messages,String uid) {
        if (room==null) return;
        String roomId=room.optString("room");
        boolean bottom=!scroll.canScrollVertically(1);
        rows.removeAllViews();
        for (JSONObject item:messages) {
            String type=item.optString("type");
            boolean own=uid.equals(item.optString("author"));
            String caption="text".equals(type)?item.optString("text"):"voice".equals(type)?"Putar pesan suara":"Lihat foto";
            TextView line=new TextView(this);
            line.setText(caption+(item.optBoolean("failed")?"  ·  Tidak terkirim":item.optBoolean("pending")?"  ·  Menunggu kirim":""));
            line.setTextColor(Color.rgb(16,41,70));line.setTextSize(16);
            line.setPadding(dp(10),dp(9),dp(10),dp(9));
            line.setBackgroundColor(own?0xffd9ecff:0xfff0f2f5);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
            lp.gravity=own?Gravity.END:Gravity.START;lp.topMargin=dp(4);
            rows.addView(line,lp);
            if (!"text".equals(type)) line.setOnClickListener(v->viewAttachment(roomId,item,uid));
        }
        if (bottom) scroll.post(()->scroll.fullScroll(ScrollView.FOCUS_DOWN));
    }

    private void viewAttachment(String roomId,JSONObject row,String uid) {
        E2eeEntry.IO.execute(()-> {
            try (E2eeLocalStore local=new E2eeLocalStore(this,uid)) {
                byte[] bytes=local.attachment(roomId,row.getString("id"),row.getString("author"));
                if (bytes==null) return;
                if ("image".equals(row.optString("type"))) {
                    BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=2;
                    Bitmap image=BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
                    if (image!=null) main.post(()-> {
                        if (!active || isDestroyed()) return;
                        ImageView view=new ImageView(this);view.setAdjustViewBounds(true);view.setImageBitmap(image);
                        AlertDialog dialog=new AlertDialog.Builder(this).setView(view).setPositiveButton("Tutup",null).create();
                        dialog.show();
                        if (dialog.getWindow()!=null) dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
                    });
                } else main.post(()->play(bytes));
            } catch (Exception error) {main.post(()->status.setText("Lampiran belum dapat dibuka."));}
        });
    }

    private void play(byte[] bytes) {
        if (!active || isDestroyed()) return;
        try {
            if (player!=null) player.release();
            player=new MediaPlayer();
            player.setDataSource(new MediaDataSource() {
                @Override public int readAt(long pos,byte[] target,int offset,int count) {
                    if (pos>=bytes.length) return -1;
                    int n=Math.min(count,bytes.length-(int)pos);System.arraycopy(bytes,(int)pos,target,offset,n);return n;
                }
                @Override public long getSize(){return bytes.length;}
                @Override public void close(){}
            });
            player.setOnPreparedListener(MediaPlayer::start);
            player.prepareAsync();
        } catch (Exception error) {status.setText("Pesan suara belum dapat diputar.");}
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request!=10 || result!=RESULT_OK || data==null || data.getData()==null) return;
        Uri uri=data.getData();
        E2eeEntry.IO.execute(()-> {
            try (InputStream in=getContentResolver().openInputStream(uri)) {
                if (in==null) throw new IllegalArgumentException();
                byte[] raw=read(in,8000000);
                BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
                BitmapFactory.decodeByteArray(raw,0,raw.length,bounds);
                if (bounds.outWidth<=0 || bounds.outHeight<=0) throw new IllegalArgumentException();
                BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=1;
                while (Math.max(bounds.outWidth,bounds.outHeight)/options.inSampleSize>1600) options.inSampleSize*=2;
                Bitmap image=BitmapFactory.decodeByteArray(raw,0,raw.length,options);
                if (image==null) throw new IllegalArgumentException();
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                try { if (!image.compress(Bitmap.CompressFormat.JPEG,85,out)) throw new IllegalArgumentException(); }
                finally {image.recycle();}
                byte[] bytes=out.toByteArray();
                if (bytes.length>E2eeProtocol.MAX_ATTACHMENT) throw new IllegalArgumentException();
                JSONObject attachment=new JSONObject().put("type","image").put("data",E2eeProtocol.b64(bytes));
                main.post(()->submit(attachment,false));
            } catch (Exception error) {main.post(()->status.setText("Pilih foto yang dapat dibaca dan berukuran lebih kecil."));}
        });
    }

    private void startVoice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},11);return;
        }
        try {
            recording=File.createTempFile("secure-voice-",".m4a",getCacheDir());
            recorder=new MediaRecorder();recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioSamplingRate(16000);recorder.setAudioEncodingBitRate(32000);recorder.setAudioChannels(1);
            recorder.setOutputFile(recording.getAbsolutePath());recorder.setMaxDuration(75000);
            recorder.setOnInfoListener((m,what,extra)-> {if (what==MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) main.post(finishRecording);});
            recorder.prepare();recorder.start();
            voice.setText("Kirim rekaman");
        } catch (Exception error) {stopVoice(false);status.setText("Mikrofon belum tersedia.");}
    }

    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] result) {
        super.onRequestPermissionsResult(request,permissions,result);
        if (request==11 && result.length>0 && result[0]==PackageManager.PERMISSION_GRANTED && ready) startVoice();
    }

    private void stopVoice(boolean sendRecording) {
        if (recorder==null) return;
        boolean valid=false;
        try {recorder.stop();valid=true;} catch (RuntimeException ignored) {}
        finally {recorder.release();recorder=null;}
        voice.setText("Rekam suara");
        File audio=recording;recording=null;
        if (audio==null) return;
        if (!valid || !sendRecording || !ready) {audio.delete();return;}
        E2eeEntry.IO.execute(()-> {
            try (InputStream in=new FileInputStream(audio)) {
                JSONObject attachment=new JSONObject().put("type","voice")
                        .put("data",E2eeProtocol.b64(read(in,E2eeProtocol.MAX_ATTACHMENT)));
                main.post(()->submit(attachment,false));
            } catch (Exception error) {main.post(()->status.setText("Rekaman belum dapat dibaca."));}
            finally {audio.delete();}
        });
    }

    private byte[] read(InputStream input,int limit) throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] data=new byte[8192];int n;
        while ((n=input.read(data))!=-1) {
            if (out.size()+n>limit) throw new IllegalArgumentException();
            out.write(data,0,n);
        }
        return out.toByteArray();
    }

    private Button button(String label) {Button b=new Button(this);b.setText(label);b.setAllCaps(false);return b;}
    private int dp(int n) {return Math.round(n*getResources().getDisplayMetrics().density);}
    private void enable(boolean value) {ready=value;send.setEnabled(value);photo.setEnabled(value);voice.setEnabled(value);}
}
