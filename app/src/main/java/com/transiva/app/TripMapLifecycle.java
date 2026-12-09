package com.transiva.app;

import com.google.android.gms.maps.MapView;

/** Keeps a trip map balanced even if it is created after the activity starts. */
final class TripMapLifecycle {
    private MapView map;
    private boolean started, resumed, mapStarted, mapResumed;

    void bind(MapView view) {
        map = view;
        reconcile();
    }

    void start() { started=true; reconcile(); }
    void resume() { resumed=true; reconcile(); }
    void pause() { resumed=false; reconcile(); }
    void stop() { started=false; resumed=false; reconcile(); }

    void destroy() {
        stop();
        if (map != null) map.onDestroy();
        map=null;
    }

    private void reconcile() {
        if (map==null) return;
        if (mapResumed && !resumed) { mapResumed=false; map.onPause(); }
        if (mapStarted && !started) { mapStarted=false; map.onStop(); }
        if (started && !mapStarted) { map.onStart(); mapStarted=true; }
        if (started && resumed && !mapResumed) { map.onResume(); mapResumed=true; }
    }
}
