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
    private TextView audioButton;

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

    boolean addMedia(LinearLayout container, JSONObject message, boolean mine, E2eeApi owner) {
        if (!E2eeEntry.secureRow(message)) return false;
        String type = message.optString("type");
        if (!"image".equals(type) && !"voice".equals(type)) return false;
        TextView open = new TextView(host);
        open.setTextSize(14);
        open.setPadding(dp(6), dp(5), dp(6), dp(5));
        if (mine) open.setTextColor(0xffffffff);
        boolean image = "image".equals(type);
        open.setText(image ? "Ketuk untuk lihat HD" : "Putar pesan suara");
        open.setOnClickListener(view -> openAttachment(message, type, open, owner));
        if (image) {
            ImageView preview = ChatPhotoTile.image(host);
            container.addView(preview, ChatPhotoTile.imageSize(host));
            preview.setContentDescription("Buka foto terenkripsi");
            preview.setOnClickListener(view -> openAttachment(message, type, open, owner));
            loadThumbnail(message, preview, owner);
        }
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

    private void openAttachment(JSONObject message, String type, TextView button, E2eeApi owner) {
        if (audioButton == button) {
            stopAudio();
            return;
        }
        if (owner == null) return;
        final int requestGeneration = generation;
        IO.execute(() -> {
            if (!canDisplay(owner, requestGeneration)) return;
            try (E2eeLocalStore local = new E2eeLocalStore(host, owner.uid)) {
                owner.requireCurrent();
                byte[] bytes = local.attachment(message.getString("secure_room"),
                        message.getString("secure_message_id"), message.getString("author"));
                if (bytes == null) return;
                if ("image".equals(type)) {
                    Bitmap bitmap = decodePhoto(bytes, 2048);
                    main.post(() -> {
                        if (bitmap == null || !canDisplay(owner, requestGeneration)) return;
                        ImageView view = new ImageView(host);
                        view.setAdjustViewBounds(true);
                        view.setImageBitmap(bitmap);
                        AlertDialog dialog = new AlertDialog.Builder(host).setView(view)
                                .setPositiveButton("Tutup", null).create();
                        dialog.show();
                        if (dialog.getWindow() != null) dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
                    });
                } else {
                    main.post(() -> {
                        if (canDisplay(owner, requestGeneration)) play(bytes, button, owner, requestGeneration);
                    });
                }
            } catch (Exception failure) {
                main.post(() -> {
                    if (canDisplay(owner, requestGeneration)) Toast.makeText(host, "Lampiran belum bisa dibuka.", Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    private void play(byte[] bytes, TextView button, E2eeApi owner, int requestGeneration) {
        stopAudio();
        audio = new MediaPlayer();
        audioButton = button;
        audioButton.setText("Hentikan pesan suara");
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
                if (player == audio && canDisplay(owner, requestGeneration)) player.start();
            });
            audio.setOnCompletionListener(player -> stopAudio());
            audio.setOnErrorListener((player, what, extra) -> { stopAudio(); return true; });
            audio.prepareAsync();
        } catch (Exception error) { stopAudio(); }
    }

    private void stopAudio() {
        if (audio == null) return;
        audio.release();
        audio = null;
        if (audioButton != null) audioButton.setText("Putar pesan suara");
        audioButton = null;
    }

    private int dp(int value) {
        return Math.round(value * host.getResources().getDisplayMetrics().density);
    }
}
