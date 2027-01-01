package com.transiva.app.driver.domain;

public interface DriverDashboardRepository {

    interface DashboardCallback {
        void onSuccess(DriverDashboardState state);
        void onError(int httpCode, String code, String message);
    }

    interface ActionCallback {
        void onSuccess(String message, DriverOrder order);
        void onError(int httpCode, String code, String message);
    }

    default void loadDashboard(DashboardCallback callback) { loadDashboard(false, callback); }
    void loadDashboard(boolean freshOrders, DashboardCallback callback);
    /** Cancel only dashboard reads, never order actions. */
    default void cancelDashboardRead() {}
    void setOnline(boolean online, String driverType, ActionCallback callback);
    void acceptOrder(String orderId, String source, String offerToken, ActionCallback callback);
    void cancelOrder(
            String orderId,
            String source,
            String assignmentVersion,
            String reason,
            ActionCallback callback
    );
    void destroy();
}
