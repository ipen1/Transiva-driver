package com.transiva.app;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public class BuildingMvtTest {
    private static byte[] var(long v){
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        while((v&~127L)!=0){b.write((int)v&127|128);v>>>=7;}
        b.write((int)v);return b.toByteArray();
    }
    private static byte[] concat(byte[]... chunks){
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        for(byte[] a:chunks)b.write(a,0,a.length);
        return b.toByteArray();
    }
    private static byte[] field(int n,byte[] b){return concat(var(n*8+2),var(b.length),b);}
    private static byte[] num(int n,int v){return concat(var(n*8),var(v));}
    private static byte[] ints(int... v){ByteArrayOutputStream b=new ByteArrayOutputStream();for(int x:v){byte[] a=var(x);b.write(a,0,a.length);}return b.toByteArray();}
    static byte[] fixture(String layer){
        // MoveTo (100,100); LineTo (200,100), (200,200), (100,200); ClosePath.
        byte[] g=ints(9,200,200,26,200,0,0,200,199,0,15);
        byte[] feature=concat(num(3,3),field(4,g));
        return field(3,concat(field(1,layer.getBytes(StandardCharsets.UTF_8)),field(2,feature),num(5,4096),num(15,2)));
    }
    @Test public void geometryDecoded() throws Exception {
        BuildingMvt.Data d=BuildingMvt.parse(fixture("building"));
        assertEquals(4096,d.extent);assertEquals(4,d.points);assertEquals(1,d.shapes.size());
        assertArrayEquals(new int[]{100,100,200,100,200,200,100,200},d.shapes.get(0).rings.get(0));
        assertEquals(100,d.shapes.get(0).minX);assertEquals(200,d.shapes.get(0).maxY);
    }
    @Test public void otherLayerIgnored() throws Exception {
        assertTrue(BuildingMvt.parse(fixture("road")).shapes.isEmpty());
    }
    @Test public void emptyTile() throws Exception {
        assertTrue(BuildingMvt.parse(new byte[0]).shapes.isEmpty());
    }
    @Test(expected=IOException.class) public void truncatedTileRejected() throws Exception {
        BuildingMvt.parse(new byte[]{26,12,10,1});
    }
    @Test public void reversedAndRotatedDuplicatesMatch() {
        java.util.List<int[]> a=java.util.Collections.singletonList(new int[]{100,100,200,100,200,200,100,200});
        java.util.List<int[]> b=java.util.Collections.singletonList(new int[]{200,200,200,100,100,100,100,200});
        assertEquals(BuildingMvt.geometryKey(a),BuildingMvt.geometryKey(b));
    }
    @Test public void separateGeometryRemainsSeparate() {
        java.util.List<int[]> a=java.util.Collections.singletonList(new int[]{100,100,200,100,200,200,100,200});
        java.util.List<int[]> b=java.util.Collections.singletonList(new int[]{101,100,201,100,201,200,101,200});
        assertFalse(BuildingMvt.geometryKey(a).equals(BuildingMvt.geometryKey(b)));
    }
    @Test public void viewportIndexFindsRelevantPolygon() throws Exception {
        BuildingMvt.Data data=BuildingMvt.parse(fixture("building"));
        assertTrue(data.candidates(0,0,256,256).iterator().hasNext());
        assertFalse(data.candidates(3000,3000,3100,3100).iterator().hasNext());
    }
    @Test public void duplicateFeatureDrawnOnce() throws Exception {
        byte[] geometry=ints(9,200,200,26,200,0,0,200,199,0,15);
        byte[] feature=concat(num(3,3),field(4,geometry));
        byte[] layer=concat(field(1,"building".getBytes(StandardCharsets.UTF_8)),field(2,feature),field(2,feature),num(5,4096),num(15,2));
        BuildingMvt.Data d=BuildingMvt.parse(field(3,layer));
        assertEquals(1,d.shapes.size());assertEquals(4,d.points);
    }
}
