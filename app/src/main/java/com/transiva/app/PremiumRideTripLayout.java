package com.transiva.app;

import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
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
    final DriverTripFareBadge fare;
    final TripDetailsDragPanel detailsDrag;
    private View mapFollowButton;
    private boolean wide;

    boolean wide() { return wide; }

    PremiumRideTripLayout(DriverTripActivity host) {
        this.host = host;
        premiumMap = new FrameLayout(host);
        premiumMap.setBackgroundColor(DriverThemeTokens.background(host));

        LinearLayout overlay = new LinearLayout(host);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setElevation(dp(7));
        LinearLayout toolbar = new LinearLayout(host);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(0, 0, dp(2), 0);
        toolbar.setBackgroundColor(DriverThemeTokens.surface(host));
        TextView back = text("‹", 27, "#0B3A78", true);
        back.setTextColor(TripChrome.ink(host));
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("Kembali");
        back.setOnClickListener(v -> host.finish());
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        String service = host.isFoodOrder() ? "TransFood" : DeliveryTripPresentation.service(host.order);
        TextView heading = text(service.isEmpty() ? host.cleanServiceLabel() : service,
                16, "#0B3A78", true);
        heading.setTextColor(TripChrome.ink(host));
        heading.setMaxLines(2);
        LinearLayout identity = new LinearLayout(host);
        identity.setOrientation(LinearLayout.VERTICAL);
        identity.setPadding(0, dp(4), dp(3), dp(4));
        identity.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        toolbar.addView(identity, new LinearLayout.LayoutParams(0, -2, 1));
        TextView online = text("• Online", 12, "#059669", true);
        online.setGravity(Gravity.CENTER);
        online.setTextSize(10);
        online.setPadding(dp(6), dp(1), dp(6), dp(1));
        online.setBackground(round(DriverThemeTokens.isDark(host) ? "#173C35" : "#DCFCE7", dp(18)));
        online.setTextColor(DriverThemeTokens.isDark(host) ? 0xffa7e7bd : 0xff185842);
        identity.addView(online, new LinearLayout.LayoutParams(-2, -2));
        fare = new DriverTripFareBadge(host);
        toolbar.addView(fare.badge, new LinearLayout.LayoutParams(-2, -2));
        fare.bind();
        TextView more = text("⋮", 21, "#0B3A78", true);
        more.setTextColor(TripChrome.ink(host));
        more.setGravity(Gravity.CENTER);
        more.setContentDescription("Opsi perjalanan");
        more.setOnClickListener(v -> {
            int style = DriverThemeTokens.isDark(host) ? android.R.style.Theme_Material_NoActionBar
                    : android.R.style.Theme_Material_Light_NoActionBar;
            android.widget.PopupMenu menu = new android.widget.PopupMenu(
                    new android.view.ContextThemeWrapper(host, style), more);
            menu.getMenu().add("Buka menu lengkap").setOnMenuItemClickListener(item -> {
                host.showPremiumDetails();
                return true;
            });
            menu.getMenu().add("Pusatkan lokasi").setOnMenuItemClickListener(item -> {
                if (mapFollowButton != null) mapFollowButton.performClick();
                return true;
            });
            if (host.isFoodOrder()) menu.getMenu().add("Chat merchant").setOnMenuItemClickListener(item -> {
                if (host.communicationController != null) host.communicationController.openMerchantChat();
                return true;
            });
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
        LinearLayout.LayoutParams queueParams = new LinearLayout.LayoutParams(dp(44), dp(44));
        queueParams.setMarginStart(dp(4));
        toolbar.addView(DriverOrderCardActions.queue(host, host.queueBadge), queueParams);
        toolbar.addView(more, new LinearLayout.LayoutParams(dp(44), dp(48)));
        overlay.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));

        itinerary = new LinearLayout(host) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                super.onMeasure(View.MeasureSpec.makeMeasureSpec(
                        Math.min(View.MeasureSpec.getSize(widthSpec), dp(560)), View.MeasureSpec.EXACTLY), heightSpec);
            }
        };
        itinerary.setOrientation(LinearLayout.VERTICAL);
        itinerary.setPadding(dp(7), 0, dp(4), dp(2));
        itinerary.setBackground(host.stroke("#FFFFFF", "#D9E2EE", dp(16), 1));
        itinerary.setElevation(0);
        pickupLine = itineraryLine(host.isFoodOrder() ? "Jemput • Resto" : DeliveryTripPresentation.shop(host.order)?"Jemput • Toko":"Jemput", "#C66200", host::pickupAddress,true);
        addDivider();
        deliveryLine = itineraryLine(host.isFoodOrder() ? "Antar • Pelanggan" : "Pengantaran", "#059669", host::deliveryAddress,false);
        addDivider();
        LinearLayout.LayoutParams itineraryParams = new LinearLayout.LayoutParams(-1, -2);
        itineraryParams.gravity = Gravity.CENTER_HORIZONTAL;
        itineraryParams.setMargins(dp(8), dp(4), dp(8), 0);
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
        detailsDrag = new TripDetailsDragPanel(host, premiumMap);
        FrameLayout dock = new TripDetailsDragPanel.Dock(host, detailsDrag, swipeDock) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = Math.min(View.MeasureSpec.getSize(widthSpec), dp(560));
                int maxHeight = View.MeasureSpec.getSize(heightSpec);
                int panelLimit = Math.round(maxHeight * (wide ? .88f : .42f));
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
        dock.setPadding(dp(6), dp(5), dp(6), dp(5));
        dock.setBackground(host.stroke("#FFFFFF", "#D9E2EE", dp(15), 1));
        dock.setElevation(dp(7));
        dock.setClickable(true);
        dock.addView(scroll, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        dock.addView(swipeDock, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        FrameLayout.LayoutParams bottom = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bottom.setMargins(dp(7), 0, dp(7), dp(6));
        dockPanel = dock;
        premiumMap.addView(dockPanel, bottom);
        premiumMap.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            boolean sideDock = r - l >= dp(680) && r - l > b - t;
            if (wide == sideDock && (!wide || r - l == or - ol)) return;
            wide = sideDock;
            bottom.width = wide ? dp(300) : -1;
            bottom.gravity = Gravity.BOTTOM | (wide ? Gravity.RIGHT : Gravity.CENTER_HORIZONTAL);
            dockPanel.setLayoutParams(bottom);
            FrameLayout.LayoutParams header = (FrameLayout.LayoutParams) headerPanel.getLayoutParams();
            header.width = wide ? r - l - dp(315) : -1;
            headerPanel.setLayoutParams(header);
        });

        headerPanel.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> host.updatePremiumMapInsets());
        dockPanel.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> host.updatePremiumMapInsets());
    }

    void bindMapControls(FrameLayout mapFrame, TextView follow) {
        mapFollowButton = follow;
        FrameLayout.LayoutParams followPosition = (FrameLayout.LayoutParams) follow.getLayoutParams();
        followPosition.width = dp(48);
        follow.setLayoutParams(followPosition);
        follow.setText("");
        follow.setCompoundDrawablesRelative(null,
                TripChrome.icon(host, R.drawable.ic_trip_correct_location, 18, TripChrome.ink(host)),
                null, null);
        follow.setBackground(TripChrome.control(host, DriverThemeTokens.surface(host),
                DriverThemeTokens.border(host), 11, 4));
        follow.setPadding(0, dp(15), 0, 0);

        ImageButton merchant = host.isFoodOrder() ? addMerchantShortcut(mapFrame, followPosition.bottomMargin) : null;
        final int followRight = followPosition.rightMargin;
        final int merchantRight = merchant == null ? 0 : ((FrameLayout.LayoutParams) merchant.getLayoutParams()).rightMargin;
        Runnable update = () -> {
            if (premiumMap.getHeight() == 0) return;
            int bottom = wide ? premiumMap.getHeight() : dockPanel.getTop();
            int reserved = wide ? dockPanel.getWidth() + dp(8) : 0;
            int room = bottom - headerPanel.getBottom();
            int slots = TripDockSizing.mapControlsThatFit(premiumMap.getWidth() - reserved, room, dp(48), dp(8));
            int margin = premiumMap.getHeight() - bottom + dp(8);
            reserveMapControlSpace(follow, followRight + reserved);
            follow.setVisibility(slots >= 1 ? View.VISIBLE : View.INVISIBLE);
            moveMapControlAboveDock(follow, margin);
            if (merchant != null) {
                reserveMapControlSpace(merchant, merchantRight + reserved);
                merchant.setVisibility(slots >= 2 ? View.VISIBLE : View.INVISIBLE);
                moveMapControlAboveDock(merchant, margin);
            }
        };
        View.OnLayoutChangeListener listener = (v,l,t,r,b,ol,ot,or,ob) -> update.run();
        dockPanel.addOnLayoutChangeListener(listener);
        headerPanel.addOnLayoutChangeListener(listener);
        mapFrame.addOnLayoutChangeListener(listener);
        mapFrame.post(update);
    }

    private void reserveMapControlSpace(View control, int rightMargin) {
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) control.getLayoutParams();
        if (params.rightMargin != rightMargin) {
            params.rightMargin = rightMargin;
            control.setLayoutParams(params);
        }
    }

    private ImageButton addMerchantShortcut(FrameLayout mapFrame, int bottomMargin) {
        ImageButton button = new ImageButton(host);
        button.setContentDescription("Chat merchant");
        button.setImageDrawable(TripChrome.icon(host, R.drawable.ic_food_merchant, 19, TripChrome.ink(host)));
        button.setBackground(TripChrome.control(host, DriverThemeTokens.surface(host),
                DriverThemeTokens.border(host), 11, 4));
        button.setBackgroundTintList(null);
        button.setElevation(dp(4));
        button.setOnClickListener(v -> {
            TripCommunicationController communication = host.communicationController;
            if (communication != null) communication.openMerchantChat();
        });
        FrameLayout.LayoutParams position = new FrameLayout.LayoutParams(dp(48), dp(48),
                Gravity.BOTTOM | Gravity.RIGHT);
        position.setMargins(0, 0, dp(62), bottomMargin);
        mapFrame.addView(button, position);
        return button;
    }

    private static void moveMapControlAboveDock(View control, int bottomMargin) {
        FrameLayout.LayoutParams position = (FrameLayout.LayoutParams) control.getLayoutParams();
        if (position.bottomMargin == bottomMargin) return;
        position.bottomMargin = bottomMargin;
        control.setLayoutParams(position);
    }

    private TextView itineraryLine(String label, String color, java.util.function.Supplier<String> address, boolean pickup) {
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView pin = text("●", 12, color, true);
        pin.setGravity(Gravity.CENTER);
        if (host.isFoodOrder() || DeliveryTripPresentation.special(host.order)) {
            android.widget.ImageView icon = new android.widget.ImageView(host);
            icon.setImageBitmap(FoodTripMarker.bitmap(host, color.equals("#C66200"),DeliveryTripPresentation.kind(host.order)));
            icon.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            row.addView(icon, new LinearLayout.LayoutParams(dp(24),dp(28)));
        } else row.addView(pin, new LinearLayout.LayoutParams(dp(24), dp(28)));
        LinearLayout copy = new LinearLayout(host);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(0, dp(2), 0, dp(2));
        TextView title = text(label + ":", 10, "#64748B", true);
        title.setIncludeFontPadding(false);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        copy.addView(title);
        TextView place = text("", 13, "#0B3A78", true);
        place.setTextColor(TripChrome.ink(host));
        place.setIncludeFontPadding(false);
        place.setSingleLine(true);
        place.setEllipsize(android.text.TextUtils.TruncateAt.END);
        copy.addView(place);
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        row.setOnClickListener(v -> host.openTripLocation(label, address.get(),pickup));
        host.addTripPointActions(row,pickup);
        row.setMinimumHeight(dp(48));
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
