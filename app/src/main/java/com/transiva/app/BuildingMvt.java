package com.transiva.app;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Minimal bounded reader for Mapbox vector tile polygon geometry; no Google data extraction. */
final class BuildingMvt {
    static final int MAX_BYTES=4*1024*1024, MAX_POINTS=160000;
    static final class Shape {
        final List<int[]> rings;
        final int minX,minY,maxX,maxY;
        Shape(List<int[]> rings) {
            this.rings=rings;
            int a=Integer.MAX_VALUE,b=a,c=Integer.MIN_VALUE,d=c;
            for(int[] ring:rings) for(int i=0;i<ring.length;i+=2) {
                a=Math.min(a,ring[i]);b=Math.min(b,ring[i+1]);c=Math.max(c,ring[i]);d=Math.max(d,ring[i+1]);
            }
            minX=a;minY=b;maxX=c;maxY=d;
        }
    }
    static final class Data {
        final int extent, points;
        final List<Shape> shapes;
        private final java.util.Map<Integer,List<Shape>> cells=new java.util.HashMap<>();
        private final List<Shape> broad=new ArrayList<>();
        Data(int extent,List<Shape> shapes,int points){
            this.extent=extent;this.shapes=shapes;this.points=points;
            for(Shape shape:shapes){
                int x1=cell(shape.minX),x2=cell(shape.maxX),y1=cell(shape.minY),y2=cell(shape.maxY);
                if((x2-x1+1)*(y2-y1+1)>24){broad.add(shape);continue;}
                for(int y=y1;y<=y2;y++)for(int x=x1;x<=x2;x++){
                    int key=y*16+x;List<Shape> cell=cells.get(key);
                    if(cell==null){cell=new ArrayList<>();cells.put(key,cell);}cell.add(shape);
                }
            }
        }
        private int cell(double value){return Math.max(0,Math.min(15,(int)Math.floor(value*16/extent)));}
        Iterable<Shape> candidates(double left,double top,double right,double bottom){
            if(right-left>=extent/2.0)return shapes;
            java.util.LinkedHashSet<Shape> matches=new java.util.LinkedHashSet<>(broad);
            for(int y=cell(top);y<=cell(bottom);y++)for(int x=cell(left);x<=cell(right);x++){
                List<Shape> cell=cells.get(y*16+x);if(cell!=null)matches.addAll(cell);
            }
            return matches;
        }
    }
    private static final class Reader {
        final byte[] b; int p; final int end;
        Reader(byte[] b,int start,int end){this.b=b;this.p=start;this.end=end;}
        boolean has(){return p<end;}
        long var() throws IOException {
            long n=0;
            for(int i=0;i<10;i++){
                if(p>=end) throw new IOException("truncated varint");
                int v=b[p++]&255;
                if(i==9 && v>1) throw new IOException("invalid varint");
                n|=(long)(v&127)<<(7*i);
                if((v&128)==0)return n;
            }
            throw new IOException("invalid varint");
        }
        int number() throws IOException {long n=var();if(n<0||n>Integer.MAX_VALUE)throw new IOException("number range");return (int)n;}
        Reader sub() throws IOException {
            int n=number();if(n>end-p)throw new IOException("truncated bytes");
            Reader r=new Reader(b,p,p+n);p+=n;return r;
        }
        void skip(int wire) throws IOException {
            if(wire==0)var();else if(wire==2)sub();else if(wire==1||wire==5){int n=wire==1?8:4;if(n>end-p)throw new IOException("truncated field");p+=n;}
            else throw new IOException("unsupported wire");
        }
    }
    static Data parse(byte[] bytes) throws IOException {
        if(bytes==null||bytes.length>MAX_BYTES)throw new IOException("tile too large");
        Reader tile=new Reader(bytes,0,bytes.length);
        while(tile.has()){
            int tag=tile.number();
            if(tag==26){Reader layer=tile.sub();Data data=layer(layer);if(data!=null)return data;}
            else tile.skip(tag&7);
        }
        return new Data(4096,Collections.emptyList(),0);
    }
    private static Data layer(Reader r) throws IOException {
        String name="";int extent=4096;
        List<Reader> features=new ArrayList<>();
        while(r.has()){
            int tag=r.number();
            if(tag==10){Reader s=r.sub();if(s.end-s.p<=64)name=new String(s.b,s.p,s.end-s.p,java.nio.charset.StandardCharsets.UTF_8);}
            else if(tag==18){Reader f=r.sub();if(features.size()<18000)features.add(f);}
            else if(tag==40)extent=r.number();
            else r.skip(tag&7);
        }
        if(!"building".equals(name))return null;
        if(extent<256||extent>65536)throw new IOException("extent");
        List<Shape> shapes=new ArrayList<>();int points=0;
        java.util.HashSet<String> seen=new java.util.HashSet<>();
        int decoded=0;
        for(Reader f:features){
            List<int[]> rings=feature(f,extent,MAX_POINTS-decoded);
            int count=0;for(int[] ring:rings)count+=ring.length/2;
            if(count>0&&seen.add(geometryKey(rings))){shapes.add(new Shape(rings));points+=count;}
            decoded+=count;if(decoded>=MAX_POINTS)break;
        }
        return new Data(extent,shapes,points);
    }
    static String geometryKey(List<int[]> rings){
        List<String> keys=new ArrayList<>();
        for(int[] ring:rings){
            int vertices=ring.length/2,start=0;
            for(int i=1;i<vertices;i++)if(ring[2*i]<ring[2*start]||
                    (ring[2*i]==ring[2*start]&&ring[2*i+1]<ring[2*start+1]))start=i;
            StringBuilder a=new StringBuilder(),b=new StringBuilder();
            for(int i=0;i<vertices;i++){
                int f=(start+i)%vertices,r=(start-i+vertices)%vertices;
                a.append(ring[2*f]).append(',').append(ring[2*f+1]).append(';');
                b.append(ring[2*r]).append(',').append(ring[2*r+1]).append(';');
            }
            String forward=a.toString(),reverse=b.toString();
            keys.add(forward.compareTo(reverse)<=0?forward:reverse);
        }
        Collections.sort(keys);return keys.toString();
    }
    private static List<int[]> feature(Reader r,int extent,int budget) throws IOException {
        int type=0;Reader geometry=null;
        while(r.has()){
            int tag=r.number();
            if(tag==24)type=r.number();
            else if(tag==34)geometry=r.sub();
            else r.skip(tag&7);
        }
        if(type!=3||geometry==null||budget<3)return Collections.emptyList();
        List<int[]> rings=new ArrayList<>();int x=0,y=0,total=0;
        int[] vertices=new int[32];int size=0;
        while(geometry.has()){
            int cmd=geometry.number(),id=cmd&7,count=cmd>>>3;
            if(count==0||count>MAX_POINTS)throw new IOException("geometry count");
            if(id==7){
                if(count!=1||size<6)throw new IOException("polygon close");
                rings.add(Arrays.copyOf(vertices,size));size=0;continue;
            }
            if((id!=1&&id!=2)||(id==1&&(count!=1||size!=0))||(id==2&&size==0))throw new IOException("polygon command");
            if(count>budget-total)return Collections.emptyList();
            for(int i=0;i<count;i++){
                long dx=geometry.var(),dy=geometry.var();
                if(dx<0||dy<0||dx>0xffffffffL||dy>0xffffffffL)throw new IOException("coordinate delta");
                long nx=x+((dx>>>1)^-(dx&1)),ny=y+((dy>>>1)^-(dy&1));
                if(Math.abs(nx)>extent*8L||Math.abs(ny)>extent*8L)throw new IOException("coordinate range");
                x=(int)nx;y=(int)ny;
                if(size+2>vertices.length)vertices=Arrays.copyOf(vertices,vertices.length*2);
                vertices[size++]=x;vertices[size++]=y;total++;
            }
        }
        if(size!=0)throw new IOException("open polygon");
        return rings;
    }
}
