package com.transiva.app;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.SparseArray;
import android.os.Environment;
import android.text.InputType;
import android.view.Gravity;
import android.view.Window;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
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
import androidx.core.content.FileProvider;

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
class CustomerChatRoomActivityScreenCore extends CustomerAdaptiveActivity {
    protected android.app.Dialog stickerDialog;



    protected static final String BASE_URL =
            "https://transiva.my.id/";

    protected static final String GET_CHAT_URL =
            BASE_URL + "server/getChat.php";

    protected static final String SEND_CHAT_URL =
            BASE_URL + "server/sendChat.php";

    protected static final long REFRESH_MS = 5000L;

    protected static final String UPLOAD_IMAGE_URL =
            BASE_URL + "server/upload_chat_image.php";

    protected static final String UPLOAD_VOICE_URL =
            BASE_URL + "server/upload_chat_voice.php";

    protected static final int REQUEST_GALLERY = 4101;
    protected static final int REQUEST_CAMERA = 4102;
    protected static final int REQUEST_INTERNAL_CAMERA = 4104;
    protected static final int REQUEST_CAMERA_PERMISSION = 4103;
    protected static final int REQUEST_AUDIO_PERMISSION = 4105;
    protected static final String IMAGE_PREFIX = "[[IMAGE]]";
    protected static final String IMAGE_V2_PREFIX = "[[IMAGE2]]";

    protected final Handler mainHandler =
            new Handler(Looper.getMainLooper());
    protected CustomerChatStabilityController chatStability;
    protected final CustomerFeatureRuntimeController featureRuntime = new CustomerFeatureRuntimeController(CustomerRealtimeCoordinator.Role.CHAT);

