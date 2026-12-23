package com.transiva.app;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.SparseArray;
import android.view.animation.DecelerateInterpolator;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
public class DriverChatRoomActivity extends DriverChatRoomActivityLayer2 {
    static Intent simpelIntent(android.content.Context context,JSONObject order,String source) {
        if (!TransSimpelChatDestination.matches(order)) return null;
        String orderId=TransSimpelChatDestination.orderId(order);
        if (orderId.isEmpty()) return null;
        return new Intent(context,DriverChatRoomActivity.class)
                .putExtra("order_id",orderId)
                .putExtra("order_db_id",order.optString("id"))
                .putExtra("room_id",TransSimpelChatDestination.roomId(order))
                .putExtra("order_source",source)
                .putExtra("order_type","Trans Simpel")
                .putExtra("order_status",order.optString("status"))
                .putExtra("participant_name",order.optString("customer_name"))
                .putExtra("participant_photo",order.optString("customer_photo"));
    }

    @Override protected boolean isSimpelRoom() {
        return super.isSimpelRoom() || "Trans Simpel".equalsIgnoreCase(orderType);
    }

    private TransSimpelRoutePanel simpelPanel;
    private LinearLayout chatRoot,chatHeader;
    private View routeAnchor;
    private boolean chatResumed, completionEligible, completionPending;
    private android.app.AlertDialog completionDialog;
    private final android.content.BroadcastReceiver orderChanges=new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context context, Intent event) {
            String type=event.getStringExtra("type");
            if (!"trip_assigned".equals(type) && !"customer_order_action".equals(type)) return;
            String contact=event.getStringExtra("contact_id");
            String changedOrder=event.getStringExtra("order_id");
            if ((contact!=null && !contact.isEmpty() && contact.equalsIgnoreCase(routeContact))
                    || (!routeOrder.isEmpty() && routeOrder.equalsIgnoreCase(changedOrder))
                    || (simpelPanel!=null && simpelPanel.matchesOrder(changedOrder))
                    || FreshChatPush.sameRoom(roomId,event.getStringExtra("room_id"))) {
                if (simpelPanel!=null) simpelPanel.recheck();
                if (!readOnly) loadMessages(false);
            }
        }
    };
    private String routeOrder="", routeSource="";
    private String routeContact="";

    @Override protected void onResume() {
        super.onResume();
        chatResumed=true;
        ContextCompat.registerReceiver(this,orderChanges,
                new android.content.IntentFilter(TransivaFirebaseService.ACTION_DRIVER_DATA_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED);
        if (completionPending) { showSimpelCompletion(); return; }
        if (simpelPanel!=null) simpelPanel.resume();
    }
    @Override protected void onPause() {
        chatResumed=false;
        unregisterReceiver(orderChanges);
        if (simpelPanel!=null) simpelPanel.pause();
        super.onPause();
    }
    @Override protected void onDestroy() {
        if (simpelPanel!=null) simpelPanel.close();
        if (completionDialog!=null) completionDialog.dismiss();
        super.onDestroy();
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("simpel_completion_pending",completionPending || completionDialog!=null);
        if (simpelPanel!=null) simpelPanel.save(out);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        DriverSystemBars.setStatusBarColor(this, Color.parseColor("#072758"));
        DriverSystemBars.setNavigationBarColor(this, Color.parseColor("#071426"));

        session = new SessionManager(this);
        chatScope=new DriverUiScope(this);
        if(!chatScope.alive()){finish();return;}
        readIntent();
        completionPending=savedInstanceState!=null && savedInstanceState.getBoolean("simpel_completion_pending");
        completionEligible=!readOnly && !completionPending;
        String simpelId=TransSimpelRoutePanel.contactId(orderId,roomId);
        if (!readOnly && isSimpelRoom()) {
            routeContact=simpelId;
            routeOrder=orderId;
            routeSource=orderSource;
            simpelPanel=new TransSimpelRoutePanel(this,simpelId,orderId,orderSource);
            simpelPanel.restore(savedInstanceState);
        }
        DriverMessageUnreadRepository.markRead(this, orderId, roomId);
        setContentView(buildScreen());
        DriverResponsiveUi.apply(this);
        DriverAppSettings.apply(this);
        DriverChatNotificationPoller.requestPermission(this);
        DriverChatNotificationPoller.start(this);
        DriverChatNotificationPoller.setOpenRoom(roomId);

        if (roomId.isEmpty()) {
            showMessage(
                    "Chat tidak tersedia",
                    "Room percakapan tidak ditemukan.");
            return;
        }

        applyReadOnlyState();
        loadMessages(true);

        if (!readOnly) {
            main.postDelayed(refreshRunnable, WaveLoadGuard.jitter(DriverPollingCoordinator.interval(DriverChatRoomActivity.this, REFRESH_MS)));
        }
    }

    @Override protected void handleResponse(JSONObject response, boolean reset) {
        String previousStatus=orderStatus;
        super.handleResponse(response, reset);
        if (response.optBoolean("success") && isSimpelRoom()) onSimpelStatus(orderStatus);
        if (completionPending) return;
        if (readOnly || !isSimpelRoom()) {
            if (simpelPanel!=null) {
                simpelPanel.close();
                chatRoot.removeView(simpelPanel.view());
                simpelPanel=null;
            }
            return;
        }
        if (!response.optBoolean("success")) return;
        if (isSimpelRoom()) statusText.setText("Trans Simpel · Driver");
        String linked=first(response.optString("simpel_order_id"),orderId);
        String source=first(response.optString("simpel_source"),orderSource);
        String contact=TransSimpelRoutePanel.contactId(linked,roomId);
        boolean changed=!contact.equals(routeContact)
                || (contact.isEmpty() && (!linked.equals(routeOrder) || !source.equals(routeSource)));
        if (changed && simpelPanel!=null) {
            simpelPanel.close();
            chatRoot.removeView(simpelPanel.view());
            simpelPanel=null;
        }
        if (simpelPanel==null) {
            routeContact=contact;
            routeOrder=linked;
            routeSource=source;
            simpelPanel=new TransSimpelRoutePanel(this,contact,linked,source);
            attachRoutePanel();
            if (chatResumed) simpelPanel.resume();
        } else if (chatResumed && !previousStatus.equals(orderStatus)) simpelPanel.recheck();
    }

    void onSimpelStatus(String status) {
        if (!completionEligible || !"finished".equals(DriverOrderStateMachine.normalize(status))) return;
        completionEligible=false;
        completionPending=true;
        if (chatResumed) showSimpelCompletion();
    }

    private void showSimpelCompletion() {
        if (isFinishing() || isDestroyed() || completionDialog!=null) return;
        if (simpelPanel!=null) simpelPanel.pause();
        completionDialog=PremiumDialogs.builder(this).setTitle("Pesanan selesai")
                .setMessage("Terima kasih sudah menyelesaikan pesanan Trans Simpel bersama Transiva.")
                .setCancelable(false).setPositiveButton("Ke beranda",(dialog,which)->{
                    startActivity(new Intent(this,DriverDashboardActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                    finish();
                }).show();
        completionPending=false;
    }

    private void attachRoutePanel() {
        if (simpelPanel==null || routeAnchor==null) return;
        if (chatHeader!=null && isSimpelRoom()) chatChrome.styleSimpelBar(chatHeader);
        chatRoot.setPadding(dp(8),dp(5),dp(8),dp(6));
        if (statusText!=null) statusText.setMaxLines(1);
        if (inputCard!=null && isSimpelRoom()) chatChrome.styleSimpelComposer(inputCard);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.topMargin=dp(5);
        chatRoot.addView(simpelPanel.view(),chatRoot.indexOfChild(routeAnchor)+1,params);
        simpelPanel.fitOnResize(chatRoot);
        DriverAppSettings.applyToView(this,simpelPanel.view());
    }

    protected void readIntent() {
        orderId = first(
                getIntent().getStringExtra("order_id"),
                "");
        orderDbId = first(
                getIntent().getStringExtra("order_db_id"),
                getIntent().getStringExtra("id"),
                "");
        roomId = normalizeRoom(first(
                getIntent().getStringExtra("room_id"),
                orderId.isEmpty() ? "" : "ROOM-" + orderId));
        participantName = first(
                getIntent().getStringExtra("participant_name"),
                getIntent().getStringExtra("customer_name"),
                "Customer");
        orderType = first(
                getIntent().getStringExtra("order_type"),
                "");
        orderStatus = first(
                getIntent().getStringExtra("order_status"),
                "");

        orderSource = first(
                getIntent().getStringExtra("order_source"),
                getIntent().getStringExtra("source"),
                "orders"
        );
        if (TransSimpelRoutePanel.contactId(orderId,"").equals(orderId) && !orderId.isEmpty()) {
            orderSource="pickup_orders";
        }
        readOnly = getIntent().getBooleanExtra("read_only", false)
                || DriverMessageStatus.isEnded(orderStatus);
    }

    protected void callCustomer() {openRoomCall(false);}
    private void openRoomCall(boolean video) {
        if (readOnly) return;
        if (orderId == null || orderId.trim().isEmpty()) {
            Toast.makeText(this, "Order tidak valid", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent call = new Intent(this, WebRtcCallActivity.class);
        call.putExtra("order_id", orderId);
        call.putExtra("source", orderSource);
        call.putExtra("peer_name", participantName);
        call.putExtra("peer_photo",participantPhoto);
        call.putExtra("incoming", false);
        call.putExtra("call_type",video?"video":"audio");
        startActivity(call);
    }

    protected View buildScreen() {
        FrameLayout page = new FrameLayout(this);
        chatStyle.backdrop(page);
        chatChrome = new ChatRoomChrome(this, DriverAppSettings.isDarkMode(this));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(12), dp(12), dp(10));
        page.addView(root, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout header = new LinearLayout(this);
        chatHeader=header;
        chatChrome.styleBar(header);
        chatChrome.addHeaderAction(header, "back", "Kembali").setOnClickListener(v -> finish());

        participantPhoto = CallPeerIdentity.first(participantPhoto, getIntent().getStringExtra("participant_photo"),
                getIntent().getStringExtra("customer_photo"), getIntent().getStringExtra("profile_photo"));
        chatStyle.addAvatar(header,participantName,participantPhoto);
        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setPaddingRelative(dp(8), 0, dp(2), 0);
        participantText = text(participantName, 16, "#0F172A", true);
        participantText.setTextColor(0xFFFFFFFF);
        participantText.setSingleLine(true);
        participantText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleBox.addView(participantText);

        String subtitle=readOnly?"Riwayat percakapan":isSimpelRoom()?"Trans Simpel · Driver":"Menghubungkan chat…";
        statusText = text(subtitle, 11, "#64748B", false);
        statusText.setTextColor(0xFFDCEEFF);
        statusText.setMaxLines(2);
        statusText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleBox.addView(statusText);
        header.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1f));

        if (!readOnly) {
            chatChrome.addCallActions(header, this::callCustomer, () -> openRoomCall(true));
        }

        root.addView(header);
        root.addView(new ActiveCallBanner(this),new LinearLayout.LayoutParams(-1,-2));
        chatRoot=root;
        routeAnchor=new View(this);
        root.addView(routeAnchor,new LinearLayout.LayoutParams(0,0));
        attachRoutePanel();

        messagesScroll = new ScrollView(this);
        messagesScroll.setFillViewport(true);
        LinearLayout.LayoutParams scrollLp =
                new LinearLayout.LayoutParams(-1, 0, 1);
        scrollLp.setMargins(0, dp(6), 0, dp(6));
        root.addView(messagesScroll, scrollLp);

        messagesBox = new LinearLayout(this);
        messagesBox.setOrientation(LinearLayout.VERTICAL);
        chatStyle.overflow(chatChrome.addHeaderAction(header, "more", "Opsi percakapan"),null,query->DriverMessageApi.get(session,chatEndpoint()+query,chatScope.owner),messagesBox);
        messagesBox.setPadding(dp(2), dp(8), dp(2), dp(8));
        messagesScroll.addView(
                messagesBox,
                new ScrollView.LayoutParams(-1, -2));

        inputCard = new LinearLayout(this);
        chatChrome.styleComposer(inputCard);
        chatChrome.addAttachment(inputCard).setOnClickListener(v -> showAttachmentMenu());

        input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMaxLines(3);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setHint("Ketik pesan…");
        chatChrome.addDraft(inputCard, input);
        chatChrome.addDraftActions(inputCard);
        if (isSimpelRoom()) chatChrome.styleSimpelComposer(inputCard);
        voiceButton = chatChrome.voiceButton();
        setupVoiceRecorder();
        chatChrome.setComposerAvailable(!readOnly);

        chatChrome.sendButton().setOnClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
            sendMessage();
        });
        input.setOnEditorActionListener((v, actionId, event) -> {
            boolean enter = event != null
                    && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN;

            if (actionId == EditorInfo.IME_ACTION_SEND || enter) {
                sendMessage();
                return true;
            }
            return false;
        });

        replies.attach(root,input);
        root.addView(inputCard, new LinearLayout.LayoutParams(-1, -2));
        secureChat = E2eeEntry.attach(this, root, messagesScroll, messagesBox, input, "order",
                message -> addBubble(message, false));

        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        FrameLayout.LayoutParams p =
                new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER);
        page.addView(progress, p);
        return page;
    }

    protected void showAttachmentMenu() {
        if (readOnly || uploading || sending || chatChrome.isRecording()) return;

        PremiumDialogs.builder(this)
                .setTitle("Lampiran")
                .setItems(
                        new String[]{"Ambil foto", "Pilih dari galeri", "Stiker", "Toko Stiker"},
                        (dialog, which) -> {
                            if (which == 0) openCamera();
                            else if (which == 1) openGallery();
                            else openStickerPicker(which == 3);
                        })
                .show();
    }

    private void openStickerPicker(boolean store) {
        if (readOnly || sending || uploading || chatChrome.isRecording()) return;
        android.view.inputmethod.InputMethodManager keyboard =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(input.getWindowToken(), 0);
        stickerDialog = StickerPackDialog.show(this, store, this::sendSticker);
    }

    protected void openCamera() {
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                    this,
                    new String[]{Manifest.permission.CAMERA},
                    REQUEST_CAMERA_PERMISSION);
            return;
        }

        launchCamera();
    }

    protected void launchCamera() {
        try {
            Intent intent = new Intent(this, ChatCameraActivity.class);
            startActivityForResult(intent, REQUEST_INTERNAL_CAMERA);
        } catch (Exception error) {
            toast("Kamera tidak tersedia");
        }
    }

    protected void openGallery() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        startActivityForResult(intent, REQUEST_GALLERY);
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            String[] permissions,
            int[] grantResults
    ) {
        super.onRequestPermissionsResult(
                requestCode, permissions, grantResults);

        if (requestCode == REQUEST_CAMERA_PERMISSION) {
            if (grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                launchCamera();
            } else {
                toast("Izin kamera diperlukan.");
            }
        }
    }

    @Override
    protected void onActivityResult(
            int requestCode,
            int resultCode,
            Intent data
    ) {
        if (simpelPanel!=null && simpelPanel.result(requestCode,resultCode,data)) return;
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_INTERNAL_CAMERA) {
            if (resultCode != RESULT_OK || data == null) return;

            String path = data.getStringExtra("photo_path");
            if (clean(path).isEmpty()) {
                toast("File kamera tidak ditemukan.");
                return;
            }

            processCameraFile(path);
            return;
        }

        if (requestCode == REQUEST_GALLERY
                && resultCode == RESULT_OK
                && data != null
                && data.getData() != null) {
            processSelectedPhoto(data.getData());
        }
    }

    protected void processSelectedPhoto(Uri uri) {
        if (uri == null) return;
        preparePhoto(preview -> ChatImageProcessor.fromUri(getContentResolver(), uri, preview));
    }

    protected void processCameraFile(String path) {
        if (clean(path).isEmpty()) return;
        File file = new File(path);
        preparePhoto(preview -> {
            try { return ChatImageProcessor.fromFile(file, preview); }
            finally { file.delete(); }
        });
    }

    private interface PhotoSource {
        ChatImageProcessor.ImagePayload read(ChatImageProcessor.Preview preview) throws Exception;
    }

    private void preparePhoto(PhotoSource source) {
        if (readOnly || uploading || sending || chatChrome.isRecording()) return;
        ChatPhotoTile tile = new ChatPhotoTile(this);
        messagesBox.addView(tile);
        scrollBottom();
        uploading = true;
        setSendingEnabled(false);
        String operation = "dcm-" + java.util.UUID.randomUUID();
        boolean queued = chatScope.execute(() -> {
            try {
                ChatImageProcessor.ImagePayload payload = source.read(bitmap -> postUi(() -> tile.thumbnail(bitmap)));
                sendPreparedPhoto(payload, tile, operation);
            } catch (Exception failure) {
                postUi(() -> {
                    photoReady();
                    tile.failed("Foto tidak dapat dibaca", null);
                    toast(first(failure.getMessage(), "Foto tidak dapat dibaca."));
                });
            }
        });
        if (!queued) {
            photoReady();
            tile.failed("Antrean penuh · pilih foto kembali", null);
        }
    }

    private void sendPreparedPhoto(ChatImageProcessor.ImagePayload payload, ChatPhotoTile tile, String operation) {
        try {
            if (secureChat != null && secureChat.queuePhoto(payload.hdJpeg, payload.previewWebp)) {
                postUi(() -> {
                    photoReady();
                    messagesBox.removeView(tile);
                });
                return;
            }
            JSONObject response = DriverMessageApi.uploadImagePair(UPLOAD_IMAGE_URL, orderId, orderDbId,
                    orderSource, roomId, payload, chatScope.owner, operation,
                    percent -> postUi(() -> tile.progress(percent)));
            if (!response.optBoolean("success") || response.optInt("id") <= 0) {
                throw new IllegalStateException(response.optString("message", "Foto belum terkonfirmasi"));
            }
            postUi(() -> {
                photoReady();
                int id = response.optInt("id");
                tile.confirmed(id);
                if (id <= lastId) ChatPhotoTile.reconcile(messagesBox, id);
                else loadMessages(false);
            });
        } catch (Exception failure) {
            postUi(() -> {
                photoReady();
                showPhotoRetry(payload, tile, operation);
                toast(first(failure.getMessage(), "Foto belum terkonfirmasi."));
            });
        }
    }

    private void showPhotoRetry(ChatImageProcessor.ImagePayload payload, ChatPhotoTile tile, String operation) {
        if (readOnly) {
            tile.failed("Percakapan sudah ditutup", null);
            return;
        }
        tile.failed("Foto belum terkirim · ketuk untuk coba lagi", () -> {
            if (readOnly || sending || uploading || chatChrome.isRecording()) return;
            uploading = true;
            setSendingEnabled(false);
            tile.preparing();
            if (!chatScope.execute(() -> sendPreparedPhoto(payload, tile, operation))) {
                photoReady();
                showPhotoRetry(payload, tile, operation);
            }
        });
    }

    private void photoReady() {
        uploading = false;
        setSendingEnabled(true);
    }
}
