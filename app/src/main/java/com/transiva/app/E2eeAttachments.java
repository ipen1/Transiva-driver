package com.transiva.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaDataSource;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Opens local encrypted attachments for one room while its original view is attached. */
final class E2eeAttachments {
    private static final ExecutorService IO = Executors.newFixedThreadPool(2);
    private static final ExecutorService THUMBNAILS = Executors.newSingleThreadExecutor();

    private final Activity host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean active;
    private volatile int generation;
    private MediaPlayer audio;
    private E2eeVoiceBubble audioButton;
    private E2eeApi audioOwner;
    private boolean prepared;
    private final Runnable playback=this::updateProgress;

    E2eeAttachments(Activity host) {
        this.host = host;
    }

    void attach() {
        active = true;
    }

    void detach() {
        active = false;
        generation++;
        stopAudio();
    }

    private boolean canDisplay(E2eeApi owner, int requestGeneration) {
        return active && generation == requestGeneration && owner.isCurrent();
    }

    boolean addMedia(LinearLayout container,JSONObject message,boolean mine,E2eeApi owner,E2eeVoiceDrafts drafts) {
        if (!E2eeEntry.secureRow(message)) return false;
        String type = message.optString("type");
        if (!"image".equals(type) && !"voice".equals(type)) return false;
        if ("voice".equals(type)) {
            E2eeVoiceBubble voice = new E2eeVoiceBubble(host,message,mine);
            voice.setOnClickListener(view -> toggleVoice(message,voice,owner));
            container.addView(voice,new LinearLayout.LayoutParams(-2,-2));
            if (mine && "failed".equals(message.optString("secure_state"))) {
                TextView retry=new TextView(host);
                retry.setText("Kirim ulang rekaman");
                retry.setTextSize(11);
                retry.setTextColor(0xffffffff);
                retry.setPadding(dp(4),dp(4),dp(4),dp(4));
                retry.setOnClickListener(view->drafts.retryFailed(message));
                container.addView(retry,new LinearLayout.LayoutParams(-2,-2));
            }
            return true;
        }
        TextView open = new TextView(host);
        open.setTextSize(14);
        open.setPadding(dp(6), dp(5), dp(6), dp(5));
        if (mine) open.setTextColor(0xffffffff);
        open.setText("Ketuk untuk lihat HD");
        open.setOnClickListener(view -> openPhoto(message, owner));
        ImageView preview = ChatPhotoTile.image(host);
        container.addView(preview, ChatPhotoTile.imageSize(host));
        preview.setContentDescription("Buka foto terenkripsi");
        preview.setOnClickListener(view -> openPhoto(message, owner));
        loadThumbnail(message, preview, owner);
        container.addView(open, new LinearLayout.LayoutParams(-2, -2));
        return true;
    }

    private void loadThumbnail(JSONObject message, ImageView target, E2eeApi owner) {
        if (owner == null) return;
        final int requestGeneration = generation;
        THUMBNAILS.execute(() -> {
            if (!canDisplay(owner, requestGeneration)) return;
            try (E2eeLocalStore local = new E2eeLocalStore(host, owner.uid)) {
                byte[] bytes = local.attachment(message.getString("secure_room"),
                        message.getString("secure_message_id"), message.getString("author"));
                if (bytes == null) return;
                Bitmap bitmap = decodePhoto(bytes, 420);
                main.post(() -> {
                    if (canDisplay(owner, requestGeneration) && target.isAttachedToWindow() && bitmap != null) {
                        target.setImageBitmap(bitmap);
                    }
                });
            } catch (Exception unavailable) { /* The full image can still be opened from the label. */ }
        });
    }

