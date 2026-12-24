package com.transiva.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.LruCache;
import com.google.android.gms.maps.model.Tile;
import com.google.android.gms.maps.model.TileProvider;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;

/** Transparent real building polygons from OpenFreeMap/OpenStreetMap. No user/order data.
 * Reuses parent source tiles for high zoom; no camera listeners or changes to Google routing. */
final class AdaptiveBuildingTiles implements TileProvider {
    private static final int SIZE=512, MIN_ZOOM=14, MAX_ZOOM=22, SOURCE_MAX=14;
    private static final String ROOT="https://tiles.openfreemap.org/planet/latest/";
    private static final Semaphore NETWORK=new Semaphore(3), RENDER=new Semaphore(2);
    private static final LruCache<String,Long> RETRY_AFTER=new LruCache<>(128);
    private static final LruCache<String,Tile> RASTER=new LruCache<String,Tile>(8*1024*1024){
        @Override protected int sizeOf(String k,Tile t){return t.data==null?1:t.data.length+64;}
    };
    private static long now(){return android.os.SystemClock.elapsedRealtime();}
    private static final Object[] STRIPES=new Object[16];
    static {for(int i=0;i<STRIPES.length;i++)STRIPES[i]=new Object();}
    private static final class Entry {
        final BuildingMvt.Data data;final long created,expires;
        Entry(BuildingMvt.Data data){this.data=data;created=now();expires=created+30*60*1000L;}
    }
    private static final LruCache<String,Entry> CACHE=new LruCache<String,Entry>(420000){
        @Override protected int sizeOf(String key,Entry value){return Math.max(1000,value.data.points);}
    };
    private final boolean dark,native3d;
    AdaptiveBuildingTiles(boolean dark,boolean native3d){this.dark=dark;this.native3d=native3d;}
    @Override public Tile getTile(int x,int y,int z) {
        if(z<MIN_ZOOM||z>MAX_ZOOM||x<0||y<0||x>=(1<<z)||y>=(1<<z))return NO_TILE;
        int source=Math.min(z,SOURCE_MAX),shift=z-source,scale=1<<shift;
        int px=x>>shift,py=y>>shift;
        boolean rendering=false;
        try {
            Entry entry=load(source,px,py);
            if(entry==null)return null;
            if(entry.data.shapes.isEmpty())return NO_TILE;
            String key=(dark?"d":"l")+(native3d?"3":"2")+"/"+z+"/"+x+"/"+y+"/"+entry.created;
            Tile cached=RASTER.get(key);if(cached!=null)return cached;
            rendering=RENDER.tryAcquire(500,TimeUnit.MILLISECONDS);if(!rendering)return null;
            Tile result=render(entry.data,x-px*scale,y-py*scale,scale,z);
            if(result!=null&&result!=NO_TILE)RASTER.put(key,result);
            return result;
        } catch(InterruptedException e){Thread.currentThread().interrupt();return null;}
        catch(RuntimeException e){return null;}
        finally{if(rendering)RENDER.release();}
    }
    private static Entry load(int z,int x,int y)throws InterruptedException {
        String key=z+"/"+x+"/"+y;
        synchronized(STRIPES[(key.hashCode()&0x7fffffff)%STRIPES.length]){
            Entry cached=CACHE.get(key);long time=now();
            if(cached!=null&&cached.expires>time)return cached;
            Entry stale=cached!=null&&time-cached.created<6*60*60*1000L?cached:null;
            Long retry=RETRY_AFTER.get(key);
            if(retry!=null&&time<retry)return stale;
            if(!NETWORK.tryAcquire(1000,TimeUnit.MILLISECONDS))return stale;
            HttpURLConnection connection=null;
            try {
                connection=(HttpURLConnection)new URL(ROOT+key+".pbf").openConnection();
                connection.setConnectTimeout(3000);connection.setReadTimeout(3500);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("User-Agent","Transiva/SmartMaps-V6");
                connection.setRequestProperty("Accept","application/vnd.mapbox-vector-tile, application/x-protobuf");
                int status=connection.getResponseCode();
                BuildingMvt.Data data;
                if(status==404||status==204)data=BuildingMvt.parse(new byte[0]);
                else if(status==200){
                    try(PushbackInputStream body=new PushbackInputStream(connection.getInputStream(),2)){
                        int a=body.read(),b=body.read();if(b>=0)body.unread(b);if(a>=0)body.unread(a);
                        InputStream in=a==31&&b==139?new GZIPInputStream(body):body;
                        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[8192];
                        for(int n;(n=in.read(buf))!=-1;){if(out.size()+n>BuildingMvt.MAX_BYTES)throw new IOException("tile size");out.write(buf,0,n);}
                        data=BuildingMvt.parse(out.toByteArray());
                    }
                }else throw new IOException("provider unavailable");
                Entry entry=new Entry(data);CACHE.put(key,entry);RETRY_AFTER.remove(key);return entry;
            }catch(IOException|RuntimeException e){
                RETRY_AFTER.put(key,now()+15000L);return stale;
            }finally{if(connection!=null)connection.disconnect();NETWORK.release();}
        }
    }
    private Tile render(BuildingMvt.Data data,int ox,int oy,int scale,int z){
        double unit=(double)data.extent/scale;
        double left=ox*unit,top=oy*unit,right=left+unit,bottom=top+unit;
        float factor=(float)(SIZE/unit);double margin=3/factor;
        Bitmap bitmap=null;Canvas canvas=null;
        Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),edge=new Paint(Paint.ANTI_ALIAS_FLAG);
        // Solid-looking roofs at wide/close zoom; blend gently in the native 3D band.
        // This mitigates but cannot deduplicate Google geometry (not exposed by the SDK).
        int alpha=native3d?(z<=15?235:z==16?218:z==17?155:z==18?175:238):245;
        int roof=dark?0x7895aa:0xffffff,outline=dark?0x20394f:0x81968b;
        fill.setColor((alpha<<24)|roof);
        int edgeAlpha=native3d&&z>=17&&z<=18?95:175;
        edge.setColor((edgeAlpha<<24)|outline);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(z<=15?0.65f:z<=17?0.9f:z<=19?1.15f:1.5f);
        edge.setStrokeJoin(Paint.Join.ROUND);
        try {
            for(BuildingMvt.Shape shape:data.candidates(left-margin,top-margin,right+margin,bottom+margin)){
                if(shape.maxX<left-margin||shape.minX>right+margin||shape.maxY<top-margin||shape.minY>bottom+margin)continue;
                Path path=new Path();path.setFillType(Path.FillType.EVEN_ODD);
                for(int[] ring:shape.rings){
                    path.moveTo((float)((ring[0]-left)*factor),(float)((ring[1]-top)*factor));
                    for(int i=2;i<ring.length;i+=2)path.lineTo((float)((ring[i]-left)*factor),(float)((ring[i+1]-top)*factor));
                    path.close();
                }
                if(bitmap==null){bitmap=Bitmap.createBitmap(SIZE,SIZE,Bitmap.Config.ARGB_8888);canvas=new Canvas(bitmap);}
                canvas.drawPath(path,fill);canvas.drawPath(path,edge);
            }
            if(bitmap==null)return NO_TILE;
            ByteArrayOutputStream png=new ByteArrayOutputStream();if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,png))return null;
            return new Tile(SIZE,SIZE,png.toByteArray());
        }finally{if(bitmap!=null)bitmap.recycle();}
    }
}
