package com.transiva.app;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.lang.ref.WeakReference;

/** Runs the guard on normal screens. Splash owns its own blocking startup check. */
public class TransivaCustomerApplication extends Application implements Application.ActivityLifecycleCallbacks {
    private static volatile TransivaCustomerApplication instance;
    private static volatile WeakReference<Activity> currentActivity =
            new WeakReference<>(null);

    private final Handler main = new Handler(Looper.getMainLooper());

    @Override public void onCreate() {
        super.onCreate();
        SecureTokenStore.migrateLegacy(this);
        CustomerChatNoticeState.ensure(this);
        CallDeliveryTrace.resume(this);
        CallReliabilityRuntime.install(this);
        instance = this;
        if(BuildConfig.LOCAL_VERIFICATION){
            com.google.firebase.crashlytics.FirebaseCrashlytics.getInstance().setCrashlyticsCollectionEnabled(false);
            com.google.firebase.analytics.FirebaseAnalytics.getInstance(this).setAnalyticsCollectionEnabled(false);
            com.google.firebase.messaging.FirebaseMessaging.getInstance().setAutoInitEnabled(false);
        }
        CustomerAppSettings.install(this);
        CustomerPerformanceMetrics.install();
        CustomerStartupManager.installCritical(this);
        TransivaNetworkMonitor.addListener(state->StableRouteEngine.clearVisualCache());
        TransivaCrashReporter.user(this);
        registerActivityLifecycleCallbacks(this);
        CustomerStartupManager.deferNonCritical(this);
    }

    @Override public void onActivityResumed(Activity activity) {
        FcmReadinessBanner.attach(activity);
        currentActivity = new WeakReference<>(activity);
        CustomerPerformanceMetrics.resumed(activity);
        TransivaCrashReporter.screen(activity);
        CustomerAnalytics.screen(activity, activity.getClass().getSimpleName());
        TransivaCrashReporter.user(activity);
        CustomerFcmTokenSync.syncIfNeeded(activity);
        AppUpdateRuntimeGate.onActivityResumed(activity);
        NetworkStatusBanner.attach(activity);
        if (activity instanceof SplashActivity || activity instanceof UpdateDownloadActivity) return;
        SessionManager chatSession = new SessionManager(this);
        if (chatSession.isLoggedIn() && "customer".equalsIgnoreCase(chatSession.getRole())) {
            try { CustomerChatNotificationPoller.start(this, Integer.parseInt(chatSession.getUserId())); }
            catch (NumberFormatException ignored) { }
        }
        if(activity instanceof CustomerDashboardActivity && chatSession.isLoggedIn()
                && "customer".equalsIgnoreCase(chatSession.getRole()) && CustomerReferralLinkStore.needsRoute(this)) {
            CustomerReferralLinkStore.markRouted(this);
            activity.startActivity(new android.content.Intent(activity,CustomerReferralActivity.class));
        }
        CustomerProfileCache.warm(this);
        main.postDelayed(() -> {
            if (!activity.isFinishing()) {
                try {
                    SessionManager session = new SessionManager(activity);
                    if (session.isLoggedIn() && "customer".equalsIgnoreCase(session.getRole())) {
                        RootSecurityGuard.protect(activity);
                        MockLocationGuard.protect(activity);
                    }
                } catch (Throwable ignored) { }
            }
        }, 250L);
    }

    /**
     * FCM hanya menjadi trigger. Source of truth tetap customer_security_policy.php.
     * Foreground: policy diterapkan langsung.
     * Background: cache dihapus; Activity berikutnya otomatis membaca policy baru.
     */
    public static void onSecurityPolicyChanged() {
        TransivaCustomerApplication app = instance;
        if (app == null) return;

        CustomerSecurityPolicy.invalidate(app);

        app.main.post(() -> {
            Activity activity = currentActivity.get();

            if (activity == null
                    || activity.isFinishing()
                    || activity.isDestroyed()
                    || activity instanceof SplashActivity
                    || activity instanceof UpdateDownloadActivity) {
                return;
            }

            try {
                SessionManager session = new SessionManager(activity);
                if (!session.isLoggedIn()
                        || !"customer".equalsIgnoreCase(session.getRole())) {
                    return;
                }
            } catch (Throwable ignored) {
                return;
            }

            // Kedua guard membaca policy terbaru. Request kedua biasanya memakai
            // cache yang baru ditulis request pertama.
            MockLocationGuard.protectFresh(activity);
            RootSecurityGuard.protectFresh(activity);
        });
    }

    @Override public void onActivityCreated(Activity activity, Bundle state) { RupiahGoldText.install(activity); }
    @Override public void onActivityStarted(Activity activity) { }
    @Override public void onActivityPaused(Activity activity) {
        FcmReadinessBanner.detach(activity);
        NetworkStatusBanner.detach(activity);
        Activity current = currentActivity.get();
        if (current == activity) {
            currentActivity = new WeakReference<>(null);
        }
    }
    @Override public void onActivityStopped(Activity activity) { }
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) { }
    @Override public void onActivityDestroyed(Activity activity) {FcmReadinessBanner.detach(activity);}
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
                || level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            ImageMemoryDiskCache.clearMemory();
            StableRouteEngine.clearVisualCache();
        } else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            ImageMemoryDiskCache.trimMemory();
        }
    }

    static boolean foregroundOwnsActiveOrderRead() {
        Activity active = currentActivity.get();
        return active instanceof SplashActivity || active instanceof CustomerDashboardActivityScreenCore;
    }

    public static Application appContext() {
        return instance;
    }

}
