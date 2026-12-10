package com.transiva.app;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.View;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;


import java.util.Locale;

final class TransSimpelRouteWidgets {
    private final Activity activity;
    private final boolean dark;

    void loadingRoute(View panel,TextView title,View details,Button disclosure) {
        panel.setVisibility(View.VISIBLE);
        title.setText("Memuat rute perjalanan…");
        details.setVisibility(View.GONE);
        disclosure.setEnabled(false);
    }

    TransSimpelRouteWidgets(Activity activity) {
        this.activity = activity;
        this.dark = DriverThemeTokens.isDark(activity);
    }

    Button button(String title,Runnable click) {
        Button b = new Button(activity);
        b.setAllCaps(false);
        b.setText(title);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(5),0,dp(5),0);
        b.setTextSize(13);
        b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        style(b,"#EAF1FF","#17457C");
        b.setOnClickListener(v -> click.run());
        return b;
    }

    int dp(int value) {
        return Math.round(activity.getResources().getDisplayMetrics().density * value);
    }

    GradientDrawable surface(int fill,int stroke) {
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(fill);
        bg.setCornerRadius(dp(12));
        if (stroke!=0) bg.setStroke(dp(1),stroke);
        return bg;
    }

    void style(Button button,String fill,String text) {
        boolean primary="#FFFFFF".equals(text);
        boolean tiva="#502B93".equals(text);
        int background=primary?0xFF0A57B6:dark?(tiva?0xFF302947:0xFF203A56):Color.parseColor(fill);
        int foreground=primary?Color.WHITE:dark?(tiva?0xFFE3D4FF:0xFFE2F0FF):Color.parseColor(text);
        button.setMinHeight(dp(46));
        button.setTextColor(new ColorStateList(new int[][]{
                new int[]{-android.R.attr.state_enabled},new int[]{}},
                new int[]{primary?0xFFD6E5FB:DriverThemeTokens.textSecondary(activity),foreground}));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x332379DB),
                surface(background,background),null));
    }

    void styleDetailToggle(Button button,boolean expanded) {
        String label=expanded?"Tutup detail":"Buka detail";
        button.setText(label+(expanded?"  ⌃":"  ⌄"));
        button.setMinWidth(dp(96));
        int fill=expanded?(dark?0xFF3D2957:0xFFF2EAFE):(dark?0xFF233D61:0xFFE6F0FF);
        int ink=expanded?(dark?0xFFF0D9FF:0xFF633595):(dark?0xFFD6E9FF:0xFF1454AB);
        button.setBackground(compactSurface(fill,0,2,8));
        compact(button,12,10);
        button.setTextColor(ink);
        button.setContentDescription(label+" perjalanan");
    }

    void styleProgress(Button button) {
        button.setMaxLines(2);
        button.setEllipsize(null);
        int[] disabled = {-android.R.attr.state_enabled};
        int[] enabled = {};
        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        states.addState(disabled, compactSurface(dark ? 0xFF263D59 : 0xFFE2EFFF, 0, 3, 5));
        states.addState(enabled, compactSurface(dark ? 0xFF1C5BA8 : 0xFF086BE5, 0, 3, 5));
        button.setBackground(states);
        compact(button,12,14);
        button.setTextColor(new ColorStateList(new int[][]{disabled, enabled},
                new int[]{dark ? 0xFFD1E7FF : 0xFF28588D, Color.WHITE}));
    }

    void styleFit(Button button) {
        button.setBackground(compactSurface(DriverThemeTokens.surface(activity),
                DriverThemeTokens.border(activity),2,8));
        compact(button,11,12);
        button.setTextColor(DriverThemeTokens.textPrimary(activity));
    }

    private void compact(Button button,int textSize,int horizontalPadding) {
        button.setBackgroundTintList(null);
        button.setStateListAnimator(null);
        button.setElevation(0);
        button.setIncludeFontPadding(false);
        button.setMinimumHeight(dp(48));
        button.setMinHeight(dp(48));
        button.setTextSize(textSize);
        button.setPadding(dp(horizontalPadding),dp(4),dp(horizontalPadding),dp(4));
    }

    private ColorStateList actionInk(int enabled) {
        return new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},
                new int[]{enabled==Color.WHITE?0xFFBED0E5:DriverThemeTokens.textMuted(activity),enabled});
    }

    private android.graphics.drawable.Drawable compactSurface(int fill,int border,int side,int vertical) {
        return new android.graphics.drawable.InsetDrawable(ripple(fill,border),
                dp(side),dp(vertical),dp(side),dp(vertical));
    }

    void adaptFooter(LinearLayout footer,TextView summary,Button action) {
        footer.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if (r-l<=0) return;
            boolean stack=r-l<dp(328) || activity.getResources().getConfiguration().fontScale>1.20f;
            int orientation=stack?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL;
            int maxWidth=stack?Math.max(1,r-l-footer.getPaddingLeft()-footer.getPaddingRight()):dp(175);
            if (action.getMaxWidth()!=maxWidth) action.setMaxWidth(maxWidth);
            if (footer.getOrientation()==orientation) return;
            footer.setOrientation(orientation);
            summary.setLayoutParams(stack?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1));
            LinearLayout.LayoutParams actionSize=new LinearLayout.LayoutParams(-2,-2);
            actionSize.gravity=Gravity.END;
            action.setLayoutParams(actionSize);
        });
    }

    void stopRow(LinearLayout parent,String title,String address,Runnable navigation) {
        TextView line=addressLine(title,"stop",parent,null,()->false,()->{},()->{},()->address);
        showAddress(line,"stop",address);
        if (navigation==null) return;
        Button action=button("Navigasi",navigation);
        addPointIcon(action,R.drawable.ic_food_navigation,true);
        styleNavigation(action,true);
        action.setContentDescription("Navigasi ke "+title);
        ((LinearLayout)line.getParent()).addView(action,new LinearLayout.LayoutParams(-2,-2));
    }

    TextView addressLine(String title, String key, LinearLayout view,
                         java.util.Map<String, LinearLayout> pointActions,
                         java.util.function.BooleanSupplier canEdit, Runnable edit,
                         Runnable navigate, java.util.function.Supplier<String> address) {
        TextView line=new TextView(activity);
        line.setTextColor(DriverThemeTokens.textSecondary(activity));
        line.setTextSize(12);
        line.setMaxLines(2);
        line.setEllipsize(TextUtils.TruncateAt.END);
        line.setGravity(android.view.Gravity.CENTER_VERTICAL);
        line.setMinHeight(dp(46));
        line.setPadding(dp(3),dp(3),dp(4),dp(3));
        line.setOnClickListener(v->{
            android.app.AlertDialog.Builder dialog=PremiumDialogs.builder(activity)
                    .setTitle(title).setMessage(address.get()).setPositiveButton("Tutup",null);
            if (canEdit.getAsBoolean()) dialog.setNeutralButton("Perbaiki",(ignored,which)->edit.run());
            dialog.show();
        });
        line.setTag(title);
        LinearLayout card=new LinearLayout(activity);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(0,0,dp(2),0);
        view.addView(card,new LinearLayout.LayoutParams(-1,-2));
        card.addView(routeMarker(key),new LinearLayout.LayoutParams(dp(22),-1));
        card.addView(line,new LinearLayout.LayoutParams(0,-2,1));
        if (!"stop".equals(key)) {
            LinearLayout actions=new LinearLayout(activity);
            actions.setGravity(Gravity.CENTER_VERTICAL);
            flatDividers(actions,10);
            ImageButton correct=new ImageButton(activity);
            correct.setImageDrawable(TripChrome.icon(activity,R.drawable.ic_simpel_edit,16,
                    DriverThemeTokens.textPrimary(activity)));
            correct.setScaleType(android.widget.ImageView.ScaleType.CENTER);
            correct.setBackground(compactSurface(Color.TRANSPARENT,0,6,7));
            correct.setPadding(0,0,0,0);
            correct.setOnClickListener(v->edit.run());
            Button navigation=button("Navigasi",navigate);
            addPointIcon(navigation,R.drawable.ic_food_navigation,true);
            styleNavigation(navigation,true);
            correct.setContentDescription("Perbaiki lokasi "+title.toLowerCase(Locale.ROOT));
            navigation.setContentDescription("Navigasi ke "+title.toLowerCase(Locale.ROOT));
            actions.addView(correct,new LinearLayout.LayoutParams(dp(48),dp(48)));
            LinearLayout.LayoutParams navSize=new LinearLayout.LayoutParams(-2,-2);
            navSize.setMarginStart(dp(6));
            actions.addView(navigation,navSize);
            actions.setVisibility(View.GONE);
            card.addView(actions,new LinearLayout.LayoutParams(-2,-2));
            pointActions.put(key,actions);
        }
        if ("pickup".equals(key)) {
            View separator=new View(activity);
            separator.setBackgroundColor(DriverThemeTokens.divider(activity));
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,dp(1));
            size.setMarginStart(dp(25));
            view.addView(separator,size);
        }
        return line;
    }

    View routeMarker(String key) {
        return new View(activity) {
            private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.PathEffect dashes=new android.graphics.DashPathEffect(new float[]{dp(2),dp(2)},0);

            @Override protected void onDraw(android.graphics.Canvas canvas) {
                super.onDraw(canvas);
                float x=getWidth()/2f, y=getHeight()/2f;
                boolean pickup="pickup".equals(key), delivery="delivery".equals(key);
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1));
                paint.setColor(DriverThemeTokens.textMuted(activity));
                paint.setPathEffect(dashes);
                canvas.drawLine(x,pickup?y:0,x,delivery?y:getHeight(),paint);
                paint.setPathEffect(null);
                paint.setColor(pointAccent(key));
                paint.setStyle(android.graphics.Paint.Style.FILL);
                canvas.drawCircle(x,y,dp(delivery ? 4 : 5),paint);
                if (delivery) {
                    android.graphics.Path pin=new android.graphics.Path();
                    pin.moveTo(x-dp(3),y+dp(2));
                    pin.lineTo(x,y+dp(6));
                    pin.lineTo(x+dp(3),y+dp(2));
                    pin.close();
                    canvas.drawPath(pin,paint);
                    paint.setColor(DriverThemeTokens.surface(activity));
                    canvas.drawCircle(x,y,dp(2),paint);
                }
            }
        };
    }

    int pointAccent(String key) {
        if ("pickup".equals(key)) return dark ? 0xff83e5bc : 0xff086548;
        if ("delivery".equals(key)) return dark ? 0xffffabb8 : 0xffa52232;
        return dark ? 0xffffd087 : 0xff824a00;
    }

    void flatDividers(LinearLayout row,int inset) {
        GradientDrawable line=new GradientDrawable();
        line.setColor(DriverThemeTokens.divider(activity));
        line.setSize(dp(1),dp(1));
        row.setDividerDrawable(line);
        row.setDividerPadding(dp(inset));
        row.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
    }

    private void addPointIcon(Button button,int resource,boolean besideText) {
        android.graphics.drawable.Drawable icon=activity.getDrawable(resource).mutate();
        icon.setBounds(0,0,dp(16),dp(16));
        if (besideText) button.setCompoundDrawablesRelative(icon,null,null,null);
        else button.setCompoundDrawables(null,icon,null,null);
        button.setCompoundDrawablePadding(dp(besideText ? 4 : 1));
    }

    void styleToolbar(Button button) {
        int ink=DriverThemeTokens.textPrimary(activity);
        button.setTypeface(null,Typeface.NORMAL);
        button.setTextColor(actionInk(ink));
        button.setCompoundDrawableTintList(actionInk(ink));
        button.setBackground(compactSurface(Color.TRANSPARENT,0,2,6));
        compact(button,11,6);
        button.setMinHeight(dp(44));
        button.setMinimumHeight(dp(44));
    }

    void styleSecondary(Button button,boolean destructive) {
        int ink=destructive?(dark?0xFFFFB1B0:0xFFA8343C):(dark?0xFFCEE5FF:0xFF1454AB);
        int fill=destructive?Color.TRANSPARENT:(dark?0xFF203A56:0xFFEAF3FF);
        button.setBackground(compactSurface(fill,0,1,6));
        compact(button,12,12);
        button.setTextColor(actionInk(ink));
        button.setMaxLines(2);
    }

    void styleNavigation(Button button,boolean primary) {
        int ink=primary?(dark?0xFFD9EDFF:0xFF104F9E):DriverThemeTokens.textPrimary(activity);
        button.setTextColor(actionInk(ink));
        button.setCompoundDrawableTintList(actionInk(ink));
        button.setBackground(compactSurface(primary?(dark?0xFF233D61:0xFFE7F1FE):Color.TRANSPARENT,
                primary?0:DriverThemeTokens.border(activity),2,8));
        compact(button,11,10);
    }

    RippleDrawable ripple(int fill,int stroke) {
        return new RippleDrawable(ColorStateList.valueOf(0x335697e8),surface(fill,stroke),surface(Color.WHITE,0));
    }

    void showAddress(TextView line,String key,String place) {
        String title=(String)line.getTag();
        String[] parts=place.replace('\n',' ').split(",",3);
        String preview=parts.length==3 && !parts[1].trim().isEmpty()
                ? parts[0].trim()+" · "+parts[1].trim() : place.replace('\n',' ');
        android.text.SpannableString display=new android.text.SpannableString(title+"\n"+preview);
        display.setSpan(new android.text.style.StyleSpan(Typeface.BOLD),0,title.length(),0);
        display.setSpan(new android.text.style.ForegroundColorSpan(pointAccent(key)),0,title.length(),0);
        line.setText(display);
        line.setContentDescription(title+". "+place+". Ketuk untuk melihat alamat lengkap.");
    }

    void installExpandGesture(View handle, java.util.function.Consumer<Boolean> expand, java.util.function.BooleanSupplier expanded) {
        handle.setOnClickListener(v -> expand.accept(!expanded.getAsBoolean()));
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float startX, startY;
            private boolean handled;
            @Override public boolean onTouch(View v, android.view.MotionEvent event) {
                switch (event.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        startX = event.getRawX();
                        startY = event.getRawY();
                        handled = false;
                        return true;
                    case android.view.MotionEvent.ACTION_MOVE:
                        float delta = event.getRawY() - startY;
                        if (!handled && Math.abs(delta) >= dp(28)
                                && Math.abs(delta) > Math.abs(event.getRawX() - startX)) {
                            handled = true;
                            expand.accept(delta > 0);
                        }
                        return true;
                    case android.view.MotionEvent.ACTION_UP:
                        if (!handled && Math.abs(event.getRawX() - startX) < dp(20)
                                && Math.abs(event.getRawY() - startY) < dp(20)) v.performClick();
                        return true;
                    case android.view.MotionEvent.ACTION_CANCEL:
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

}
