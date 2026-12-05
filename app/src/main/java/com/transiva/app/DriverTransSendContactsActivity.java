package com.transiva.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import java.text.NumberFormat;
import java.util.Locale;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

public final class DriverTransSendContactsActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::refresh;
    private DriverUiScope scope;
    private SessionManager session;
    private LinearLayout rows;
    private TextView state;
    private boolean visible;
    private boolean busy;
    private String rendered = "";

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        scope = new DriverUiScope(this);
        session = new SessionManager(this);
        if (!scope.alive()) { finish(); return; }
        DriverSystemBars.setStatusBarColor(this,DriverThemeTokens.background(this));
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(DriverThemeTokens.background(this));
        LinearLayout toolbar=new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        TextView back=label("‹",30);
        back.setContentDescription("Kembali");
        back.setGravity(Gravity.CENTER);
        back.setOnClickListener(v -> finish());
        toolbar.addView(back,new LinearLayout.LayoutParams(dp(48),dp(52)));

        LinearLayout titles=new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView heading=label("Permintaan Trans Simpel",17);
        heading.setTypeface(null,Typeface.BOLD);
        titles.addView(heading);
        state=label("Memuat permintaan…",12);
        state.setTextColor(DriverThemeTokens.textSecondary(this));
        titles.addView(state);
        toolbar.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
        ImageView reload=emblem(R.drawable.ic_simpel_refresh,DriverThemeTokens.textPrimary(this));
        reload.setContentDescription("Perbarui");
        reload.setOnClickListener(v -> refresh());
        LinearLayout.LayoutParams reloadSize=new LinearLayout.LayoutParams(dp(44),dp(44));
        reloadSize.setMarginEnd(dp(14));
        toolbar.addView(reload,reloadSize);
        root.addView(toolbar,new LinearLayout.LayoutParams(-1,-2));

        ScrollView scroll=new ScrollView(this);
        rows=new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(dp(14),dp(7),dp(14),dp(14));
        scroll.addView(rows);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        DriverAppSettings.apply(this);
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        refresh();
    }

    @Override protected void onPause() {
        visible = false;
        main.removeCallbacks(poll);
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (scope != null) scope.close();
        super.onDestroy();
    }

    private void refresh() {
        String contact = getIntent().getStringExtra("open_contact");
        if (TextUtils.isEmpty(contact)) request("list", "");
        else request("get", contact);
    }

    private void request(String action, String id) {
        if (!visible || busy || !scope.alive()) return;
        busy = true;
        if (!scope.execute(() -> {
            try {
                JSONObject data = new JSONObject().put("action", action).put("contact_id", id);
                JSONObject reply = DriverMessageApi.post(session,
                        DriverApiConfig.BASE_URL + "transsend_contact.php", data, scope.owner);
                scope.post(() -> {
                    busy = false;
                    if (!visible) return;
                    if (!reply.optBoolean("success")) {
                        if ("get".equals(action)) getIntent().removeExtra("open_contact");
                        failure(reply.optString("message", "Permintaan belum dapat dimuat."));
                    } else if ("list".equals(action)) {
                        render(reply.optJSONArray("contacts"));
                    } else if ("get".equals(action)) {
                        getIntent().removeExtra("open_contact");
                        JSONObject contact = reply.optJSONObject("contact");
                        if (contact != null && hasChat(contact)) {
                            openChat(contact);
                            finish();
                        } else {
                            refresh();
                        }
                    } else if ("accept".equals(action)) {
                        JSONObject contact = reply.optJSONObject("contact");
                        if (contact != null && hasChat(contact)) openChat(contact);
                        else failure("Permintaan sudah berubah. Perbarui daftar.");
                    } else {
                        refresh();
                    }
                    schedule();
                });
            } catch (Exception error) {
                scope.post(() -> failure("Koneksi terputus. Coba lagi."));
            }
        })) failure("Sistem sedang sibuk. Coba lagi.");
    }

    private void render(JSONArray entries) {
        int count = entries == null ? 0 : entries.length();
        state.setText(count == 0 ? "Belum ada permintaan aktif." : count + " permintaan aktif");
        String snapshot=entries==null?"":entries.toString();
        if (rendered.equals(snapshot)) return;
        rendered=snapshot;
        rows.removeAllViews();
        String focus=getIntent().getStringExtra("focus_contact");
        java.util.ArrayList<JSONObject> ordered=new java.util.ArrayList<>();
        for (int i=0;i<count;i++) {
            JSONObject item=entries.optJSONObject(i);
            if (item==null) continue;
            if (item.optString("id").equals(focus)) ordered.add(0,item);
            else ordered.add(item);
        }
        for (JSONObject entry:ordered) {
            boolean accepted = hasChat(entry);
            String name = entry.optString("peer_name", "Customer");
            String service = "trans_simpel".equals(entry.optString("service")) ? "Trans Simpel" : "TransSend";
            LinearLayout card=new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(12),dp(11),dp(12),dp(8));
            card.setBackground(surface(DriverThemeTokens.surface(this),DriverThemeTokens.border(this),15));
            LinearLayout.LayoutParams cardParams=new LinearLayout.LayoutParams(-1,-2);
            cardParams.topMargin=dp(8);
            rows.addView(card,cardParams);

            LinearLayout identity=new LinearLayout(this);
            identity.setGravity(Gravity.CENTER_VERTICAL);
            card.addView(identity);
            FrameLayout avatar=new FrameLayout(this);
            avatar.setBackground(surface(DriverThemeTokens.surfaceAlt(this),0,21));
            avatar.setClipToOutline(true);
            identity.addView(avatar,new LinearLayout.LayoutParams(dp(42),dp(42)));
            TextView initial=label(name.isEmpty()?"C":name.substring(0,name.offsetByCodePoints(0,1)).toUpperCase(Locale.ROOT),18);
            initial.setGravity(Gravity.CENTER);
            avatar.addView(initial,new FrameLayout.LayoutParams(-1,-1));
            ImageView photo=new ImageView(this);
            photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            avatar.addView(photo,new FrameLayout.LayoutParams(-1,-1));
            String photoUrl=CallPeerIdentity.photoUrl(entry.optString("peer_photo"));
            if (photoUrl.startsWith("https://")) RemoteImageLoader.loadCenterCrop(photo,photoUrl,0);

            LinearLayout details=new LinearLayout(this);
            details.setOrientation(LinearLayout.VERTICAL);
            details.setPadding(dp(11),0,0,0);
            identity.addView(details,new LinearLayout.LayoutParams(0,-2,1));
            TextView title=label(name.isEmpty()?"Customer":name,16);
            title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            details.addView(title);
            int reviews=entry.optInt("peer_rating_count");
            String rating="Belum ada rating";
            if (reviews>0&&!entry.isNull("peer_rating")) {
                NumberFormat format=NumberFormat.getNumberInstance(new Locale("id","ID"));
                format.setMinimumFractionDigits(1);
                format.setMaximumFractionDigits(2);
                rating="★ "+format.format(entry.optDouble("peer_rating"))+" ("+reviews+")";
            }
            boolean dark=DriverThemeTokens.isDark(this);
            TextView score=label(rating,12);
            if (reviews>0) score.setTextColor(dark ? 0xffffcd7a : 0xff865013);
            details.addView(score);
            TextView status=label(accepted?"Chat aktif":"Menunggu jawaban",11);
            status.setGravity(Gravity.CENTER);
            status.setPadding(dp(7),dp(5),dp(7),dp(5));
            status.setTextColor(accepted ? (dark ? 0xffa0efd0 : 0xff096749) : (dark ? 0xffffd087 : 0xff774613));
            status.setBackground(surface(accepted ? (dark ? 0xff153c32 : 0xffe3f5ee)
                    : (dark ? 0xff41301b : 0xffffefda),0,12));
            identity.addView(status,new LinearLayout.LayoutParams(-2,-2));

            JSONObject brief=entry.optJSONObject("tiva_brief");
            if (brief!=null) {
                LinearLayout detailRow=new LinearLayout(this);
                detailRow.setGravity(Gravity.CENTER_VERTICAL);
                detailRow.setMinimumHeight(dp(48));
                detailRow.setPadding(dp(5),dp(3),dp(8),dp(3));
                detailRow.setBackground(surface(DriverThemeTokens.surfaceAlt(this),0,10));
                ImageView serviceIcon=emblem("Trans Simpel".equals(service)
                        ? R.drawable.ic_simpel_scooter : R.drawable.ic_simpel_requests,DriverThemeTokens.accent(this));
                detailRow.addView(serviceIcon,new LinearLayout.LayoutParams(dp(34),dp(34)));
                LinearLayout copy=new LinearLayout(this);
                copy.setOrientation(LinearLayout.VERTICAL);
                copy.setPadding(dp(7),0,dp(5),0);
                TextView request=label(brief.optString("title",service),14);
                request.setTypeface(null,Typeface.BOLD);
                request.setMaxLines(2);
                request.setEllipsize(TextUtils.TruncateAt.END);
                copy.addView(request);
                TextView via=label("Tiva AI",11);
                via.setTextColor(DriverThemeTokens.textSecondary(this));
                copy.addView(via);
                detailRow.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
                TextView detail=label("Detail pesanan  ›",12);
                detail.setTextColor(DriverThemeTokens.accent(this));
                detailRow.addView(detail);
                detailRow.setOnClickListener(v -> TivaSimpelBrief.show(this,brief,null));
                LinearLayout.LayoutParams detailSize=new LinearLayout.LayoutParams(-1,-2);
                detailSize.topMargin=dp(10);
                card.addView(detailRow,detailSize);
            }
            LinearLayout actions=new LinearLayout(this);
            actions.setGravity(Gravity.END);
            card.addView(actions);
            if (accepted) {
                addAction(actions,"Buka Chat",()->openChat(entry),true);
            } else {
                String id=entry.optString("id");
                addAction(actions,"Tolak",()->request("reject",id),false);
                addAction(actions,"✓  Terima",()->PremiumDialogs.builder(this)
                        .setTitle("Terima permintaan "+service+"?")
                        .setMessage("Jika customer memesan saat Anda tersedia, pesanan langsung masuk ke pesanan aktif.")
                        .setNegativeButton("Kembali",null)
                        .setPositiveButton("Terima & Buka Chat",(d,w)->request("accept",id)).show(),true);
            }
        }
        DriverAppSettings.apply(this);
    }

    private void openChat(JSONObject entry) {
        startActivity(chatIntent(this, entry));
    }

    static boolean hasChat(JSONObject entry) {
        String state = entry.optString("state");
        return ("accepted".equals(state) || "ordered".equals(state)) && !entry.optString("room_id").isEmpty();
    }

    static Intent chatIntent(android.content.Context context, JSONObject entry) {
        return new Intent(context, DriverChatRoomActivity.class)
                .putExtra("order_source", "pickup_orders")
                .putExtra("order_type", "trans_simpel".equals(entry.optString("service")) ? "Trans Simpel" : "TransSend")
                .putExtra("order_status", "contact_accepted")
                .putExtra("order_id", entry.optString("order_id"))
                .putExtra("room_id", entry.optString("room_id"))
                .putExtra("participant_name", entry.optString("peer_name"))
                .putExtra("participant_photo", entry.optString("peer_photo"));
    }

    private void failure(String message) {
        busy = false;
        if (!visible) return;
        state.setText(message);
        schedule();
    }

    private void schedule() {
        main.removeCallbacks(poll);
        if (visible) main.postDelayed(poll, 5000);
    }

    private int dp(int value) { return Math.round(getResources().getDisplayMetrics().density * value); }

    private TextView label(String value, int size) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(DriverThemeTokens.textPrimary(this));
        return label;
    }

    private ImageView emblem(int resource,int color) {
        ImageView image=new ImageView(this);
        image.setImageResource(resource);
        image.setColorFilter(color);
        image.setPadding(dp(8),dp(8),dp(8),dp(8));
        image.setBackground(surface(DriverThemeTokens.surfaceAlt(this),0,10));
        return image;
    }

    private GradientDrawable surface(int fill,int stroke,int radius) {
        GradientDrawable background=new GradientDrawable();
        background.setColor(fill);
        background.setCornerRadius(dp(radius));
        if (stroke!=0) background.setStroke(dp(1),stroke);
        return background;
    }

    private void addAction(LinearLayout row,String label,Runnable click,boolean primary) {
        Button button=new Button(this);
        button.setAllCaps(false);
        button.setText(label);
        button.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        boolean dark=DriverThemeTokens.isDark(this);
        button.setTextColor(primary ? 0xffffffff : dark ? 0xffffa89e : 0xff9a302a);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        int fill=primary?0xff0963c5:DriverThemeTokens.surfaceAlt(this);
        button.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33087ADF),
                surface(fill,primary ? 0 : DriverThemeTokens.border(this),10),null));
        button.setOnClickListener(v->click.run());
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,dp(46),1);
        params.setMarginStart(row.getChildCount()>0 ? dp(8) : 0);
        params.topMargin=dp(9);
        row.addView(button,params);
    }
}
