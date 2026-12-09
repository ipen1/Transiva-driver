package com.transiva.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.transiva.app.driver.ui.DriverBottomNavigation;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.Calendar;
import java.text.SimpleDateFormat;
import java.util.Date;
import android.widget.HorizontalScrollView;

public class DriverActivityHistoryActivity extends Activity {
    private DriverUiScope uiScope;
    private final DriverPremiumUi ui = new DriverPremiumUi(this);
    private static final String URL = "https://transiva.my.id/server/driver_activity_history.php";
    private SessionManager session;
    private LinearLayout listBox;
    private TextView runningCount, finishedCount, canceledCount, stateText;
    private TextView todayEarning, todayTrips, rating, onlineTime, todayDistance;
    private ProgressBar progress;
    private JSONArray cached = new JSONArray();
    private String statusFilter = "Semua", dateFilter = "Semua tanggal";
    private int visibleCount = 10;
    private boolean loading = false;
    private LinearLayout filterRow, dateRow, extraStats;
    private TextView moreButton;
    private ScrollView mainScroll;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DriverSystemBars.setStatusBarColor(this, Color.parseColor("#0B7CFF"));
        DriverSystemBars.setNavigationBarColor(this, Color.parseColor("#071426"));
        session = new SessionManager(this);
        if (!validDriverSession()) { redirectLogin(); return; }
        uiScope=new DriverUiScope(this);
        setContentView(buildScreen());
        DriverAppSettings.apply(this);
        loadActivities();
    }

    @Override protected void onResume() {
        super.onResume();
        if (listBox != null && !loading) loadActivities();
    }

    private boolean validDriverSession() {
        return session != null && session.isLoggedIn()
                && "driver".equals(session.normalizeRole(session.getRole()))
                && !clean(session.getToken()).isEmpty();
    }

    private void redirectLogin() {
        Intent i = new Intent(this, LoginActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(i); finish();
    }

    private View buildScreen() {
        FrameLayout page = new FrameLayout(this); page.setBackgroundColor(DriverThemeTokens.background(this));
        LinearLayout shell = new LinearLayout(this); shell.setOrientation(LinearLayout.VERTICAL); page.addView(shell, new FrameLayout.LayoutParams(-1,-1));
        TextView heading = text("Aktivitas", 22, "#0B3A78", true);
        heading.setPadding(dp(14), dp(8), dp(14), dp(7));
        shell.addView(heading);
        ScrollView scroll = new ScrollView(this); mainScroll=scroll; scroll.setFillViewport(true); shell.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL); content.setPadding(dp(14),dp(3),dp(14),dp(18)); scroll.addView(content,new ScrollView.LayoutParams(-1,-2));
        LinearLayout hero=card();hero.setBackground(ui.hero());
        hero.setPadding(dp(12),dp(11),dp(12),dp(10));
        hero.addView(text("Pendapatan hari ini",12,"#EAF4FF",false));
        todayEarning=ui.amount("Rp0",28,Color.WHITE);
        todayEarning.setPadding(0,dp(4),0,0);hero.addView(todayEarning);
        LinearLayout metrics=new LinearLayout(this);
        todayTrips=metric(metrics,"Trip hari ini");onlineTime=metric(metrics,"Waktu online");todayDistance=metric(metrics,"Jarak hari ini");
        hero.addView(metrics);content.addView(hero,sectionLp());
        LinearLayout stats = card();
        stats.setPadding(dp(12),0,dp(12),0);
        LinearLayout toggle = ui.disclosure("Statistik lainnya", R.drawable.ic_driver_premium_stats);
        stats.addView(toggle);
        toggle.getChildAt(toggle.getChildCount()-1).setRotation(90);
        extraStats=new LinearLayout(this);extraStats.setOrientation(LinearLayout.VERTICAL);extraStats.setVisibility(View.GONE);
        rating=stat(extraStats,"Rating");runningCount=stat(extraStats,"Total berjalan");
        finishedCount=stat(extraStats,"Total selesai");canceledCount=stat(extraStats,"Total dibatalkan");
        stats.addView(extraStats);toggle.setOnClickListener(v->{boolean open=extraStats.getVisibility()!=View.VISIBLE;extraStats.setVisibility(open?View.VISIBLE:View.GONE);toggle.getChildAt(toggle.getChildCount()-1).setRotation(open ? -90 : 90);});
        content.addView(stats,sectionLp());
        content.addView(text("Riwayat perjalanan",18,"#0B3A78",true));
        filterRow=new LinearLayout(this);dateRow=new LinearLayout(this);
        HorizontalScrollView fs=new HorizontalScrollView(this);fs.setHorizontalScrollBarEnabled(false);fs.addView(filterRow);content.addView(fs);
        HorizontalScrollView ds=new HorizontalScrollView(this);ds.setHorizontalScrollBarEnabled(false);
        ds.setFillViewport(false);ds.addView(dateRow);content.addView(ds);buildFilters();
        ds.setContentDescription("Geser horizontal untuk memilih tanggal lainnya");
        stateText=text("Memuat aktivitas…",11,"#64748B",false);
        stateText.setPadding(0,dp(3),0,0);content.addView(stateText,sectionLp());
        progress=new ProgressBar(this);progress.setVisibility(View.GONE);content.addView(progress,new LinearLayout.LayoutParams(-1,dp(24)));
        listBox=new LinearLayout(this);listBox.setOrientation(LinearLayout.VERTICAL);content.addView(listBox);
        moreButton=text("Muat 10 aktivitas berikutnya  ↓",13,"#0B7CFF",true);moreButton.setGravity(Gravity.CENTER);moreButton.setPadding(dp(8),dp(12),dp(8),dp(12));moreButton.setVisibility(View.GONE);
        moreButton.setOnClickListener(v->{visibleCount+=10;renderList();});content.addView(moreButton,sectionLp());
        shell.addView(DriverBottomNavigation.build(this, DriverBottomNavigation.ActiveItem.ACTIVITY),new LinearLayout.LayoutParams(-1,LinearLayout.LayoutParams.WRAP_CONTENT));
        return page;
    }

    private TextView metric(LinearLayout row,String label){
        if (row.getChildCount() > 0) {
            View divider = new View(this);
            divider.setBackgroundColor(0x55FFFFFF);
            LinearLayout.LayoutParams dividerLp = new LinearLayout.LayoutParams(dp(1), -1);
            dividerLp.setMargins(0, dp(9), dp(8), dp(2));
            row.addView(divider, dividerLp);
        }
        LinearLayout cell=new LinearLayout(this);cell.setOrientation(LinearLayout.VERTICAL);
        cell.setPaddingRelative(0, 0, dp(4), 0);
        TextView value=text("0",15,"#FFFFFF",true);cell.addView(value);cell.addView(text(label,10,"#EAF4FF",false));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.topMargin=dp(7);row.addView(cell,lp);return value;
    }
    private TextView stat(LinearLayout parent,String label){
        LinearLayout row=new LinearLayout(this);TextView title=text(label,12,"#64748B",false);
        row.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        TextView value=text("0",13,"#0B7CFF",true);row.addView(value);parent.addView(row);return value;
    }
    private TextView chip(String label, boolean selected, boolean status) {
        TextView chip = ui.chip(label, selected, status);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.setMarginEnd(dp(5));
        chip.setLayoutParams(params);
        return chip;
    }

    private void buildFilters(){
        filterRow.removeAllViews();dateRow.removeAllViews();
        for(String f:new String[]{"Semua","Berjalan","Selesai","Dibatalkan"}){
            TextView t=chip(f,f.equals(statusFilter),true);t.setOnClickListener(v->{statusFilter=f;visibleCount=10;buildFilters();renderList();});filterRow.addView(t);
        }
        for(String f:new String[]{"Semua tanggal","Hari ini","7 hari","30 hari","Pilih tanggal"}){
            TextView t=chip(f,f.equals(dateFilter),false);
            if ("Pilih tanggal".equals(f)) {
                t.setText("");
                t.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_driver_premium_calendar, 0, 0, 0);
                t.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(ui.accentInk()));
                t.setContentDescription("Pilih tanggal");
            }
            t.setOnClickListener(v->{
                if(f.equals("Pilih tanggal")){
                    Calendar now=Calendar.getInstance();
                    new android.app.DatePickerDialog(this,(picker,y,m,d)->{
                        dateFilter=String.format(Locale.US,"%04d-%02d-%02d",y,m+1,d);
                        visibleCount=10;buildFilters();renderList();
                    },now.get(Calendar.YEAR),now.get(Calendar.MONTH),now.get(Calendar.DAY_OF_MONTH)).show();
                }else{dateFilter=f;visibleCount=10;buildFilters();renderList();}
            });dateRow.addView(t);
        }
        if(dateFilter.matches("\\d{4}-\\d{2}-\\d{2}")){
            TextView t=chip(DriverPremiumUi.date(dateFilter),true,false);t.setOnClickListener(v->{dateFilter="Semua tanggal";visibleCount=10;buildFilters();renderList();});dateRow.addView(t);
        }
    }
    private void loadActivities(){
        if(progress==null||loading)return;loading=true;
        if(cached.length()==0)progress.setVisibility(View.VISIBLE);
        uiScope.execute(()->{
            try{
                String endpoint=URL+"?driver="+URLEncoder.encode(clean(session.getUsername()),StandardCharsets.UTF_8.name())+"&_="+System.currentTimeMillis();
                JSONObject result=DriverMessageApi.get(session,endpoint,uiScope.owner);
                uiScope.post(()->{loading=false;render(result);});
            }catch(Exception e){uiScope.post(()->{
                loading=false;progress.setVisibility(View.GONE);
                stateText.setText(cached.length()>0?"Data terakhir • sinkronisasi gagal":"Gagal terhubung ke database");
                if(cached.length()==0)Toast.makeText(this,"Aktivitas gagal dimuat",Toast.LENGTH_SHORT).show();
            });}
        });
    }
    private void render(JSONObject r){
        progress.setVisibility(View.GONE);
        if(!r.optBoolean("success",false)){
            stateText.setText(clean(r.optString("message","Gagal memuat aktivitas")));
            if(cached.length()==0){listBox.removeAllViews();listBox.addView(empty("Data aktivitas belum tersedia."));}return;
        }
        JSONObject perf=r.optJSONObject("performance");if(perf==null)perf=new JSONObject();
        todayEarning.setText(rupiah(perf.optDouble("today_earning",0)));
        todayTrips.setText(String.valueOf(perf.optInt("today_trips",0)));
        rating.setText(String.format(Locale.US,"%.1f",perf.optDouble("rating",0)));
        onlineTime.setText(formatMinutes(perf.optInt("online_minutes",0)));
        todayDistance.setText(String.format(Locale.forLanguageTag("id-ID"),"%.1f km",perf.optDouble("today_distance_km",0)));
        JSONObject summary=r.optJSONObject("summary");if(summary==null)summary=new JSONObject();
        runningCount.setText(String.valueOf(summary.optInt("running",0)));
        finishedCount.setText(String.valueOf(summary.optInt("finished",0)));
        canceledCount.setText(String.valueOf(summary.optInt("canceled",0)));
        JSONArray next=r.optJSONArray("activities");if(next==null)next=new JSONArray();
        if(!next.toString().equals(cached.toString())){cached=next;renderList();}
        else renderList();
    }
    private boolean matches(JSONObject o){
        String status=first(o.optString("activity_kind"),o.optString("status"));
        if(!statusFilter.equals("Semua")&&!statusFilter.equals(statusLabel(status)))return false;
        if(dateFilter.equals("Semua tanggal"))return true;
        String raw=first(o.optString("activity_time"),o.optString("updated_at"),o.optString("created_at"));
        if(raw.length()<10)return false;
        try{
            String day=raw.substring(0,10);
            SimpleDateFormat fmt=new SimpleDateFormat("yyyy-MM-dd",Locale.US);fmt.setLenient(false);
            Date when=fmt.parse(day);if(when==null)return false;
            if(dateFilter.matches("\\d{4}-\\d{2}-\\d{2}"))return day.equals(dateFilter);
            Calendar start=Calendar.getInstance();start.set(Calendar.HOUR_OF_DAY,0);start.set(Calendar.MINUTE,0);start.set(Calendar.SECOND,0);start.set(Calendar.MILLISECOND,0);
            if(dateFilter.equals("7 hari"))start.add(Calendar.DAY_OF_YEAR,-6);
            else if(dateFilter.equals("30 hari"))start.add(Calendar.DAY_OF_YEAR,-29);
            Calendar tomorrow=(Calendar)start.clone();tomorrow.setTimeInMillis(System.currentTimeMillis());tomorrow.set(Calendar.HOUR_OF_DAY,0);tomorrow.set(Calendar.MINUTE,0);tomorrow.set(Calendar.SECOND,0);tomorrow.set(Calendar.MILLISECOND,0);tomorrow.add(Calendar.DAY_OF_YEAR,1);
            return !when.before(start.getTime())&&when.before(tomorrow.getTime());
        }catch(Exception ignored){return false;}
    }
    private void renderList(){
        if(listBox==null)return;int y=mainScroll.getScrollY();listBox.removeAllViews();
        int total=0,shown=0;
        for(int i=0;i<cached.length();i++){JSONObject o=cached.optJSONObject(i);if(o==null||!matches(o))continue;
            total++;if(shown<visibleCount){listBox.addView(activityCard(o),sectionLp());shown++;}}
        stateText.setText(total+" aktivitas · "+shown+" ditampilkan");
        if(total==0)listBox.addView(empty("Tidak ada aktivitas untuk filter ini."));
        moreButton.setVisibility(total>shown?View.VISIBLE:View.GONE);
        mainScroll.post(()->mainScroll.scrollTo(0,y));
    }

    private View activityCard(JSONObject order) {
        LinearLayout card = card();
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.TOP);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        header.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        titles.addView(text(first(order.optString("service_name"),order.optString("order_type"),"Order"),15,"#0B3A78",true));

        String time = first(order.optString("activity_time"), order.optString("updated_at"), order.optString("created_at"));
        titles.addView(text(DriverPremiumUi.dateTime(time),12,"#64748B",false));
        String status = statusLabel(first(order.optString("activity_kind"), order.optString("status")));
        boolean dark = DriverThemeTokens.isDark(this);
        int fill = DriverThemeTokens.surfaceAlt(this);
        int ink = ui.accentInk();
        if ("Selesai".equals(status)) {
            fill = dark ? 0xFF173E35 : 0xFFE3F7ED;
            ink = ui.positiveInk();
        } else if ("Dibatalkan".equals(status)) {
            fill = dark ? 0xFF39222B : 0xFFFEECEC;
            ink = ui.negativeInk();
        }
        LinearLayout amounts = new LinearLayout(this);
        amounts.setOrientation(LinearLayout.VERTICAL);
        amounts.setGravity(Gravity.END);
        amounts.addView(ui.badge(status, ink, fill));
        double price = order.optDouble("driver_earning", order.optDouble("price", 0));
        if (price > 0) {
            TextView amount = ui.amount(rupiah(price), 15, DriverThemeTokens.textPrimary(this));
            amount.setPadding(0, dp(3), 0, 0);
            amounts.addView(amount);
        }
        header.addView(amounts);
        card.addView(header);

        card.addView(routeStop(true, "Titik jemput", first(order.optString("pickup_address"), "—")));
        card.addView(routeStop(false, "Tujuan", first(order.optString("destination_address"),order.optString("delivery_address"), "—")));

        card.addView(ui.line());
        LinearLayout toggle = ui.disclosure("Lihat detail", 0);
        TextView detailLabel = (TextView) toggle.getChildAt(0);
        View detailArrow = toggle.getChildAt(1);
        card.addView(toggle);

        LinearLayout detail = new LinearLayout(this);
        detail.setOrientation(LinearLayout.VERTICAL);
        detail.setVisibility(View.GONE);
        detail.addView(text("Order #" + first(order.optString("order_id"), order.optString("id"), "—"),12,"#64748B",false));
        String note = customerNote(order);
        if (!note.isEmpty()) detail.addView(text("Catatan customer: " + note,12,"#0B3A78",true));
        detail.addView(text("Status: " + status + " • " + time,12,"#64748B",false));
        card.addView(detail);
        toggle.setOnClickListener(v -> {
            boolean open = detail.getVisibility() != View.VISIBLE;
            detail.setVisibility(open ? View.VISIBLE : View.GONE);
            detailLabel.setText(open ? "Tutup detail" : "Lihat detail");
            detailArrow.setRotation(open ? -90 : 0);
        });
        return card;
    }

    private View routeStop(boolean pickup, String label, String address) {
        LinearLayout stop = new LinearLayout(this);
        stop.setGravity(Gravity.TOP);
        LinearLayout markers = new LinearLayout(this);
        markers.setOrientation(LinearLayout.VERTICAL);
        markers.setGravity(Gravity.CENTER_HORIZONTAL);
        int resource = pickup ? R.drawable.ic_driver_premium_circle : R.drawable.ic_driver_premium_pin;
        ImageView marker = ui.icon(resource, ui.accentInk());
        markers.addView(marker, new LinearLayout.LayoutParams(dp(16), dp(16)));
        if (pickup) {
            View line = new View(this);
            line.setBackgroundColor(DriverThemeTokens.border(this));
            markers.addView(line, new LinearLayout.LayoutParams(dp(1), 0, 1));
        }
        stop.addView(markers, new LinearLayout.LayoutParams(dp(22), -1));
        TextView place = text(address, 12, "#0B3A78", false);
        place.setPadding(0, dp(2), 0, dp(3));
        place.setContentDescription(label + ", " + address);
        stop.addView(place, new LinearLayout.LayoutParams(0, -2, 1));
        return stop;
    }

    private View empty(String message){ LinearLayout c=card(); c.setGravity(Gravity.CENTER); TextView t=text(message,12,"#718096",false); t.setGravity(Gravity.CENTER); c.addView(t); return c; }
    private LinearLayout card(){ return ui.card(); }
    private LinearLayout.LayoutParams sectionLp(){ LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2); p.setMargins(0,0,0,dp(7)); return p; }
    private TextView text(String value,int size,String color,boolean bold) {
        return ui.text(value, size, DriverThemeTokens.textColor(this,color), bold);
    }
    private String statusLabel(String s){ s=s.toLowerCase(Locale.US); if(s.contains("cancel"))return "Dibatalkan"; if(s.contains("finish")||s.contains("complete")||s.equals("done")||s.equals("delivered"))return "Selesai"; return "Berjalan"; }
    private String formatMinutes(int m){ if(m<60)return m+" mnt"; return (m/60)+"j "+(m%60)+"m"; }
    private String rupiah(double v){ return NumberFormat.getCurrencyInstance(new Locale("id","ID")).format(v).replace(",00",""); }
    private String customerNote(JSONObject o){
        if(o==null) return "";
        String note=first(
                o.optString("customer_note"),
                o.optString("note_customer"),
                o.optString("special_instructions"),
                o.optString("instructions"),
                o.optString("note")
        );
        if(note.isEmpty()) return "";
        String trimmed=note.trim();
        if(trimmed.startsWith("{")){
            try{
                JSONObject parsed=new JSONObject(trimmed);
                Object savedNote = parsed.opt("customer_note");
                if ("food".equalsIgnoreCase(parsed.optString("type")) && savedNote instanceof String
                        && !((String) savedNote).isEmpty()) return (String) savedNote;
                note=first(
                        parsed.optString("text"),
                        parsed.optString("note"),
                        parsed.optString("customer_note"),
                        parsed.optString("special_instructions"),
                        parsed.optString("instructions"),
                        parsed.optString("message"),
                        parsed.optString("remark")
                );
            }catch(Exception ignored){ return ""; }
        }
        if(note.startsWith("[")) return "";
        return clean(note);
    }
    private String first(String...v){ for(String s:v)if(!clean(s).isEmpty())return clean(s); return ""; }
    private String clean(String v){ return v==null?"":v.trim(); }
    private int dp(int v){ return Math.round(v*getResources().getDisplayMetrics().density); }
    @Override protected void onDestroy(){if(uiScope!=null)uiScope.close();super.onDestroy();}
}
