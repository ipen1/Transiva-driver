package com.transiva.app;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.view.View;
import java.text.NumberFormat;
import java.util.Locale;

/** Compact VA-compatible amount shortcuts; original amount validation remains authoritative. */
final class DepositAmountPresets {
    static void add(DepositTopUpScreen host,LinearLayout form,EditText amount) {
        LinearLayout row=new LinearLayout(host);row.setOrientation(LinearLayout.HORIZONTAL);
        int[] values={50000,100000,200000};
        for(int value:values){
            Button item=new Button(host);item.setAllCaps(false);item.setTextSize(12);item.setMinWidth(0);item.setMinimumWidth(0);
            item.setText(NumberFormat.getIntegerInstance(new Locale("id","ID")).format(value));
            item.setTextColor(host.darkMode()?0xffbcd8ff:0xff184779);
            item.setBackground(host.shape(host.darkMode()?0xff233b5a:0xffeaf2ff));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,host.dp(40),1);lp.setMargins(host.dp(3),host.dp(8),host.dp(3),host.dp(2));row.addView(item,lp);
            item.setOnClickListener(v->{if(amount.isEnabled())amount.setText(Integer.toString(value));});
        }
        form.addView(row,new LinearLayout.LayoutParams(-1,-2));
    }
}
