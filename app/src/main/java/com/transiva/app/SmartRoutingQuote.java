package com.transiva.app;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import android.content.Context;

/** Only server-priced route geometry is eligible for a checkout road line. */
final class SmartRoutingQuote {
    final JSONArray points;
    final List<Integer> legEnds;
    final String hash;
    final boolean detour, etaUncertain, localVerified, localRetryPending, localRecovery;
    final String providerEngine;
    final JSONArray options;
    private SmartRoutingQuote(JSONArray points,List<Integer> ends,String hash,boolean detour,boolean etaUncertain,boolean localVerified,boolean localRetryPending,boolean localRecovery,String providerEngine,JSONArray options) {
        this.points=points;this.legEnds=ends;this.hash=hash;this.detour=detour;
        this.etaUncertain=etaUncertain;this.localVerified=localVerified;this.localRetryPending=localRetryPending;this.localRecovery=localRecovery;this.providerEngine=providerEngine;this.options=options==null?new JSONArray():options;
    }
    static String key(double a,double b,double x,double y,JSONArray stops) {
        StringBuilder out=new StringBuilder(String.format(Locale.US,"%.7f,%.7f>%.7f,%.7f",a,b,x,y));
        for(int i=0;stops!=null&&i<stops.length();i++){
            JSONObject w=stops.optJSONObject(i);
            if(w!=null)out.append(String.format(Locale.US,"|%.7f,%.7f",w.optDouble("latitude"),w.optDouble("longitude")));
        }
        return out.toString();
    }
    /** A choice is keyed by the exact ordered pins; map layer is never part of it.
     * Explicit user selection is distinct from a provisional server default. */
    static final class Choice {
        interface Clock { long now(); }
        private final Clock clock;
        Choice(){this(android.os.SystemClock::elapsedRealtime);}
        Choice(Clock clock){this.clock=clock;}
        private String key="",hash="";
        private boolean explicit;
        private long validUntil;
        private String recoveryKey="";
        String get(String current){
            if(!key.equals(current)||clock.now()>=validUntil)return "";
            return hash;
        }
        void set(String current,String value){
            if(value==null||value.isEmpty()){clear();return;}
            key=current;hash=value;explicit=true;
            validUntil=clock.now()+300000L;
        }
        void remember(String current,SmartRoutingQuote road){
            if(!current.equals(recoveryKey))recoveryKey="";
            boolean preserve=current.equals(key)&&road.hash.equals(hash)
                    &&clock.now()<validUntil;
            if(preserve)return;
            key=current;hash=road.hash;explicit=false;
            // A detour without a connector or an unresolved local probe is
            // not silently pinned for the same duration as a good route.
            long ttl=!road.localVerified&&road.localRetryPending?5000L:!road.localVerified&&road.detour?20000L:180000L;
            validUntil=clock.now()+ttl;
        }
        // One automatic local-route retry for the current exact pin sequence.
        boolean armLocalRecovery(String current,SmartRoutingQuote road){
            if(road==null||road.localVerified||!road.localRetryPending||explicit||!current.equals(key)||!road.hash.equals(hash)||current.equals(recoveryKey))return false;
            recoveryKey=current;return true;
        }
        boolean beginLocalRecovery(String current,SmartRoutingQuote road){
            if(road==null||explicit||!current.equals(recoveryKey)||!current.equals(key)||!road.hash.equals(hash))return false;
            clear();return true;
        }
        void clear(){key="";hash="";explicit=false;validUntil=0;}
    }
    interface Selection {void selected(String hash);}
    String suffix() {
        if(localVerified)return (localRecovery?" · Jalan lokal terverifikasi":" · Jalan pintas")+(etaUncertain?" · ETA perkiraan":detour?" · Periksa rute":"");
        if(localRetryPending)return " · Jalur lokal sedang diperiksa";
        if("google_routes".equals(providerEngine))return " · Google Maps"+(etaUncertain?" · ETA perkiraan":detour?" · Periksa rute":"");
        if(detour)return " · Periksa rute";
        if(etaUncertain)return " · ETA perkiraan";
        return options.length()>1?" · Rute ▾":"";
    }
    void choose(Context context,Selection onSelected) {
        ArrayList<String> labels=new ArrayList<>(),hashes=new ArrayList<>();
        Locale id=new Locale("id","ID");
        for(int i=0;i<Math.min(3,options.length());i++){
            JSONObject option=options.optJSONObject(i);
            if(option==null)continue;
            String h=option.optString("route_hash");
            double km=option.optDouble("distance_km",Double.NaN);int minutes=option.optInt("duration_minutes",0);
            if(!h.matches("[a-f0-9]{64}")||!Double.isFinite(km)||km<0||minutes<=0||hashes.contains(h))continue;
            String label=option.optString("label","Alternatif");
            if(!label.equals("Rute terbaik")&&!label.equals("Rute terpendek")&&!label.equals("Rute tercepat"))label="Alternatif";
            labels.add((hash.equals(h)?"✓ ":"")+label+" · "+String.format(id,"%.1f km · ±%d menit",km,minutes)
                    +(option.optBoolean("local_recovery")?" · Jalan lokal terverifikasi":option.optBoolean("local_verified")?" · Jalan pintas terverifikasi":"google_routes".equals(option.optString("provider_engine"))?" · Google Maps":option.optBoolean("paved_preference")?" · Prioritas aspal":"")
                    +(option.optBoolean("eta_low_confidence")?" (ETA perkiraan)":""));
            hashes.add(h);
        }
        TransivaAlertDialogBuilder builder=new TransivaAlertDialogBuilder(context);
        builder.setTitle("Pilihan rute");
        if(labels.size()<2){
            builder.setMessage((detour?"Rute memutar; periksa pin dan akses jalan. ":etaUncertain?"Estimasi waktu masih berdasarkan model jalan. ":"")
                    +"Belum ada alternatif jalan yang terverifikasi.");
        }else builder.setItems(labels.toArray(new String[0]),(d,i)->{
            String chosen=hashes.get(i);onSelected.selected(chosen);
        });
        if(localRetryPending||(detour&&!localVerified))
            builder.setPositiveButton("Hitung ulang",(d,w)->onSelected.selected(""));
        else if(labels.size()<2)builder.setPositiveButton("Cari alternatif",(d,w)->onSelected.selected(""));
        builder.setNegativeButton("Tutup",null).show();
    }
    static SmartRoutingQuote parse(JSONObject json,String expectedProfile,int stops) {
        if(json==null||!expectedProfile.equals(json.optString("route_profile")))return null;
        String hash=json.optString("route_hash","");
        JSONArray coords=json.optJSONArray("route_geometry"),ends=json.optJSONArray("route_leg_ends");
        if(!hash.matches("[a-f0-9]{64}")||coords==null||coords.length()<2||coords.length()>50000
                ||ends==null||ends.length()!=stops)return null;
        try {
            JSONArray points=new JSONArray();
            for(int i=0;i<coords.length();i++){
                JSONArray xy=coords.getJSONArray(i);
                double lng=xy.getDouble(0),lat=xy.getDouble(1);
                if(!Double.isFinite(lat)||!Double.isFinite(lng)||Math.abs(lat)>90||Math.abs(lng)>180)return null;
                points.put(new JSONArray().put(lat).put(lng));
            }
            List<Integer> indices=new ArrayList<>();
            int previous=0;
            boolean distinct=true;
            for(int i=0;i<ends.length();i++){
                int end=ends.getInt(i);
                if(end<previous||end>=points.length())return null;
                if(end==previous||end==points.length()-1)distinct=false;
                indices.add(end);previous=end;
            }
            return new SmartRoutingQuote(points,distinct?indices:null,hash,json.optBoolean("route_detour_detected"),json.optBoolean("route_eta_low_confidence"),json.optBoolean("route_local_verified"),json.optBoolean("route_local_retry_pending"),json.optBoolean("route_local_recovery"),json.optString("route_provider_engine",""),json.optJSONArray("route_options"));
        } catch (Exception invalid) {return null;}
    }

    void draw(TransivaGoogleMapView map,JSONArray stops){
        if(map==null)return;
        map.setWaypoints(stops);
        map.drawCheckoutRoute(points,legEnds,hash);
    }
}
