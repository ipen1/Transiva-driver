package com.transiva.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Callable;

/** A text conversation belonging to one authenticated Barber order. */
final class BarberOrderChat {
    private interface ResponseCallback {
        void onResponse(JSONObject data);
    }

    interface Api {
        JSONObject read(long before) throws Exception;
        JSONObject send(JSONObject message) throws Exception;
    }

    private final Activity host;
    private final String role;
    private final String peer;
    private final long order;
    private final Api api;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final java.util.concurrent.ExecutorService io = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final TreeMap<Long, JSONObject> messages = new TreeMap<>();
    private AlertDialog dialog;
    private LinearLayout rows;
    private E2eeEntry secureChat;
    private ScrollView scroll;
    private TextView status;
    private Button older, send;
    private EditText input;
    private boolean busy, writable, closed, hasOlder, initial = true;
    private String draft = "", request = "";
    private final Runnable poll = () -> load(false);

    BarberOrderChat(Activity host, String role, String peer, long order, Api api) {
        this.host = host;
        this.role = role;
        this.peer = peer;
        this.order = order;
        this.api = api;
    }

    void show() {
        LinearLayout panel = new LinearLayout(host);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(14), 0, dp(14), dp(4));
        status = new TextView(host);
        status.setText("Memuat percakapan…");
        panel.addView(status);
        older = new Button(host);
        older.setAllCaps(false);
        older.setText("Muat pesan sebelumnya");
        older.setVisibility(View.GONE);
        older.setOnClickListener(v -> load(true));
        panel.addView(older);
        scroll = new ScrollView(host);
        rows = new LinearLayout(host);
        rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows);
        int linesHeight = Math.min(280, Math.max(120, host.getResources().getConfiguration().screenHeightDp / 3));
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, dp(linesHeight)));
        LinearLayout composer = new LinearLayout(host);
        composer.setGravity(Gravity.CENTER_VERTICAL);
        input = new EditText(host);
        input.setHint("Ketik pesan…");
        input.setMaxLines(3);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(1000)});
        composer.addView(input, new LinearLayout.LayoutParams(0, -2, 1f));
        send = new Button(host);
        send.setAllCaps(false);
        send.setText("Kirim");
        send.setOnClickListener(v -> send());
        composer.addView(send);
        panel.addView(composer);
        secureChat = E2eeEntry.barber(host, panel, scroll, rows, input, order, this::addBubble);
        dialog = new AlertDialog.Builder(host).setTitle("Chat · " + peer)
                .setView(panel).setNegativeButton("Tutup", null).create();
        dialog.setOnDismissListener(d -> close());
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        load(false);
    }

    void close() {
        if (closed) return;
        closed = true;
        main.removeCallbacksAndMessages(null);
        io.shutdownNow();
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
    }

    private void load(boolean previous) {
        if (closed || busy || (previous && messages.isEmpty())) return;
        long before = previous ? messages.firstKey() : 0;
        execute(() -> api.read(before), data -> {
            if (!data.optBoolean("success")) {
                status.setVisibility(View.VISIBLE);
                status.setText(data.optString("message", "Pesan belum dapat dimuat. Mencoba lagi…"));
                return;
            }
            boolean nearEnd = !scroll.canScrollVertically(1);
            View first = rows.getChildAt(0);
            int oldHeight = rows.getHeight();
            int oldY = scroll.getScrollY();
            int previousSize = messages.size();
            JSONArray list = data.optJSONArray("messages");
            for (int i=0; list != null && i<list.length(); i++) {
                JSONObject message = list.optJSONObject(i);
                if (message != null) messages.put(message.optLong("id"), message);
            }
            if (previous || initial || (first == null && messages.size() > 0)) hasOlder = data.optBoolean("has_older");
            else if (before == 0 && list != null && list.length() > 0
                    && list.optJSONObject(0) != null && messages.firstKey() == list.optJSONObject(0).optLong("id")) {
                hasOlder = data.optBoolean("has_older");
            }
            writable = data.optBoolean("can_send");
            status.setText(!writable ? "Chat pesanan sudah ditutup" : messages.isEmpty() ? "Belum ada pesan" : "");
            status.setVisibility(status.length() == 0 ? View.GONE : View.VISIBLE);
            older.setVisibility(hasOlder ? View.VISIBLE : View.GONE);
            if (initial || messages.size() != previousSize) {
                render();
                scroll.post(() -> {
                    if (closed) return;
                    if (previous) scroll.scrollTo(0, oldY + rows.getHeight() - oldHeight);
                    else if (nearEnd) scroll.fullScroll(View.FOCUS_DOWN);
                });
            }
            initial = false;
        });
    }

    private void render() {
        rows.removeAllViews();
        for (JSONObject message : messages.values()) addBubble(message);
    }

    private void addBubble(JSONObject message) {
            boolean mine = role.equals(message.optString("sender_role"));
            TextView bubble = new TextView(host);
            bubble.setText((mine ? "Anda" : peer) + "\n" + message.optString("message"));
            bubble.setTextSize(14);
            bubble.setTextColor(mine ? Color.WHITE : 0xff302149);
            bubble.setPadding(dp(11), dp(7), dp(11), dp(7));
            GradientDrawable fill = new GradientDrawable();
            fill.setColor(mine ? 0xff602aac : 0xfff0e7ff);
            fill.setCornerRadius(dp(12));
            bubble.setBackground(fill);
            bubble.setMaxWidth(dp(240));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, -2);
            size.gravity = mine ? Gravity.END : Gravity.START;
            size.bottomMargin = dp(6);
            if (E2eeEntry.secureRow(message)) {
                LinearLayout wrapper = new LinearLayout(host);
                wrapper.setOrientation(LinearLayout.VERTICAL);
                wrapper.setBackground(fill);
                wrapper.setPadding(dp(6), dp(4), dp(6), dp(4));
                if (secureChat.addMedia(wrapper, message, mine)) {
                    rows.addView(wrapper, size);
                    return;
                }
                String state = message.optString("secure_state");
                if (!state.isEmpty()) bubble.append("\n" + state);
            }
            rows.addView(bubble, size);
    }

    private void send() {
        String text = input.getText().toString().trim();
        if (text.isEmpty() || busy || !writable) return;
        if (secureChat.sendText(text, () -> {
            if (text.equals(input.getText().toString().trim())) input.setText("");
        }, this::controls)) return;
        if (!text.equals(draft)) {
            draft = text;
            request = UUID.randomUUID().toString();
        }
        execute(() -> api.send(new JSONObject().put("action", "chat").put("order_id", order)
                .put("request_id", request).put("message", text)), data -> {
            if (data.optBoolean("success")) {
                if (text.equals(input.getText().toString().trim())) input.setText("");
                draft = request = "";
                load(false);
            } else {
                status.setVisibility(View.VISIBLE);
                status.setText(data.optString("message", "Pesan belum terkonfirmasi. Ketuk Kirim untuk mencoba lagi."));
            }
        });
    }

    private void execute(Callable<JSONObject> task, ResponseCallback update) {
        main.removeCallbacks(poll);
        busy = true;
        controls();
        io.execute(() -> {
            JSONObject result;
            try { result = task.call(); }
            catch (Exception ignored) { result = new JSONObject(); }
            JSONObject data = result;
            main.post(() -> {
                if (closed || host.isDestroyed() || host.isFinishing() || !dialog.isShowing()) {
                    close();
                    return;
                }
                busy = false;
                update.onResponse(data);
                controls();
                if (!busy) main.postDelayed(poll, 4500);
            });
        });
    }

    private void controls() {
        send.setEnabled(writable && !busy);
        input.setEnabled(writable);
        older.setEnabled(!busy);
    }

    private int dp(int value) {
        return Math.round(value * host.getResources().getDisplayMetrics().density);
    }
}
