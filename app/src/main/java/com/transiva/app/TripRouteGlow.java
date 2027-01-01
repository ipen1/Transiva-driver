package com.transiva.app;

import android.animation.ValueAnimator;
import android.os.SystemClock;
import android.view.animation.LinearInterpolator;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.model.*;
import java.util.*;

/** Stationary-only trip decoration. Exact route remains untouched. */
final class TripRouteGlow {
    private ValueAnimator animator;
    private final Polyline[] glow=new Polyline[5];
    void start(GoogleMap map,List<LatLng> points,float width){
        stop();
        if(points.size()<2||points.size()>1200||android.os.Build.VERSION.SDK_INT>=26&&!ValueAnimator.areAnimatorsEnabled())return;
        final List<LatLng> path=new ArrayList<>(points);
        final double[] meters=new double[path.size()];
        for(int i=1;i<path.size();i++){LatLng a=path.get(i-1),b=path.get(i);meters[i]=meters[i-1]+NavigationGeometry.meters(a.latitude,a.longitude,b.latitude,b.longitude);}
        final double total=meters[meters.length-1];if(!Double.isFinite(total)||total<1)return;
        try{
            for(int i=0;i<glow.length;i++)glow[i]=map.addPolyline(new PolylineOptions().width(Math.max(1,width*.60f))
                .color(0x00E6FBFF).zIndex(4.1f).startCap(new ButtCap()).endCap(new ButtCap()).jointType(JointType.ROUND));
            animator=ValueAnimator.ofFloat(0,1);animator.setDuration((long)(2600+Math.min(1800,Math.log1p(total/600)*450)));animator.setRepeatCount(1);animator.setInterpolator(new LinearInterpolator());
            final long[] last={-1000};final List<LatLng> line=new ArrayList<>();
            animator.addUpdateListener(a->{
                long t=SystemClock.elapsedRealtime();if(t-last[0]<40||animator!=a)return;last[0]=t;
                try{
                    double screenMeters=38*156543.03392*Math.max(.01,Math.cos(Math.toRadians(path.get(0).latitude)))/Math.pow(2,map.getCameraPosition().zoom);
                    double span=Math.max(.1,Math.min(total*.075,screenMeters));
                    double lead=-span+(total+2*span)*(float)a.getAnimatedValue();
                    for(int i=0;i<glow.length;i++){
                        Polyline g=glow[i];if(g==null)continue;
                        double from=Math.max(0,lead-span+span*i/glow.length),to=Math.min(total,lead-span+span*(i+1)/glow.length);
                        if(to<=from){g.setVisible(false);continue;}
                        int first=segment(meters,from),end=segment(meters,to);
                        line.clear();line.add(interpolate(path,meters,first,from));
                        for(int j=first+1;j<=end;j++)line.add(path.get(j));line.add(interpolate(path,meters,end,to));
                        double weight=Math.sin(Math.PI*(i+.5)/glow.length);
                        g.setColor(((int)(145*weight*weight)<<24)|0x00E6FBFF);g.setPoints(line);g.setVisible(true);
                    }
                }catch(RuntimeException optional){stop();}
            });
            animator.addListener(new android.animation.AnimatorListenerAdapter(){@Override public void onAnimationEnd(android.animation.Animator a){if(animator==a){removeGlow();animator=null;}}});
            animator.start();
        }catch(RuntimeException optional){stop();}
    }
    private static int segment(double[] m,double x){int lo=0,hi=m.length-1;while(hi-lo>1){int mid=(lo+hi)/2;if(m[mid]<=x)lo=mid;else hi=mid;}return lo;}
    private static LatLng interpolate(List<LatLng> path,double[] m,int i,double x){LatLng a=path.get(i),b=path.get(i+1);double f=m[i+1]>m[i]?Math.max(0,Math.min(1,(x-m[i])/(m[i+1]-m[i]))):1;return new LatLng(a.latitude+(b.latitude-a.latitude)*f,a.longitude+((b.longitude-a.longitude+540)%360-180)*f);}
    private void removeGlow(){for(int i=0;i<glow.length;i++)if(glow[i]!=null){try{glow[i].remove();}catch(RuntimeException ignored){}glow[i]=null;}}
    void stop(){if(animator!=null){ValueAnimator a=animator;animator=null;a.cancel();}removeGlow();}
}
