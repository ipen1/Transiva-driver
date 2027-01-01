package com.transiva.app.driver.data;

import com.transiva.app.SessionManager;
import com.transiva.app.DriverNetworkExecutor;
import com.transiva.app.DriverOrderActions;
import com.transiva.app.DriverOrderTelemetry;
import com.transiva.app.driver.domain.DriverDashboardRepository;
import com.transiva.app.driver.domain.DriverDashboardState;
import com.transiva.app.driver.domain.DriverOrder;

import org.json.JSONObject;

public final class DriverDashboardRepositoryImpl implements DriverDashboardRepository {

    private final DriverApiClient api;
    private final DriverApiClient orderApi;
    private final SessionManager session;
    private DriverApiClient dashboardRead;
    private java.util.concurrent.FutureTask<Void> dashboardTask;
    private long readGeneration;

    public DriverDashboardRepositoryImpl(SessionManager session) {
        this.session = session;
        api = new DriverApiClient(session);
        orderApi = new DriverApiClient(session, true);
    }

    @Override
    public synchronized void cancelDashboardRead() {
        ++readGeneration;DriverApiClient old=dashboardRead;dashboardRead=null;
        if(old!=null)old.shutdown();
        DriverNetworkExecutor.cancelDashboardRead(dashboardTask);dashboardTask=null;
    }

    private synchronized boolean currentRead(DriverApiClient client){return dashboardRead==client;}
    private synchronized void finishRead(DriverApiClient client){
        if(dashboardRead==client){dashboardRead=null;dashboardTask=null;}
        client.shutdown();
    }
    @Override
    public void loadDashboard(boolean freshOrders, DashboardCallback callback) {
        final long ticket;
        synchronized(this){cancelDashboardRead();ticket=readGeneration;}
        // Acquire the session lock outside this repository lock. Callbacks on the
        // main thread may already hold the session lock while starting a read.
        DriverApiClient[] slot=new DriverApiClient[1];
        if(!api.applyIfCurrent(()->slot[0]=new DriverApiClient(session))){
            callback.onError(0,"SESSION_CHANGED","Sesi berubah.");return;
        }
        final DriverApiClient read=slot[0];
        boolean accepted;
        synchronized(this){
            if(ticket!=readGeneration){read.shutdown();return;}
            dashboardRead=read;
            dashboardTask=new java.util.concurrent.FutureTask<Void>(() -> {
                try {
                    if(!currentRead(read))return null;
                    DriverApiClient.Result result = freshOrders
                            ? read.getOnce("driver_dashboard_native.php?fresh_orders=1")
                            : read.get("driver_dashboard_native.php");
                    if(!currentRead(read))return null;
                    JSONObject driver = result.body.optJSONObject("driver");
                    if(driver!=null)read.applyIfCurrent(()->{
                        synchronized(this){if(currentRead(read))session.updateDriverRuntime(driver);}
                    });
                    DriverDashboardState state = DriverDashboardMapper.map(result.body);
                    if(currentRead(read))callback.onSuccess(state);
                } catch (DriverApiClient.ApiException error) {
                    if(currentRead(read))callback.onError(error.status,error.code,error.getMessage());
                } catch (RuntimeException error) {
                    if(currentRead(read))callback.onError(0,"PAYLOAD_ERROR","Data Beranda belum dapat ditampilkan.");
                } finally {finishRead(read);}
                return null;
            });
            accepted=DriverNetworkExecutor.executeDashboardRead(dashboardTask);
            if(!accepted)finishRead(read);
        }
        if(!accepted)callback.onError(0,"QUEUE_BUSY","Antrean jaringan penuh. Coba lagi sebentar.");
    }

