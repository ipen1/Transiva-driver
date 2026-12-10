package com.transiva.app;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Keeps the item and topping separate in the route preview and full detail. */
final class TransSimpelOrderCard extends LinearLayout {
    private final TransSimpelRouteWidgets widgets;
    private final int ink, chipFill;
    private String lastTitle, lastDetail;

    TransSimpelOrderCard(Activity activity, TransSimpelRouteWidgets widgets) {
        super(activity);
        this.widgets=widgets;
        boolean dark=DriverThemeTokens.isDark(activity);
        ink=dark?0xffffe9b5:0xff54370c;
        chipFill=dark?0xff645029:0xffffdfa4;
        setOrientation(VERTICAL);
        setPadding(widgets.dp(10),widgets.dp(8),widgets.dp(10),widgets.dp(8));
        setBackground(widgets.surface(dark?0xff38301c:0xfffff4d4,dark?0xff8c7441:0xffe1b85d));
    }

    void bind(String title,String detail,boolean food,boolean preview) {
        if (title.equals(lastTitle) && detail.equals(lastDetail)) return;
        lastTitle=title;
        lastDetail=detail;
        removeAllViews();
        addView(label(title,14,true));
        String[] lines=detail.split("\\r?\\n");
        int visible=preview?Math.min(lines.length,food?3:2):lines.length;
        for (int i=0;i<visible;i++) addLine(lines[i],food,preview);
        if (visible<lines.length) addView(label("Lihat rincian",11,true));
    }

    private void addLine(String line,boolean food,boolean preview) {
        String[] parts=food?line.split(" · ",2):new String[]{line};
        if (parts.length==1 || parts[1].trim().isEmpty()) {
            addView(copyLine(parts[0],12,false,preview));
            return;
        }
        LinearLayout row=new LinearLayout(getContext());
        boolean stack=getResources().getConfiguration().screenWidthDp<340
                || getResources().getConfiguration().fontScale>1.2f;
        row.setOrientation(stack?VERTICAL:HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);
        row.setPadding(0,widgets.dp(2),0,0);
        row.addView(copyLine(parts[0],12,false,preview),stack
                ?new LayoutParams(-1,-2):new LayoutParams(0,-2,1));
        TextView topping=copyLine(parts[1],11,true,preview);
        topping.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        topping.setPadding(widgets.dp(8),widgets.dp(3),widgets.dp(8),widgets.dp(3));
        topping.setBackground(widgets.surface(chipFill,0));
        if (stack) {
            row.addView(topping, new LayoutParams(-2, -2));
        } else {
            android.widget.FrameLayout space = new android.widget.FrameLayout(getContext());
            space.setPaddingRelative(widgets.dp(6), 0, 0, 0);
            space.addView(topping, new android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.START));
            row.addView(space, new LayoutParams(0, -2, 1));
        }
        addView(row,new LayoutParams(-1,-2));
    }

    private TextView copyLine(String copy,int size,boolean bold,boolean preview) {
        TextView text=label(copy,size,bold);
        if (preview) {
            text.setMaxLines(2);
            text.setEllipsize(android.text.TextUtils.TruncateAt.END);
        }
        return text;
    }

    private TextView label(String copy,int size,boolean bold) {
        TextView text=new TextView(getContext());
        text.setText(copy);
        text.setTextSize(size);
        text.setTextColor(ink);
        if (bold) text.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        return text;
    }
}