    private static Bitmap decodePhoto(byte[] bytes, int maxSize) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        BitmapFactory.Options sample = new BitmapFactory.Options();
        sample.inSampleSize = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / sample.inSampleSize > maxSize) sample.inSampleSize *= 2;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, sample);
    }

    private void openPhoto(JSONObject message,E2eeApi owner) {
        read(message,owner,bytes -> {
            Bitmap bitmap=decodePhoto(bytes,2048);
            return () -> {
                if (bitmap==null) return;
                ImageView view=new ImageView(host);
                view.setAdjustViewBounds(true);
                view.setImageBitmap(bitmap);
                AlertDialog dialog=new AlertDialog.Builder(host).setView(view)
                        .setPositiveButton("Tutup",null).create();
                dialog.show();
                if (dialog.getWindow()!=null) dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            };
        });
    }

    private void toggleVoice(JSONObject message,E2eeVoiceBubble voice,E2eeApi owner) {
        if (audioButton==voice && prepared) {
            try {
                if (audio.isPlaying()) {
                    audio.pause();
                    voice.setPlaying(false);
                } else {
                    audio.start();
                    voice.setPlaying(true);
                    main.removeCallbacks(playback);
                    main.post(playback);
                }
            } catch (RuntimeException invalid) { stopAudio(); }
            return;
        }
        if (audioButton==voice) return;
        read(message,owner,bytes -> () -> play(bytes,voice,owner,generation));
    }

    private interface Open { Runnable show(byte[] bytes); }

    private void read(JSONObject message,E2eeApi owner,Open open) {
        if (owner==null) return;
        int requestGeneration=generation;
        IO.execute(() -> {
            if (!canDisplay(owner,requestGeneration)) return;
            try (E2eeLocalStore local=new E2eeLocalStore(host,owner.uid)) {
                owner.requireCurrent();
                byte[] bytes=local.attachment(message.getString("secure_room"),
                        message.getString("secure_message_id"),message.getString("author"));
                if (bytes==null) return;
                Runnable result=open.show(bytes);
                main.post(() -> { if (canDisplay(owner,requestGeneration)) result.run(); });
            } catch (Exception failure) {
                main.post(() -> {
                    if (canDisplay(owner,requestGeneration)) Toast.makeText(host,"Lampiran belum bisa dibuka.",Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    private void play(byte[] bytes, E2eeVoiceBubble button, E2eeApi owner, int requestGeneration) {
        stopAudio();
        audio = new MediaPlayer();
        audioButton = button;
        audioOwner=owner;
        try {
            audio.setDataSource(new MediaDataSource() {
                @Override public int readAt(long position, byte[] buffer, int offset, int size) {
                    if (position < 0 || position >= bytes.length) return -1;
                    int count = Math.min(size, bytes.length - (int) position);
                    System.arraycopy(bytes, (int) position, buffer, offset, count);
                    return count;
                }
                @Override public long getSize() { return bytes.length; }
                @Override public void close() { /* Content lives only in memory. */ }
            });
            audio.setOnPreparedListener(player -> {
                if (player!=audio || !canDisplay(owner,requestGeneration)) return;
                prepared=true;
                player.start();
                button.setPlaying(true);
                main.post(playback);
            });
            audio.setOnCompletionListener(player -> { if (player==audio) stopAudio(); });
            audio.setOnErrorListener((player, what, extra) -> { if (player==audio) stopAudio(); return true; });
            audio.prepareAsync();
        } catch (Exception error) { stopAudio(); }
    }

    private void updateProgress() {
        if (!prepared || audio==null || audioButton==null) return;
        if (audioOwner==null || !audioOwner.isCurrent()) { stopAudio(); return; }
        try {
            audioButton.progress(audio.getCurrentPosition(),audio.getDuration());
            if (audio.isPlaying()) main.postDelayed(playback,110);
        } catch (RuntimeException invalid) { stopAudio(); }
    }

    private void stopAudio() {
        if (audio == null) return;
        audio.release();
        audio = null;
        main.removeCallbacks(playback);
        prepared=false;
        if (audioButton!=null) audioButton.reset();
        audioButton=null;
        audioOwner=null;
    }

    private int dp(int value) {
        return Math.round(value * host.getResources().getDisplayMetrics().density);
    }
}
