package com.transiva.app;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.text.TextUtils;

import androidx.core.app.NotificationCompat;
import androidx.core.app.Person;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;
public class TransivaFirebaseService extends TransivaFirebaseServiceLayer2 {

    @Override
    public void onCreate() {
        super.onCreate();
        createChannels();
        TransivaRichNotificationManager.createChannel(this);
    }

    @Override
    public void onNewToken(String token) {
        super.onNewToken(token);

        String cleanToken = safe(token);

        if (cleanToken.isEmpty()) {
            return;
        }

        saveTokenLocal(cleanToken);
        sendTokenToServer(cleanToken);

    }

    @Override
    public void onMessageReceived(
            RemoteMessage remoteMessage
    ) {
        super.onMessageReceived(remoteMessage);
        processMessage(remoteMessage,false);
    }

    private void processMessage(RemoteMessage remoteMessage,boolean verifiedChat) {
        createChannels();

        Map<String, String> data =
                remoteMessage.getData();
        if (data != null && E2eeWorker.handlePush(this,data)) return;

        if(data!=null&&"webrtc_call".equalsIgnoreCase(data.get("type"))&&"incoming_call".equalsIgnoreCase(data.get("event")))CallDeliveryTrace.record(this,data,"PUSH_RECEIVED","");
        if(!FcmSessionTarget.accept(this,data))return;
        DepositRefreshSignal.receive(data);
        if (data != null && "transsend_contact".equals(data.get("type"))) {
            try {
                if (Long.parseLong(data.get("contact_expires_epoch")) <= System.currentTimeMillis() / 1000L) return;
            } catch (NumberFormatException error) {
                return;
            }
        }

        // Validate before consuming the FCM dedupe receipt. Side effects remain inside the same session.
        if(!verifiedChat && data!=null && DriverChatNotificationPolicy.guarded(first(data.get("type"),data.get("notif_type"),data.get("category"),"general"))) {
            DriverChatNotificationGate.dispatch(this,data,()->processMessage(remoteMessage,true));
            return;
        }

        if (DriverFcmDeduplicator.isDuplicate(this, remoteMessage.getMessageId(), data)) {
            return;
        }

        String pushType = data == null ? "" : first(data.get("type"), data.get("notif_type"), "");
        if (isNewIncomingOrder(pushType, data)) DriverOrderTelemetry.push(this, data, "push_received");
        if (PushExpiryPolicy.expiredOrder(data,System.currentTimeMillis())) return;

        if (data == null || data.isEmpty()) {
            String title =
                    remoteMessage.getNotification() != null
                            ? remoteMessage
                                    .getNotification()
                                    .getTitle()
                            : "Transiva";

            String body =
                    remoteMessage.getNotification() != null
                            ? remoteMessage
                                    .getNotification()
                                    .getBody()
                            : "Notifikasi baru";

            showNotification(
                    "general",
                    first(title, "Transiva"),
                    first(body, "Notifikasi baru"),
                    "",
                    "",
                    "",
                    data
            );
            return;
        }

        String type = first(
                data.get("type"),
                data.get("notif_type"),
                data.get("category"),
                "general"
        ).toLowerCase();

        if(verifiedChat)DriverChatNotificationPoller.wake();

        // Rich Notification 1.0 owns a completely separate path. Return immediately so
        // promo/banner pushes cannot touch order, chat, call or session state machines.
        if (TransivaRichNotificationManager.isRichType(type)) {
            TransivaRichNotificationManager.show(this, data);
            return;
        }

        if ("driver_global_mention".equals(type)) {
            try {
                long mentionId = Long.parseLong(first(data.get("message_id"), "0"));
                DriverGlobalChatStore.onMentionPush(this, mentionId);
            } catch (Throwable t) {
                TransivaDiagnostics.error(this,"fcm","MENTION_PUSH_PARSE_FAILED",t);
                DriverGlobalChatStore.onMentionPush(this, 0L);
            }
        }

        if ("webrtc_call".equals(type) && "incoming_call".equalsIgnoreCase(first(data.get("event"),""))) {
            IncomingCallNotifier.receive(this,data);return;
        }

        if ("webrtc_call".equals(type)) {
            final String event = first(data.get("event"), "").toLowerCase();
            final String callId = first(data.get("call_id"), "");

            // Only a genuinely new incoming call is allowed to open the call UI.
            // All state/signaling events are consumed here so they cannot launch
            // WebRtcCallActivity again through a PendingIntent/full-screen intent.
            if ("call_accepted".equals(event) || "accepted".equals(event)) {
                IncomingCallAlertManager.resolve(callId);
                sendCallState(callId, "accepted");
                cancelCallNotification(callId);
                return;
            }

            if ("call_ended".equals(event)
                    || "call_rejected".equals(event)
                    || "call_missed".equals(event)
                    || "ended".equals(event)
                    || "rejected".equals(event)
                    || "missed".equals(event)) {
                String status;
                if (event.contains("reject")) status = "rejected";
                else if (event.contains("miss")) status = "missed";
                else status = "ended";
                IncomingCallAlertManager.resolve(callId);
                sendCallState(callId, status);
                cancelCallNotification(callId);
                return;
            }

            // SDP/candidate/ringing/update pushes are not UI launches. The active
            // call Activity already polls signaling from the backend.
            if (!DriverFcmPolicy.shouldLaunchIncomingCall(type, data)) {
                return;
            }
        }


        if ("security_policy_changed".equals(type)
                || "driver_security_policy_changed".equals(type)) {
            // FCM hanya trigger. Source of truth tetap database/server.
            DriverSecurityPolicy.invalidate(this);
            TransivaDriverApplication.onSecurityPolicyChanged();
            return;
        }

        if (DriverFcmPolicy.isTerminalSessionEvent(type, data)) {
            String reason = first(
                    data.get("reason"),
                    data.get("code"),
                    type.equals("device_banned") ? "DEVICE_BANNED" : "DEVICE_RESET"
            );
            ForceLogoutManager.execute(this, reason);
            return;
        }

        String title = first(
                data.get("title"),
                "Transiva"
        );

        String body = first(
                data.get("body"),
                data.get("message"),
                "Notifikasi baru"
        );

        if ("merchant_driver_chat".equals(type)) body = first(data.get("chat_preview"), body);

        String orderId = first(
                data.get("order_id"),
                data.get("id_order"),
                data.get("orderId"),
                ""
        );

        String roomId = first(
                data.get("room_id"),
                data.get("chat_room"),
                ""
        );

        String url = first(
                data.get("url"),
                data.get("link"),
                ""
        );

        // Persist customer-chat unread state so navigation can recover the indicator
        // even if it was briefly covered by the call screen/backgrounded. Merchant/global
        // chat must not light the customer-message action.
        if (isMerchantDriverChat(type, data)) {
            String chatId = first(data.get("chat_id"), data.get("message_id"), "");
            try {
                DriverMessageUnreadRepository.merchantUnread(this, roomId, Long.parseLong(chatId));
            } catch (NumberFormatException ignored) { }
        } else if (isChat(type) && !"driver_global_mention".equals(type) && !orderId.isEmpty()) {
            long messageId;
            try { messageId = Long.parseLong(first(data.get("chat_id"), data.get("message_id"), "0")); }
            catch (NumberFormatException ignored) { messageId = 0; }
            DriverMessageUnreadRepository.markUnread(this, orderId, roomId, messageId);
        }

        boolean newOffer = isNewIncomingOrder(type, data);
        if (newOffer) publishBubbleEvent(type, title, body, orderId, roomId, data);

        // FCM adalah jalur utama real-time. Saat dashboard sedang terbuka,
        // kirim sinyal lokal agar data langsung refresh tanpa menunggu polling berikutnya.
        boolean assignedFromChat = "transsend_contact".equals(type) && "transsend_ordered".equals(data.get("event"));
        if (assignedFromChat || isDriverRealtimeType(type) || isChat(type)) {
            try {
                Intent changed = new Intent(ACTION_DRIVER_DATA_CHANGED);
                changed.setPackage(getPackageName());
                changed.putExtra("type", assignedFromChat ? "trip_assigned" : type);
                changed.putExtra("order_id", orderId);
                changed.putExtra("room_id", roomId);
                if (assignedFromChat) changed.putExtra("contact_id", data.get("contact_id"));
                changed.putExtra("source", data.get("source"));
                sendBroadcast(changed);
            } catch (Throwable ignored) {
                // Push tetap diproses walau refresh lokal gagal.
            }
        }

        if (newOffer) DashboardOfferForeground.maybeOpen(this, orderId, data);
        String simpelContact = DashboardOfferForeground.simpelContactId(data);
        if (!simpelContact.isEmpty()) {
            Intent request = new Intent(DashboardOfferForeground.ACTION_SIMPEL_REQUEST).setPackage(getPackageName())
                    .putExtra(DashboardOfferForeground.SIMPEL_REQUEST, simpelContact);
            sendBroadcast(request);
            DashboardOfferForeground.maybeOpenSimpel(this, simpelContact);
        }
        if (!newOffer) publishBubbleEvent(type, title, body, orderId, roomId, data);

        showNotification(
                type,
                title,
                body,
                orderId,
                roomId,
                url,
                data
        );
        if (!simpelContact.isEmpty()) SimpelPushReceiptWorker.enqueue(this,simpelContact);
    }

