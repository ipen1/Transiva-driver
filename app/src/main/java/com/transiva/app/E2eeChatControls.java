package com.transiva.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class E2eeChatControls {
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private static final ConcurrentHashMap<String,Integer> TRANSFERS=new ConcurrentHashMap<>();
    private static final java.util.Map<String,java.util.Set<ProgressBar>> PROGRESS_VIEWS=new java.util.HashMap<>();
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    static final String PRIVATE_PREVIEW="Pesan terenkripsi baru";

    private final Activity host;
    private final Button newest;
    private final ScrollView scroll;
    private int unread;

    E2eeChatControls(Activity host,LinearLayout page,ScrollView scroll,TextView banner) {
        this.host=host;
        this.scroll=scroll;
        newest=new Button(host);
        newest.setAllCaps(false);
        newest.setMinHeight(ChatRoomUi.dp(host,48));
        newest.setGravity(Gravity.CENTER);
        newest.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        newest.setVisibility(View.GONE);
        newest.setOnClickListener(view -> { reset(); ChatRoomUi.followLatest(scroll); });
        page.addView(newest,page.indexOfChild(scroll)+1,new LinearLayout.LayoutParams(-1,-2));
        int bannerIndex=page.indexOfChild(banner);
        if (bannerIndex>=0) {
            page.removeViewAt(bannerIndex);
            LinearLayout tools=new LinearLayout(host);
            tools.setGravity(Gravity.CENTER_VERTICAL);
            tools.addView(banner,new LinearLayout.LayoutParams(0,-2,1));
            Button privacy=new Button(host);
            privacy.setText("Privasi");
            privacy.setAllCaps(false);
            privacy.setContentDescription("Pengaturan privasi chat");
            privacy.setMinHeight(ChatRoomUi.dp(host,48));
            privacy.setOnClickListener(view -> {
                try { privacy(new E2eeApi(host)); }
                catch (Exception unavailable) { Toast.makeText(host,"Sesi chat belum siap.",Toast.LENGTH_SHORT).show(); }
            });
            tools.addView(privacy,new LinearLayout.LayoutParams(-2,-2));
            page.addView(tools,bannerIndex,new LinearLayout.LayoutParams(-1,-2));
        }
    }

    private void privacy(E2eeApi account) {
        new AlertDialog.Builder(host).setTitle("Pratinjau notifikasi chat")
                .setSingleChoiceItems(new String[]{PRIVATE_PREVIEW,"Tampilkan ringkasan isi pesan"},
                        showPreview(host,account.uid)?1:0,(dialog,choice) -> {
                            if (account.isCurrent()) {
                                host.getSharedPreferences("secure_chat_privacy",Context.MODE_PRIVATE)
                                        .edit().putBoolean(account.uid,choice==1).apply();
                                if (choice==0) hideExistingPreviews(account.uid);
                            }
                            dialog.dismiss();
                        })
                .setNegativeButton("Tutup",null).show();
    }

    private void hideExistingPreviews(String uid) {
        android.app.NotificationManager manager=host.getSystemService(android.app.NotificationManager.class);
        if (manager==null) return;
        for (android.service.notification.StatusBarNotification item:manager.getActiveNotifications()) {
            if (uid.equals(item.getNotification().extras.getString("transiva_e2ee_owner"))) manager.cancel(item.getId());
        }
    }

    static boolean showPreview(Context context,String uid) {
        return context.getSharedPreferences("secure_chat_privacy",Context.MODE_PRIVATE).getBoolean(uid,false);
    }

    void newMessages(int count,boolean atBottom) {
        if (atBottom || count<=0) return;
        unread+=count;
        newest.setText(unread+" pesan baru ↓");
        newest.setVisibility(View.VISIBLE);
    }

    void onScroll() { if (!scroll.canScrollVertically(1)) reset(); }

    void reset() {
        unread=0;
        newest.setVisibility(View.GONE);
    }

    static String label(JSONObject room,boolean ready,boolean legacy,boolean changed,boolean transfer,boolean online) {
        if (room!=null && room.optBoolean("staff_chat")) {
            return room.optBoolean("staff_chat_read_only") ? "Staf · chat pesanan ini hanya dapat dibaca"
                    : "Staf · chat tanpa enkripsi end-to-end";
        }
        if (transfer) return "Verifikasi HP ini · ketuk untuk pulihkan chat";
        if (changed) return "Identitas kontak berubah · ketuk untuk periksa";
        if (room!=null && room.optBoolean("secure_paused")) return "Pengiriman chat aman dijeda";
        if (room!=null && room.has("writable") && !room.optBoolean("writable")) return "Percakapan ditutup · riwayat tersedia";
        if (legacy) return "Mode cadangan · chat tanpa enkripsi end-to-end";
        if (!online) return ready ? "Offline · pesan aman masuk antrean" : "Offline · riwayat lokal tersedia";
        if (ready) return "Pesan baru terlindungi enkripsi end-to-end";
        if (room!=null && room.optBoolean("enabled") && room.optString("registered_device").isEmpty()) return "Menyiapkan perangkat chat ini…";
        return room!=null && room.optBoolean("enabled") ? "Menunggu perangkat kontak siap" : "Menyiapkan chat terenkripsi…";
    }

    static boolean online(Context context) {
        ConnectivityManager manager=context.getSystemService(ConnectivityManager.class);
        if (manager==null) return true;
        try {
            Network network=manager.getActiveNetwork();
            NetworkCapabilities capabilities=network==null?null:manager.getNetworkCapabilities(network);
            return capabilities!=null && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (SecurityException unavailable) { return true; }
    }

    static int receiptRank(String state) {
        if ("queued".equals(state)) return 0;
        if ("failed".equals(state)) return 1;
        return "3".equals(state)?4:"2".equals(state)?3:2;
    }

    static String safeError(Exception failure) {
        return failure instanceof IllegalArgumentException || failure instanceof SecurityException
                ? failure.getMessage() : "Pesan terenkripsi belum dapat disimpan. Coba lagi.";
    }

    static String transferKey(String uid,String id) { return uid+":"+id; }

    static void transfer(String key,Integer progress) {
        Integer previous=progress==null?TRANSFERS.remove(key):TRANSFERS.put(key,progress);
        if (java.util.Objects.equals(previous,progress)) return;
        MAIN.post(() -> {
            java.util.Set<ProgressBar> views=PROGRESS_VIEWS.get(key);
            if (views!=null) for (ProgressBar view:views) renderProgress(view,TRANSFERS.get(key));
        });
    }

    private static void renderProgress(ProgressBar bar,Integer value) {
        bar.setVisibility(value==null?View.GONE:View.VISIBLE);
        if (value!=null) {
            bar.setProgress(value);
            bar.setContentDescription("Mengunggah lampiran · "+value+"%");
        }
    }

    static void row(Activity host,View row,String state,JSONObject message,E2eeApi owner,JSONObject room,Runnable refresh) {
        if (!(row instanceof LinearLayout) || owner==null) return;
        LinearLayout container=(LinearLayout)row;
        String type=message.optString("type");
        String id=message.optString("secure_message_id");
        if ("queued".equals(state) && isAttachment(type)) {
            ProgressBar progress=new ProgressBar(host,null,android.R.attr.progressBarStyleHorizontal);
            progress.setMax(100);
            progress.setVisibility(View.GONE);
            container.addView(progress,new LinearLayout.LayoutParams(ChatRoomUi.dp(host,108),ChatRoomUi.dp(host,8)));
            String key=transferKey(owner.uid,id);
            View.OnAttachStateChangeListener listener=new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View view) {
                    java.util.Set<ProgressBar> bars=PROGRESS_VIEWS.get(key);
                    if (bars==null) {
                        bars=new java.util.HashSet<>();
                        PROGRESS_VIEWS.put(key,bars);
                    }
                    bars.add(progress);
                    renderProgress(progress,TRANSFERS.get(key));
                }
                @Override public void onViewDetachedFromWindow(View view) {
                    java.util.Set<ProgressBar> bars=PROGRESS_VIEWS.get(key);
                    if (bars!=null && bars.remove(progress) && bars.isEmpty()) PROGRESS_VIEWS.remove(key);
                }
            };
            progress.addOnAttachStateChangeListener(listener);
            if (progress.isAttachedToWindow()) listener.onViewAttachedToWindow(progress);
        }
        if (!"failed".equals(state)) return;
        TextView retry=new TextView(host);
        retry.setText("Coba kirim lagi");
        retry.setTextSize(12);
        retry.setGravity(Gravity.CENTER);
        retry.setMinHeight(ChatRoomUi.dp(host,48));
        retry.setPadding(ChatRoomUi.dp(host,10),0,ChatRoomUi.dp(host,10),0);
        int mode=host.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        retry.setTextColor(mode==Configuration.UI_MODE_NIGHT_YES?Color.WHITE:0xff174a80);
        retry.setFocusable(true);
        container.addView(retry,new LinearLayout.LayoutParams(-2,-2));
        retry.setOnClickListener(view -> {
            if (!owner.isCurrent() || room==null || !room.optBoolean("writable") || room.optJSONObject("peer_key")==null) {
                Toast.makeText(host,"Pengiriman dijeda. Periksa status percakapan.",Toast.LENGTH_SHORT).show();
                return;
            }
            retry.setEnabled(false);
            IO.execute(() -> {
                boolean queued=false;
                try (E2eeLocalStore local=new E2eeLocalStore(host,owner.uid)) {
                    owner.requireCurrent();
                    String peer=room.getString("peer");
                    String fingerprint=E2eeProtocol.fingerprint(room.getJSONObject("peer_key"));
                    JSONObject pinned=local.pin(peer);
                    if (pinned!=null && fingerprint.equals(E2eeProtocol.fingerprint(pinned))) {
                        queued=local.retry(message.getString("secure_room"),id,owner.uid,fingerprint);
                    }
                    if (queued) E2eeWorker.refresh(host,true);
                } catch (Exception unavailable) { /* The persisted queue can resume on the next refresh. */ }
                boolean accepted=queued;
                MAIN.post(() -> {
                    if (host.isDestroyed() || !owner.isCurrent()) return;
                    retry.setEnabled(true);
                    if (accepted) refresh.run();
                    else Toast.makeText(host,"Antrean asli tidak tersedia. Periksa kontak lalu buat pesan baru.",Toast.LENGTH_LONG).show();
                });
            });
        });
    }

    private static boolean isAttachment(String type) { return "image".equals(type) || "voice".equals(type); }
}
