package com.transiva.app;

import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

final class PremiumRideTripLayout {
    private final DriverTripActivity host;
    final FrameLayout premiumMap;
    final LinearLayout itinerary, actionDock, swipeDock;
    final ScrollView headerPanel;
    final View dockPanel;
    final TextView pickupLine, deliveryLine;

    PremiumRideTripLayout(DriverTripActivity host) {
        this.host = host;
        premiumMap = new FrameLayout(host);
        premiumMap.setBackgroundColor(DriverThemeTokens.background(host));

        LinearLayout overlay = new LinearLayout(host);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setElevation(dp(7));
        LinearLayout toolbar = new LinearLayout(host);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setBackgroundColor(DriverThemeTokens.surface(host));
        TextView back = text("‹", 31, "#0B3A78", true);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("Kembali");
        back.setOnClickListener(v -> host.finish());
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        String service = host.isFoodOrder() ? "TransFood" : DeliveryTripPresentation.service(host.order);
        TextView heading = text(service.isEmpty() ? "Driver Trip" : "Driver Trip · " + service,
                service.isEmpty() ? 20 : 17, "#0B3A78", true);
        heading.setMaxLines(2);
        toolbar.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        TextView online = text("• Online", 12, "#059669", true);
        online.setGravity(Gravity.CENTER);
        online.setPadding(dp(9), dp(5), dp(9), dp(5));
        online.setBackground(round(DriverThemeTokens.isDark(host) ? "#173C35" : "#DCFCE7", dp(18)));
        if (DriverThemeTokens.isDark(host)) online.setTextColor(Color.parseColor("#86EFAC"));
        toolbar.addView(online);
        TextView more = text("⋮", 24, "#0B3A78", true);
        more.setGravity(Gravity.CENTER);
        more.setContentDescription("Opsi perjalanan");
        more.setOnClickListener(v -> {
            android.widget.PopupMenu menu = new android.widget.PopupMenu(host, more);
            menu.getMenu().add("Catatan pelanggan").setOnMenuItemClickListener(item -> {
                host.showCustomerNote();
                return true;
            });
            android.content.SharedPreferences guidance = host.getSharedPreferences("navigation_guidance", 0);
            boolean voiceOn = guidance.getBoolean("voice", true);
            menu.getMenu().add(voiceOn ? "Matikan suara navigasi" : "Aktifkan suara navigasi")
                    .setOnMenuItemClickListener(item -> {
                        guidance.edit().putBoolean("voice", !voiceOn).apply();
                        return true;
                    });
            menu.show();
        });
        toolbar.addView(more, new LinearLayout.LayoutParams(dp(48), dp(48)));
        overlay.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));

        itinerary = new LinearLayout(host) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                super.onMeasure(View.MeasureSpec.makeMeasureSpec(
                        Math.min(View.MeasureSpec.getSize(widthSpec), dp(560)), View.MeasureSpec.EXACTLY), heightSpec);
            }
        };
        itinerary.setOrientation(LinearLayout.VERTICAL);
        itinerary.setPadding(dp(8), dp(2), dp(8), dp(2));
        itinerary.setBackground(host.stroke("#FFFFFF", "#D9E2EE", dp(16), 1));
        itinerary.setElevation(0);
        pickupLine = itineraryLine(host.isFoodOrder() ? "Jemput • Resto" : DeliveryTripPresentation.shop(host.order)?"Jemput • Toko":"Jemput", "#C66200", host::pickupAddress,true);
        addDivider();
        deliveryLine = itineraryLine(host.isFoodOrder() ? "Antar • Pelanggan" : "Pengantaran", "#059669", host::deliveryAddress,false);
        addDivider();
        LinearLayout.LayoutParams itineraryParams = new LinearLayout.LayoutParams(-1, -2);
        itineraryParams.gravity = Gravity.CENTER_HORIZONTAL;
        itineraryParams.setMargins(dp(10), dp(7), dp(10), 0);
        overlay.addView(itinerary, itineraryParams);
        headerPanel = DriverResponsiveUi.mapPanelScroll(host, .35f);
        headerPanel.setElevation(dp(7));
        headerPanel.addView(overlay, new ScrollView.LayoutParams(-1, -2));
        premiumMap.addView(headerPanel, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        actionDock = new LinearLayout(host);
        actionDock.setOrientation(LinearLayout.VERTICAL);
        swipeDock = new LinearLayout(host);
        swipeDock.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(host);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(actionDock, new ScrollView.LayoutParams(-1, -2));
        FrameLayout dock = new FrameLayout(host) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = Math.min(View.MeasureSpec.getSize(widthSpec), dp(560));
                int maxHeight = View.MeasureSpec.getSize(heightSpec);
                int panelLimit = Math.round(maxHeight * .44f);
                int verticalPadding = getPaddingTop() + getPaddingBottom();
                int contentWidth = View.MeasureSpec.makeMeasureSpec(
                        Math.max(0, width - getPaddingLeft() - getPaddingRight()), View.MeasureSpec.EXACTLY);
                swipeDock.measure(contentWidth, View.MeasureSpec.makeMeasureSpec(panelLimit, View.MeasureSpec.AT_MOST));
                int footerHeight = swipeDock.getMeasuredHeight();
                int remaining = Math.max(0, panelLimit - footerHeight - verticalPadding);
                scroll.measure(contentWidth, View.MeasureSpec.makeMeasureSpec(remaining, View.MeasureSpec.AT_MOST));
                setMeasuredDimension(width, verticalPadding + footerHeight + scroll.getMeasuredHeight());
            }
        };
        dock.setPadding(dp(8), dp(7), dp(8), dp(8));
        dock.setBackground(host.stroke("#FFFFFF", "#D9E2EE", dp(18), 1));
        dock.setElevation(dp(7));
        dock.setClickable(true);
        dock.addView(scroll, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        dock.addView(swipeDock, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        FrameLayout.LayoutParams bottom = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bottom.setMargins(dp(8), 0, dp(8), dp(8));
        dockPanel = dock;
        premiumMap.addView(dockPanel, bottom);

        headerPanel.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> host.updatePremiumMapInsets());
        dockPanel.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> host.updatePremiumMapInsets());
    }

    private TextView itineraryLine(String label, String color, java.util.function.Supplier<String> address, boolean pickup) {
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView pin = text("●", 18, color, true);
        pin.setGravity(Gravity.CENTER);
        if (host.isFoodOrder() || DeliveryTripPresentation.special(host.order)) {
            android.widget.ImageView icon = new android.widget.ImageView(host);
            icon.setImageBitmap(FoodTripMarker.bitmap(host, color.equals("#C66200"),DeliveryTripPresentation.kind(host.order)));
            icon.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            row.addView(icon, new LinearLayout.LayoutParams(dp(30),dp(34)));
        } else row.addView(pin, new LinearLayout.LayoutParams(dp(34), dp(36)));
        LinearLayout copy = new LinearLayout(host);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(0, dp(2), 0, dp(2));
        TextView title = text(label + ":", 11, "#64748B", true);
        copy.addView(title);
        TextView place = text("", 14, "#0B3A78", true);
        place.setMaxLines(host.getResources().getConfiguration().fontScale > 1.2f ? 2 : 1);
        place.setEllipsize(android.text.TextUtils.TruncateAt.END);
        copy.addView(place);
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        row.setOnClickListener(v -> host.openTripLocation(label, address.get(),pickup));
        host.addTripPointActions(row,pickup);
        row.setMinimumHeight(dp(49));
        itinerary.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return place;
    }

    private void addDivider() {
        View divider = new View(host);
        divider.setBackgroundColor(DriverThemeTokens.border(host));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(1));
        params.setMargins(dp(4), 0, dp(4), 0);
        itinerary.addView(divider, params);
    }

    static String shortPlace(String address) {
        if (address == null) return "";
        String cleaned = address.trim();
        int comma = cleaned.indexOf(',');
        if (comma > 0) {
            String first = cleaned.substring(0, comma).trim();
            if (first.length() >= 5 && !first.matches("[0-9. -]+")) {
                if (!first.contains("+")) return first;
                int nextComma = cleaned.indexOf(',', comma + 1);
                if (nextComma >= 0) return cleaned.substring(0, nextComma).trim();
            }
        }
        return cleaned;
    }

    private TextView text(String value, int size, String color, boolean bold) {
        return host.text(value, size, color, bold);
    }

    private android.graphics.drawable.GradientDrawable round(String color, int radius) {
        return host.round(color, radius);
    }

    private int dp(int value) { return host.dp(value); }
}
