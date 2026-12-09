package com.transiva.app;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.text.DateFormat;
import java.util.Date;

public final class FcmRegistrationDiagnosticsActivity extends Activity {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final DriverPremiumUi ui=new DriverPremiumUi(this);
    private TextView headline, advice, permission, registration, confirmation, calls, receipts, detail, detailToggle;
    private String report="";
    private final Runnable refresh=new Runnable() {
        @Override public void run() {
            render();
            main.postDelayed(this,3000);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll=new ScrollView(this);
        scroll.setBackgroundColor(DriverThemeTokens.background(this));
        LinearLayout content=new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(ui.dp(14),ui.dp(12),ui.dp(14),ui.dp(18));
        scroll.addView(content);
        setContentView(scroll);

        action(content,"‹  Kembali",false,this::finish);
        TextView title=ui.text("Diagnostik Notifikasi",23,DriverThemeTokens.textPrimary(this),true);
        title.setPadding(0,ui.dp(6),0,ui.dp(3));
        content.addView(title);
        content.addView(ui.text("Cek kesiapan notifikasi order dan panggilan.",13,DriverThemeTokens.textSecondary(this),false));

        LinearLayout summary=section(content);
        headline=label(summary,"Memeriksa…",18,true);
        advice=label(summary,"",13,false);

        LinearLayout checks=section(content);
        label(checks,"Pemeriksaan perangkat",15,true);
        permission=label(checks,"",13,false);
        registration=label(checks,"",13,false);
        confirmation=label(checks,"",12,false);
        checks.addView(ui.line());
        calls=label(checks,"",13,false);
        receipts=label(checks,"",12,false);

        action(content,"Sinkronkan ulang",true,this::sync);
        action(content,"Pengaturan notifikasi",false,this::settings);
        action(content,"Kirim ulang laporan panggilan",false,()->{
            CallDeliveryTrace.resume(this);
            toast("Laporan akan dikirim saat internet tersedia.");
        });

        LinearLayout technical=section(content);
        detailToggle=action(technical,"Lihat detail teknis",false,()->{
            boolean expand=detail.getVisibility()!=View.VISIBLE;
            detail.setVisibility(expand?View.VISIBLE:View.GONE);
            detailToggle.setText(expand?"Tutup detail teknis":"Lihat detail teknis");
        });
        detail=label(technical,"",12,false);
        detail.setTextIsSelectable(true);
        detail.setVisibility(View.GONE);
        action(technical,"Salin laporan untuk bantuan",false,this::copy);
        DriverAppSettings.apply(this);
        render();
    }

    private LinearLayout section(LinearLayout parent) {
        LinearLayout card=ui.card();
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,-2);
        size.topMargin=ui.dp(9);
        parent.addView(card,size);
        return card;
    }

    private TextView label(LinearLayout parent,String text,int size,boolean bold) {
        TextView view=ui.text(text,size,bold?DriverThemeTokens.textPrimary(this):DriverThemeTokens.textSecondary(this),bold);
        view.setPadding(0,ui.dp(4),0,ui.dp(4));
        parent.addView(view);
        return view;
    }

