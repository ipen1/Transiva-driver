package com.transiva.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaDataSource;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class E2eeEntry implements View.OnAttachStateChangeListener {
    private static final ExecutorService IO = Executors.newFixedThreadPool(2);
    private static final ExecutorService THUMBNAILS = Executors.newSingleThreadExecutor();
    private static final java.util.Set<E2eeEntry> OPEN = new java.util.HashSet<>();
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final String SECURE = "Pesan baru di percakapan ini dilindungi enkripsi end-to-end";
    private static final String CHECKING = "Menyiapkan chat terenkripsi…";
    private static final String LEGACY = "Mode cadangan • chat ini tanpa enkripsi end-to-end";

    interface Renderer { void add(JSONObject message); }

    private final Activity host;
    private final LinearLayout rows;
    private final ScrollView scroll;
    private final TextView banner;
    private final Renderer renderer;
    private final Intent context;
    private final String kind;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Rendered> displayed = new LinkedHashMap<>();
    private final Runnable tick = this::refresh;
    private final Runnable visibleRead = this::reportVisible;
    private final java.util.Set<String> queuedSeen = new java.util.HashSet<>();
    private final android.view.ViewTreeObserver.OnScrollChangedListener earlierScroll = () -> {
        loadEarlierOnScroll();
        scheduleVisible();
    };
    private final android.view.ViewTreeObserver.OnWindowFocusChangeListener focusChanged = focused -> scheduleVisible();
    private volatile E2eeApi session;
    private volatile JSONObject route;
    private volatile JSONObject room;
    private String registered = "";
    private String historyRoom = "";
    private long nextProbe;
    private volatile boolean active;
    private boolean working;
    private boolean pendingSend;
    private volatile boolean legacy;
    private volatile boolean blocked;
    private boolean started;
    private int historyLimit = 60;
    private int lastScroll;
    private boolean hasOlder;
    private boolean loadingOlder;
    private volatile int generation;
    private MediaPlayer audio;
    private TextView audioButton;

    private static final class Rendered {
        final View view;
        final String state;
        final String author;
        final String id;

        Rendered(View view, String state, String author, String id) {
            this.view = view;
            this.state = state;
            this.author = author;
            this.id = id;
        }
    }

    static E2eeEntry attach(Activity host, LinearLayout page, ScrollView scroll, LinearLayout rows,
                            String kind, Renderer renderer) {
        return new E2eeEntry(host, page, scroll, rows, host.getIntent(), kind, renderer);
    }

    static E2eeEntry barber(Activity host, LinearLayout page, ScrollView scroll, LinearLayout rows,
                            long order, Renderer renderer) {
        return new E2eeEntry(host, page, scroll, rows, new Intent().putExtra("order_id", order), "barber", renderer);
    }

    private E2eeEntry(Activity host, LinearLayout page, ScrollView scroll, LinearLayout rows,
                      Intent context, String kind, Renderer renderer) {
        this.host = host;
        this.rows = rows;
        this.scroll = scroll;
        this.context = context;
        this.kind = kind;
        this.renderer = renderer;
        banner = new TextView(host);
        banner.setText(CHECKING);
        banner.setTextSize(11);
        banner.setGravity(Gravity.CENTER);
        banner.setPadding(dp(12), dp(7), dp(12), dp(7));
        int index = page.indexOfChild(scroll);
        page.addView(banner, index < 0 ? Math.min(1, page.getChildCount()) : index,
                new LinearLayout.LayoutParams(-1, -2));
        banner.addOnAttachStateChangeListener(this);
    }

    static void onIncoming() {
        UI.post(() -> {
            for (E2eeEntry chat : OPEN) {
                if (!chat.secureActive()) continue;
                chat.main.removeCallbacks(chat.tick);
                chat.main.post(chat.tick);
            }
        });
    }

    @Override public void onViewAttachedToWindow(View view) {
        OPEN.add(this);
        scroll.getViewTreeObserver().addOnScrollChangedListener(earlierScroll);
        scroll.getViewTreeObserver().addOnWindowFocusChangeListener(focusChanged);
        active = true;
        main.post(tick);
    }

    @Override public void onViewDetachedFromWindow(View view) {
        OPEN.remove(this);
        if (scroll.getViewTreeObserver().isAlive()) {
            scroll.getViewTreeObserver().removeOnScrollChangedListener(earlierScroll);
            scroll.getViewTreeObserver().removeOnWindowFocusChangeListener(focusChanged);
        }
        active = false;
        generation++;
        main.removeCallbacks(tick);
        main.removeCallbacks(visibleRead);
        stopAudio();
    }

    private void loadEarlierOnScroll() {
        int y = scroll.getScrollY();
        boolean movingUp = y < lastScroll;
        lastScroll = y;
        if (!active || !hasOlder || loadingOlder || !movingUp || y > dp(48)) return;
        loadingOlder = true;
        historyLimit += 60;
        main.removeCallbacks(tick);
        main.post(tick);
    }

    boolean usesLegacy() {
        return legacy && current();
    }

    boolean secureActive() {
        JSONObject state = room;
        return current() && state != null && state.optBoolean("enabled");
    }

    private boolean current() {
        return session != null && session.isCurrent();
    }

    private void refresh() {
        if (!active || host.isFinishing() || host.isDestroyed()) return;
        main.removeCallbacks(tick);
        if (working || pendingSend || banner.getWindowVisibility() != View.VISIBLE) {
            main.postDelayed(tick, 2500);
            return;
        }

        if (!current()) {
            if (session != null) {
                for (Rendered row : displayed.values()) rows.removeView(row.view);
                displayed.clear();
                room = null;
                historyRoom = "";
                legacy = false;
                blocked = true;
                banner.setText("Sesi berubah. Buka ulang percakapan.");
                return;
            }
            try {
                session = new E2eeApi(host);
                route = E2eeApi.route(context, kind);
            } catch (Exception unavailable) {
                banner.setText("Chat belum siap. Buka ulang percakapan.");
                return;
            }
        }

        working = true;
        final E2eeApi owner = session;
        final JSONObject previous = room;
        final int requestGeneration = generation;
        final boolean paginate = loadingOlder;
        final int limit = historyLimit;
        final boolean probe = !started || SystemClock.elapsedRealtime() >= nextProbe;
        final String priorRegistration = registered;
        final String priorHistoryRoom = historyRoom;
        IO.execute(() -> {
            JSONObject state = previous;
            String localRoom = priorHistoryRoom;
            String enrollment = priorRegistration;
            List<JSONObject> items = null;
            boolean keyChanged = false;
            boolean probeOk = false;
            boolean ready = false;
            try {
                owner.requireCurrent();
                if (state == null) {
                    try (E2eeLocalStore local = new E2eeLocalStore(host, owner.uid)) {
                        state = local.room(cacheKey());
                        if (state != null) {
                            localRoom = state.optString("room");
                            postLocal(owner, state, localRoom, requestGeneration, limit);
                        }
                    }
                }
                if (probe) {
                    JSONObject result = owner.request(new JSONObject(route.toString()).put("action", "probe"));
                    if (!result.has("enabled")) throw new IllegalStateException("Kebijakan chat belum tersedia.");
                    if (result.optBoolean("enabled") && !owner.uid.equals(result.optString("self"))) {
                        throw new SecurityException("Akun chat berubah.");
                    }
                    state = result;
                    probeOk = true;
                }
                try (E2eeLocalStore local = new E2eeLocalStore(host, owner.uid)) {
                    if (state != null && state.optBoolean("enabled")) {
                        state = new JSONObject(state.toString());
                        localRoom = state.getString("room");
                        String ownFingerprint = E2eeProtocol.fingerprint(local.identity);
                        if (!probeOk && ownFingerprint.equals(state.optString("registered_device"))) {
                            enrollment = ownFingerprint;
                        }
                        if (!ownFingerprint.equals(enrollment) && probeOk) {
                            E2eeSync.register(owner, local);
                            enrollment = ownFingerprint;
                        }
                        try {
                            ready = prepareKeys(local, state, enrollment);
                        } catch (SecurityException changed) {
                            keyChanged = true;
                        }
                        if (probeOk) {
                            owner.requireCurrent();
                            local.saveRoom(cacheKey(), state);
                        }
                    } else if (probeOk) {
                        // Clear online fallback from the offline cache. A failed probe never permits legacy sends.
                        local.saveRoom(cacheKey(), new JSONObject().put("room", localRoom));
                    }
                }
            } catch (Exception unavailable) {
                // A known secure room can still display local history and queue for a previously pinned device.
            }

            if (state != null && state.optBoolean("enabled")) {
                try {
                    if (!keyChanged && !enrollment.isEmpty()) E2eeSync.sync(host, owner);
                } catch (Exception offline) { /* Local history remains available. */ }
            }
            if (!localRoom.isEmpty()) {
                try (E2eeLocalStore local = new E2eeLocalStore(host, owner.uid)) {
                    if (!ready && !keyChanged && !enrollment.isEmpty() && state != null && state.optBoolean("enabled")) {
                        try { ready = prepareKeys(local, state, enrollment); }
                        catch (SecurityException changed) { keyChanged = true; }
                    }
                    items = local.messages(localRoom, limit + 1);
                    if (state != null) E2eeSync.statuses(owner,local,state.optString("peer"),items);
                } catch (Exception unavailable) { /* Retry on the next refresh. */ }
            }

            final String savedRoom = localRoom;
            final JSONObject result = state;
            final List<JSONObject> history = items;
            final String device = enrollment;
            final boolean fresh = probeOk;
            final boolean trustChanged = keyChanged;
            final boolean keysReady = ready;
            main.post(() -> {
                working = false;
                if (!active || host.isDestroyed() || generation != requestGeneration || !owner.isCurrent()) {
                    if (active) main.post(tick);
                    return;
                }
                started = true;
                room = result;
                registered = device;
                if (probe) {
                    nextProbe = SystemClock.elapsedRealtime() + (fresh && keysReady ? 60000 : 10000);
                    if (fresh) legacy = !result.optBoolean("enabled");
                }
                blocked = trustChanged;
                boolean secure = result != null && result.optBoolean("enabled");
                if (legacy) banner.setText(LEGACY);
                else if (trustChanged) banner.setText("Identitas perangkat kontak berubah. Chat aman dijeda.");
                else if (secure && keysReady) banner.setText(SECURE);
                else if (secure) banner.setText("Chat terenkripsi • menunggu perangkat kontak siap");
                else banner.setText(CHECKING);
                if (!historyRoom.equals(savedRoom)) {
                    for (Rendered row : displayed.values()) rows.removeView(row.view);
                    displayed.clear();
                    historyRoom = savedRoom;
                    queuedSeen.clear();
                }
                if (history != null) {
                    hasOlder = history.size() > limit;
                    if (hasOlder) history.remove(0);
                    render(history, owner.uid, paginate);
                }
                if (paginate) loadingOlder = false;
                boolean outstanding = false;
                if (history!=null) for (JSONObject row:history) {
                    if (owner.uid.equals(row.optString("author")) && !row.optBoolean("failed") && row.optInt("receipt",1)<3) {
                        if (System.currentTimeMillis()-row.optLong("local_time")<300000L) outstanding=true;
                    }
                }
                main.removeCallbacks(tick);
                main.postDelayed(tick, secure && keysReady ? (outstanding ? 3500 : 12000) : 7500);
                scheduleVisible();
            });
        });
    }

    private void showHistoryNow() {
        E2eeApi owner = session;
        JSONObject state = room;
        String localRoom = historyRoom;
        if (owner==null || state==null || localRoom.isEmpty()) return;
        int version=generation, limit=historyLimit;
        IO.execute(() -> postLocal(owner,state,localRoom,version,limit));
    }

    private void postLocal(E2eeApi owner,JSONObject state,String localRoom,int version,int limit) {
        if (localRoom.isEmpty()) return;
        try (E2eeLocalStore store=new E2eeLocalStore(host,owner.uid)) {
            owner.requireCurrent();
            List<JSONObject> items=store.messages(localRoom,limit);
            String peer=state.optString("peer");
            for (JSONObject message:items) {
                if (owner.uid.equals(message.optString("author"))) {
                    message.put("receipt",store.receipt(peer,message.getString("id")));
                }
            }
            main.post(() -> {
                if (!active || generation!=version || !owner.isCurrent() || (!historyRoom.isEmpty() && !historyRoom.equals(localRoom))) return;
                historyRoom=localRoom;
                render(items,owner.uid,false);
                scheduleVisible();
            });
        } catch (Exception unavailable) { /* A later sync still refreshes the transcript. */ }
    }

    private String cacheKey() throws Exception {
        return E2eeProtocol.hexHash(route.toString());
    }

    private static boolean prepareKeys(E2eeLocalStore local, JSONObject state, String enrollment) throws Exception {
        JSONObject key = state.optJSONObject("peer_key");
        String peer = state.optString("peer");
        if (key == null || !peer.matches("[1-9][0-9]*")) return false;
        local.confirm(peer, key);
        state.put("registered_device", enrollment);
        return !enrollment.isEmpty();
    }

    /** True means this room handled the action. Only a server-declared legacy room returns false. */
    boolean sendText(String text, Runnable accepted, Runnable complete) {
        return sendText(text, null, accepted, complete);
    }

    boolean sendText(String text, JSONObject quote, Runnable accepted, Runnable complete) {
        return submit(() -> {
            JSONObject content = new JSONObject().put("type", "text").put("text", text);
            if (quote != null) content.put("quote", quote);
            return content;
        }, accepted, complete);
    }

    boolean sendVoice(File file, long duration, Runnable accepted, Runnable complete) {
        return submit(() -> {
            try (FileInputStream in = new FileInputStream(file); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] chunk = new byte[8192];
                for (int n; (n = in.read(chunk)) != -1; ) {
                    if (output.size() + n > E2eeProtocol.MAX_ATTACHMENT) {
                        throw new IllegalArgumentException("Rekaman terlalu panjang untuk chat terenkripsi.");
                    }
                    output.write(chunk, 0, n);
                }
                return attachment("voice", output.toByteArray()).put("duration", duration);
            }
        }, accepted, complete);
    }

    // Called after the existing image processor has generated the preview and full-size photo.
    boolean queuePhoto(byte[] full, byte[] preview) throws Exception {
        if (usesLegacy()) return false;
        byte[] bytes = full.length <= E2eeProtocol.MAX_ATTACHMENT ? full : preview;
        enqueue(attachment("image", bytes));
        main.post(() -> { showHistoryNow(); main.removeCallbacks(tick); refresh(); });
        return true;
    }

    private static JSONObject attachment(String type, byte[] bytes) throws Exception {
        if (bytes.length == 0 || bytes.length > E2eeProtocol.MAX_ATTACHMENT) {
            throw new IllegalArgumentException("Lampiran terlalu besar untuk chat terenkripsi.");
        }
        return new JSONObject().put("type", type).put("data", E2eeProtocol.b64(bytes));
    }

    private interface Content { JSONObject read() throws Exception; }

    private boolean submit(Content payload, Runnable accepted, Runnable complete) {
        if (usesLegacy()) return false;
        if (pendingSend) { complete.run(); return true; }
        pendingSend = true;
        final int requestGeneration = generation;
        IO.execute(() -> {
            String error = null;
            try { enqueue(payload.read()); }
            catch (Exception failure) { error = safeError(failure); }
            final String reason = error;
            main.post(() -> {
                pendingSend = false;
                if (!active || generation != requestGeneration || host.isDestroyed() || !current()) {
                    complete.run();
                    return;
                }
                if (reason == null) {
                    accepted.run();
                    showHistoryNow();
                }
                else Toast.makeText(host, reason, Toast.LENGTH_LONG).show();
                complete.run();
                main.removeCallbacks(tick);
                refresh();
            });
        });
        return true;
    }

    private static String safeError(Exception failure) {
        return failure instanceof IllegalArgumentException || failure instanceof SecurityException
                ? failure.getMessage() : "Pesan terenkripsi belum dapat disimpan. Coba lagi.";
    }

    private void enqueue(JSONObject payload) throws Exception {
        E2eeApi owner = session;
        JSONObject state = room;
        if (!active || owner == null || blocked || state == null || !state.optBoolean("enabled")
                || state.optString("registered_device").isEmpty() || state.optJSONObject("peer_key") == null) {
            throw new SecurityException("Chat aman belum siap. Coba lagi saat perangkat kontak terhubung.");
        }
        if (!state.optBoolean("writable")) throw new SecurityException("Percakapan ini hanya dapat dibaca.");
        E2eeSync.queue(host, owner, route, state, payload);
        try { E2eeWorker.refresh(host, true); }
        catch (RuntimeException unavailable) { /* The local outbox will retry on refresh. */ }
    }

    private void render(List<JSONObject> history, String owner, boolean paginate) {
        boolean nearBottom = !scroll.canScrollVertically(1);
        View anchor = null;
        int insertAt = rows.getChildCount();
        if (paginate) {
            for (Rendered row : displayed.values()) {
                int index = rows.indexOfChild(row.view);
                if (index < 0 || index >= insertAt) continue;
                insertAt = index;
                anchor = row.view;
            }
        }
        int anchorTop = anchor == null ? 0 : anchor.getTop();
        int scrollBefore = scroll.getScrollY();
        View nextSecure = null;
        boolean changed = false;
        for (int i = history.size() - 1; i >= 0; i--) {
            JSONObject row = history.get(i);
            String identifier = row.optString("author") + "-" + row.optString("id");
            String state = row.optBoolean("failed") ? "failed"
                    : row.optBoolean("pending") ? "queued" : Integer.toString(row.optInt("receipt",1));
            Rendered existing = displayed.get(identifier);
            if (existing != null && existing.view.getParent() == rows) {
                if (state.equals(existing.state) || receiptRank(state)<receiptRank(existing.state)) {
                    nextSecure = existing.view;
                    continue;
                }
            }
            int index = existing == null ? -1 : rows.indexOfChild(existing.view);
            if (index >= 0) rows.removeViewAt(index);

            boolean mine = owner.equals(row.optString("author"));
            boolean driver = "driver".equals(E2eeApi.SCOPE);
            String sender = (mine == driver) ? "driver" : kind.equals("merchant") ? "merchant" : "customer";
            if (kind.equals("barber")) {
                sender = mine ? E2eeApi.SCOPE : "customer".equals(E2eeApi.SCOPE) ? "merchant" : "customer";
            }
            try {
                row.put("secure_message_id", row.optString("id"))
                        .put("secure_room", historyRoom)
                        .put("sender_type", sender).put("sender_role", sender)
                        .put("secure_mine", mine).put("secure_state", state)
                        .put("message", row.optString("text"))
                        .put("created_at", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                                .format(new Date(row.optLong("local_time", System.currentTimeMillis()))));
                row.put("id", displayId(row.optString("secure_message_id")));
                JSONObject quote = row.optJSONObject("quote");
                if (quote != null) {
                    String preview = quote.optString("message");
                    row.put("reply_to", new JSONObject().put("id", quote.optLong("id"))
                            .put("sender_type", quote.optString("sender_type"))
                            .put("message", preview.substring(0, Math.min(180, preview.length())))
                            .put("secure_quote", true));
                }
                renderer.add(row);
                if (rows.getChildCount() == 0) continue;
                View view = rows.getChildAt(rows.getChildCount() - 1);
                int next = rows.indexOfChild(nextSecure);
                int destination = index >= 0 ? index : next;
                if (destination >= 0 && destination < rows.getChildCount() - 1) {
                    rows.removeView(view);
                    rows.addView(view, destination);
                }
                if (existing != null && anchor == existing.view) anchor = view;
                nextSecure = view;
                displayed.put(identifier, new Rendered(view, state, row.optString("author"), row.optString("secure_message_id")));
                changed = true;
            } catch (Exception invalid) { /* A damaged row must not hide the rest of the conversation. */ }
        }
        if (changed && anchor != null) {
            View stableRow = anchor;
            rows.post(() -> scroll.scrollTo(0, Math.max(0, scrollBefore + stableRow.getTop() - anchorTop)));
        } else if (changed && nearBottom) scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private static long displayId(String id) {
        return id.matches("[a-f0-9]{32}") ? (1L << 60) | Long.parseLong(id.substring(0, 15), 16) : 0L;
    }

    static boolean localId(long id) { return id >= (1L << 60); }

    private static int receiptRank(String state) {
        if ("queued".equals(state)) return 0;
        if ("failed".equals(state)) return 1;
        return "3".equals(state) ? 4 : "2".equals(state) ? 3 : 2;
    }

    private void scheduleVisible() {
        main.removeCallbacks(visibleRead);
        if (active && scroll.hasWindowFocus() && !historyRoom.isEmpty()) main.postDelayed(visibleRead,700);
    }

    private void reportVisible() {
        E2eeApi owner=session;
        if (!active || owner==null || !owner.isCurrent() || !scroll.hasWindowFocus() || !scroll.isShown()) return;
        android.os.PowerManager power=host.getSystemService(android.os.PowerManager.class);
        if (power==null || !power.isInteractive()) return;
        String room=historyRoom;
        java.util.ArrayList<Rendered> seen=new java.util.ArrayList<>();
        android.graphics.Rect area=new android.graphics.Rect();
        for (Rendered row: displayed.values()) {
            if (row.author.equals(owner.uid) || row.view.getParent()!=rows
                    || !row.view.getGlobalVisibleRect(area) || area.height()<Math.min(row.view.getHeight(),dp(32))
                    || area.height()<=0 || !queuedSeen.add(row.author+"-"+row.id)) continue;
            seen.add(row);
        }
        if (seen.isEmpty()) return;
        IO.execute(() -> {
            try (E2eeLocalStore local = new E2eeLocalStore(host,owner.uid)) {
                owner.requireCurrent();
                boolean changed=false;
                for (Rendered row:seen) changed |= local.markSeen(room,row.author,row.id);
                if (changed) E2eeWorker.refresh(host,true);
                for (Rendered row:seen) E2eeWorker.dismissPreview(host,owner,room,row.id);
            } catch (Exception retry) {
                main.post(() -> {for (Rendered row:seen) queuedSeen.remove(row.author+"-"+row.id);});
            }
        });
    }

    static void receipt(TextView view,JSONObject msg,boolean mine) {
        if (!mine || !secureRow(msg)) return;
        String existing=view.getText().toString();
        int marker=existing.indexOf("  ✓");
        String time=marker>=0?existing.substring(0,marker):existing;
        String state=msg.optString("secure_state");
        String symbol,label;
        switch(state) {
            case "queued": symbol="◷"; label="Dalam antrean"; break;
            case "failed": symbol="!"; label="Gagal dikirim"; break;
            case "2": symbol="✓✓"; label="Diterima perangkat"; break;
            case "3": symbol="✓✓"; label="Sudah dibaca"; break;
            default: symbol="✓"; label="Diterima server"; break;
        }
        android.text.SpannableString text=new android.text.SpannableString(time+"  "+symbol);
        int color="3".equals(state)?0xff66efff:"failed".equals(state)?0xffffb2ae:0xffe0ebff;
        text.setSpan(new android.text.style.ForegroundColorSpan(color),text.length()-symbol.length(),
                text.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setText(text);
        view.setContentDescription(time+" "+label);
    }

    static void markPreviewRead(android.content.Context context,String room,String id,String author) {
        android.content.Context app=context.getApplicationContext();
        E2eeApi owner;
        try { owner=new E2eeApi(app); } catch (Exception unavailable) { return; }
        IO.execute(() -> {
            try (E2eeLocalStore local=new E2eeLocalStore(app,owner.uid)) {
                owner.requireCurrent();
                if (local.markSeen(room,author,id)) E2eeWorker.refresh(app,true);
                E2eeWorker.dismissPreview(app,owner,room,id);
            } catch (Exception unavailable) { /* The room can report its visible rows on open. */ }
        });
    }

    static boolean secureRow(JSONObject message) {
        return message.has("secure_message_id");
    }

    boolean addMedia(LinearLayout container, JSONObject message, boolean mine) {
        if (!secureRow(message)) return false;
        String type = message.optString("type");
        if (!"image".equals(type) && !"voice".equals(type)) return false;
        TextView open = new TextView(host);
        open.setTextSize(14);
        open.setPadding(dp(6), dp(5), dp(6), dp(5));
        if (mine) open.setTextColor(0xffffffff);
        boolean image = "image".equals(type);
        open.setText(image ? "Ketuk untuk lihat HD" : "Putar pesan suara");
        open.setOnClickListener(view -> openAttachment(message, type, open));
        if (image) {
            ImageView preview = ChatPhotoTile.image(host);
            container.addView(preview, ChatPhotoTile.imageSize(host));
            preview.setContentDescription("Buka foto terenkripsi");
            preview.setOnClickListener(view -> openAttachment(message, type, open));
            loadThumbnail(message, preview);
        }
        container.addView(open, new LinearLayout.LayoutParams(-2, -2));
        return true;
    }

    private void loadThumbnail(JSONObject message, ImageView target) {
        E2eeApi owner = session;
        if (owner == null) return;
        THUMBNAILS.execute(() -> {
            if (!active || !owner.isCurrent()) return;
            try (E2eeLocalStore local = new E2eeLocalStore(host, owner.uid)) {
                byte[] bytes = local.attachment(message.getString("secure_room"),
                        message.getString("secure_message_id"), message.getString("author"));
                if (bytes == null) return;
                Bitmap bitmap = decodePhoto(bytes, 420);
                main.post(() -> {
                    if (active && owner.isCurrent() && target.isAttachedToWindow() && bitmap != null) {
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

    private void openAttachment(JSONObject message, String type, TextView button) {
        if (audioButton == button) {
            stopAudio();
            return;
        }
        E2eeApi owner = session;
        if (owner == null) return;
        int requestGeneration = generation;
        IO.execute(() -> {
            try (E2eeLocalStore local = new E2eeLocalStore(host, owner.uid)) {
                owner.requireCurrent();
                byte[] bytes = local.attachment(message.getString("secure_room"),
                        message.getString("secure_message_id"), message.getString("author"));
                if (bytes == null) return;
                if ("image".equals(type)) {
                    Bitmap bitmap = decodePhoto(bytes, 2048);
                    main.post(() -> {
                        if (bitmap == null || !active || generation != requestGeneration || !owner.isCurrent()) return;
                        ImageView view = new ImageView(host);
                        view.setAdjustViewBounds(true);
                        view.setImageBitmap(bitmap);
                        AlertDialog dialog = new AlertDialog.Builder(host).setView(view)
                                .setPositiveButton("Tutup", null).create();
                        dialog.show();
                        if (dialog.getWindow() != null) dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
                    });
                } else {
                    main.post(() -> {
                        if (active && generation == requestGeneration && owner.isCurrent()) play(bytes, button);
                    });
                }
            } catch (Exception failure) {
                main.post(() -> {
                    if (active && owner.isCurrent()) Toast.makeText(host, "Lampiran belum bisa dibuka.", Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    private void play(byte[] bytes, TextView button) {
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
                if (active && current() && player == audio) player.start();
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

    private int dp(int dp) {
        return Math.round(dp * host.getResources().getDisplayMetrics().density);
    }
}