    @Override
    public void setOnline(boolean online, String driverType, ActionCallback callback) {
        if (!DriverNetworkExecutor.execute(() -> {
            try {
                JSONObject body = new JSONObject();
                // driver_type tidak dikirim lagi. Backend mengambil tipe driver
                // yang authoritative dari driver_profiles agar session lama tidak
                // dapat menimpa bike/car saat toggle online.
                body.put("is_online", online ? 1 : 0);

                DriverApiClient.Result result =
                        api.postIdempotent("driver_set_status_native.php", body);

                // Jangan anggap sukses hanya karena HTTP 200. Status dan user_id
                // yang dikembalikan server wajib sesuai akun login saat ini.
                // Backend tidak boleh membuat / memilih driver_profile milik akun lain.
                boolean serverOnline = result.body.optInt("is_online", -1) == 1;
                int serverUserId = result.body.optInt("user_id", 0);
                int sessionUserId = 0;
                try {
                    String raw = session.getId();
                    if (raw == null || raw.trim().isEmpty()) raw = session.getUserId();
                    sessionUserId = Integer.parseInt(raw == null ? "0" : raw.trim());
                } catch (Exception ignored) { }

                if (sessionUserId > 0 && serverUserId > 0 && serverUserId != sessionUserId) {
                    callback.onError(
                            409,
                            "DRIVER_PROFILE_USER_MISMATCH",
                            "Profil driver server tidak sesuai dengan akun yang sedang login."
                    );
                    return;
                }

                if (!result.body.has("is_online") || serverOnline != online) {
                    callback.onError(
                            result.status,
                            "STATUS_NOT_PERSISTED",
                            "Status driver belum tersimpan di server."
                    );
                    return;
                }

                if(!api.applyIfCurrent(()->{
                    session.updateDriverRuntime(result.body);
                    session.put("driver_server_online",serverOnline?"1":"0");
                })) {callback.onError(0,"SESSION_CHANGED","Sesi berubah.");return;}

                callback.onSuccess(
                        result.body.optString("message",
                                online ? "Driver online" : "Driver offline"),
                        null
                );
            } catch (Exception error) {
                handle(error, callback, "Payload status tidak valid.");
            }
        })) callback.onError(0, "QUEUE_BUSY", "Antrean jaringan penuh. Coba lagi sebentar.");
    }

    @Override
    public void acceptOrder(String orderId, String source, String offerToken, ActionCallback callback) {
        if (!DriverNetworkExecutor.executeOrderAction(() -> {
            try {
                DriverOrder order = DriverOrderActions.accept(orderApi, orderId, source, offerToken);
                if (!orderApi.applyIfCurrent(() -> com.transiva.app.DriverBubbleOrders.resolve(
                        session.getContext(), orderId, source))) {
                    callback.onError(0, "SESSION_CHANGED", "Sesi berubah.");
                    return;
                }
                callback.onSuccess("Pesanan berhasil diterima.", order);
            } catch (Exception error) {
                handle(error, callback, "Status penerimaan belum terkonfirmasi. Periksa pesanan aktif.");
            }
        })) callback.onError(0, "QUEUE_BUSY", "Antrean aksi penuh. Coba lagi sebentar.");
    }

    @Override
    public void cancelOrder(String orderId, String source, String assignmentVersion,
                            String reason, ActionCallback callback) {
        long started = android.os.SystemClock.elapsedRealtime();
        long tappedAt = System.currentTimeMillis();
        String tapContext = DriverOrderTelemetry.deviceContext(session.getContext());
        DriverOrderTelemetry.local(session.getContext(), "cancel_tap · #" + orderId + " · " + tapContext);
        if (!DriverNetworkExecutor.executeOrderAction(() -> {
            try {
                String message = DriverOrderActions.cancel(orderApi, session, orderId, source,
                        assignmentVersion, reason, started, tappedAt, tapContext);
                callback.onSuccess(message, null);
            } catch (Exception error) {
                handle(error, callback, "Status pembatalan belum terkonfirmasi. Periksa pesanan aktif.");
            }
        })) callback.onError(0, "QUEUE_BUSY", "Antrean aksi penuh. Coba lagi sebentar.");
    }

    private void handle(
            Exception error,
            ActionCallback callback,
            String fallback
    ) {
        if (error instanceof DriverApiClient.ApiException) {
            DriverApiClient.ApiException apiError =
                    (DriverApiClient.ApiException) error;
            callback.onError(
                    apiError.status,
                    apiError.code,
                    apiError.getMessage()
            );
        } else {
            callback.onError(0, "PAYLOAD_ERROR", fallback);
        }
    }

    @Override
    public void destroy() {
        cancelDashboardRead();
        api.shutdown();
        orderApi.shutdown();
    }
}
