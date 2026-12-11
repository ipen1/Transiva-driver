package com.transiva.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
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

    public E2eeWorker(Context context, WorkerParameters params) {super(context,params);}

    private static Constraints online() {return new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();}

    static void refresh(Context context,boolean periodic) {
        WorkManager work=WorkManager.getInstance(context);
        work.enqueueUniqueWork("transiva-secure-chat-now",ExistingWorkPolicy.APPEND_OR_REPLACE,
                new OneTimeWorkRequest.Builder(E2eeWorker.class).setConstraints(online()).build());
        if (periodic) work.enqueueUniquePeriodicWork("transiva-secure-chat-inbox",ExistingPeriodicWorkPolicy.KEEP,
                new PeriodicWorkRequest.Builder(E2eeWorker.class,15,TimeUnit.MINUTES).setConstraints(online()).build());
    }

    @Override public Result doWork() {
        Context context=getApplicationContext();
        try {
            E2eeApi api=new E2eeApi(context);
            if (!new File(context.getNoBackupFilesDir(),"secure-chat-"+api.uid+"/identity.sealed").isFile()) return Result.success();
            E2eeSync.sync(context);
            return Result.success();
        } catch (Exception error) {
            return getRunAttemptCount()<3 ? Result.retry() : Result.success();
        }
    }

    static boolean handlePush(Context context,Map<String,String> data) {
        if (!"chat_e2ee_pending".equals(data.get("type"))) return false;
        String uid=new SessionManager(context).getId();
        if (uid==null || !uid.equals(data.get("target_user_id")) || !E2eeApi.SCOPE.equals(data.get("target_app_scope"))) return true;
        refresh(context,true);
        String kind=data.get("channel");
        if (kind==null || !("order".equals(kind) || "merchant".equals(kind) || "barber".equals(kind))) return true;
        Intent intent=new Intent(context,E2eeActivity.class).putExtra("channel",kind)
                .putExtra("room_id",data.get("room_id")).putExtra("order_id",data.get("order_id"))
                .putExtra("order_db_id",data.get("order_db_id")).putExtra("source",data.get("source"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        NotificationManager notifications=context.getSystemService(NotificationManager.class);
        if (notifications==null) return true;
        int id=("secure-chat"+data.get("room_id")+data.get("order_id")).hashCode() & 0x7fffffff;
        PendingIntent open=PendingIntent.getActivity(context,id,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT>=26) {
            notifications.createNotificationChannel(new NotificationChannel(CHANNEL,"Chat aman",NotificationManager.IMPORTANCE_DEFAULT));
            builder=new Notification.Builder(context,CHANNEL);
        } else builder=new Notification.Builder(context);
        try {
            notifications.notify(id,builder.setSmallIcon(android.R.drawable.stat_notify_chat)
                    .setContentTitle("Pesan terenkripsi").setContentText("Buka Transiva untuk membaca pesan.")
                    .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).setContentIntent(open).build());
        } catch (SecurityException ignored) { /* Notification authorization is optional. */ }
        return true;
    }
}