    protected void publishBubbleEvent(String type, String title, String body, String orderId, String roomId, Map<String, String> data) {
        try {
            boolean newOrder = isNewIncomingOrder(type, data);
            boolean mention = "driver_global_mention".equalsIgnoreCase(first(type, ""));
            boolean merchant = isMerchantDriverChat(type, data);
            boolean customerChat = isChat(type) && !merchant && !mention;
            if (!newOrder && !mention && !customerChat && !merchant) return;
            String source = PushExpiryPolicy.value(data, "source");
            if (newOrder) {
                orderId = first(PushExpiryPolicy.value(data, "order_db_id"), orderId);
                long batch = 0;
                try { batch = Long.parseLong(PushExpiryPolicy.value(data, "batch_no")); }
                catch (NumberFormatException ignored) { }
                if (!DriverBubbleOrders.offer(this, orderId, source,
                        PushExpiryPolicy.remainingMillis(data, System.currentTimeMillis(), false), batch)) return;
            }
            if (!DriverBubbleController.enabled(this) || !DriverBubbleController.canOverlay(this)) return;

            long mentionId = 0L;
            if (mention) {
                try { mentionId = Long.parseLong(data != null ? first(data.get("message_id"), "0") : "0"); } catch (Throwable ignored) {}
            }

            String text;
            if (newOrder) {
                text = "Orderan baru diterima";
            } else if (mention) {
                String sender = data != null ? first(data.get("sender_name"), data.get("name"), "") : "";
                text = sender.isEmpty() ? first(body, "Nama kamu disebut di chat driver") : sender + " menyebut nama kamu";
            } else if (merchant) {
                orderId = first(PushExpiryPolicy.value(data, "order_db_id"), orderId);
                type = "merchant_driver_chat";
                text = first(body, "Pesan dari Merchant");
            } else {
                String sender = data != null ? first(data.get("sender_name"), data.get("customer_name"), data.get("name"), "Customer") : "Customer";
                String msg = first(body, data != null ? first(data.get("message"), "Pesan baru") : "Pesan baru");
                text = sender + ": " + msg;
            }
            // FCM dapat menghidupkan proses ketika UI sudah dibuang dari Recent Apps.
            // Jika driver masih ONLINE, pastikan foreground owner + bubble diminta hidup
            // sebelum event dipublikasikan. Event sendiri di-queue oleh overlay service.
            if (DriverBubbleController.driverOnline(this)) {
                DriverServiceController.start(this);
                DriverBubbleController.start(this);
            }
            DriverBubbleOverlayService.publish(this, first(type, "general").toLowerCase(), text, orderId, roomId, mentionId, newOrder, source);
        } catch (Throwable ignored) {}
    }

