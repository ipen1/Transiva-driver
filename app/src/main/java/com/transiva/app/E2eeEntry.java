package com.transiva.app;
import android.app.Activity;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONObject;
import java.io.File;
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
    private static final java.util.Set<E2eeEntry> OPEN = new java.util.HashSet<>();
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final String CHECKING = "Menyiapkan chat terenkripsi…";
    interface Renderer { void add(JSONObject message); }
    private final Activity host;
    private final E2eeAttachments attachments;
    private final LinearLayout rows;
    private final ScrollView scroll;
    private final TextView banner;
    private final E2eeTyping typing;
    private final E2eeChatControls chatControls;
    private final E2eeRecovery recovery;
    private final E2eeVoiceDrafts voiceDrafts;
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
        chatControlsScroll();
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
    private static final int HISTORY_PAGE = 60;
    private long oldestTime, oldestRow;
    private int lastScroll;
    private boolean hasOlder;
    private boolean loadingOlder;
    private volatile int generation;
    private static final class Rendered {
        final View view;
        String state;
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
                            EditText input, String kind, Renderer renderer) {
        return new E2eeEntry(host, page, scroll, rows, input, host.getIntent(), kind, renderer);
    }

    static E2eeEntry barber(Activity host, LinearLayout page, ScrollView scroll, LinearLayout rows,
                            EditText input, long order, Renderer renderer) {
        return new E2eeEntry(host, page, scroll, rows, input, new Intent().putExtra("order_id", order), "barber", renderer);
    }

    private E2eeEntry(Activity host, LinearLayout page, ScrollView scroll, LinearLayout rows,
                      EditText input, Intent context, String kind, Renderer renderer) {
        this.host = host;
        attachments = new E2eeAttachments(host);
        this.rows = rows;
        this.scroll = scroll;
        this.context = context;
        this.kind = kind;
        this.renderer = renderer;
        banner = ChatRoomUi.security(host);
        banner.setText(CHECKING);
        recovery=new E2eeRecovery(host,banner,() -> {
            nextProbe=0;
            registered="";
            main.removeCallbacks(tick);
            main.post(tick);
        });
        int index = page.indexOfChild(scroll);
        LinearLayout.LayoutParams badge = new LinearLayout.LayoutParams(-2,-2);
        badge.gravity=Gravity.CENTER_HORIZONTAL;
        badge.setMargins(dp(10),dp(4),dp(10),dp(5));
        page.addView(banner, index < 0 ? Math.min(1, page.getChildCount()) : index,badge);
        chatControls=new E2eeChatControls(host,page,scroll,banner);
        typing = new E2eeTyping(rows,scroll,input,() -> session,this::typingRoute,
                this::canExchangeTyping);
        voiceDrafts=new E2eeVoiceDrafts(host,page,scroll,context,kind,this::enqueue,() -> {
            showHistoryNow();
            main.removeCallbacks(tick);
            main.post(tick);
        });
        banner.addOnAttachStateChangeListener(this);
    }

    static void onIncoming() {
        UI.post(() -> {
            for (E2eeEntry chat : OPEN) {
                if (!chat.secureActive()) continue;
                chat.typing.pulse();
                chat.showHistoryNow();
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
        typing.attach();
        voiceDrafts.attach();
        attachments.attach();
        main.post(tick);
    }

    @Override public void onViewDetachedFromWindow(View view) {
        OPEN.remove(this);
        if (scroll.getViewTreeObserver().isAlive()) {
            scroll.getViewTreeObserver().removeOnScrollChangedListener(earlierScroll);
            scroll.getViewTreeObserver().removeOnWindowFocusChangeListener(focusChanged);
        }
        active = false;
        typing.detach();
        voiceDrafts.detach();
        generation++;
        main.removeCallbacks(tick);
        main.removeCallbacks(visibleRead);
        attachments.detach();
    }

    private void chatControlsScroll() {
        chatControls.onScroll();
    }

    private void loadEarlierOnScroll() {
        int y = scroll.getScrollY();
        boolean movingUp = y < lastScroll;
        lastScroll = y;
        if (!active || !hasOlder || loadingOlder || !movingUp || y > dp(48)) return;
        loadingOlder = true;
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

    private boolean canExchangeTyping() {
        if (!current() || blocked || room == null) return false;
        return (room.optBoolean("enabled") && room.optBoolean("writable"))
                || ("order".equals(kind) && usesLegacy());
    }

    private JSONObject typingRoute() {
        JSONObject state=room;
        JSONObject target=route;
        if (state==null || target==null) return null;
        if ("order".equals(kind) && usesLegacy()) return target;
        try {
            return new JSONObject(target.toString()).put("expected_room",state.getString("room"))
                    .put("expected_peer",state.getString("peer"));
        } catch (org.json.JSONException incomplete) { return null; }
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
                chatControls.reset();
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
        final int limit=HISTORY_PAGE;
        final long beforeTime=paginate?oldestTime:0,beforeRow=paginate?oldestRow:0;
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
            String replacement="";
            try {
                owner.requireCurrent();
                if (state == null && !owner.isStaff()) {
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
                    if (!result.optBoolean("enabled") && !localRoom.isEmpty()) {
                        result.put("secure_paused",true);
                    }
                    state = result;
                    probeOk = true;
                }
                if (!owner.isStaff() && state != null && state.optBoolean("enabled")) {
                    try (E2eeLocalStore local = new E2eeLocalStore(host, owner.uid)) {
                        state = new JSONObject(state.toString());
                        localRoom = state.getString("room");
                        String ownFingerprint = E2eeProtocol.fingerprint(local.identity);
                        if (!probeOk && ownFingerprint.equals(state.optString("registered_device"))) {
                            enrollment = ownFingerprint;
                        }
                        String serverDevice=state.optString("own_fingerprint");
                        if (probeOk && !serverDevice.isEmpty() && !ownFingerprint.equals(serverDevice)) {
                            replacement=serverDevice;
                            enrollment="";
                        }
                        if (replacement.isEmpty() && !ownFingerprint.equals(enrollment) && probeOk) {
                            try {
                                E2eeSync.register(owner, local);
                                enrollment = ownFingerprint;
                            } catch (E2eeApi.HttpFailure error) {
                                if (!"E2EE_DEVICE_RECOVERY".equals(error.code)) throw error;
                                replacement=error.ownFingerprint;
                            }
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
                    items = localRoom.equals(priorHistoryRoom)
                            ? local.messages(localRoom,limit+1,beforeTime,beforeRow) : local.messages(localRoom,limit+1);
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
            final String recoveryKey=replacement;
            main.post(() -> {
                working = false;
                if (!active || host.isDestroyed() || generation != requestGeneration || !owner.isCurrent()) {
                    if (active) main.post(tick);
                    return;
                }
                started = true;
                if (room!=null && result!=null &&
                        (!room.optString("room").equals(result.optString("room"))
                            || !room.optString("peer").equals(result.optString("peer")))) typing.incomingMessage();
                room = result;
                registered = device;
                if (probe) recovery.update(owner,route,result,recoveryKey,trustChanged);
                if (probe) {
                    nextProbe = SystemClock.elapsedRealtime() + (fresh && keysReady ? 60000 : 10000);
                    legacy = fresh && !result.optBoolean("enabled") && !result.optBoolean("secure_paused") && !result.optBoolean("staff_chat_read_only");
                }
                blocked = trustChanged;
                if (probe) typing.routeReady();
                boolean secure = result != null && result.optBoolean("enabled");
                ChatRoomUi.secureLabel(banner,E2eeChatControls.label(result,secure && keysReady,legacy,
                        trustChanged,recovery.needsTransfer(),E2eeChatControls.online(host)),secure && keysReady && !trustChanged);
                if (!historyRoom.equals(savedRoom)) {
                    for (Rendered row : displayed.values()) rows.removeView(row.view);
                    displayed.clear();
                chatControls.reset();
                    historyRoom = savedRoom; oldestRow=0; hasOlder=false;
                    queuedSeen.clear();
                }
                voiceDrafts.useRoom(savedRoom);
                if (history != null) {
                    boolean more=history.size()>limit;
                    if (more) history.remove(0);
                    if (paginate || oldestRow==0) {
                        hasOlder=more;
                        if (!history.isEmpty()) {
                            oldestTime=history.get(0).optLong("local_time");
                            oldestRow=history.get(0).optLong("local_row");
                        }
                    }
                    render(history,owner.uid,paginate && beforeRow>0 && savedRoom.equals(priorHistoryRoom));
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
        int version=generation;
        IO.execute(() -> postLocal(owner,state,localRoom,version,HISTORY_PAGE));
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

    boolean sendVoice(File file,long duration,org.json.JSONArray waveform,Runnable complete) {
        if (usesLegacy()) return false;
        voiceDrafts.send(file,duration,waveform,complete);
        return true;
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
            catch (Exception failure) { error = E2eeChatControls.safeError(failure); }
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

    private void enqueue(JSONObject payload) throws Exception {
        enqueue(payload,java.util.UUID.randomUUID().toString().replace("-",""));
    }

    private void enqueue(JSONObject payload,String id) throws Exception {
        E2eeApi owner = session;
        JSONObject state = room;
        if (!active || owner == null || blocked || state == null || !state.optBoolean("enabled")
                || state.optString("registered_device").isEmpty() || state.optJSONObject("peer_key") == null) {
            throw new SecurityException("Chat aman belum siap. Coba lagi saat perangkat kontak terhubung.");
        }
        if (!state.optBoolean("writable")) throw new SecurityException("Percakapan ini hanya dapat dibaca.");
        E2eeSync.queue(host, owner, route, state, payload,id);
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
        View nextSecure = anchor;
        boolean changed = false;
        int incoming=0;
        boolean alreadyLoaded=!displayed.isEmpty();
        for (int i = history.size() - 1; i >= 0; i--) {
            JSONObject row = history.get(i);
            String identifier = row.optString("author") + "-" + row.optString("id");
            String state = row.optBoolean("failed") ? "failed"
                    : row.optBoolean("pending") ? "queued" : Integer.toString(row.optInt("receipt",1));
            Rendered existing = displayed.get(identifier);
            if (existing != null && existing.view.getParent() == rows) {
                if (state.equals(existing.state) || (!"queued".equals(state) && E2eeChatControls.receiptRank(state)<E2eeChatControls.receiptRank(existing.state))) {
                    nextSecure = existing.view;
                    continue;
                }
                TextView receipt=existing.view.findViewById(ChatRoomUi.SECURE_RECEIPT_ID);
                if (receipt!=null && owner.equals(existing.author) && E2eeChatControls.receiptRank(existing.state)>=2 && E2eeChatControls.receiptRank(state)>=2) {
                    receiptStatus(receipt,state);
                    existing.state=state;
                    nextSecure=existing.view;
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
                ChatRoomUi.keepLocal(view);
                if (mine) E2eeChatControls.row(host,view,state,row,session,room,() -> {
                    showHistoryNow();
                    main.removeCallbacks(tick);
                    main.post(tick);
                });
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
                if (!paginate && existing==null && !mine) {
                    typing.incomingMessage();
                    incoming++;
                }
            } catch (Exception invalid) { /* A damaged row must not hide the rest of the conversation. */ }
        }
        if (alreadyLoaded) chatControls.newMessages(incoming,nearBottom);
        if (changed && anchor != null) {
            View stableRow = anchor;
            rows.post(() -> scroll.scrollTo(0, Math.max(0, scrollBefore + stableRow.getTop() - anchorTop)));
        } else if (changed && nearBottom) ChatRoomUi.followLatest(scroll);
    }

    private static long displayId(String id) {
        return id.matches("[a-f0-9]{32}") ? (1L << 60) | Long.parseLong(id.substring(0, 15), 16) : 0L;
    }

    static boolean localId(long id) { return id >= (1L << 60); }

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
        view.setId(ChatRoomUi.SECURE_RECEIPT_ID);
        view.setSaveEnabled(false);
        receiptStatus(view,msg.optString("secure_state"));
    }

    private static void receiptStatus(TextView view,String state) {
        String existing=view.getText().toString();
        int marker=existing.indexOf("  ");
        String time=marker>=0?existing.substring(0,marker):existing;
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
        return attachments.addMedia(container, message, mine, session, voiceDrafts);
    }

    private int dp(int dp) {
        return Math.round(dp * host.getResources().getDisplayMetrics().density);
    }
}
