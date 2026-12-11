package com.transiva.app;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RatingBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.transiva.app.driver.data.DriverApiClient;
import com.transiva.app.driver.ui.DriverBottomNavigation;

import org.json.JSONObject;

public class DriverProfileActivity extends DriverProfileActivityLayer1 {
    private DriverUiScope uiScope;
    private final DriverPremiumUi ui = new DriverPremiumUi(this);
    private View expandableRow(String label, int icon, View summary, LinearLayout details, int section) {
        String key = "expanded_" + section;
        LinearLayout row = actionRow();
        addSectionIcon(row, icon);
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.addView(text(label, 14, "#0B3A78", true));
        if (summary != null) {
            summary.setPadding(0, dp(3), 0, 0);
            labels.addView(summary);
        }
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));

        ImageView arrow = ui.icon(R.drawable.ic_driver_premium_down, ui.accentInk());
        row.addView(arrow, new LinearLayout.LayoutParams(dp(16), dp(16)));

        boolean initial = getPreferences(MODE_PRIVATE).getBoolean(key, false);
        showDetails(row, arrow, details, initial);
        row.setOnClickListener(view -> {
            boolean expanded = details.getVisibility() != View.VISIBLE;
            showDetails(row, arrow, details, expanded);
            getPreferences(MODE_PRIVATE).edit().putBoolean(key, expanded).apply();
            row.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
        });
        return row;
    }

    private void showDetails(View row, View arrow, LinearLayout details, boolean expanded) {
        details.setVisibility(expanded ? View.VISIBLE : View.GONE);
        arrow.setRotation(expanded ? 180 : 0);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            row.setStateDescription(expanded ? "Diperluas" : "Diciutkan");
        }
    }

    private LinearLayout actionRow() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(44));
        row.setFocusable(true);
        row.setForeground(new RippleDrawable(ColorStateList.valueOf(0x220B7CFF), null, round("#FFFFFF", 10)));
        return row;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DriverSystemBars.setStatusBarColor(this, DriverThemeTokens.color(this, "#0B7CFF"));
        DriverSystemBars.setNavigationBarColor(this, DriverThemeTokens.color(this, "#071426"));

        session = new SessionManager(this);
        if (!validDriverSession()) {
            redirectLogin();
            return;
        }

        uiScope=new DriverUiScope(this);
        api = new DriverApiClient(session);
        setContentView(buildScreen());
        DriverAppSettings.apply(this);
        loadProfile();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // The Profile/Akun page can remain in the back stack while the user changes
        // theme from DriverSettingsActivity. Re-apply here so DriverAppSettings can
        // detect the preference change and recreate this page immediately.
        DriverAppSettings.apply(this);
        if (api != null && !loadingData) loadProfile();
    }

    @Override
    protected void onDestroy() {
        if(uiScope!=null)uiScope.close();
        if (api != null) api.shutdown();
        super.onDestroy();
    }

    protected boolean validDriverSession() {
        return session != null
                && session.isLoggedIn()
                && "driver".equals(session.normalizeRole(session.getRole()))
                && !clean(session.getToken()).isEmpty();
    }

    protected void redirectLogin() {
        Intent intent = new Intent(this, LoginActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(intent);
        finish();
    }

    protected View buildScreen() {
        FrameLayout page = new FrameLayout(this);
        page.setBackgroundColor(DriverThemeTokens.color(this, "#F6F9FE"));

        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        page.addView(shell, new FrameLayout.LayoutParams(-1, -1));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        shell.addView(buildHeader(), new LinearLayout.LayoutParams(-1, -2));
        shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), dp(5), dp(14), dp(16));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));

        content.addView(buildIdentityCard(), sectionLp());
        content.addView(buildStatusCard(), sectionLp());
        content.addView(buildPerformanceCard(), sectionLp());
        content.addView(buildDriverInfoCard(), sectionLp());
        content.addView(buildBpjsCard(), sectionLp());
        content.addView(buildDocumentCard(), sectionLp());
        content.addView(buildSecurityCard(), sectionLp());

        shell.addView(
                DriverBottomNavigation.build(this, DriverBottomNavigation.ActiveItem.PROFILE),
                new LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT)
        );

        loading = new ProgressBar(this);
        loading.setVisibility(View.GONE);
        FrameLayout.LayoutParams loadingLp = new FrameLayout.LayoutParams(dp(46), dp(46));
        loadingLp.gravity = Gravity.CENTER;
        page.addView(loading, loadingLp);
        return page;
    }

    protected View buildHeader() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), 0, dp(8), 0);
        row.setBackgroundColor(DriverThemeTokens.isDark(this) ? 0xFF0D254E : 0xFF0B7CFF);
        row.addView(text("Akun Driver", 21, "#FFFFFF", true),
                new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout refresh = new LinearLayout(this);
        refresh.setGravity(Gravity.CENTER);
        refresh.addView(ui.icon(R.drawable.ic_driver_premium_refresh, Color.WHITE),
                new LinearLayout.LayoutParams(dp(21), dp(21)));
        refresh.setContentDescription("Muat ulang profil");
        ui.ripple(refresh);
        refresh.setOnClickListener(view -> loadProfile());
        row.addView(refresh, new LinearLayout.LayoutParams(dp(44), dp(44)));
        return row;
    }

    protected View buildIdentityCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(11), dp(12), dp(10));
        card.setBackground(ui.hero());

        LinearLayout main = new LinearLayout(this);
        main.setGravity(Gravity.CENTER_VERTICAL);
        avatarView = new ImageView(this);
        avatarView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatarView.setImageResource(drawableOrFallback("ic_nav_profile"));
        avatarView.setBackground(round("#EAF4FF", 32));
        avatarView.setClipToOutline(true);
        main.addView(ui.avatarFrame(avatarView), new LinearLayout.LayoutParams(dp(48), dp(48)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(0, -2, 1);
        infoLp.setMarginStart(dp(10));
        main.addView(info, infoLp);
        nameView = text(first(session.getName(), session.getUsername(), "Driver"), 17, "#FFFFFF", true);
        info.addView(nameView);
        usernameView = text("@" + first(session.getUsername(), "driver"), 12, "#EAF5FF", false);
        info.addView(usernameView);

        LinearLayout rating = new LinearLayout(this);
        rating.setOrientation(LinearLayout.VERTICAL);
        rating.setGravity(Gravity.CENTER);
        rating.setPadding(dp(8), dp(2), 0, dp(2));
        ratingValue = text("—", 15, "#FFFFFF", true);
        ratingValue.setGravity(Gravity.CENTER);
        ratingValue.setContentDescription("Rating driver sedang dimuat");
        rating.addView(ratingValue);
        ratingStars = new RatingBar(this, null, android.R.attr.ratingBarStyleSmall);
        ratingStars.setNumStars(5);
        ratingStars.setStepSize(0.5f);
        ratingStars.setIsIndicator(true);
        ratingStars.setProgressTintList(ColorStateList.valueOf(0xFFFFD76D));
        ratingStars.setSecondaryProgressTintList(ColorStateList.valueOf(0x88FFFFFF));
        ratingStars.setProgressBackgroundTintList(ColorStateList.valueOf(0x88FFFFFF));
        ratingStars.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        rating.addView(ratingStars, new LinearLayout.LayoutParams(-2, -2));
        ratingCountValue = text("", 10, "#EAF5FF", false);
        ratingCountValue.setGravity(Gravity.CENTER);
        ratingCountValue.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        ratingCountValue.setMaxWidth(dp(94));
        rating.addView(ratingCountValue);
        LinearLayout.LayoutParams ratingLp = new LinearLayout.LayoutParams(-2, -2);
        ratingLp.setMarginStart(dp(8));
        View ratingDivider = new View(this);
        ratingDivider.setBackgroundColor(0x60FFFFFF);
        main.addView(ratingDivider, new LinearLayout.LayoutParams(dp(1), dp(38)));
        main.addView(rating, ratingLp);
        card.addView(main);

        LinearLayout badges = new LinearLayout(this);
        badges.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams badgesLp = new LinearLayout.LayoutParams(-1, -2);
        badgesLp.topMargin = dp(6);
        card.addView(badges, badgesLp);
        verificationBadge = badge("Memuat", "#FFFFFF", "#0B3A78");
        verificationBadge.setTextColor(Color.parseColor("#0B3A78"));
        verificationBadge.setMaxWidth(dp(130));
        badges.addView(verificationBadge);
        driverTypeBadge = badge("Driver", "#EAF5FF", "#0B3A78");
        driverTypeBadge.setTextColor(Color.parseColor("#0B3A78"));
        driverTypeBadge.setSingleLine(true);
        driverTypeBadge.setEllipsize(TextUtils.TruncateAt.END);
        driverTypeBadge.setMaxWidth(dp(135));
        LinearLayout.LayoutParams typeLp = new LinearLayout.LayoutParams(-2, -2);
        typeLp.setMarginStart(dp(6));
        badges.addView(driverTypeBadge, typeLp);
        return card;
    }

    protected View buildPerformanceCard() {
        LinearLayout card = whiteCard();
        performanceModeValue = text("Mendeteksi perangkat…", 12, "#64748B", false);
        LinearLayout performanceOptions = new LinearLayout(this);
        performanceOptions.setOrientation(LinearLayout.VERTICAL);
        performanceRecommendedValue = text("", 12, "#64748B", false);
        LinearLayout.LayoutParams recLp = new LinearLayout.LayoutParams(-1, -2);
        recLp.bottomMargin = dp(8);
        performanceOptions.addView(performanceRecommendedValue, recLp);
        card.addView(expandableRow("Performa Aplikasi", R.drawable.ic_driver_premium_performance, performanceModeValue, performanceOptions, 0));
        card.addView(performanceOptions);
        LinearLayout row1 = new LinearLayout(this);
        row1.setGravity(Gravity.CENTER_VERTICAL);
        performanceAutoButton = performanceButton("Auto");
        performanceLowButton = performanceButton("Low · Hemat baterai");
        row1.addView(performanceAutoButton, new LinearLayout.LayoutParams(0, dp(48), 1));
        LinearLayout.LayoutParams lowLp = new LinearLayout.LayoutParams(0, dp(48), 1);
        lowLp.setMargins(dp(8), 0, 0, 0);
        row1.addView(performanceLowButton, lowLp);
        performanceOptions.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        performanceNormalButton = performanceButton("Normal");
        performanceHighButton = performanceButton("High");
        row2.addView(performanceNormalButton, new LinearLayout.LayoutParams(0, dp(48), 1));
        LinearLayout.LayoutParams highLp = new LinearLayout.LayoutParams(0, dp(48), 1);
        highLp.setMargins(dp(8), 0, 0, 0);
        row2.addView(performanceHighButton, highLp);
        LinearLayout.LayoutParams row2Lp = new LinearLayout.LayoutParams(-1, -2);
        row2Lp.setMargins(0, dp(8), 0, 0);
        performanceOptions.addView(row2, row2Lp);

        performanceAutoButton.setOnClickListener(v -> selectPerformanceMode(DevicePerformanceProfile.UserMode.AUTO));
        performanceLowButton.setOnClickListener(v -> selectPerformanceMode(DevicePerformanceProfile.UserMode.LOW));
        performanceNormalButton.setOnClickListener(v -> selectPerformanceMode(DevicePerformanceProfile.UserMode.NORMAL));
        performanceHighButton.setOnClickListener(v -> selectPerformanceMode(DevicePerformanceProfile.UserMode.HIGH));
        Button frameReport=performanceButton("Hasil pengukuran navigasi");
        frameReport.setOnClickListener(v->PremiumDialogs.builder(this).setTitle("Frame time perangkat ini").setMessage(NavigationFrameTelemetry.report(this)).setNeutralButton("Salin hasil",(d,w)->{android.content.ClipboardManager clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);if(clipboard!=null)clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Frame time Transiva",NavigationFrameTelemetry.report(this)));}).setPositiveButton("Tutup",null).show());
        performanceOptions.addView(frameReport,new LinearLayout.LayoutParams(-1,dp(48)));
        updatePerformanceCard();
        return card;
    }

    protected Button performanceButton(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        b.setPadding(dp(5), 0, dp(5), 0);
        return b;
    }

    protected void selectPerformanceMode(DevicePerformanceProfile.UserMode mode) {
        if (mode != DevicePerformanceProfile.UserMode.AUTO
                && DevicePerformanceProfile.isAboveRecommended(this, mode)) {
            DevicePerformanceProfile.UserMode recommended = DevicePerformanceProfile.getRecommendedMode(this);
            PremiumDialogs.builder(this)
                    .setTitle("Mode di atas rekomendasi perangkat")
                    .setMessage("Perangkat ini direkomendasikan menggunakan "
                            + DevicePerformanceProfile.title(recommended)
                            + ". Memakai " + DevicePerformanceProfile.title(mode)
                            + " dapat membuat perangkat lebih panas, baterai lebih boros, dan aplikasi kurang stabil saat navigasi lama. Tetap gunakan mode ini?")
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Tetap gunakan", (d, w) -> applyPerformanceMode(mode))
                    .show();
            return;
        }
        applyPerformanceMode(mode);
    }

    protected void applyPerformanceMode(DevicePerformanceProfile.UserMode mode) {
        DevicePerformanceProfile.setSelectedMode(this, mode);
        RemoteImageLoader.onPerformanceModeChanged();
        updatePerformanceCard();
    }

    protected void updatePerformanceCard() {
        if (performanceModeValue == null) return;
        DevicePerformanceProfile.UserMode selected = DevicePerformanceProfile.getSelectedMode(this);
        DevicePerformanceProfile.UserMode recommended = DevicePerformanceProfile.getRecommendedMode(this);
        DevicePerformanceProfile effective = DevicePerformanceProfile.get(this);
        String activeLabel = selected == DevicePerformanceProfile.UserMode.AUTO
                ? "Auto → " + DevicePerformanceProfile.title(recommended)
                : DevicePerformanceProfile.title(selected);
        performanceModeValue.setText(activeLabel);
        performanceRecommendedValue.setText("Rekomendasi perangkat: " + DevicePerformanceProfile.title(recommended)
                 + " · target navigasi " + (NavigationCompatibilityProfile.resolve(this,"auto").visualFrameMs<=8?"60–120":"60") + " FPS · GPS " + effective.navigationGpsMs + " ms");
        stylePerformanceButton(performanceAutoButton, selected == DevicePerformanceProfile.UserMode.AUTO);
        stylePerformanceButton(performanceLowButton, selected == DevicePerformanceProfile.UserMode.LOW);
        stylePerformanceButton(performanceNormalButton, selected == DevicePerformanceProfile.UserMode.NORMAL);
        stylePerformanceButton(performanceHighButton, selected == DevicePerformanceProfile.UserMode.HIGH);
    }

    protected void stylePerformanceButton(Button button, boolean active) {
        if (button == null) return;
        button.setTextColor(active ? DriverThemeTokens.onAccent(this) : DriverThemeTokens.textPrimary(this));
        button.setBackground(active
                ? gradient("#0B7CFF", "#2EA2FF", 13)
                : roundStroke("#F8FBFF", "#D7E6F8", 13, 1));
    }

    protected View buildDriverInfoCard() {
        LinearLayout card = whiteCard();
        plateValue = text("—", 12, "#64748B", false);
        LinearLayout accountDetails = new LinearLayout(this);
        accountDetails.setOrientation(LinearLayout.VERTICAL);
        phoneValue = addInfoRow(accountDetails, "Nomor HP", "-");
        statusValue = addInfoRow(accountDetails, "Verifikasi", "-");
        emailValue = addInfoRow(accountDetails, "Email", "-");
        verifiedAtValue = addInfoRow(accountDetails, "Terverifikasi Sejak", "-");
        balanceValue = addInfoRow(accountDetails, "Saldo Driver", "Rp0");
        noteValue = addInfoRow(accountDetails, "Catatan Verifikasi", "-");
        card.addView(expandableRow("Informasi Driver", R.drawable.ic_driver_premium_person, plateValue, accountDetails, 1));
        card.addView(accountDetails);
        return card;
    }

    protected View buildStatusCard() {
        LinearLayout card = whiteCard();
        LinearLayout locationDetails = new LinearLayout(this);
        locationDetails.setOrientation(LinearLayout.VERTICAL);
        onlineSinceValue = addInfoRow(locationDetails, "Online Sejak", "-");
        lastOrderValue = addInfoRow(locationDetails, "Order Terakhir", "-");
        locationValue = addInfoRow(locationDetails, "Koordinat", "-");
        speedValue = addInfoRow(locationDetails, "Kecepatan", "-");
        card.addView(expandableRow("Status & Lokasi", R.drawable.ic_driver_premium_pin, null, locationDetails, 2));

        LinearLayout summary = new LinearLayout(this);
        summary.setPadding(0, 0, 0, dp(8));
        onlineValue = statusMetric(summary, "Status", "Offline");
        busyValue = statusMetric(summary, "Ketersediaan", "Tersedia");
        accuracyValue = statusMetric(summary, "Akurasi GPS", "—");
        card.addView(summary);
        card.addView(locationDetails);
        return card;
    }

    private TextView statusMetric(LinearLayout summary, String label, String initialValue) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPaddingRelative(0, 0, dp(5), 0);
        TextView caption = text(label, 11, "#64748B", false);
        caption.setPadding(0, 0, 0, dp(4));
        column.addView(caption);
        TextView value = text(initialValue, 12, "#0B3A78", true);
        column.addView(value);
        summary.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
        return value;
    }

    protected View buildBpjsCard() {
        LinearLayout card = whiteCard();
        LinearLayout row = actionRow();
        addSectionIcon(row, R.drawable.ic_driver_premium_shield);
        row.addView(text("BPJS Ketenagakerjaan", 14, "#0B3A78", true),
                new LinearLayout.LayoutParams(0, -2, 1));
        bpjsStatusValue = text("—", 12, "#64748B", true);
        bpjsStatusValue.setPaddingRelative(dp(5), 0, dp(8), 0);
        row.addView(bpjsStatusValue);
        row.addView(ui.icon(R.drawable.ic_driver_premium_next, ui.accentInk()),
                new LinearLayout.LayoutParams(dp(16),dp(16)));

        row.setOnClickListener(view -> {
            Intent intent = new Intent(this, DriverBpjsActivity.class);
            if (latestProfile != null) {
                intent.putExtra("bpjs_profile_json", latestProfile.toString());
            }
            startActivity(intent);
        });
        card.addView(row);
        return card;
    }

    protected View buildDocumentCard() {
        LinearLayout card=whiteCard();
        LinearLayout documentDetails = new LinearLayout(this);
        documentDetails.setOrientation(LinearLayout.VERTICAL);
        LinearLayout images=new LinearLayout(this);images.setOrientation(LinearLayout.HORIZONTAL);
        ktpView=documentImage("Foto KTP");
        images.addView(documentBox(ktpView,"KTP"),documentLp(false));
        vehicleView=documentImage("Foto Kendaraan");
        images.addView(documentBox(vehicleView,"Kendaraan"),documentLp(true));
        documentDetails.addView(images);
        simDocument = documentLink(documentDetails, "Lihat SIM");
        stnkDocument = documentLink(documentDetails, "Lihat STNK");
        selfieDocument = documentLink(documentDetails, "Lihat selfie verifikasi");
        TextView hint=text("Ketuk foto untuk melihat ukuran penuh.",9,"#718096",false);
        documentDetails.addView(hint);
        card.addView(expandableRow("Kendaraan & Dokumen", R.drawable.ic_driver_premium_receipt, null, documentDetails, 3));
        card.addView(documentDetails);
        return card;
    }

    private TextView documentLink(LinearLayout container, String label) {
        TextView link = text(label, 13, "#0B3A78", true);
        link.setMinHeight(dp(44));
        link.setGravity(android.view.Gravity.CENTER_VERTICAL);
        link.setVisibility(View.GONE);
        container.addView(link, new LinearLayout.LayoutParams(-1, -2));
        return link;
    }

    private void addSectionIcon(LinearLayout row, int resource) {
        ImageView icon = new ImageView(this);
        icon.setImageResource(resource);
        icon.setColorFilter(ui.accentInk());
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(22), dp(22));
        params.setMarginEnd(dp(8));
        row.addView(icon, params);
    }

    protected View buildSecurityCard() {
        LinearLayout card = whiteCard();
        card.addView(sectionTitle("Keamanan"));
        TextView diagnostics = securityAction("Diagnostik Notifikasi", R.drawable.ic_driver_premium_bell, false);
        diagnostics.setOnClickListener(view -> startActivity(new Intent(this, FcmRegistrationDiagnosticsActivity.class)));
        card.addView(diagnostics);
        TextView logout = securityAction("Keluar dari Akun", R.drawable.ic_driver_premium_logout, true);
        logout.setOnClickListener(view -> confirmLogout());
        LinearLayout.LayoutParams logoutLp = new LinearLayout.LayoutParams(-1, -2);
        logoutLp.topMargin = dp(4);
        card.addView(logout, logoutLp);
        return card;
    }

    private TextView securityAction(String label, int icon, boolean destructive) {
        boolean dark = DriverThemeTokens.isDark(this);
        String dangerText = dark ? "#FCA5A5" : "#B42318";
        TextView action = text(label, 13, destructive ? dangerText : "#0B3A78", true);
        action.setMinHeight(dp(42));
        action.setGravity(Gravity.CENTER_VERTICAL);
        action.setFocusable(true);
        action.setPaddingRelative(dp(10), dp(6), dp(10), dp(6));
        action.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        action.setCompoundDrawablePadding(dp(8));
        action.setCompoundDrawableTintList(ColorStateList.valueOf(action.getCurrentTextColor()));
        String dangerFill = dark ? "#39222B" : "#FFF1F1";
        action.setBackground(new RippleDrawable(ColorStateList.valueOf(0x220B7CFF),
                round(destructive ? dangerFill : "#FFFFFF", 10), null));
        return action;
    }

    protected void loadProfile() {
        if (loadingData || api == null) return;
        setLoading(true);

        uiScope.execute(() -> {
            try {
                DriverApiClient.Result result = api.get(PROFILE_ENDPOINT + System.currentTimeMillis());
                JSONObject profile = result.body.optJSONObject("profile");
                if (profile == null) throw new IllegalStateException("Data profil kosong.");
                uiScope.owner.runIfCurrent(()->session.updateDriverRuntime(profile));
                uiScope.post(() -> {
                    bindProfile(profile);
                    setLoading(false);
                });
            } catch (DriverApiClient.ApiException error) {
                uiScope.post(() -> {
                    setLoading(false);
                    showInfo(error.status == 401 ? "Sesi Berakhir" : "Profil Gagal Dimuat",
                            error.status == 401 ? "Silakan login kembali." : first(error.getMessage(), "Tidak dapat mengambil profil driver."));
                });
            } catch (Exception error) {
                uiScope.post(() -> {
                    setLoading(false);
                    showInfo("Profil Gagal Dimuat", first(error.getMessage(), "Data profil tidak valid."));
                });
            }
        });
    }
}