    private CustomerChatRequestGate chatRequests;
    private Button olderMessagesButton, retryMessageButton;
    private int oldestId;
    private boolean searchFocus;
    private final android.util.SparseArray<View> acknowledgedBubbles=new android.util.SparseArray<>();
    private final android.util.SparseArray<View> messageViews=new android.util.SparseArray<>();
    private boolean hasOlderMessages;
    private final java.util.HashSet<Integer> displayedMessageIds=new java.util.HashSet<>();
    private CustomerChatSendJournal sendJournal() throws Exception {
        return new CustomerChatSendJournal(getApplicationContext(),chatRequests.session(),
                roomId+":"+orderSource+":"+orderDbId);
    }
    private JSONObject chatPayload() throws Exception {
        return new JSONObject().put("room_id",roomId).put("order_id",orderId).put("order_db_id",orderDbId).put("source",orderSource).put("sender_type","customer");
    }
    private static final class ChatNotSavedException extends java.io.IOException { ChatNotSavedException(Exception cause){super(cause.getMessage(),cause);} }
    private JSONObject sendPayload(JSONObject payload) throws Exception {
        CustomerPendingChatStore store;JSONObject operation;try{store=new CustomerPendingChatStore(this,chatRequests.session());operation=store.enqueue(payload,"text",null,null,0);}catch(Exception e){throw new ChatNotSavedException(e);}
        return store.dispatch(operation);
    }
    private Button compactChatTool(String label, boolean pending) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(label);
        button.setTextSize(11);
        button.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        button.setTextColor(Color.parseColor(pending ? "#995A12" : "#1268D5"));
        button.setMinWidth(0); button.setMinimumWidth(0);
        button.setMinHeight(0); button.setMinimumHeight(0);
        button.setPadding(dp(8), 0, dp(8), 0);
        button.setSingleLine(true);
        button.setEllipsize(android.text.TextUtils.TruncateAt.END);
        button.setBackgroundTintList(null);
        button.setBackground(roundStroke(pending ? "#FFF7E8" : "#EDF5FF",
                pending ? "#F5E2BE" : "#D8E7F8", 12, 1));
        button.setStateListAnimator(null);
        return button;
    }

    private void refreshPendingMessage() {
        chatRequests.execute("pending-read",() -> {
            try {
                // Import the previous version's single unresolved text/voice operation.
                CustomerChatSendJournal old=sendJournal();JSONObject prior=old.pending();
                CustomerPendingChatStore store=new CustomerPendingChatStore(this,chatRequests.session());
                if(prior!=null){store.enqueue(prior,"text",null,null,0);old.resolve(prior.optString("client_message_id"));}
                final int count=store.list().size();
                chatRequests.post(mainHandler,() -> {retryMessageButton.setText("Tertunda · "+count);retryMessageButton.setVisibility(count > 0 ? View.VISIBLE : View.GONE);});
            }catch(Exception ignored) { }
        },null);
    }
    private void retryPendingMessage() { CustomerPendingMessageCenter.open(this); }
    private void resetSendControls() {
        sending=false;
        syncComposer();
        retryMessageButton.setEnabled(true);
    }
    private void rejectMedia() {
        uploading=false;progress.setVisibility(loading?View.VISIBLE:View.GONE);
        syncComposer();
        toast("Antrean penuh. Coba kirim kembali.");
    }
    protected LinearLayout messagesBox;
    protected ScrollView messagesScroll;
    protected TextView participantText;
    protected TextView statusText;
    protected EditText input;
    private ChatRoomChrome chatChrome;
    private TransSendContactPanel courierPanel;
    private TransSimpelRoutePanel simpelPanel;
    private LinearLayout chatColumn;
    private View routeAnchor;

    private static boolean isSimpelService(String service) {
        return service.trim().replace("_","").replace(" ","").equalsIgnoreCase("TransSimpel");
    }
    private boolean simpelCompletionEligible;
    private String completedSimpelId="", completedSimpelSource="";
    protected Button voiceButton;
    protected ProgressBar progress;
    private E2eeEntry secureChat;
    protected LinearLayout inputCard;
    private final ChatReplyUi replies = new ChatReplyUi(this,"customer",this::showHdImage,this::absoluteVoiceContent);

    protected String orderId = "";
    protected String orderDbId = "";
    protected String orderSource = "orders";
    protected String roomId = "";
    private boolean assignedOrderChat, assignedRoomReady;
    protected String participantName = "";
    private String participantPhoto = "";
    private final OrderChatStyle chatStyle = new OrderChatStyle(this);
    protected String orderType = "";
    protected String orderStatus = "";

    protected boolean readOnly;
    protected boolean loading;
    protected boolean sending;
    protected boolean uploading;
    protected boolean destroyed;
    protected boolean chatVisible;
    protected volatile long focusedSinceElapsedMs = 0L;
    protected volatile int readVisibilityGeneration = 0;
    protected volatile int pendingReadThroughId = 0;
    protected static final long MIN_READ_VISIBILITY_MS = 1200L;

    protected final Runnable readReceiptRunnable = () -> {
        int throughId = pendingReadThroughId;
        if (throughId <= 0 || !isChatActuallyVisible()) return;
        sendReadReceiptNow(throughId);
    };

    protected int lastId;
    private int lastReadThrough;
    protected boolean firstLoad = true;
    protected final SparseArray<TextView> receiptViews = new SparseArray<>();

    protected Uri cameraPhotoUri;
    protected File cameraPhotoFile;
    protected boolean cameraUsesMediaStore;

    protected final Runnable refreshRunnable =
            new Runnable() {
                @Override
                public void run() {
                    if (!destroyed && !readOnly && chatVisible && hasWindowFocus()) {
                        loadMessages(false);

                        chatRequests.postDelayed(mainHandler,
                                this,
                                CustomerPerformanceManager.polling(CustomerChatRoomActivityScreenCore.this, REFRESH_MS)
                        );
                    }
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        chatStability = new CustomerChatStabilityController(this, mainHandler);
        chatStability.onCreate();

        CustomerWindowPolicy.status(getWindow(), 
                Color.parseColor("#0B7CFF")
        );

        CustomerWindowPolicy.navigation(getWindow(), 
                Color.parseColor("#071426")
        );

        readIntent();
        if (savedInstanceState!=null) {
            completedSimpelId=savedInstanceState.getString("simpel.completed_id","");
            completedSimpelSource=savedInstanceState.getString("simpel.completed_source","");
        }
        simpelCompletionEligible=!readOnly && completedSimpelId.isEmpty();
        if (TransSimpelRoutePanel.contactId(orderId,"").equals(orderId) && !orderId.isEmpty()) {
            orderSource="pickup_orders";
        }
        String contactId = getIntent().getStringExtra(TransSendContactClient.EXTRA_CONTACT);
        String simpelId=TransSimpelRoutePanel.contactId(orderId,roomId);
        if (!readOnly && !simpelId.isEmpty() && (isSimpelService(orderType)
                || orderType.trim().isEmpty() || "pickup".equalsIgnoreCase(orderType))) {
            simpelPanel = new TransSimpelRoutePanel(this,simpelId);
            simpelPanel.restore(savedInstanceState);
        } else if (contactId != null && contactId.equals(orderId) && !readOnly) {
            courierPanel = new TransSendContactPanel(this, contactId, savedInstanceState);
        }
        CustomerMessageApi.initialize(this);
        chatRequests=new CustomerChatRequestGate(this,featureRuntime,() -> !destroyed&&!isFinishing()&&!isDestroyed());
        setContentView(buildScreen());
        CustomerResponsiveUi.apply(this);
        CustomerAppSettings.apply(this);

        CustomerChatNotificationPoller.requestPermission(
                this
        );

        int notificationUserId = 0;

        try {
            SessionManager session =
                    new SessionManager(this);

            notificationUserId =
                    Integer.parseInt(
                            first(
                                    session.getId(),
                                    session.getUserId(),
                                    "0"
                            )
                    );

        } catch (Exception ignored) {
        }

        CustomerChatNotificationPoller.start(
                this,
                notificationUserId
        );

        CustomerChatNotificationPoller.setOpenRoom(
                roomId
        );

        if (roomId.isEmpty()) {
            showMessage(
                    "Chat tidak tersedia",
                    "Room percakapan tidak ditemukan.",
                    true
            );

            return;
        }

        applyReadOnlyState();
        refreshPendingMessage();
        loadMessages(true);

        if (!readOnly) {
            chatRequests.postDelayed(mainHandler,
                    refreshRunnable,
                    REFRESH_MS
            );
        }
    }

    protected void readIntent() {
        participantPhoto = CallPeerIdentity.first(getIntent().getStringExtra("participant_photo"),
                getIntent().getStringExtra("driver_photo"));
        orderId = first(
                getIntent().getStringExtra(
                        "order_id"
                ),
                ""
        );

        orderDbId = first(getIntent().getStringExtra("order_db_id"), getIntent().getStringExtra("id"), "");
        assignedOrderChat=getIntent().getBooleanExtra("assigned_order_chat",false);
        orderSource = first(getIntent().getStringExtra("order_source"), getIntent().getStringExtra("source"), "orders");

        roomId = CustomerChatRoomFormatter.normalizeRoom(
                first(
                        getIntent().getStringExtra(
                                "room_id"
                        ),
                        orderId.isEmpty()
                                ? ""
                                : "ROOM-" + orderId
                )
        );

        participantName = first(
                getIntent().getStringExtra(
                        "participant_name"
                ),
                getIntent().getStringExtra(
                        "driver_name"
                ),
                "Driver"
        );

        orderType = first(
                getIntent().getStringExtra(
                        "order_type"
                ),
                ""
        );

        orderStatus = first(
                getIntent().getStringExtra(
                        "order_status"
                ),
                ""
        );

        readOnly =
                getIntent().getBooleanExtra(
                        "read_only",
                        false
                )
                        || CustomerMessageStatus
                        .isEnded(orderStatus);
    }

    protected void callDriver() {openRoomCall(false);}
    private void openRoomCall(boolean video) {
        if (readOnly) return;
        if (orderId == null || orderId.trim().isEmpty()) {
            Toast.makeText(this, "Order tidak valid", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent call = new Intent(this, WebRtcCallActivity.class);
        call.putExtra("order_id", orderId);
        call.putExtra("peer_name", participantName);
        call.putExtra("peer_photo", participantPhoto);
        call.putExtra(
                "source",
                first(
                        getIntent().getStringExtra("source"),
                        getIntent().getStringExtra("order_source"),
                        "orders"
                )
        );
        call.putExtra("incoming", false);
        call.putExtra("call_type",video?"video":"audio");
        startActivity(call);
    }



    private final class ChatPage extends FrameLayout implements CustomerAppSettings.ThemeAware {
        ChatPage() {
            super(CustomerChatRoomActivityScreenCore.this);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) setForceDarkAllowed(false);
        }

        @Override public void onCustomerThemeChanged(boolean dark) {
            chatStyle.applyTheme(dark);
        }
    }

    protected View buildScreen() {
        FrameLayout page = new ChatPage();
        chatStyle.applyTheme(CustomerAppSettings.isDarkMode(this));
        chatStyle.backdrop(page);
        chatChrome = new ChatRoomChrome(this, chatStyle);

        LinearLayout root =
                simpelPanel == null ? new LinearLayout(this) : simpelPanel.createLayout();

        chatColumn = root;
        root.setOrientation(
                LinearLayout.VERTICAL
        );

        root.setPadding(
                dp(12),
                dp(12),
                dp(12),
                dp(10)
        );

        page.addView(
                root,
                new FrameLayout.LayoutParams(-1, -1)
        );

        LinearLayout header = new LinearLayout(this);
        chatChrome.styleBar(header);
        chatChrome.addHeaderAction(header, "back", "Kembali").setOnClickListener(v -> finish());

        chatStyle.addAvatar(header,participantName,participantPhoto);
        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setPaddingRelative(dp(8), 0, dp(2), 0);
        participantText = text(participantName, 16, "#0F172A", true);
        participantText.setTextColor(0xFFFFFFFF);
        participantText.setSingleLine(true);
        participantText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleBox.addView(participantText);

        statusText = text(readOnly ? "Riwayat percakapan" : "Menghubungkan chat…", 11, "#64748B", false);
        statusText.setTextColor(0xFFDCEEFF);
        statusText.setMaxLines(2);
        statusText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleBox.addView(statusText);
        header.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1f));

        if (!readOnly) {
            chatChrome.addCallActions(header, this::callDriver, () -> openRoomCall(true));
        }

        chatStyle.overflow(chatChrome.addHeaderAction(header, "more", "Opsi percakapan"),this::openSearch,
                query -> CustomerMessageApi.get(chatExtrasEndpoint()+query,chatRequests.session()),null);
        root.addView(header);
        routeAnchor = new ActiveCallBanner(this);
        root.addView(routeAnchor, new LinearLayout.LayoutParams(-1,-2));
        if (simpelPanel != null) {
            LinearLayout.LayoutParams routeParams=new LinearLayout.LayoutParams(-1,-2);
            routeParams.topMargin=dp(5);
            root.addView(simpelPanel.view(),routeParams);
        }
        if (courierPanel != null) root.addView(courierPanel.view(), new LinearLayout.LayoutParams(-1, -2));

        olderMessagesButton=compactChatTool("Muat pesan sebelumnya", false);
        olderMessagesButton.setText("Muat pesan sebelumnya");olderMessagesButton.setVisibility(View.GONE);
        olderMessagesButton.setOnClickListener(v -> loadOlderMessages());root.addView(olderMessagesButton,new LinearLayout.LayoutParams(-1,-2));
        retryMessageButton = compactChatTool("Tertunda", true);
        retryMessageButton.setVisibility(View.GONE);
        retryMessageButton.setOnClickListener(v -> retryPendingMessage());
        root.addView(retryMessageButton, new LinearLayout.LayoutParams(-1, dp(44)));
        messagesScroll = new ScrollView(this);
        messagesScroll.setFillViewport(true);

        LinearLayout.LayoutParams scrollLp =
                new LinearLayout.LayoutParams(
                        -1,
                        0,
                        1
                );

        scrollLp.setMargins(
                0,
                dp(10),
                0,
                dp(10)
        );

        root.addView(messagesScroll, scrollLp);

        messagesBox =
                new LinearLayout(this);

        messagesBox.setOrientation(
                LinearLayout.VERTICAL
        );

        messagesBox.setPadding(
                dp(2),
                dp(8),
                dp(2),
                dp(8)
        );

        messagesScroll.addView(
                messagesBox,
                new ScrollView.LayoutParams(
                        -1,
                        -2
                )
        );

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
        voiceButton = chatChrome.voiceButton();
        setupVoiceRecorder();
        syncComposer();

        chatChrome.sendButton().setOnClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
            sendMessage();
        });
        input.setOnEditorActionListener(
                (view, actionId, event) -> {
                    boolean enter =
                            event != null
                                    && event.getKeyCode()
                                    == KeyEvent.KEYCODE_ENTER
                                    && event.getAction()
                                    == KeyEvent.ACTION_DOWN;

                    if (
                            actionId
                                    == EditorInfo.IME_ACTION_SEND
                                    || enter
                    ) {
                        sendMessage();
                        return true;
                    }

                    return false;
                }
        );

        replies.attach(root,input);
        root.addView(inputCard, new LinearLayout.LayoutParams(-1, -2));
        secureChat = E2eeEntry.attach(this, root, messagesScroll, messagesBox, input, "order",
                message -> addBubble(message, false));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setVisibility(View.GONE);

        FrameLayout.LayoutParams progressLp =
                new FrameLayout.LayoutParams(
                        dp(44),
                        dp(44)
                );

        progressLp.gravity = Gravity.CENTER;
        page.addView(progress, progressLp);

        return page;
    }

    protected void showAttachmentMenu() {
        if (readOnly || uploading || sending || chatChrome.isRecording()) return;

        new TransivaAlertDialogBuilder(this)
                .setTitle("Lampiran")
                .setItems(
                        new String[]{"Ambil foto", "Pilih dari galeri", "Stiker", "Toko Stiker"},
                        (dialog, which) -> {
                            if (which == 0) openCamera();
                            else if (which == 1) openGallery();
                            else openStickerPicker(which == 3);
                        }
                )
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
        if (
                ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.CAMERA
                )
                        != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                    this,
                    new String[]{
                            Manifest.permission.CAMERA
                    },
                    REQUEST_CAMERA_PERMISSION
            );

            return;
        }

        launchCameraInternal();
    }

    protected void launchCameraInternal() {
        try {
            Intent intent = new Intent(
                    this,
                    ChatCameraActivity.class
            );

            startActivityForResult(
                    intent,
                    REQUEST_INTERNAL_CAMERA
            );

        } catch (Exception error) {
            toast(
                    "Kamera tidak tersedia: "
                            + error.getMessage()
            );
        }
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            String[] permissions,
            int[] grantResults
    ) {
        super.onRequestPermissionsResult(
                requestCode,
                permissions,
                grantResults
        );

        if (
                requestCode
                        == REQUEST_CAMERA_PERMISSION
        ) {
            if (
                    grantResults.length > 0
                            &&
                    grantResults[0]
                            == PackageManager.PERMISSION_GRANTED
            ) {
                launchCameraInternal();
            } else {
                toast(
                        "Izin kamera diperlukan untuk mengambil foto."
                );
            }
        }
    }

    protected void openGallery() {
        try {
            Intent intent = new Intent(
                    Intent.ACTION_OPEN_DOCUMENT
            );

            intent.addCategory(
                    Intent.CATEGORY_OPENABLE
            );

            intent.setType("image/*");

            startActivityForResult(
                    intent,
                    REQUEST_GALLERY
            );

        } catch (Exception error) {
            toast("Galeri tidak tersedia");
        }
    }



    @Override
    protected void onActivityResult(
            int requestCode,
            int resultCode,
            Intent data
    ) {
        if (simpelPanel != null && simpelPanel.result(requestCode,resultCode,data)) return;
        if (courierPanel != null && courierPanel.result(requestCode, resultCode, data)) return;
        super.onActivityResult(
                requestCode,
                resultCode,
                data
        );

        if (
                requestCode == REQUEST_INTERNAL_CAMERA
        ) {
            if (
                    resultCode != RESULT_OK
                            || data == null
            ) {
                toast("Pengambilan foto dibatalkan");
                return;
            }

            String path =
                    data.getStringExtra(
                            "photo_path"
                    );

            if (
                    path == null
                            || path.trim().isEmpty()
            ) {
                showMessage(
                        "Foto gagal diproses",
                        "File kamera tidak ditemukan.",
                        false
                );

                return;
            }

            processCameraFile(
                    path.trim()
            );

            return;
        }

        if (requestCode == REQUEST_GALLERY) {
            if (
                    resultCode != RESULT_OK
                            || data == null
                            || data.getData() == null
            ) {
                return;
            }

            processSelectedPhoto(
                    data.getData(),
                    false
            );
        }
    }

    protected void processSelectedPhoto(Uri uri, boolean fromCamera) {
        if (uri == null) return;
        preparePhoto(preview -> ChatImageProcessor.fromUri(getContentResolver(), uri, preview));
    }

    protected void processCameraFile(String path) {
        if (path == null || path.trim().isEmpty()) return;
        java.io.File file = new java.io.File(path);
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
        syncComposer();
        chatRequests.execute("media", () -> {
            boolean saved = false;
            try {
                ChatImageProcessor.ImagePayload payload = source.read(bitmap ->
                        chatRequests.post(mainHandler, () -> tile.thumbnail(bitmap)));
                if (secureChat != null && secureChat.queuePhoto(payload.hdJpeg, payload.previewWebp)) {
                    chatRequests.post(mainHandler, () -> {
                        finishPhoto();
                        messagesBox.removeView(tile);
                    });
                    return;
                }
                CustomerPendingChatStore store = new CustomerPendingChatStore(this, chatRequests.session());
                JSONObject operation = store.enqueue(chatPayload(), "image", payload.previewWebp, payload.hdJpeg, 0);
                saved = true;
                JSONObject response = store.dispatch(operation, percent ->
                        chatRequests.post(mainHandler, () -> tile.progress(percent)));
                chatRequests.post(mainHandler, () -> {
                    finishPhoto();
                    int id = response.optInt("id", response.optJSONObject("chat") == null
                            ? 0 : response.optJSONObject("chat").optInt("id"));
                    if (response.optBoolean("success") && id > 0) {
                        tile.confirmed(id);
                        if (displayedMessageIds.contains(id)) ChatPhotoTile.reconcile(messagesBox, id);
                        else loadMessages(false);
                    } else if (response.optBoolean("success")) {
                        messagesBox.removeView(tile);
                        loadMessages(false);
                    } else {
                        tile.failed("Foto tertunda · ketuk untuk buka", () -> openPendingPhoto(tile));
                        toast(response.optString("message", "Foto tersimpan sebagai pesan tertunda"));
                    }
                });
            } catch (Exception failure) {
                boolean pending = saved;
                chatRequests.post(mainHandler, () -> {
                    finishPhoto();
                    tile.failed(pending ? "Foto tertunda · ketuk untuk buka" : "Foto gagal disiapkan",
                            pending ? () -> openPendingPhoto(tile) : null);
                    toast(first(failure.getMessage(), "Foto belum terkirim."));
                });
            }
        }, () -> chatRequests.post(mainHandler, () -> {
            finishPhoto();
            tile.failed("Antrean penuh · pilih foto kembali", null);
        }));
    }

    private void openPendingPhoto(ChatPhotoTile tile) {
        messagesBox.removeView(tile);
        retryPendingMessage();
    }

    private void finishPhoto() {
        rejectMediaControls();
        refreshPendingMessage();
        cleanupCameraFile();
    }

    private void rejectMediaControls() {
        uploading = false;
        syncComposer();
    }

    private void syncComposer() {
        chatChrome.setComposerAvailable(!readOnly && !sending && !uploading
                && (!assignedOrderChat || assignedRoomReady));
    }


    protected void cleanupCameraFile() {
        try {
            if (
                    cameraUsesMediaStore
                            && cameraPhotoUri != null
            ) {
                getContentResolver().delete(
                        cameraPhotoUri,
                        null,
                        null
                );

            } else if (
                    cameraPhotoFile != null
                            && cameraPhotoFile.exists()
            ) {
                cameraPhotoFile.delete();
            }

        } catch (Exception ignored) {
        }

        try {
            if (cameraPhotoUri != null) {
                revokeUriPermission(
                        cameraPhotoUri,
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                                | Intent.FLAG_GRANT_READ_URI_PERMISSION
                );
            }
        } catch (Exception ignored) {
        }

        cameraPhotoFile = null;
        cameraPhotoUri = null;
        cameraUsesMediaStore = false;
    }

    protected void applyReadOnlyState() {
        if (inputCard == null) {
            return;
        }

        if (readOnly) {
            input.setEnabled(false);
            input.setHint(
                    "Percakapan ini hanya dapat dibaca"
            );

            syncComposer();
            chatChrome.hideCallActions();

            statusText.setText(
                    "Order selesai • riwayat hanya baca"
            );
        }
    }

    protected void setupVoiceRecorder() {
        ChatVoiceNote.attachRecorder(this, voiceButton, REQUEST_AUDIO_PERMISSION, new ChatVoiceNote.Listener() {
            @Override public void onState(String text, boolean recording, boolean cancelArmed) {
                chatChrome.setRecording(recording, cancelArmed);
                if (!recording && !text.isEmpty()) toast(text);
            }
            @Override public void onReady(File file, long durationMs) { uploadVoiceNote(file, durationMs); }
            @Override public void onReady(File file,long durationMs,org.json.JSONArray waveform) {
                uploadVoiceNote(file,durationMs,waveform);
            }
            @Override public void onError(String message) { toast(message); chatChrome.setRecording(false, false); }
        });
    }

    protected void uploadVoiceNote(File file,long durationMs) {
        uploadVoiceNote(file,durationMs,null);
    }

    private void uploadVoiceNote(File file,long durationMs,org.json.JSONArray waveform) {
        if (file == null) return;
        if (readOnly || uploading || sending) {
            file.delete();
            return;
        }
        uploading = true;
        syncComposer();
        if (secureChat != null && secureChat.sendVoice(file, durationMs, waveform, () -> {}, () -> {
            file.delete();
            rejectMediaControls();
        })) return;
        chatRequests.execute("media",()->{
            boolean saved=false;
            try{
                CustomerPendingChatStore store=new CustomerPendingChatStore(this,chatRequests.session());
                JSONObject operation=store.enqueue(chatPayload(),"voice",null,CustomerPendingChatStore.read(file,12*1024*1024),durationMs);saved=true;
                JSONObject response=store.dispatch(operation);
                chatRequests.post(mainHandler,()->{rejectMediaControls();refreshPendingMessage();if(response.optBoolean("success"))loadMessages(false);else toast(response.optString("message","Voice tersimpan sebagai pesan tertunda"));});
            }catch(Exception e){chatRequests.post(mainHandler,()->{rejectMediaControls();refreshPendingMessage();toast(first(e.getMessage(),"Voice belum terkonfirmasi. Buka pesan tertunda."));});}
            finally{if(saved)file.delete();}
        },()->chatRequests.post(mainHandler,()->rejectMedia()));
    }


    protected String absoluteVoiceContent(String content) {
        String url = ChatVoiceNote.voiceUrl(content);
        long duration = ChatVoiceNote.voiceDuration(content);
        return ChatVoiceNote.encode(CustomerChatRoomFormatter.absoluteUrl(url), duration);
    }

    protected PendingText addPendingText(String content) {
        clearEmptyConversation();
        LinearLayout wrapper = new LinearLayout(this); wrapper.setOrientation(LinearLayout.VERTICAL); wrapper.setGravity(Gravity.RIGHT);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.setMargins(0, dp(4), 0, dp(4)); messagesBox.addView(wrapper, lp);
        if (content.startsWith(TraviSivaStickers.PREFIX)) wrapper.addView(TraviSivaStickers.bubble(this, content));
        else { TextView bubble = text(content, 13, "#FFFFFF", false); bubble.setPadding(dp(13), dp(9), dp(13), dp(9)); bubble.setBackground(gradient("#086BFF", "#2EA2FF", 17)); wrapper.addView(bubble, new LinearLayout.LayoutParams(-2, -2)); }
        TextView state = text("Pending…", 9, "#94A3B8", false); state.setPadding(dp(7), dp(2), dp(7), 0); wrapper.addView(state, new LinearLayout.LayoutParams(-2, -2));
        wrapper.setTag(ChatPhotoTile.PENDING_TEXT_TAG);
        animateMessage(wrapper, true);
        scrollBottom();
        return new PendingText(wrapper, state);
    }

    protected static final class PendingText {
        final LinearLayout root; final TextView state; PendingText(LinearLayout root, TextView state) { this.root=root; this.state=state; }
        void markNetworkPending() { state.setText("Pending • jaringan"); }
    }

    protected void loadMessages(boolean showLoading) { loadMessagePage(firstLoad?"latest":"newer",showLoading); }
    private void loadOlderMessages() { if(hasOlderMessages&&oldestId>0)loadMessagePage("older",false); }
    private void loadMessagePage(String mode,boolean showLoading) {
        if(loading||!chatRequests.current())return;
        loading=true;olderMessagesButton.setEnabled(false);
        if(showLoading)progress.setVisibility(View.VISIBLE);
        final int cursor="older".equals(mode)?oldestId:lastId;
        final String receipts=receiptIdQuery();
        chatRequests.execute("read",() -> {
            try {
                String endpoint=GET_CHAT_URL+"?room_id="+URLEncoder.encode(assignedOrderChat?"":roomId,"UTF-8")
                        +"&source="+URLEncoder.encode(orderSource,"UTF-8")+"&order_id="+URLEncoder.encode(orderId,"UTF-8")
                        +"&order_db_id="+URLEncoder.encode(orderDbId,"UTF-8")+"&chat_ui=1&page_mode="+mode+"&limit=60"
                        +("older".equals(mode)?"&before_id=":"&last_id=")+cursor+"&receipt_ids="+receipts+(secureChat != null && secureChat.secureActive() && !firstLoad && !"older".equals(mode)
                                ? "&calls_only=1" : "");
                JSONObject response=CustomerMessageApi.get(endpoint,chatRequests.session());
                chatRequests.post(mainHandler,() -> {
                    loading=false;progress.setVisibility(View.GONE);olderMessagesButton.setEnabled(true);
                    handleResponse(response,"latest".equals(mode));
                    if(response.optBoolean("success")&&"newer".equals(mode)&&response.optBoolean("has_more"))
                        chatRequests.postDelayed(mainHandler,() -> loadMessages(false),50L);
                });
            }catch(Exception error){chatRequests.post(mainHandler,() -> {
                loading=false;progress.setVisibility(View.GONE);olderMessagesButton.setEnabled(true);
                // A transient metadata error does not replace the order status in the header.
            });}
        },() -> chatRequests.post(mainHandler,() -> {
            loading=false;progress.setVisibility(View.GONE);olderMessagesButton.setEnabled(true);
            statusText.setText("Antrean penuh. Coba kembali sebentar lagi.");
        }));
    }
    private String receiptIdQuery() { return OrderChatStyle.receiptIds(receiptViews); }

    void onSimpelCompletion(String id,String source,String status) {
        if (!simpelCompletionEligible || id.isEmpty() || !CustomerOrderState.isFinished(status)) return;
        simpelCompletionEligible=false;
        completedSimpelId=id;
        completedSimpelSource=source;
        openSimpelFeedback();
    }

    private boolean openSimpelFeedback() {
        if (!chatVisible || completedSimpelId.isEmpty() || isFinishing() || isDestroyed()) return false;
        TivaSimpelActivity.showCompleted(this,completedSimpelId,completedSimpelSource,participantName,participantPhoto);
        return true;
    }

    protected void handleResponse(
            JSONObject response,
            boolean reset
    ) {
        orderStatus = response.optString(
                "status",
                orderStatus
        );

        if (assignedOrderChat && response.optBoolean("success")) {
            String canonical=CustomerChatRoomFormatter.normalizeRoom(response.optString("room_id"));
            boolean changed=!firstLoad && !canonical.isEmpty() && !canonical.equals(roomId);
            if (!canonical.isEmpty()) roomId=canonical;
            assignedRoomReady=!canonical.isEmpty() && CustomerMessageStatus.canSend(orderStatus);
            syncComposer();
            if (changed && !reset) {
                clearEmptyConversation();
                messagesBox.removeAllViews();
                acknowledgedBubbles.clear();
                displayedMessageIds.clear();
                messageViews.clear();
                receiptViews.clear();
                chatStyle.reset();
                lastId=0;
                oldestId=0;
                firstLoad=true;
                loadMessages(false);
                return;
            }
        }
        if (courierPanel != null) courierPanel.updateStatus(orderStatus);
        if (response.optBoolean("success") && isSimpelService(response.optString("service_type"))) {
            orderType = "Trans Simpel";
            String contact = TransSimpelRoutePanel.contactId(orderId, response.optString("room_id", roomId));
            if (!readOnly && !response.optBoolean("ended") && simpelPanel == null && !contact.isEmpty()) {
                simpelPanel = new TransSimpelRoutePanel(this, contact);
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
                size.topMargin = dp(5);
                chatColumn.addView(simpelPanel.view(), chatColumn.indexOfChild(routeAnchor) + 1, size);
                if (chatVisible) simpelPanel.resume();
            }
        }
        if (response.optBoolean("success") && "Trans Simpel".equals(orderType)) {
            String official=response.optString("simpel_order_id");
            if (official.isEmpty() && TransSimpelRoutePanel.contactId(orderId,"").isEmpty()) official=orderId;
            onSimpelCompletion(official,first(response.optString("simpel_source"),orderSource),orderStatus);
            if (isFinishing()) return;
        }
        boolean ended =
                response.optBoolean(
                        "ended",
                        false
                )
                        || CustomerMessageStatus
                        .isEnded(orderStatus);

        if (ended) {
            readOnly = true;
            applyReadOnlyState();

            mainHandler.removeCallbacks(
                    refreshRunnable
            );
        } else {
            statusText.setText(CustomerChatRoomFormatter.serviceName(orderType) + " · "
                    + ("contact_accepted".equals(orderStatus) ? "Chat dengan driver" : CustomerMessageStatus.orderLabel(orderStatus, orderType)));
        }

        JSONObject driver =
                response.optJSONObject("driver");

        if (driver != null) {
            participantPhoto = CallPeerIdentity.first(CallPeerIdentity.photo(driver), participantPhoto);
            String serverName = first(
                    driver.optString("name"),
                    driver.optString("username"),
                    ""
            );

            if (!serverName.isEmpty()) {
                participantName = serverName;
                if (!android.text.TextUtils.equals(participantText.getText(),serverName)) participantText.setText(serverName);
            }
        }

        if (
                !response.optBoolean(
                        "success",
                        false
                )
        ) {
            statusText.setText(
                    first(
                            response.optString(
                                    "message"
                            ),
                            "Gagal memuat chat"
                    )
            );

            return;
        }

        JSONArray array =
                response.optJSONArray(
                        "messages"
                );

        if (array == null) {
            return;
        }

        JSONObject peer=response.optJSONObject("peer_profile");
        if(peer!=null){
            participantName=first(peer.optString("name"),participantName);
            participantPhoto=first(peer.optString("photo"),participantPhoto);
            if (!android.text.TextUtils.equals(participantText.getText(),participantName)) participantText.setText(participantName);
        }
        chatStyle.profile(response,participantName,participantPhoto);
        boolean older="older".equals(response.optString("page_mode"));
        int oldHeight=messagesBox.getHeight(),oldScroll=messagesScroll.getScrollY();
        if(reset){clearEmptyConversation();ChatPhotoTile.clearServerRows(messagesBox);chatStyle.reset();messageViews.clear();receiptViews.clear();displayedMessageIds.clear();lastId=0;oldestId=0;}

        boolean added=false;int insertion=0;
        for(int i=0;i<array.length();i++) {
            JSONObject message=array.optJSONObject(i);if(message==null)continue;
            int id=message.optInt("id");if(id<=0)continue;
            ChatPhotoTile.reconcile(messagesBox, id);
            if(!displayedMessageIds.add(id)){updateReceipt(message);continue;}
            lastId=Math.max(lastId,id);oldestId=oldestId==0?id:Math.min(oldestId,id);
            View acknowledged=acknowledgedBubbles.get(id);
            if (acknowledged!=null) {
                messagesBox.removeView(acknowledged);
                acknowledgedBubbles.remove(id);
            }
            int count=messagesBox.getChildCount();addBubble(message,!reset&&!older&&acknowledged==null);
            if((older||reset)&&messagesBox.getChildCount()>count){View bubble=messagesBox.getChildAt(count);messagesBox.removeView(bubble);messagesBox.addView(bubble,insertion++);}
            added=true;
        }
        JSONArray receipts=response.optJSONArray("receipt_updates");
        if(receipts!=null)for(int i=0;i<receipts.length();i++){JSONObject item=receipts.optJSONObject(i);if(item!=null)updateReceipt(item);}
        added=chatStyle.mergeCalls(messagesBox,response)||added;
        if (added) clearEmptyConversation();
        else if (reset && messagesBox.getChildCount()==0) {
            addSystemMessage("Belum ada pesan pada percakapan ini.");
            emptyConversation=messagesBox.getChildAt(0);
        }
        if(reset||older)hasOlderMessages=response.optBoolean("has_more_older",false);
        olderMessagesButton.setVisibility(hasOlderMessages?View.VISIBLE:View.GONE);
        firstLoad=false;
        if(older&&added){
            final android.view.ViewTreeObserver observer=messagesBox.getViewTreeObserver();
            observer.addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener(){
                public void onGlobalLayout(){
                    if(messagesBox.getViewTreeObserver().isAlive())messagesBox.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                    if(chatRequests.current())messagesScroll.scrollTo(0,oldScroll+messagesBox.getHeight()-oldHeight);
                }
            });
        }
        else if(!searchFocus&&(reset||added))scrollBottom();
        if(lastId>0)scheduleMessagesReadThrough(lastId);
    }

    protected boolean isChatActuallyVisible() {
        if (destroyed || !chatVisible || !hasWindowFocus()) return false;

        PowerManager powerManager =
                (PowerManager) getSystemService(POWER_SERVICE);
        if (powerManager != null && !powerManager.isInteractive()) return false;

        KeyguardManager keyguardManager =
                (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (keyguardManager != null && keyguardManager.isKeyguardLocked()) return false;

        View decor = getWindow() == null ? null : getWindow().getDecorView();
        if (decor == null || decor.getWindowVisibility() != View.VISIBLE || !decor.isShown()) return false;

        ActivityManager.RunningAppProcessInfo processInfo =
                new ActivityManager.RunningAppProcessInfo();
        ActivityManager.getMyMemoryState(processInfo);
        if (processInfo.importance != ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return false;

        long focusedFor =
                SystemClock.elapsedRealtime() - focusedSinceElapsedMs;
        return focusedSinceElapsedMs > 0L
                && focusedFor >= MIN_READ_VISIBILITY_MS;
    }

    protected void scheduleMessagesReadThrough(int readThroughId) {
        if (readThroughId <= lastReadThrough || readOnly || destroyed) return;

        pendingReadThroughId = Math.max(pendingReadThroughId, readThroughId);
        mainHandler.removeCallbacks(readReceiptRunnable);

        if (!chatVisible || !hasWindowFocus()) return;

        long focusedFor = focusedSinceElapsedMs > 0L
                ? SystemClock.elapsedRealtime() - focusedSinceElapsedMs
                : 0L;
        long delay = Math.max(0L, MIN_READ_VISIBILITY_MS - focusedFor);
        chatRequests.postDelayed(mainHandler,readReceiptRunnable, delay);
    }

    protected void sendReadReceiptNow(int readThroughId) {
        if (readThroughId <= 0 || !isChatActuallyVisible()) return;

        final int generation = readVisibilityGeneration;
        final long visibleMs = Math.max(
                MIN_READ_VISIBILITY_MS,
                SystemClock.elapsedRealtime() - focusedSinceElapsedMs
        );

        chatRequests.execute("receipt",() -> {
            try {
                if (generation != readVisibilityGeneration || !chatVisible) return;

                String endpoint = GET_CHAT_URL
                        + "?room_id=" + URLEncoder.encode(roomId, StandardCharsets.UTF_8.name())
                        + "&viewer_type=customer"
                        + "&mark_read=1"
                        + "&read_source=chat_room_foreground_v2"
                        + "&visible_ms=" + visibleMs
                        + "&read_through_id=" + readThroughId + "&page_mode=newer&last_id="+readThroughId;

                JSONObject result = CustomerMessageApi.get(endpoint,chatRequests.session());
                if (result.optBoolean("success", false)) {
                    chatRequests.post(mainHandler,() -> {
                        if(generation!=readVisibilityGeneration)return;
                        lastReadThrough=Math.max(lastReadThrough,readThroughId);
                        if(pendingReadThroughId<=readThroughId)pendingReadThroughId=0;
                        if(chatVisible)loadMessages(false);
                    });
                } else {
                    chatRequests.postDelayed(mainHandler,
                            () -> scheduleMessagesReadThrough(readThroughId),
                            800L
                    );
                }
            } catch (Exception ignored) {
                chatRequests.postDelayed(mainHandler,
                        () -> scheduleMessagesReadThrough(readThroughId),
                        1200L
                );
            }
        }, () -> chatRequests.post(mainHandler,() -> {scheduleMessagesReadThrough(readThroughId);}));
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);

        readVisibilityGeneration++;
        mainHandler.removeCallbacks(readReceiptRunnable);
        if (hasFocus && chatVisible) {
            focusedSinceElapsedMs = SystemClock.elapsedRealtime();
            if (lastId > 0) {
                scheduleMessagesReadThrough(lastId);
            }
        } else {
            focusedSinceElapsedMs = 0L;
        }
    }



    protected void addBubble(JSONObject message, boolean animate) {
        clearEmptyConversation();
        String sender = CustomerMessageStatus.normalize(
                message.optString("sender_type", "")
        );
        boolean mine = sender.equals("customer");
        String content = message.optString("message", "");

        boolean secure = E2eeEntry.secureRow(message);
        LinearLayout wrapper = replies.row(message, () -> !readOnly && !sending);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setGravity(mine ? Gravity.RIGHT : Gravity.LEFT);

        LinearLayout.LayoutParams wrapperLp =
                new LinearLayout.LayoutParams(-1, -2);
        wrapperLp.setMargins(0, dp(3), 0, dp(3));
        messagesBox.addView(wrapper, wrapperLp);
        replies.quote(wrapper,message,messagesBox,messagesScroll,mine);

        if (secure && secureChat.addMedia(wrapper, message, mine)) {
            // The attachment is opened directly from encrypted local storage.
        } else if (content.startsWith(TraviSivaStickers.PREFIX)) {
            wrapper.addView(TraviSivaStickers.bubble(this, content));
        } else if (!secure && ChatVoiceNote.isVoice(content)) {
            wrapper.addView(
                    ChatVoiceNote.createPlayerBubble(this, absoluteVoiceContent(content), mine),
                    new LinearLayout.LayoutParams(-2, -2)
            );

        } else if (!secure && (content.startsWith(IMAGE_V2_PREFIX) || content.startsWith(IMAGE_PREFIX))) {
            String previewUrl;
            String hdUrl;

            if (content.startsWith(IMAGE_V2_PREFIX)) {
                String value = content.substring(
                        IMAGE_V2_PREFIX.length()
                ).trim();

                String[] parts = value.split(
                        "\\|",
                        2
                );

                previewUrl =
                        parts.length > 0
                                ? parts[0].trim()
                                : "";

                hdUrl =
                        parts.length > 1
                                ? parts[1].trim()
                                : previewUrl;

            } else {
                previewUrl = content.substring(
                        IMAGE_PREFIX.length()
                ).trim();

                hdUrl = previewUrl;
            }

            ImageView image = ChatPhotoTile.image(this);
            wrapper.addView(image, ChatPhotoTile.imageSize(this));

            loadRemoteImage(
                    image,
                    previewUrl
            );

            TextView hdHint = text(
                    "Ketuk untuk lihat HD",
                    10,
                    mine ? "#D9EBFF" : "#64748B",
                    true
            );
            chatStyle.theme(hdHint, view -> view.setTextColor(mine ? 0xffd9ebff : chatChrome.secondaryColor()));

            hdHint.setPadding(
                    dp(7),
                    dp(3),
                    dp(7),
                    0
            );

            wrapper.addView(
                    hdHint,
                    new LinearLayout.LayoutParams(
                            -2,
                            -2
                    )
            );

            String finalHdUrl = hdUrl;

            image.setOnClickListener(
                    view -> showHdImage(
                            finalHdUrl
                    )
            );

            hdHint.setOnClickListener(
                    view -> showHdImage(
                            finalHdUrl
                    )
            );

        } else {
            TextView bubble = text(
                    content,
                    13,
                    mine ? "#FFFFFF" : "#0F172A",
                    false
            );
            bubble.setTextSize(14);
            chatStyle.theme(bubble, view -> view.setTextColor(mine ? Color.WHITE : chatChrome.textColor()));
            bubble.setMaxWidth((int)(
                    getResources().getDisplayMetrics().widthPixels * 0.75
            ));
            wrapper.addView(
                    bubble,
                    new LinearLayout.LayoutParams(-2, -2)
            );
        }

        TextView timestamp = text("",10,"#64748B",false);
        chatStyle.receipt(timestamp,message,mine);
        chatStyle.appendMeta(wrapper,timestamp);
        E2eeEntry.receipt(timestamp,message,mine);
        if(mine && !secure)receiptViews.put(message.optInt("id",0),timestamp);
        chatStyle.decorate(wrapper,message,mine,simpelPanel!=null);

        if (!secure) messageViews.put(message.optInt("id"),wrapper);
        if (animate) animateMessage(wrapper, mine);
    }

    protected void updateReceipt(JSONObject message) {
        int id = message.optInt("id", 0);
        TextView receipt = receiptViews.get(id);
        if (receipt == null) return;

        String sender = CustomerMessageStatus.normalize(message.optString("sender_type", ""));
        if (!"customer".equals(sender)) return;

        chatStyle.receipt(receipt,message,true);
    }

    protected void animateMessage(View wrapper, boolean mine) {
        View message=wrapper instanceof LinearLayout?((LinearLayout)wrapper).getChildAt(0):wrapper;
        if (message!=null) SimpelChatBubble.reveal(message);
    }

    protected void loadRemoteImage(ImageView target, String imageUrl) {
        final String fixed = CustomerChatRoomFormatter.absoluteUrl(imageUrl);
        // Phase 2: reuse the shared memory/disk cache instead of decoding the same chat image repeatedly.
        RemoteImageLoader.loadPreserveScale(target, fixed, android.R.drawable.ic_menu_report_image);
    }

    protected void showHdImage(
            String imageUrl
    ) {
        final Dialog dialog =
                new Dialog(this, R.style.AppTheme);

        FrameLayout page =
                new FrameLayout(this);

        page.setBackgroundColor(Color.BLACK);

        ZoomableImageView zoomImage =
                new ZoomableImageView(this);

        zoomImage.setBackgroundColor(
                Color.BLACK
        );

        page.addView(
                zoomImage,
                new FrameLayout.LayoutParams(
                        -1,
                        -1
                )
        );

        ProgressBar loadingHd =
                new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);

        FrameLayout.LayoutParams loadingLp =
                new FrameLayout.LayoutParams(
                        dp(48),
                        dp(48)
                );

        loadingLp.gravity = Gravity.CENTER;

        page.addView(
                loadingHd,
                loadingLp
        );

        TextView hint = text(
                "Cubit untuk zoom • geser gambar",
                11,
                "#FFFFFF",
                true
        );

        hint.setGravity(Gravity.CENTER);
        hint.setPadding(
                dp(14),
                dp(9),
                dp(14),
                dp(9)
        );

        hint.setBackgroundColor(
                Color.argb(
                        135,
                        0,
                        0,
                        0
                )
        );

        FrameLayout.LayoutParams hintLp =
                new FrameLayout.LayoutParams(
                        -2,
                        -2
                );

        hintLp.gravity =
                Gravity.TOP | Gravity.CENTER_HORIZONTAL;

        hintLp.topMargin = dp(18);
        page.addView(hint, hintLp);

        TextView close = text(
                "✕",
                20,
                "#FFFFFF",
                true
        );

        close.setGravity(Gravity.CENTER);

        close.setBackground(
                round("#66000000", 22)
        );

        close.setOnClickListener(
                view -> dialog.dismiss()
        );

        FrameLayout.LayoutParams closeLp =
                new FrameLayout.LayoutParams(
                        dp(44),
                        dp(44)
                );

        closeLp.gravity =
                Gravity.TOP | Gravity.RIGHT;

        closeLp.topMargin = dp(14);
        closeLp.rightMargin = dp(14);

        page.addView(close, closeLp);

        CustomerAppSettings.preserveArtwork(page);
        dialog.setContentView(page);

        Window window = dialog.getWindow();

        if (window != null) {
            window.setBackgroundDrawable(
                    new ColorDrawable(
                            Color.BLACK
                    )
            );

            window.setLayout(
                    -1,
                    -1
            );
        }

        dialog.setOnShowListener(ignored -> {
            Window shownWindow =
                    dialog.getWindow();

            if (shownWindow != null) {
                shownWindow.setLayout(
                        -1,
                        -1
                );
                CustomerWindowPolicy.install(shownWindow);
                CustomerWindowPolicy.status(shownWindow, Color.BLACK);
                CustomerWindowPolicy.navigation(shownWindow, Color.BLACK);
            }
        });

        dialog.show();

        final String fixed =
                CustomerChatRoomFormatter.absoluteUrl(imageUrl);

        loadingHd.setVisibility(View.GONE);
        RemoteImageLoader.loadPreserveScale(zoomImage, fixed, android.R.drawable.ic_menu_report_image);
    }

    private View emptyConversation;

    private void clearEmptyConversation() {
        if (emptyConversation!=null && emptyConversation.getParent()==messagesBox) messagesBox.removeView(emptyConversation);
        emptyConversation=null;
    }

    protected void addSystemMessage(String value) {
        TextView message = text(value, 11, "#64748B", false);
        message.setGravity(Gravity.CENTER);
        message.setPadding(dp(12), dp(10), dp(12), dp(10));
        chatStyle.theme(message, view -> view.setTextColor(chatStyle.dark() ? 0xffeef5ff : 0xff64748b));
        messagesBox.addView(message);
    }



    private void sendMessage() {
        String draft = input.getText().toString().trim();
        if (ChatPhoneNotice.detectsPhone(draft)) {
            ChatPhoneNotice.confirm(this, () -> {
                if (draft.equals(input.getText().toString().trim())) sendChatContent(draft, true);
            });
        } else sendChatContent(draft, true);
    }
    protected void sendSticker(String wire) { sendChatContent(wire, false); }
    private void sendChatContent(String message, boolean clearDraft) {
        if (readOnly || sending || uploading || chatChrome.isRecording() || !chatRequests.current()
                || (assignedOrderChat && !assignedRoomReady)) return;

        if (message.isEmpty()) return;

        if (message.length() > 1000) {
            showMessage(
                    "Pesan terlalu panjang",
                    "Maksimal 1000 karakter.",
                    false
            );
            return;
        }

        sending = true;
        syncComposer();
        final String originalMessage = message;
        final long replyId = replies.selected();
        if (secureChat != null && secureChat.sendText(message, replies.encryptedQuote(), () -> {
            if (clearDraft && message.equals(input.getText().toString().trim())) input.setText("");
            replies.clear(replyId);
        }, () -> {
            sending = false;
            syncComposer();
        })) return;
        final PendingText pending = addPendingText(originalMessage);
        if (clearDraft) input.setText("");

        chatRequests.execute("send",() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("room_id", roomId);
                payload.put("sender_type", "customer");
                payload.put("message", originalMessage);
                if(replyId>0 && !E2eeEntry.localId(replyId))payload.put("reply_to_id",replyId);
                payload.put("order_id", orderId); payload.put("order_db_id", orderDbId); payload.put("source", orderSource);

                JSONObject response = sendPayload(payload);

                chatRequests.post(mainHandler,() -> {
                    refreshPendingMessage();
                    if (response.optBoolean("success", false)) {
                        replies.clear(replyId);
                        sending = false;
                        syncComposer();
                        JSONObject sent=response.optJSONObject("chat");
                        int sentId=sent==null?0:sent.optInt("id");
                        if (pending!=null) {
                            if (response.optBoolean("contact_redacted") || sentId<=0 || displayedMessageIds.contains(sentId))
                                messagesBox.removeView(pending.root);
                            else {
                                pending.state.setText("Terkirim");
                                acknowledgedBubbles.put(sentId,pending.root);
                            }
                        }
                        if (response.optBoolean("contact_redacted")) toast("Kontak disensor. Lanjutkan percakapan di Transiva.");
                        loadMessages(false);
                    } else {
                        sending = false;
                        syncComposer();

                        if (pending != null) {
                            messagesBox.removeView(pending.root);
                        }

                        /* The original operation remains in the pending center; keep the new draft. */

                        String serverMessage = response.optString(
                                "message",
                                "Pesan gagal dikirim"
                        ).trim();

                        showMessage(
                                "Pesan belum terkirim",
                                serverMessage.isEmpty()
                                        ? "Pesan gagal dikirim. Coba lagi."
                                        : serverMessage,
                                false
                        );
                    }
                });

            } catch (Exception error) {
                final String reason = first(error.getMessage(), "Pesan gagal dikirim");
                chatRequests.post(mainHandler,() -> {
                    refreshPendingMessage();
                    sending = false;
                    syncComposer();
                    if (pending != null) messagesBox.removeView(pending.root);
                    if(error instanceof ChatNotSavedException && input.length()==0){input.setText(originalMessage);input.setSelection(input.length());}
                    showMessage("Pesan belum terkirim", reason, false);
                });
            }
        }, () -> chatRequests.post(mainHandler,() -> {resetSendControls();if(pending!=null)messagesBox.removeView(pending.root);if(input.length()==0)input.setText(originalMessage);toast("Antrean penuh. Coba kirim kembali.");}));
    }

    private void openSearch(){
        LinearLayout body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(12),dp(8),dp(12),dp(8));
        EditText query=new EditText(this);query.setSingleLine(true);query.setHint("Cari isi pesan (minimal 2 karakter)");body.addView(query);
        Button find=new Button(this);find.setAllCaps(false);find.setText("Cari");body.addView(find);
        ScrollView scroll=new ScrollView(this);LinearLayout results=new LinearLayout(this);results.setOrientation(LinearLayout.VERTICAL);scroll.addView(results);body.addView(scroll,new LinearLayout.LayoutParams(-1,dp(280)));
        android.app.AlertDialog dialog=new TransivaAlertDialogBuilder(this).setTitle("Pencarian percakapan").setView(body).setPositiveButton("Tutup",null).create();dialog.show();
        find.setOnClickListener(v->{String term=query.getText().toString().trim();if(term.length()<2){query.setError("Minimal 2 karakter");return;}results.removeAllViews();searchPage(term,0,results,dialog);});
    }
    private String chatExtrasEndpoint() throws Exception {
        return GET_CHAT_URL+"?chat_ui=1&room_id="+URLEncoder.encode(roomId,"UTF-8")
                +"&order_id="+URLEncoder.encode(orderId,"UTF-8")+"&order_db_id="+URLEncoder.encode(orderDbId,"UTF-8")
                +"&source="+URLEncoder.encode(orderSource,"UTF-8");
    }
    private String searchEndpoint() throws Exception {return ApiConfig.server("search_chat.php")+"?room_id="+URLEncoder.encode(roomId,"UTF-8")+"&source="+URLEncoder.encode(orderSource,"UTF-8")+"&order_id="+URLEncoder.encode(orderId,"UTF-8")+"&order_db_id="+URLEncoder.encode(orderDbId,"UTF-8");}
    private void searchPage(String term,int before,LinearLayout results,android.app.AlertDialog dialog){
        chatRequests.execute("search",()->{
            try{JSONObject response=CustomerMessageApi.get(searchEndpoint()+"&q="+URLEncoder.encode(term,"UTF-8")+"&before_id="+before,chatRequests.session());
                chatRequests.post(mainHandler,()->{if(!dialog.isShowing())return;
                    if(!response.optBoolean("success")){toast(response.optString("message"));return;}
                    JSONArray rows=response.optJSONArray("results");if(rows==null||rows.length()==0){TextView empty=new TextView(this);empty.setText("Tidak ada hasil.");results.addView(empty);return;}
                    for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row==null)continue;Button item=new Button(this);item.setAllCaps(false);item.setText(row.optString("created_at")+" • "+row.optString("sender_type")+"\n"+row.optString("message"));results.addView(item);item.setOnClickListener(v->{dialog.dismiss();jumpToMessage(row.optInt("id"));});}
                    if(response.optBoolean("has_more")){Button more=new Button(this);more.setAllCaps(false);more.setText("Hasil berikutnya");results.addView(more);more.setOnClickListener(v->{results.removeView(more);searchPage(term,response.optInt("next_before_id"),results,dialog);});}
                });
            }catch(Exception e){chatRequests.post(mainHandler,()->toast("Pencarian belum tersedia. Coba kembali."));}
        },()->chatRequests.post(mainHandler,()->toast("Antrean penuh. Coba kembali.")));
    }
    private void jumpToMessage(int id){
        searchFocus=true;
        chatRequests.execute("read",()->{
            try{JSONObject response=CustomerMessageApi.get(searchEndpoint()+"&target_id="+id,chatRequests.session());
                chatRequests.post(mainHandler,()->{if(!response.optBoolean("success")){searchFocus=false;toast(response.optString("message"));return;}
                    handleResponse(response,true);
                    chatRequests.postDelayed(mainHandler,()->{View target=messageViews.get(id);if(target!=null){messagesScroll.smoothScrollTo(0,target.getTop());target.setBackgroundColor(0xffe0efff);chatRequests.postDelayed(mainHandler,()->target.setBackgroundColor(android.graphics.Color.TRANSPARENT),2200);}searchFocus=false;},120);
                });
            }catch(Exception e){chatRequests.post(mainHandler,()->{searchFocus=false;toast("Pesan belum dapat dibuka.");});}
        },()->chatRequests.post(mainHandler,()->{searchFocus=false;toast("Antrean penuh. Coba kembali.");}));
    }

    private void scrollBottom() {
        ChatRoomUi.followLatest(messagesScroll);
    }









    private Button primaryButton(String value) {
        Button button = new Button(this);
        button.setText(value);
        button.setAllCaps(false);
        button.setTextSize(11);
        button.setTextColor(Color.WHITE);
        button.setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
        );

        button.setBackground(
                gradient(
                        "#086BFF",
                        "#2EA2FF",
                        13
                )
        );

        return button;
    }

    private TextView text(
            String value,
            int size,
            String color,
            boolean bold
    ) {
        TextView view = new TextView(this);
        view.setText(value == null ? "" : value);
        view.setTextSize(size);
        view.setTextColor(Color.parseColor(color));
        view.setIncludeFontPadding(false);

        if (bold) {
            view.setTypeface(
                    Typeface.DEFAULT,
                    Typeface.BOLD
            );
        }

        return view;
    }

    private GradientDrawable round(
            String color,
            int radius
    ) {
        GradientDrawable drawable =
                new GradientDrawable();

        drawable.setColor(Color.parseColor(color));
        drawable.setCornerRadius(dp(radius));

        return drawable;
    }

    private GradientDrawable roundStroke(
            String fill,
            String stroke,
            int radius,
            int width
    ) {
        GradientDrawable drawable =
                round(fill, radius);

        drawable.setStroke(
                dp(width),
                Color.parseColor(stroke)
        );

        return drawable;
    }

    private GradientDrawable gradient(
            String start,
            String end,
            int radius
    ) {
        GradientDrawable drawable =
                new GradientDrawable(
                        GradientDrawable.Orientation.LEFT_RIGHT,
                        new int[]{
                                Color.parseColor(start),
                                Color.parseColor(end)
                        }
                );

        drawable.setCornerRadius(dp(radius));

        return drawable;
    }

    private int dp(int value) {
        return CustomerUiPrimitives.dp(this, value);
    }

    private String first(String... values) {
        return CustomerCommonFormatters.firstBasic(values);
    }

    private void showMessage(
            String title,
            String message,
            boolean finishAfter
    ) {
        new TransivaAlertDialogBuilder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(
                        "OK",
                        (dialog, which) -> {
                            if (finishAfter) {
                                finish();
                            }
                        }
                )
                .show();
    }

    private void toast(String message) {
        Toast.makeText(
                this,
                message,
                Toast.LENGTH_SHORT
        ).show();
    }

    private final android.content.BroadcastReceiver chatPushRefresh = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context context, android.content.Intent intent) {
            if (FreshChatPush.sameRoom(roomId, intent.getStringExtra("room_id"))) loadMessages(false);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        if (simpelPanel != null) simpelPanel.resume();
        androidx.core.content.ContextCompat.registerReceiver(this, chatPushRefresh,
                new android.content.IntentFilter(FreshChatPush.ACTION_ROOM_CHANGED),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
        if (chatStability != null) chatStability.onResume();
        featureRuntime.onResume();
        chatVisible = true;
        if (openSimpelFeedback()) return;
        readVisibilityGeneration++;
        focusedSinceElapsedMs = hasWindowFocus()
                ? SystemClock.elapsedRealtime() : 0L;
        CustomerAppSettings.apply(this);

        CustomerChatNotificationPoller.setOpenRoom(roomId);
        mainHandler.removeCallbacks(refreshRunnable);
        if (!readOnly) {
            loadMessages(false);
            if (lastId > 0) {
                scheduleMessagesReadThrough(lastId);
            }
            chatRequests.postDelayed(mainHandler,refreshRunnable, CustomerPerformanceManager.polling(this, REFRESH_MS));
        }
    }

    @Override
    protected void onPause() {
        if (simpelPanel != null) simpelPanel.pause();
        unregisterReceiver(chatPushRefresh);
        if (stickerDialog != null) { stickerDialog.dismiss(); stickerDialog = null; }
        if (chatStability != null) chatStability.onPause();
        chatVisible = false;
        readVisibilityGeneration++;
        focusedSinceElapsedMs = 0L;
        mainHandler.removeCallbacks(refreshRunnable);
        mainHandler.removeCallbacks(readReceiptRunnable);
        CustomerChatNotificationPoller.clearOpenRoom(roomId);
        ChatVoiceNote.release(this);
        featureRuntime.onPause();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (courierPanel != null) courierPanel.save(out);
        out.putString("simpel.completed_id",completedSimpelId);
        out.putString("simpel.completed_source",completedSimpelSource);
        if (simpelPanel != null) simpelPanel.save(out);
    }

    @Override
    protected void onDestroy() {
        if (courierPanel != null) courierPanel.dispose();
        if (simpelPanel != null) simpelPanel.close();
        if (chatStability != null) chatStability.destroy();
        if(chatRequests!=null)chatRequests.close();
        featureRuntime.destroy();
        ChatVoiceNote.release(this);
        destroyed = true;
        CustomerChatNotificationPoller.clearOpenRoom(roomId);
        mainHandler.removeCallbacks(readReceiptRunnable);
        mainHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

}
