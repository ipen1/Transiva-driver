package com.transiva.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Locale;

final class E2eeVoiceBubble extends LinearLayout {
    private final PlayIcon play;
    private final Wave wave;
    private final TextView time;
    private long duration;

    E2eeVoiceBubble(Context context,JSONObject message,boolean mine) {
        super(context);
        duration=message.optLong("duration");
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(1),dp(2),dp(2),dp(1));
        int foreground=mine?0xffffffff:0xff165389;
        play=new PlayIcon(context,mine?0xff165389:0xffeaf5ff);
        GradientDrawable disk=new GradientDrawable();
        disk.setShape(GradientDrawable.OVAL);
        disk.setColor(mine?0xffeff7ff:0xff1d619e);
        play.setBackground(disk);
        addView(play,new LayoutParams(dp(36),dp(36)));

        LinearLayout strip=new LinearLayout(context);
        strip.setOrientation(VERTICAL);
        LayoutParams stripSize=new LayoutParams(dp(128),-2);
        stripSize.setMarginStart(dp(9));
        addView(strip,stripSize);
        wave=new Wave(context,message.optJSONArray("waveform"),foreground);
        strip.addView(wave,new LayoutParams(-1,dp(24)));
        time=new TextView(context);
        time.setTextSize(10);
        time.setTextColor(foreground);
        strip.addView(time,new LayoutParams(-1,-2));
        reset();
    }

    void setPlaying(boolean playing) {
        play.playing=playing;
        play.invalidate();
        setContentDescription(playing?"Jeda pesan suara":"Putar pesan suara");
    }

    void progress(long position,long mediaDuration) {
        if (mediaDuration>0) duration=mediaDuration;
        wave.position=duration<=0?0:Math.min(1f,(float)position/duration);
        wave.invalidate();
        time.setText(format(position)+" / "+format(duration));
    }

    void reset() {
        setPlaying(false);
        wave.position=0;
        wave.invalidate();
        time.setText(duration>0?format(duration):"Pesan suara");
    }

    private int dp(int value) { return ChatRoomUi.dp(getContext(),value); }
    private static String format(long ms) {
        long seconds=Math.max(0L,ms)/1000;
        return String.format(Locale.US,"%d:%02d",seconds/60,seconds%60);
    }

    static final class Samples {
        private final ArrayList<Integer> peaks=new ArrayList<>();
        private int skip=0, interval=2, peak;

        void take(int value) {
            peak=Math.max(peak,Math.max(0,value));
            if (++skip<interval) return;
            peaks.add(peak);
            peak=0;
            skip=0;
            if (peaks.size()==1024) {
                for(int i=0;i<512;i++) peaks.set(i,Math.max(peaks.get(i*2),peaks.get(i*2+1)));
                peaks.subList(512,1024).clear();
                interval*=2;
            }
        }

        JSONArray bars() {
            JSONArray result=new JSONArray();
            if (peak>0) peaks.add(peak);
            for (int i=0;!peaks.isEmpty() && i<28;i++) {
                int from=i*peaks.size()/28;
                int end=Math.max(from+1,(i+1)*peaks.size()/28);
                int value=0;
                for(int j=from;j<end;j++) value=Math.max(value,peaks.get(j));
                result.put((int)Math.round(100*Math.sqrt(Math.min(32767,value)/32767d)));
            }
            return result;
        }
    }

    private static final class Wave extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final JSONArray bars;
        private final int color;
        float position;
        Wave(Context context,JSONArray bars,int color) {
            super(context);
            this.bars=bars;
            this.color=color;
        }
        @Override protected void onDraw(Canvas canvas) {
            float half=getHeight()*.5f;
            float step=getWidth()/28f;
            paint.setColor(color);
            paint.setStrokeWidth(Math.max(1f,step*.48f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            for (int i=0;i<28;i++) {
                int amplitude=bars==null?0:Math.max(0,Math.min(100,bars.optInt(i)));
                float height=half*(.17f+amplitude/120f);
                paint.setAlpha((i+.5f)/28f<=position?255:115);
                canvas.drawLine(step*(i+.5f),half-height,step*(i+.5f),half+height,paint);
            }
        }
    }

    private static final class PlayIcon extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path triangle=new Path();
        boolean playing;
        PlayIcon(Context context,int color) { super(context);paint.setColor(color); }
        @Override protected void onDraw(Canvas canvas) {
            float w=getWidth(),h=getHeight();
            if (playing) {
                canvas.drawRoundRect(w*.33f,h*.31f,w*.45f,h*.69f,2,2,paint);
                canvas.drawRoundRect(w*.55f,h*.31f,w*.67f,h*.69f,2,2,paint);
            } else {
                triangle.reset();
                triangle.moveTo(w*.38f,h*.28f);triangle.lineTo(w*.70f,h*.50f);
                triangle.lineTo(w*.38f,h*.72f);triangle.close();
                canvas.drawPath(triangle,paint);
            }
        }
    }
}
