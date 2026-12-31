package com.transiva.app;
import android.animation.ValueAnimator;
import android.os.SystemClock;
import android.view.animation.LinearInterpolator;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.model.*;
import java.util.*;

/** Decorative overlay, only while stopped/foreground. Never alters navigation geometry. */
final class TripRouteGlow {
    private ValueAnimator animator;
    private Polyline glow;
    void start(GoogleMap map,List<LatLng> points,float width){
        stop();
        if(points.size()<2||points.size()>1200||android.os.Build.VERSION.SDK_INT>=26&&!ValueAnimator.areAnimatorsEnabled())return;
        final List<LatLng> path=new ArrayList<>(points);
        final double[] meters=new double[path.size()];
        for(int i=1;i<path.size();i++){LatLng a=path.get(i-1),b=path.get(i);meters[i]=meters[i-1]+NavigationGeometry.meters(a.latitude,a.longitude,b.latitude,b.longitude);}
        final double total=meters[meters.length-1];if(!Double.isFinite(total)||total<1)return;
        glow=map.addPolyline(new PolylineOptions().width(width).color(0xDAE6FBFF).zIndex(4.1f).startCap(new RoundCap()).endCap(new RoundCap()).jointType(JointType.ROUND));
        animator=ValueAnimator.ofFloat(0,1);animator.setDuration(2400);animator.setRepeatCount(1);animator.setInterpolator(new LinearInterpolator());
        final long[] last={0};
        animator.addUpdateListener(a->{long t=SystemClock.elapsedRealtime();if(t-last[0]<55||glow==null)return;last[0]=t;
            double end=total*(float)a.getAnimatedValue(),begin=Math.max(0,end-total*.08);
            int first=segment(meters,begin),finalSeg=segment(meters,end);
            List<LatLng> line=new ArrayList<>();line.add(interpolate(path,meters,first,begin));
            for(int i=first+1;i<=finalSeg;i++)line.add(path.get(i));
            line.add(interpolate(path,meters,finalSeg,end));glow.setPoints(line);
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter(){@Override public void onAnimationEnd(android.animation.Animator a){removeGlow();animator=null;}});
        animator.start();
    }
    private static int segment(double[] m,double x){int lo=0,hi=m.length-1;while(hi-lo>1){int mid=(lo+hi)/2;if(m[mid]<=x)lo=mid;else hi=mid;}return lo;}
    private static LatLng interpolate(List<LatLng> path,double[] m,int i,double x){LatLng a=path.get(i),b=path.get(i+1);double f=m[i+1]>m[i]?Math.max(0,Math.min(1,(x-m[i])/(m[i+1]-m[i]))):1;return new LatLng(a.latitude+(b.latitude-a.latitude)*f,a.longitude+((b.longitude-a.longitude+540)%360-180)*f);}
    private void removeGlow(){if(glow!=null){try{glow.remove();}catch(RuntimeException ignored){}glow=null;}}
    void stop(){if(animator!=null){ValueAnimator a=animator;animator=null;a.cancel();}removeGlow();}
}
