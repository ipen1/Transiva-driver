package com.transiva.app;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Rect;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.view.View;

import org.json.JSONObject;

final class ChatReplyUi {
    private final Activity host;
    private final String self;
    private LinearLayout composer;
    private TextView draftText;
    private EditText input;
    private long selected;
    private JSONObject selectedMessage;
    private final java.util.function.Consumer<String> openPhoto;
    private final java.util.function.Function<String,String> voiceContent;

    ChatReplyUi(Activity host,String self,java.util.function.Consumer<String> openPhoto,
                java.util.function.Function<String,String> voiceContent) {
        this.host=host;this.self=self;this.openPhoto=openPhoto;this.voiceContent=voiceContent;
    }

    void attach(LinearLayout root, EditText field) {
        input=field;
        composer=new LinearLayout(host);composer.setGravity(Gravity.CENTER_VERTICAL);
        composer.setPadding(dp(11),0,dp(5),0);
        composer.setBackground(background(0xffddeaff));
        draftText=text("",0xff153c70);
        composer.addView(draftText,new LinearLayout.LayoutParams(0,-2,1));
        TextView cancel=text("×",0xff153c70);
        cancel.setGravity(Gravity.CENTER);cancel.setContentDescription("Batalkan balasan");
        cancel.setOnClickListener(v->clear(selected));
        composer.addView(cancel,new LinearLayout.LayoutParams(dp(44),dp(44)));
        root.addView(composer,new LinearLayout.LayoutParams(-1,-2));
        composer.setVisibility(View.GONE);
    }

    long selected() { return selected; }

    JSONObject encryptedQuote() {
        if (selectedMessage == null) return null;
        try {
            String excerpt = excerpt(selectedMessage);
            return new JSONObject().put("id", selected).put("sender_type", selectedMessage.optString("sender_type"))
                    .put("message", excerpt.substring(0, Math.min(180, excerpt.length())));
        } catch (org.json.JSONException unavailable) { return null; }
    }

    private static String excerpt(JSONObject row) {
        if (E2eeEntry.secureRow(row)) {
            if ("image".equals(row.optString("type"))) return "Foto";
            if ("voice".equals(row.optString("type"))) return "Pesan suara";
        }
        return preview(row.optString("message"));
    }
    void clear(long sent) {
        if(sent<=0 || sent!=selected)return;
        selected=0;
        selectedMessage=null;
        if(composer!=null)composer.setVisibility(View.GONE);
    }

    LinearLayout row(JSONObject message, java.util.function.BooleanSupplier canReply) {
        long id=message.optLong("id");
        return new ReplyRow(id, () -> {
            if(id<=0 || !canReply.getAsBoolean() || composer==null)return;
            selected=id;
            selectedMessage=message;
            draftText.setText("Balas "+author(message)+" · "+excerpt(message));
            composer.setVisibility(View.VISIBLE);
            input.requestFocus();
        });
    }

    void quote(LinearLayout row,JSONObject message,LinearLayout messages,ScrollView scroll,boolean mine) {
        JSONObject original=message.optJSONObject("reply_to");
        if(original==null)return;
        TextView quote=text(author(original)+"\n"+preview(original.optString("message")),mine?0xff102b53:0xff25466d);
        quote.setPadding(dp(8),dp(5),dp(8),dp(5));
        quote.setMaxWidth(Math.round(host.getResources().getDisplayMetrics().widthPixels*.62f));
        quote.setBackground(background(0xffe0ecff));
        quote.setOnClickListener(v->focus(original,messages,scroll));
        row.addView(quote, new LinearLayout.LayoutParams(-2,-2));
    }

