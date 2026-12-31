package com.transiva.app;

import android.animation.ValueAnimator;
import org.maplibre.android.style.layers.LineLayer;
import static org.maplibre.android.style.layers.PropertyFactory.lineOpacity;

/** Optional MapLibre presentation, isolated from navigation/recovery policy. */
final class NavigationRouteGlow {
    private ValueAnimator animator;
    private LineLayer layer;
    void start(DriverNavigationActivityLayer2 host){
        stop();
        if(!host.styleReady||host.style==null||!host.activityResumed||host.inPictureInPicture||host.currentSpeedKmh>5)return;
        if(android.os.Build.VERSION.SDK_INT>=26&&!ValueAnimator.areAnimatorsEnabled())return;
        try{
            layer=host.style.getLayerAs(DriverNavigationActivityLayer1.ROUTE_GLOW_LAYER);
            if(layer==null)return;
            animator=ValueAnimator.ofFloat(.20f,.38f,.20f);
            animator.setDuration(1050);
            animator.addUpdateListener(a->{
                if(layer!=null){
                    try{layer.setProperties(lineOpacity((float)a.getAnimatedValue()));}
                    catch(RuntimeException ignored){}
                }
            });
            animator.start();
        }catch(RuntimeException ignored){stop();}
    }
    void stop(){
        if(animator!=null){animator.cancel();animator=null;}
        if(layer!=null){
            try{layer.setProperties(lineOpacity(.20f));}catch(RuntimeException ignored){}
            layer=null;
        }
    }
}
