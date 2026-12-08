package com.transiva.app;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import com.transiva.app.driver.data.DriverApiClient;
import org.json.JSONException;
import org.json.JSONObject;

public final class SimpelPushReceiptWorker extends Worker {
    public SimpelPushReceiptWorker(@NonNull Context context,@NonNull WorkerParameters parameters) {
        super(context,parameters);
    }

    static void enqueue(Context context,String contactId) {
        String owner=NavigationSessionStore.identity(context);
        if (owner.isEmpty()) return;
        try {
            Data data=new Data.Builder().putString("contact_id",contactId)
                    .putString("owner",owner).putLong("queued_at",System.currentTimeMillis()).build();
            OneTimeWorkRequest work=new OneTimeWorkRequest.Builder(SimpelPushReceiptWorker.class)
                    .setInputData(data).setConstraints(new Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED).build()).build();
            WorkManager.getInstance(context).enqueueUniqueWork("simpel-receipt-"+contactId,
                    ExistingWorkPolicy.KEEP,work);
        } catch (RuntimeException ignored) { }
    }

    @NonNull @Override public Result doWork() {
        Data data=getInputData();
        String contactId=data.getString("contact_id");
        long age=System.currentTimeMillis()-data.getLong("queued_at",0);
        if (contactId==null || !contactId.matches("PUD[0-9A-F]{24}") || age>86400000L || age< -60000L) {
            return Result.success();
        }
        Context context=getApplicationContext();
        DriverApiClient api=new DriverApiClient(new SessionManager(context),true);
        try {
            String owner=NavigationSessionStore.identity(context);
            if (owner.isEmpty() || !owner.equals(data.getString("owner"))) return Result.success();
            api.post("transsend_contact.php",new JSONObject().put("action","ack_received").put("contact_id",contactId));
            return Result.success();
        } catch (DriverApiClient.ApiException error) {
            boolean retry=error.status==0 || error.status==429 || error.status>=500;
            return retry && getRunAttemptCount()<4?Result.retry():Result.success();
        } catch (JSONException invalid) {
            return Result.success();
        } finally {
            api.shutdown();
        }
    }
}