    private void focus(JSONObject original,LinearLayout messages,ScrollView scroll) {
        long id=original.optLong("id");
        for(int i=0;i<messages.getChildCount();i++){
            View child=messages.getChildAt(i);
            if(child instanceof ReplyRow&&((ReplyRow)child).messageId==id){
                Rect target=new Rect();child.getDrawingRect(target);scroll.offsetDescendantRectToMyCoords(child,target);
                scroll.smoothScrollTo(0,Math.max(0,target.top-scroll.getHeight()/3));
                child.setAlpha(.48f);child.animate().alpha(1f).setDuration(420).start();
                return;
            }
        }
        String value=original.optString("message");
        if (!original.optBoolean("secure_quote") && (value.startsWith("[[IMAGE2]]")||value.startsWith("[[IMAGE]]"))){
            String[] links=value.substring(value.indexOf("]]")+2).split("\\|",2);
            String photo=links.length==2?links[1]:links[0];
            if(!photo.trim().isEmpty())openPhoto.accept(photo.trim());
            return;
        }
        android.app.AlertDialog.Builder dialogue=new android.app.AlertDialog.Builder(host)
                .setTitle("Pesan "+author(original)).setPositiveButton("Tutup",null);
        if (original.optBoolean("secure_quote")) dialogue.setMessage(value);
        else if(ChatVoiceNote.isVoice(value))dialogue.setView(ChatVoiceNote.createPlayerBubble(host,voiceContent.apply(value),false));
        else if(value.startsWith(TraviSivaStickers.PREFIX))dialogue.setView(TraviSivaStickers.bubble(host,value));
        else dialogue.setMessage(value);
        dialogue.show();
    }

    private String author(JSONObject row) {
        String type=row.optString("sender_type");
        return self.equalsIgnoreCase(type)?"Anda":"driver".equalsIgnoreCase(type)?"driver":"pelanggan";
    }
    private static String preview(String value){
        if(value.startsWith("[[IMAGE"))return "Foto";
        if(ChatVoiceNote.isVoice(value))return "Pesan suara";
        if(value.startsWith("[[STICKER"))return "Stiker";
        return value.replace('\n',' ');
    }
    private TextView text(String value,int color){
        TextView view=new TextView(host);view.setText(value);view.setTextColor(color);view.setTextSize(12);
        view.setMaxLines(2);view.setEllipsize(TextUtils.TruncateAt.END);view.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        return view;
    }
    private GradientDrawable background(int color){
        GradientDrawable drawable=new GradientDrawable();drawable.setColor(color);drawable.setCornerRadius(dp(10));return drawable;
    }
    private int dp(int value){return Math.round(value*host.getResources().getDisplayMetrics().density);}

    private final class ReplyRow extends LinearLayout {
        private final long messageId;
        private final Runnable reply;
        private float x, y;
        private boolean dragging, vertical;
        ReplyRow(long id, Runnable reply) {
            super(host);
            this.messageId = id;
            this.reply = reply;
            setClickable(id > 0);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            float delta = event.getRawX() - x;
            float dy = Math.abs(event.getRawY() - y);
            View content = getChildAt(0);
            if (content == null || messageId <= 0) return super.dispatchTouchEvent(event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    content.animate().cancel();
                    content.setTranslationX(0);
                    x = event.getRawX();
                    y = event.getRawY();
                    dragging = vertical = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    int slop = android.view.ViewConfiguration.get(host).getScaledTouchSlop();
                    if (!dragging && dy > slop && dy > Math.abs(delta)) vertical = true;
                    if (!vertical && !dragging && delta > slop && delta > dy * 1.4f) {
                        dragging = true;
                        getParent().requestDisallowInterceptTouchEvent(true);
                        MotionEvent cancel = MotionEvent.obtain(event);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel);
                        cancel.recycle();
                    }
                    if (dragging) {
                        content.setTranslationX(Math.min(dp(76), Math.max(0, delta - slop)));
                        return true;
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_UP:
                    if (dragging) {
                        dragging = false;
                        getParent().requestDisallowInterceptTouchEvent(false);
                        content.animate().translationX(0).setDuration(170)
                                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
                        if (event.getActionMasked() == MotionEvent.ACTION_UP
                                && delta >= dp(50) && dy < delta * .7f) reply.run();
                        return true;
                    }
                    break;
                default:
                    break;
            }
            return super.dispatchTouchEvent(event);
        }
    }
}
