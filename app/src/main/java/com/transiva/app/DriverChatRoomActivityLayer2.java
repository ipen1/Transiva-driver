package com.transiva.app;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.SparseArray;
import android.view.animation.DecelerateInterpolator;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
abstract class DriverChatRoomActivityLayer2 extends DriverChatRoomActivityLayer1 {

    protected void setupVoiceRecorder() {
        ChatVoiceNote.attachRecorder(this, voiceButton, REQUEST_AUDIO_PERMISSION, new ChatVoiceNote.Listener() {
            @Override public void onState(String text, boolean recording, boolean cancelArmed) {
                chatChrome.setRecording(recording,cancelArmed);
                if (!recording && !text.isEmpty()) toast(text);
            }
            @Override public void onReady(File file, long durationMs) { uploadVoiceNote(file, durationMs); }
            @Override public void onReady(File file,long durationMs,org.json.JSONArray waveform) {
                uploadVoiceNote(file,durationMs,waveform);
            }
            @Override public void onError(String message) { toast(message); chatChrome.setRecording(false, false); }
        });
    }

    protected void uploadVoiceNote(File file, long durationMs) {
        uploadVoiceNote(file,durationMs,null);
    }

    private void uploadVoiceNote(File file,long durationMs,org.json.JSONArray waveform) {
        if (file == null) return;
        if (readOnly || uploading || sending) {
            file.delete();
            return;
        }
        uploading = true;
        chatChrome.setComposerAvailable(false);
        if (secureChat != null && secureChat.sendVoice(file, durationMs, waveform, () -> {}, () -> {
            file.delete();
            uploading = false;
            setSendingEnabled(!readOnly);
        })) return;
        boolean queued = chatScope.execute(() -> {
            try {
                JSONObject upload = DriverMessageApi.uploadVoice(session, UPLOAD_VOICE_URL, orderId,
                        orderSource, roomId, file, durationMs, chatScope.owner);
                if (!upload.optBoolean("success", false)) {
                    throw new IllegalStateException(upload.optString("message", "Upload voice note gagal"));
                }
                String audioUrl = upload.optString("url", upload.optString("audio_url", ""));
                JSONObject body = new JSONObject();
                body.put("order_id", orderId);
                body.put("order_db_id", orderDbId);
                body.put("source", orderSource);
                body.put("room_id", roomId);
                body.put("sender_type", "driver");
                body.put("message", ChatVoiceNote.encode(audioUrl, durationMs));
                JSONObject sent = DriverMessageApi.post(session, SEND_CHAT_URL, body, chatScope.owner);
                postUi(() -> {
                    uploading = false;
                    setSendingEnabled(true);
                    if (sent.optBoolean("success", false)) loadMessages(false);
                    else toast(sent.optString("message", "Voice note gagal dikirim"));
                });
            } catch (Exception error) {
                postUi(() -> {
                    uploading = false;
                    setSendingEnabled(true);
                    toast(first(error.getMessage(), "Voice note gagal dikirim"));
                });
            } finally {
                file.delete();
            }
        });
        if (!queued) {
            uploading = false;
            setSendingEnabled(true);
            file.delete();
            toast("Antrean penuh. Coba rekam kembali.");
        }
    }

    protected String absoluteVoiceContent(String content) {
        String url = ChatVoiceNote.voiceUrl(content);
        if (!(url.startsWith("http://") || url.startsWith("https://"))) url = BASE_URL + (url.startsWith("/") ? url.substring(1) : url);
        return ChatVoiceNote.encode(url, ChatVoiceNote.voiceDuration(content));
    }

    protected PendingText addPendingText(String content) {
        LinearLayout wrapper = messageWrapper(true);
        if (content.startsWith(TraviSivaStickers.PREFIX)) wrapper.addView(TraviSivaStickers.bubble(this, content));
        else { TextView bubble = text(content, 13, "#FFFFFF", false); bubble.setPadding(dp(13), dp(9), dp(13), dp(9)); bubble.setBackground(gradient("#086BFF", "#2EA2FF", 17)); wrapper.addView(bubble, new LinearLayout.LayoutParams(-2, -2)); }
        TextView state = text("Pending…", 9, "#94A3B8", false); state.setPadding(dp(7), dp(2), dp(7), 0); wrapper.addView(state, new LinearLayout.LayoutParams(-2, -2));
        wrapper.setTag(ChatPhotoTile.PENDING_TEXT_TAG);
        animateMessage(wrapper, true);
        scrollBottom(); return new PendingText(wrapper, state);
    }


