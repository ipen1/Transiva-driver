package com.transiva.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import java.io.File;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public final class E2eeWorker extends Worker {
    private static final String CHANNEL="transiva_secure_chat";
    private static long nextEnrollment;
    private static String lastEnrollmentSession = "";

    /** Trigger after the normal PIN/login gate, with dashboard as a fallback.
     *  Unique work is bound to the authenticated session, not just the account.
     *  No PIN, password or raw bearer token is put in WorkManager storage.
     */
    static synchronized void enroll(Context context) {
        try {
            Context app = context.getApplicationContext();
            SessionManager session = new SessionManager(app);
            if (!session.isLoggedIn()) return;
            E2eeApi api = new E2eeApi(app);
            if (api.isStaff()) return;
            String tag = api.sessionTagV140();
            long now = android.os.SystemClock.elapsedRealtime();
            if (tag.equals(lastEnrollmentSession) && now < nextEnrollment) return;
            api.requireCurrent();
            WorkManager.getInstance(app).enqueueUniqueWork("transiva-secure-enrollment-v14-" + tag,
                    ExistingWorkPolicy.KEEP, new OneTimeWorkRequest.Builder(E2eeWorker.class)
                            .setConstraints(online())
                            .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
                            .setInputData(new androidx.work.Data.Builder()
                                    .putString("enroll", api.uid)
                                    .putString("enroll_session", tag).build()).build());
            lastEnrollmentSession = tag;
            nextEnrollment = now + TimeUnit.MINUTES.toMillis(10);
        } catch (Exception unavailable) { /* Dashboard and the chat room retain their fallback. */ }
    }

    public E2eeWorker(Context context, WorkerParameters params) {super(context,params);}

    private static Constraints online() {return new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();}

    static void refresh(Context context,boolean periodic) {
        WorkManager work=WorkManager.getInstance(context);
        String account=new SessionManager(context).getId();
        if (account==null || !account.matches("[1-9][0-9]*")) return;
        work.enqueueUniqueWork("transiva-secure-chat-now-"+account,ExistingWorkPolicy.APPEND_OR_REPLACE,
                new OneTimeWorkRequest.Builder(E2eeWorker.class).setConstraints(online())
                        .setInputData(new androidx.work.Data.Builder().putString("notify_account",account).build()).build());
        if (periodic) work.enqueueUniquePeriodicWork("transiva-secure-chat-inbox",ExistingPeriodicWorkPolicy.KEEP,
                new PeriodicWorkRequest.Builder(E2eeWorker.class,15,TimeUnit.MINUTES).setConstraints(online()).build());
    }

    @Override public androidx.work.ForegroundInfo getForegroundInfo() {
        Context context=getApplicationContext();
        NotificationManager manager=context.getSystemService(NotificationManager.class);
        String channel=ensureChannel(manager);
        Notification notification=new androidx.core.app.NotificationCompat.Builder(context,channel)
                .setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle("Sinkronisasi pesan Transiva")
                .setPriority(androidx.core.app.NotificationCompat.PRIORITY_LOW).setSilent(true).build();
        return new androidx.work.ForegroundInfo(702918,notification);
    }

    @Override public Result doWork() {
        Context context=getApplicationContext();
        try {
            E2eeApi api=new E2eeApi(context);
            String pushAccount = getInputData().getString("notify_account");
            if (pushAccount != null && !pushAccount.equals(api.uid)) return Result.success();
            String account = getInputData().getString("enroll");
            if (account != null) {
                String expectedSession = getInputData().getString("enroll_session");
                // Discard stale work, including work created by APKs before V14 FIX.
                if (!account.equals(api.uid) || expectedSession == null
                        || !expectedSession.equals(api.sessionTagV140())
                        || !new SessionManager(context).isLoggedIn() || api.isStaff()) return Result.success();
                if (!api.request(new org.json.JSONObject().put("action", "availability")).optBoolean("enabled")) {
                    return Result.success();
                }
                try (E2eeLocalStore local = new E2eeLocalStore(context, api.uid)) {
                    api.requireCurrent();
                    E2eeSync.register(api, local);
                    api.requireCurrent();
                } catch (E2eeIdentityEngine.RecoveryRequired recovery) {
                    // Login is not permission to silently replace an existing encryption identity.
                    // Existing recovery UI remains available for genuinely different keys.
                    return Result.failure();
                }
            } else if (!new File(context.getNoBackupFilesDir(),"secure-chat-"+api.uid+"/identity.sealed").isFile()) {
                return Result.success();
            }
            boolean remaining=E2eeSync.sync(context,api,getInputData().getBoolean("urgent_inbox",false));
            return remaining && getRunAttemptCount()<4 ? Result.retry() : Result.success();
        } catch (Exception error) {
            return getRunAttemptCount()<3 ? Result.retry() : Result.success();
        }
    }

    static Intent openRoom(Context context, String channel, Intent route) {
        Class<?> target;
        if ("order".equals(channel)) target = DriverChatRoomActivity.class;
        else if ("merchant".equals(channel)) target = DriverMerchantChatActivity.class;
        else return null;
        Intent intent = new Intent(context, target);
        if (route.getExtras() != null) intent.putExtras(route.getExtras());
        if ("barber".equals(channel)) intent.putExtra("open_secure_barber_chat", true);
        else {
            String order = intent.getStringExtra("order_id");
            String room = intent.getStringExtra("room_id");
            if (room == null || room.isEmpty()) intent.putExtra("room_id", order);
            if (intent.getStringExtra("order_source") == null) {
                intent.putExtra("order_source", intent.getStringExtra("source"));
            }
        }
        return intent;
    }

    static boolean handlePush(Context context,Map<String,String> data) {
        if (!"chat_e2ee_pending".equals(data.get("type"))) return false;
        String uid=new SessionManager(context).getId();
        if (uid==null || !uid.equals(data.get("target_user_id")) || !E2eeApi.SCOPE.equals(data.get("target_app_scope"))) return true;
        String id=data.get("message_id");
        try {
            OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(E2eeWorker.class)
                    .setConstraints(online())
                    .setInputData(new androidx.work.Data.Builder().putString("notify_account",uid).putBoolean("urgent_inbox",true).build())
                    .setExpedited(androidx.work.OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST).build();
            String workId = id!=null && id.matches("[a-f0-9]{32}") ? id : "inbox";
            WorkManager.getInstance(context).enqueueUniqueWork("transiva-secure-push-"+uid+"-"+workId,
                    ExistingWorkPolicy.KEEP,request);
        } catch (RuntimeException unavailable) { refresh(context,true); }
        E2eeEntry.onIncoming();
        return true;
    }

    static String preview(org.json.JSONObject row) {
        String type = row.optString("type");
        if ("image".equals(type)) return "Foto";
        if ("voice".equals(type)) return "Pesan suara";
        String text=row.optString("text").trim();
        if (text.startsWith("[[STICKER")) return "Stiker";
        if (text.isEmpty()) return "Pesan baru";
        return text.substring(0,Math.min(280,text.length()));
    }

    static int notificationId(String uid,String room) {
        return ("secure-chat:"+uid+":"+room).hashCode() & 0x7fffffff;
    }

    static boolean showMessage(Context context,E2eeApi api,org.json.JSONObject route,String room,String messageId,
                            org.json.JSONObject message) throws Exception {
        api.requireCurrent();
        String kind=route.optString("channel");
        Intent request = new Intent().putExtra("room_id",route.optString("room_id"))
                .putExtra("order_id",route.optString("order_id")).putExtra("order_db_id",route.optString("order_db_id"))
                .putExtra("source",route.optString("source"));
        Intent target=openRoom(context,kind,request);
        if (target==null) return true;
        target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        String preview=E2eeChatControls.showPreview(context,api.uid) ? preview(message) : "Pesan terenkripsi baru";
        String title = "barber".equals(kind) ? "Chat Barber"
                : "merchant".equals(kind) ? ("driver".equals(E2eeApi.SCOPE)?"Merchant":"Driver")
                : "driver".equals(E2eeApi.SCOPE) ? "Pelanggan" : "Driver";
        E2eeEntry.onIncoming();
        Intent event=new Intent(TransivaFirebaseService.ACTION_DRIVER_DATA_CHANGED).setPackage(context.getPackageName())
                .putExtra("type","merchant".equals(kind)?"merchant_driver_chat":"chat_e2ee")
                .putExtra("room_id",route.optString("room_id")).putExtra("order_id",route.optString("order_id"));
        context.sendBroadcast(event);
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return true;
        NotificationManager manager=context.getSystemService(NotificationManager.class);
        NotificationManagerCompat notifications=NotificationManagerCompat.from(context);
        if (manager==null) return false;
        if (!notifications.areNotificationsEnabled()) return true;
        int notification=notificationId(api.uid,room);
        PendingIntent tap=PendingIntent.getActivity(context,notification,target,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        android.os.Bundle marker = new android.os.Bundle();
        marker.putString("transiva_e2ee_id",messageId);
        marker.putString("transiva_e2ee_owner",api.uid);
        try {
            notifications.notify(notification,
                    new androidx.core.app.NotificationCompat.Builder(context,ensureChannel(manager))
                            .setOnlyAlertOnce(true)
                            .setSmallIcon(android.R.drawable.stat_notify_chat).setContentTitle(title)
                            .setContentText(preview).setStyle(new androidx.core.app.NotificationCompat.BigTextStyle().bigText(preview))
                            .setCategory(androidx.core.app.NotificationCompat.CATEGORY_MESSAGE)
                            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)
                            .setVisibility(androidx.core.app.NotificationCompat.VISIBILITY_PRIVATE)
                            .setPublicVersion(new androidx.core.app.NotificationCompat.Builder(context,CHANNEL)
                                    .setSmallIcon(android.R.drawable.stat_notify_chat).setContentTitle("Transiva")
                                    .setContentText("Pesan terenkripsi baru").build())
                            .setAutoCancel(true).setContentIntent(tap).addExtras(marker).build());
        } catch (SecurityException revoked) {
            return false;
        }
        return true;
    }

    static void dismissPreview(Context context,E2eeApi owner,String room,String messageId) {
        NotificationManager manager=context.getSystemService(NotificationManager.class);
        if (manager==null || !owner.isCurrent()) return;
        int id=notificationId(owner.uid,room);
        for (android.service.notification.StatusBarNotification notification : manager.getActiveNotifications()) {
            if (notification.getId()==id && messageId.equals(notification.getNotification().extras.getString("transiva_e2ee_id"))) {
                manager.cancel(id);
                return;
            }
        }
    }

    private static String ensureChannel(NotificationManager manager) {
        if (Build.VERSION.SDK_INT>=26) {
            manager.createNotificationChannel(new NotificationChannel(CHANNEL,"Pesan Transiva",
                    NotificationManager.IMPORTANCE_HIGH));
        }
        return CHANNEL;
    }
}