    private TextView action(LinearLayout parent,String text,boolean primary,Runnable task) {
        TextView button=ui.text(text,13,primary?android.graphics.Color.WHITE:ui.accentInk(),true);
        button.setGravity(android.view.Gravity.CENTER_VERTICAL);
        button.setMinHeight(ui.dp(44));
        button.setPaddingRelative(ui.dp(12),ui.dp(5),ui.dp(12),ui.dp(5));
        button.setBackground(primary?ui.hero():ui.surface(DriverThemeTokens.surfaceAlt(this),DriverThemeTokens.divider(this),11));
        ui.ripple(button);
        button.setOnClickListener(v->task.run());
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,-2);
        size.topMargin=ui.dp(5);
        parent.addView(button,size);
        return button;
    }

    private void sync() {
        JSONObject state=FcmTokenCoordinator.diagnostics(this);
        if (state.optBoolean("verification_build")) { toast("Gunakan versi aplikasi reguler untuk sinkronisasi."); return; }
        if (!state.optBoolean("session_ready")) { toast("Silakan masuk kembali ke akun Driver."); return; }
        FcmTokenCoordinator.forceSync(this);
        render();
        toast("Sinkronisasi dijadwalkan saat internet tersedia.");
    }

    private void settings() {
        Intent intent=Build.VERSION.SDK_INT>=26
                ?new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName())
                :new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()));
        startActivity(intent);
    }

    private void copy() {
        render();
        ClipboardManager clipboard=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
        if (clipboard!=null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("Laporan notifikasi Transiva",report));
            toast("Laporan disalin.");
        }
    }

    private void render() {
        if (headline==null) return;
        JSONObject state=FcmTokenCoordinator.diagnostics(this);
        boolean permitted=androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled()
                && (Build.VERSION.SDK_INT<33 || checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                ==android.content.pm.PackageManager.PERMISSION_GRANTED);
        String orderChannel=channel(TransivaFirebaseServiceLayer1.CH_NEW_ORDER);
        String callChannel=channel(IncomingCallNotifier.SILENT);
        String fallbackChannel=channel(IncomingCallNotifier.AUDIBLE);
        boolean verified=state.optBoolean("current_session_acknowledged");
        boolean session=state.optBoolean("session_ready"), disabled=state.optBoolean("verification_build");
        String error=state.optString("last_error");
        int http=state.optInt("last_http");
        boolean blocked=!permitted || "Diblokir".equals(orderChannel);
        boolean failed=!verified && !error.isEmpty() && !FcmRegistrationPolicy.retryable(http,error);
        boolean problem=blocked || !session || disabled || failed;
        headline.setText(problem?"Perlu diperiksa":verified?"Notifikasi order siap":"Menyiapkan notifikasi");
        headline.setTextColor(problem?ui.negativeInk():verified?ui.positiveInk():ui.accentInk());
        advice.setText(blocked?"Buka Pengaturan notifikasi dan aktifkan notifikasi order."
                :disabled?"Versi pengujian ini menonaktifkan registrasi notifikasi."
                :!session?"Masuk kembali ke akun Driver untuk menyiapkan notifikasi."
                :verified?"Server sudah mengenali sesi ini. Kesiapan panggilan ditampilkan di bawah."
                :"Sambungkan perangkat ke internet, lalu ketuk Sinkronkan ulang jika status belum berubah.");
        permission.setText("Izin notifikasi · "+(permitted?"Diizinkan":"Belum diizinkan")+"\nNotifikasi order · "+orderChannel);
        registration.setText("Perangkat · "+(verified?"Terdaftar pada sesi aktif":failed?"Registrasi gagal":"Menunggu konfirmasi server"));
        confirmation.setText("Sinkronisasi berhasil terakhir · "+time(state.optLong("last_ack_at")));
        boolean callsPending="Belum disiapkan".equals(callChannel)||"Belum disiapkan".equals(fallbackChannel);
        calls.setText("Panggilan · "+callChannel+"\nDering cadangan · "+fallbackChannel
                +(callsPending?"\nKanal yang belum disiapkan dapat muncul saat fitur digunakan.":""));
        int pending=CallDeliveryTrace.pendingForSession(this);
        receipts.setText(pending==0?"Semua laporan panggilan sudah diproses atau belum ada laporan."
                :pending+" laporan panggilan menunggu dikirim.");
        report=permission.getText()+"\n"+registration.getText()+"\n"+confirmation.getText()+"\n"+calls.getText()
                +"\nPercobaan terakhir: "+time(state.optLong("last_attempt_at"))
                +"\nKode server: "+(http==0?"—":http)
                +"\nKesalahan: "+(error.isEmpty()?"Tidak ada":error)
                +"\nSinyal panggilan terakhir: "+state.optString("last_call_push")
                +" ("+time(state.optLong("last_call_push_at"))+")\n\n"+CallDeliveryTrace.report(this);
        if (!report.contentEquals(detail.getText())) detail.setText(report);
    }

    private String channel(String id) {
        if (Build.VERSION.SDK_INT<26) return "Mengikuti izin aplikasi";
        NotificationManager manager=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        android.app.NotificationChannel channel=manager==null?null:manager.getNotificationChannel(id);
        if (channel==null) return "Belum disiapkan";
        return channel.getImportance()==NotificationManager.IMPORTANCE_NONE?"Diblokir":"Aktif";
    }

    private String time(long value) {
        return value<=0?"Belum ada":DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(new Date(value));
    }

    private void toast(String message) { Toast.makeText(this,message,Toast.LENGTH_SHORT).show(); }

    @Override protected void onResume() { super.onResume(); main.removeCallbacks(refresh); main.post(refresh); }
    @Override protected void onPause() { main.removeCallbacks(refresh); super.onPause(); }
}