    protected void loadMessages(boolean showLoading) {
        if (loading) return;

        loading = true;
        if (showLoading) progress.setVisibility(View.VISIBLE);
        int requestedLastId = lastId;
        String requestedReceipts = OrderChatStyle.receiptIds(receiptViews);

        chatScope.execute(() -> {
            try {
                String endpoint=chatEndpoint()+"&last_id="+requestedLastId+"&receipt_ids="+requestedReceipts+(secureChat != null && secureChat.secureActive() && !firstLoad
                        ? "&calls_only=1" : "");
                JSONObject response =
                        DriverMessageApi.get(session,endpoint,chatScope.owner);

                postUi(() -> {
                    loading = false;
                    progress.setVisibility(View.GONE);
                    handleResponse(response, firstLoad && lastId==0);
                });

            } catch (Exception error) {
                postUi(() -> {
                    loading = false;
                    progress.setVisibility(View.GONE);
                    // The order header keeps its last known state while chat retries.
                });
            }
        });
    }

    protected void handleResponse(
            JSONObject response,
            boolean reset
    ) {
        orderStatus = response.optString("status", orderStatus);
        if ("Trans Simpel".equals(response.optString("service_type"))) orderType = "Trans Simpel";
        String canonicalRoom = normalizeRoom(response.optString("room_id", ""));
        if (!canonicalRoom.isEmpty() && !canonicalRoom.equals(roomId)) {
            roomId = canonicalRoom;
            DriverChatNotificationPoller.setOpenRoom(roomId);
        }

        boolean ended = response.optBoolean("ended", false)
                || DriverMessageStatus.isEnded(orderStatus);

        if (ended) {
            readOnly = true;
            applyReadOnlyState();
            main.removeCallbacks(refreshRunnable);
        } else {
            statusText.setText(serviceName(orderType) + " · "
                    + ("contact_accepted".equals(orderStatus) ? "Chat dengan customer" : DriverMessageStatus.orderLabel(orderStatus, orderType)));
        }

        JSONObject customer = response.optJSONObject("customer");
        if (customer != null) {
            String serverName = first(
                    customer.optString("name"),
                    customer.optString("username"),
                    customer.optString("customer_name"));
            if (!serverName.isEmpty()) {
                participantName = serverName;
                if (!android.text.TextUtils.equals(participantText.getText(),serverName)) participantText.setText(serverName);
            }
        }

        if (!response.optBoolean("success", false)) {
            if (secureChat != null && secureChat.secureActive()) return;
            statusText.setText(first(
                    response.optString("message"),
                    "Gagal memuat chat"));
            return;
        }

        JSONArray array = response.optJSONArray("messages");
        if (array == null) return;

        if (reset) {
            ChatPhotoTile.clearServerRows(messagesBox);
            chatStyle.reset();
            receiptViews.clear();
        }

        JSONObject peer=response.optJSONObject("peer_profile");
        if(peer!=null){
            participantName=CallPeerIdentity.first(peer.optString("name"),participantName);
            participantPhoto=CallPeerIdentity.first(peer.optString("photo"),participantPhoto);
            if (!android.text.TextUtils.equals(participantText.getText(),participantName)) participantText.setText(participantName);
        }
        chatStyle.profile(response,participantName,participantPhoto);
        boolean added = false;
        JSONArray receivedIds = new JSONArray();
        int historyIndex=0;

        for (int i = 0; i < array.length(); i++) {
            JSONObject message = array.optJSONObject(i);
            if (message == null) continue;

            int id = message.optInt("id", 0);
            ChatPhotoTile.reconcile(messagesBox, id);
            if (!reset && id <= lastId) {
                updateReceipt(message);
                continue;
            }
            if (id > lastId) lastId = id;

            View acknowledged=acknowledgedBubbles.get(id);
            if (acknowledged!=null) {
                messagesBox.removeView(acknowledged);
                acknowledgedBubbles.remove(id);
            }
            int before=messagesBox.getChildCount();
            addBubble(message,!firstLoad&&acknowledged==null);
            if (reset && messagesBox.getChildCount()>before) {
                View row=messagesBox.getChildAt(messagesBox.getChildCount()-1);
                messagesBox.removeView(row);
                messagesBox.addView(row,historyIndex++);
            }
            if (id > 0 && "customer".equalsIgnoreCase(message.optString("sender_type"))
                    && message.optInt("is_delivered") == 0 && message.optInt("is_read") == 0) {
                receivedIds.put(id);
            }
            added = true;
        }

        ChatNotificationAck.receivedFromRoom(this, chatScope.owner, orderId, orderDbId,
                orderSource, roomId, receivedIds);

        JSONArray receipts=response.optJSONArray("receipt_updates");
        if(receipts!=null)for(int i=0;i<receipts.length();i++){
            JSONObject update=receipts.optJSONObject(i);if(update!=null)updateReceipt(update);
        }
        added=chatStyle.mergeCalls(messagesBox,response)||added;
        if (added) updateEmptyConversation(false);
        else if (reset) updateEmptyConversation(true);

        firstLoad = false;
        if (added || reset) scrollBottom();

        if (lastId > 0) {
            scheduleMessagesReadThrough(lastId);
        }
    }