    protected void sendCallState(String callId, String status) {
        if (callId == null || callId.trim().isEmpty()) return;
        try {
            Intent state = new Intent(WebRtcCallActivity.ACTION_CALL_STATE);
            state.setPackage(getPackageName());
            state.putExtra(WebRtcCallActivity.EXTRA_CALL_ID, callId);
            state.putExtra(WebRtcCallActivity.EXTRA_CALL_STATUS, status);
            sendBroadcast(state);
        } catch (Throwable t) {
            TransivaDiagnostics.error(this,"fcm","CALL_STATE_BROADCAST_FAILED",t);
        }
    }

    protected void cancelCallNotification(String callId) {
        if (callId == null || callId.trim().isEmpty()) return;
        try {
            NotificationManager nm =
                    (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(Math.abs(("webrtc_call|" + callId).hashCode()));
        } catch (Throwable ignored) { TransivaDiagnostics.error(this,"fcm","NON_FATAL_EXCEPTION",ignored); }
    }

    protected synchronized void showNotification(
            String type,
            String title,
            String body,
            String orderId,
            String roomId,
            String url,
            Map<String, String> data
    ) {
        if ("webrtc_call".equals(type)) {
            if(data!=null&&"incoming_call".equalsIgnoreCase(first(data.get("event"),"")))IncomingCallNotifier.receive(this,data);
            return;
        }

        TransivaNotificationStore.add(
                this,
                type,
                title,
                body,
                orderId,
                roomId,
                url
        );

        boolean newIncomingOrder = isNewIncomingOrder(type, data);
        boolean simpelRequest = !DashboardOfferForeground.simpelContactId(data).isEmpty();
        String channelId = newIncomingOrder || simpelRequest ? CH_NEW_ORDER : channelForType(type);
        DriverOrderSoundReceipt receipt = newIncomingOrder
                ? DriverOrderSoundReceipt.load(this, orderId, data) : null;
        boolean oneSound = receipt != null && receipt.oneSound;

        Intent intent = buildOpenIntent(
                type,
                orderId,
                roomId,
                url,
                data
        );

        boolean queueOnly = (newIncomingOrder || simpelRequest) && DashboardOfferForeground.hasActiveOrder(this, data);
        if (queueOnly && !simpelRequest) intent = new Intent(this, DriverFloatingOrdersActivity.class);
        if (queueOnly && simpelRequest && TransSimpelPresence.isUnlocked()) {
            intent = new Intent(this, DriverTransSendContactsActivity.class)
                    .putExtra("focus_contact", DashboardOfferForeground.simpelContactId(data));
        }

        if (newIncomingOrder && data != null) {
            intent.putExtra("order_db_id", first(data.get("order_db_id"), ""));
            intent.putExtra("dashboard_offer_token", first(data.get("action_token"), ""));
        }
        intent.addFlags(
                Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP
        );

        String callNotificationId =
                data != null ? first(data.get("call_id"), "") : "";

        String reminderId = "melani_reminder".equals(type) ? first(data.get("reminder_id"), "") : "";
        int requestCode;
        if (!reminderId.isEmpty()) {
            requestCode = ("melani|" + reminderId).hashCode();
        } else if ("webrtc_call".equals(type) && !callNotificationId.isEmpty()) {
            requestCode = Math.abs(("webrtc_call|" + callNotificationId).hashCode());
        } else if (oneSound) {
            requestCode = receipt.notificationId();
        } else {
            requestCode = Math.abs(
                    (
                            type
                                    + "|"
                                    + first(orderId, "")
                                    + "|"
                                    + first(roomId, "")
                                    + "|"
                                    + System.currentTimeMillis()
                    ).hashCode()
            );
        }

        PendingIntent pendingIntent =
                PendingIntent.getActivity(
                        this,
                        requestCode,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT
                                | PendingIntent.FLAG_IMMUTABLE
                );

        NotificationCompat.Builder builder =
                new NotificationCompat.Builder(
                        this,
                        channelId
                )
                        .setSmallIcon(getSmallIcon())
                        .setContentTitle(first(title, "Transiva"))
                        .setContentText(
                                first(body, "Notifikasi baru")
                        )
                        .setStyle(
                                new NotificationCompat.BigTextStyle()
                                        .bigText(
                                                first(
                                                        body,
                                                        "Notifikasi baru"
                                                )
                                        )
                        )
                        .setAutoCancel(true)
                        .setContentIntent(pendingIntent)
                        .setPriority(priorityForType(type))
                        .setCategory(categoryForType(type))
                        .setVisibility(
                                NotificationCompat.VISIBILITY_PUBLIC
                        );



        if (!reminderId.isEmpty()) builder.setOnlyAlertOnce(true);
        boolean merchantDriverChatNotification = isMerchantDriverChat(type, data);
        if (merchantDriverChatNotification) builder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE);

        if (newIncomingOrder || simpelRequest) {
            builder.setTimeoutAfter(Math.max(1,PushExpiryPolicy.remainingMillis(data,System.currentTimeMillis(),false)));
            // Android 8+ mengambil suara dari NotificationChannel.
            // Android 7 dan lebih lama mengambil suara langsung dari Builder.
            if (Build.VERSION.SDK_INT < 26) {
                builder.setSound(orderSoundUri())
                        .setVibrate(new long[]{0L, 350L, 180L, 350L, 180L, 650L})
                        .setLights(0xFF0B7CFF, 700, 700);
            }
            builder.setPriority(NotificationCompat.PRIORITY_MAX)
                    .setCategory(NotificationCompat.CATEGORY_STATUS);
        } else {
            builder.setDefaults(
                    NotificationCompat.DEFAULT_SOUND
                            | NotificationCompat.DEFAULT_VIBRATE
                            | NotificationCompat.DEFAULT_LIGHTS
            );
        }
        if (merchantDriverChatNotification) {
            // Chat may be high priority, but it must remain a normal heads-up
            // notification. Full-screen intent is reserved for incoming calls.
            builder.setCategory(NotificationCompat.CATEGORY_MESSAGE)
                    .setPriority(NotificationCompat.PRIORITY_HIGH);
        }

        // For operationally urgent pushes, briefly wake the display so the
        // heads-up notification can be noticed. Full-screen UI remains reserved
        // for genuine incoming calls, matching modern Android restrictions.
        if (!queueOnly) wakeScreenForPriority(type, false);

        if (
                Build.VERSION.SDK_INT >= 33
                        && ContextCompat.checkSelfPermission(
                                this,
                                Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
        ) {
            if (newIncomingOrder) DriverOrderTelemetry.push(this, data, "notification_blocked");
            return;
        }

        if (newIncomingOrder) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (!NotificationManagerCompat.from(this).areNotificationsEnabled()
                    || (Build.VERSION.SDK_INT >= 26 && manager != null
                    && manager.getNotificationChannel(channelId) != null
                    && manager.getNotificationChannel(channelId).getImportance() == NotificationManager.IMPORTANCE_NONE)) {
                DriverOrderTelemetry.push(this, data, "notification_blocked");
                return;
            }
        }
        if(newIncomingOrder&&PushExpiryPolicy.remainingMillis(data,System.currentTimeMillis(),false)<=0)return;
        if (oneSound) {
            builder.setOnlyAlertOnce(true);
            if (receipt.alreadyAlerted) builder.setSilent(true);
        }
        boolean posted = false;
        try {
            NotificationManagerCompat.from(this).notify(requestCode,builder.build());
            posted = true;
            if (receipt != null) receipt.posted();
            ChatNotificationAck.posted(this,data,channelId);
            if(newIncomingOrder)DriverOrderTelemetry.push(this,data,"notification_posted");
        } catch (RuntimeException notificationError) {
            TransivaDiagnostics.error(this,"notification","NOTIFICATION_FAILED",notificationError);
            if (posted) return;
            try {
                NotificationCompat.Builder fallback=new NotificationCompat.Builder(this,channelId)
                    .setSmallIcon(getSmallIcon()).setContentTitle(first(title,"Transiva"))
                    .setContentText(first(body,"Notifikasi baru")).setContentIntent(pendingIntent)
                    .setVisibility(merchantDriverChatNotification ? NotificationCompat.VISIBILITY_PRIVATE
                            : NotificationCompat.VISIBILITY_PUBLIC)
                    .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true);
                if (merchantDriverChatNotification) fallback.setStyle(new NotificationCompat.BigTextStyle().bigText(body));
                if(newIncomingOrder)fallback.setTimeoutAfter(Math.max(1,PushExpiryPolicy.remainingMillis(data,System.currentTimeMillis(),false)));
                if (oneSound) {
                    fallback.setOnlyAlertOnce(true);
                    if (receipt.alreadyAlerted) fallback.setSilent(true);
                    else if (Build.VERSION.SDK_INT < 26) fallback.setSound(orderSoundUri());
                }
                NotificationManagerCompat.from(this).notify(requestCode,fallback.build());
                if (receipt != null) receipt.posted();
                ChatNotificationAck.posted(this,data,channelId);
                if(newIncomingOrder)DriverOrderTelemetry.push(this,data,"notification_posted");
            }catch(RuntimeException failed){TransivaDiagnostics.error(this,"notification","NOTIFICATION_FALLBACK_FAILED",failed);}
        }

        // Do not start an Activity directly from background FCM. The notification
        // is the sole entry point while backgrounded, so calls stay compliant with
        // Android background-start and Google Play full-screen-intent restrictions.
    }
}