    protected boolean isChatActuallyVisible() {
        if (destroyed || !chatVisible || !hasWindowFocus()) return false;

        PowerManager powerManager =
                (PowerManager) getSystemService(POWER_SERVICE);
        if (powerManager != null && !powerManager.isInteractive()) return false;

        KeyguardManager keyguardManager =
                (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (keyguardManager != null && keyguardManager.isKeyguardLocked()) return false;

        View decor = getWindow() == null ? null : getWindow().getDecorView();
        if (decor == null || decor.getWindowVisibility() != View.VISIBLE || !decor.isShown()) return false;

        ActivityManager.RunningAppProcessInfo processInfo =
                new ActivityManager.RunningAppProcessInfo();
        ActivityManager.getMyMemoryState(processInfo);
        if (processInfo.importance != ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return false;

        long focusedFor =
                SystemClock.elapsedRealtime() - focusedSinceElapsedMs;
        return focusedSinceElapsedMs > 0L
                && focusedFor >= MIN_READ_VISIBILITY_MS;
    }

    protected void scheduleMessagesReadThrough(int readThroughId) {
        if (readThroughId <= 0 || readOnly || destroyed) return;

        pendingReadThroughId = Math.max(pendingReadThroughId, readThroughId);
        main.removeCallbacks(readReceiptRunnable);

        if (!chatVisible || !hasWindowFocus()) return;

        long focusedFor = focusedSinceElapsedMs > 0L
                ? SystemClock.elapsedRealtime() - focusedSinceElapsedMs
                : 0L;
        long delay = Math.max(0L, MIN_READ_VISIBILITY_MS - focusedFor);
        main.postDelayed(readReceiptRunnable, delay);
    }

    protected void sendReadReceiptNow(int readThroughId) {
        if (readThroughId <= 0 || !isChatActuallyVisible()) return;

        final int generation = readVisibilityGeneration;
        final long visibleMs = Math.max(
                MIN_READ_VISIBILITY_MS,
                SystemClock.elapsedRealtime() - focusedSinceElapsedMs
        );

        chatScope.execute(() -> {
            try {
                if (generation != readVisibilityGeneration || !isChatActuallyVisible()) return;

                String endpoint = GET_CHAT_URL
                        + "?room_id=" + URLEncoder.encode(roomId, StandardCharsets.UTF_8.name())
                        + "&source=" + URLEncoder.encode(orderSource, StandardCharsets.UTF_8.name())
                        + "&viewer_type=driver"
                        + "&mark_read=1"
                        + "&read_source=chat_room_foreground_v2"
                        + "&visible_ms=" + visibleMs
                        + "&read_through_id=" + readThroughId;

                String raw = DriverMessageApi.get(session,endpoint,chatScope.owner).toString();
                JSONObject result = new JSONObject(raw == null ? "{}" : raw);

                if (result.optBoolean("success", false)) {
                    chatScope.owner.runIfCurrent(() ->
                            DriverMessageUnreadRepository.markReadThrough(this, orderId, roomId, readThroughId));
                    if (pendingReadThroughId <= readThroughId) {
                        pendingReadThroughId = 0;
                    }
                    main.postDelayed(() -> {
                        if (!destroyed && chatVisible) loadMessages(false);
                    }, 250L);
                } else {
                    main.postDelayed(
                            () -> scheduleMessagesReadThrough(readThroughId),
                            800L
                    );
                }
            } catch (Exception ignored) {
                main.postDelayed(
                        () -> scheduleMessagesReadThrough(readThroughId),
                        1200L
                );
            }
        });
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);

        readVisibilityGeneration++;
        main.removeCallbacks(readReceiptRunnable);
        if (hasFocus && chatVisible) {
            focusedSinceElapsedMs = SystemClock.elapsedRealtime();
            if (lastId > 0) {
                scheduleMessagesReadThrough(lastId);
            }
        } else {
            focusedSinceElapsedMs = 0L;
        }
    }

    protected boolean isSimpelRoom() {
        String service = orderType.trim().replace("_", "").replace(" ", "");
        if ("ride".equalsIgnoreCase(service) || "transride".equalsIgnoreCase(service)) return false;
        return "transsimpel".equalsIgnoreCase(service)
                || !TransSimpelRoutePanel.contactId(orderId, roomId).isEmpty();
    }

    protected void addBubble(JSONObject message, boolean animate) {
        String sender = DriverMessageStatus.normalize(
                message.optString("sender_type", ""));
        boolean mine = sender.equals("driver");
        String content = message.optString("message", "");

        boolean secure = E2eeEntry.secureRow(message);
        LinearLayout wrapper = messageWrapper(mine,message);
        replies.quote(wrapper,message,messagesBox,messagesScroll,mine);

        if (secure && secureChat.addMedia(wrapper, message, mine)) {
            // The attachment is opened directly from encrypted local storage.
        } else if (content.startsWith(TraviSivaStickers.PREFIX)) {
            wrapper.addView(TraviSivaStickers.bubble(this, content));
        } else if (!secure && ChatVoiceNote.isVoice(content)) {
            wrapper.addView(ChatVoiceNote.createPlayerBubble(this, absoluteVoiceContent(content), mine), new LinearLayout.LayoutParams(-2, -2));
        } else if (!secure && (content.startsWith(IMAGE_V2_PREFIX) || content.startsWith(IMAGE_PREFIX))) {
            String previewUrl;
            String hdUrl;

            if (content.startsWith(IMAGE_V2_PREFIX)) {
                String value = content.substring(
                        IMAGE_V2_PREFIX.length()).trim();
                String[] parts = value.split("\\|", 2);
                previewUrl = parts.length > 0 ? parts[0].trim() : "";
                hdUrl = parts.length > 1 ? parts[1].trim() : previewUrl;
            } else {
                previewUrl = content.substring(
                        IMAGE_PREFIX.length()).trim();
                hdUrl = previewUrl;
            }

            ImageView image = ChatPhotoTile.image(this);
            wrapper.addView(image, ChatPhotoTile.imageSize(this));

            loadRemoteImage(image, previewUrl);

            TextView hint = text(
                    "Ketuk untuk lihat HD",
                    10,
                    mine ? "#D9EBFF" : "#64748B",
                    true);
            hint.setTextColor(mine ? 0xffd9ebff : chatChrome.secondaryColor());
            wrapper.addView(
                    hint,
                    new LinearLayout.LayoutParams(-2, -2));

            image.setOnClickListener(v -> showHdImage(hdUrl));
            hint.setOnClickListener(v -> showHdImage(hdUrl));

        } else {
            TextView bubble = text(
                    content,
                    13,
                    mine ? "#FFFFFF" : "#0F172A",
                    false);
            bubble.setTextSize(14);
            bubble.setTextColor(mine ? Color.WHITE : chatChrome.textColor());
            DriverResponsiveUi.configureChatBubble(this, bubble, false);
            wrapper.addView(
                    bubble,
                    new LinearLayout.LayoutParams(-2, -2));
        }

        TextView timestamp=text("",10,"#64748B",false);
        chatStyle.receipt(timestamp,message,mine);
        chatStyle.appendMeta(wrapper,timestamp);
        E2eeEntry.receipt(timestamp,message,mine);
        if(mine && !secure)receiptViews.put(message.optInt("id",0),timestamp);
        chatStyle.decorate(wrapper,message,mine,isSimpelRoom());

        if (animate) animateMessage(wrapper, mine);
    }

    protected void updateReceipt(JSONObject message) {
        int id = message.optInt("id", 0);
        TextView receipt = receiptViews.get(id);
        if (receipt == null) return;

        String sender = DriverMessageStatus.normalize(message.optString("sender_type", ""));
        if (!"driver".equals(sender)) return;

        chatStyle.receipt(receipt,message,true);
    }
}
