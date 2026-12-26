package com.transiva.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.UUID;
import java.util.ArrayList;

public final class TivaSimpelActivity extends CustomerAdaptiveActivity {
    static final String EXTRA_DRAFT="tiva_draft";
    private static final int MAX_CART_LINES=10;
    private static final int PICKUP=721, DELIVERY=722, STOP=723;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final CustomerLifecycleNetworkScope network=new CustomerLifecycleNetworkScope();
    private final Runnable poll=this::checkContact;
    private final JSONArray options=new JSONArray();
    private LinearLayout messages, actions;
    private ScrollView scroll;
    private Button cartDock, checkoutDock;
    private LinearLayout foodDock;
    private LinearLayout cartDialogItems;
    private boolean driverBusy;
    private String kind="", detail="", contact="", key=UUID.randomUUID().toString();
    private String status="", problem="", menuSearch="";
    private JSONObject acceptedContact;
    private boolean typing, reviewFood;
    private int typingGeneration, requestGeneration;
    private boolean writingContact, serviceMenu, returningFromChat;
    private int editingStop=-1;
    private JSONArray stops=new JSONArray();
    private JSONObject stopPricing;
    private boolean stopPolicyChecked;
    private java.util.Set<String> shownBubbles=new java.util.HashSet<>();
    private final java.util.Set<String> currentBubbles=new java.util.HashSet<>();
    private JSONArray foodCart=new JSONArray();
    private JSONObject pickup, delivery, restaurant, foodQuote, routeQuote;
    private String receiverName="", receiverPhone="";
    private long quotedAt;
    private String routeQuoteKey="";
    private String routeQuoteKey(){return kind+"|"+driver+"|"+lat+"|"+lng+"|"+String.valueOf(pickup)+"|"+String.valueOf(delivery)+"|"+String.valueOf(stops);}
    private int driver, nextOffset;
    private double lat,lng;
    private String driverName;
    private boolean choosingGroupPoint;
    private TextView driverIdentity;
    private boolean checkingDrivers;
    private boolean more, loading, visible, opened;
    private CustomerTripAppreciation completion;
    private static final String COMPLETED_ORDER="tiva.completed_order";

    static void showCompleted(android.app.Activity activity,String orderId,String source,
                              String name,String photo) {
        if (orderId.isEmpty() || activity.isFinishing() || activity.isDestroyed()) return;
        CustomerOrderBreadcrumbs.state(orderId,"finished",source);
        android.content.SharedPreferences prefs=activity.getSharedPreferences("transiva",MODE_PRIVATE);
        if (orderId.equals(prefs.getString("active_order_id",""))) {
            prefs.edit().remove("active_order_id").remove("active_order_status").remove("active_order_type")
                    .remove("active_service_name").remove("active_order_price").remove("active_order_source")
                    .remove("pickup_lat").remove("pickup_lng").remove("delivery_lat").remove("delivery_lng")
                    .remove("active_driver_type").apply();
            activity.stopService(new Intent(activity,TripGuardianService.class));
            activity.stopService(new Intent(activity,AudioProtectService.class));
        }
        activity.startActivity(new Intent(activity,TivaSimpelActivity.class)
                .putExtra(COMPLETED_ORDER,orderId).putExtra("source",source)
                .putExtra("driver_name",name).putExtra("driver_photo",photo));
        activity.finish();
    }

    private void showCompletion(String orderId) {
        LinearLayout page=new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        TextView heading=label("Tiva AI  ·  Trans Simpel",16,"#FFFFFF",true);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setPadding(dp(18),0,dp(18),0);
        heading.setBackgroundColor(0xFF1359C0);
        page.addView(heading,new LinearLayout.LayoutParams(-1,dp(54)));
        setContentView(page);
        completion=new CustomerTripAppreciation(this,orderId,getIntent().getStringExtra("source"),
                new JSONObject(),new JSONObject(),getIntent().getStringExtra("driver_name"),
                getIntent().getStringExtra("driver_photo"),page,this::goToDashboard);
    }

    private void goToDashboard() {
        startActivity(new Intent(this,CustomerDashboardActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String completed=getIntent().getStringExtra(COMPLETED_ORDER);
        if (completed!=null && !completed.isEmpty()) {
            registerCustomBackNavigation();
            showCompletion(completed);
            return;
        }
        driver=getIntent().getIntExtra("driver_id",0);
        driverBusy=getIntent().getBooleanExtra("driver_busy",false);
        driverName=CallPeerIdentity.first(getIntent().getStringExtra("driver_name"),"driver pilihanmu");
        lat=getIntent().getDoubleExtra("lat",0);
        lng=getIntent().getDoubleExtra("lng",0);
        if (driver<=0 || lat==0 || lng==0) { finish();return; }
        Bundle draft=state==null?getIntent().getBundleExtra(EXTRA_DRAFT):state;
        if (draft!=null) restoreDraft(draft);
        if (state!=null) {
            driver=state.getInt("tiva.selected_driver",driver);
            driverName=state.getString("tiva.selected_driver_name",driverName);
            choosingGroupPoint=state.getBoolean("tiva.group_point");
            driverBusy=state.getBoolean("tiva.driver_busy",driverBusy);
            contact=state.getString("tiva.contact","");
            opened=state.getBoolean("tiva.opened");
            serviceMenu=state.getBoolean("tiva.service_menu");
            returningFromChat=state.getBoolean("tiva.returning_from_chat");
            editingStop=state.getInt("tiva.editing_stop",-1);
            acceptedContact=parse(state,"tiva.accepted_contact");
            contactState=state.getString("tiva.contact_state","");
            status=state.getString("tiva.status","");
            key=state.getString("tiva.key",key);
        }
        registerCustomBackNavigation();
        buildScreen();
        render();
    }

    @Override public void onBackPressed() {
        if (completion!=null) {
            if (!completion.isBusy()) goToDashboard();
            return;
        }
        if (writingContact) return;
        if (serviceMenu || (kind.isEmpty() && !typing)) {
            finish();
            return;
        }
        if (contact.isEmpty()) reset();
        else {
            serviceMenu=true;
            render();
        }
    }

    private void buildScreen() {
        LinearLayout page=new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0xFFF2F6FC);
        LinearLayout header=new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(6),dp(5),dp(14),dp(5));
        header.setBackgroundColor(0xFFFFFFFF);
        header.setElevation(dp(2));
        Button back=button("‹",this::onBackPressed);
        back.setBackgroundColor(0x00000000);
        back.setTextColor(0xFF10294A);
        back.setTextSize(28);
        back.setContentDescription("Kembali");
        header.addView(back,new LinearLayout.LayoutParams(dp(48),dp(48)));
        ImageView avatar=new ImageView(this);
        avatar.setImageResource(R.drawable.tiva_ai_avatar);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatar.setBackground(CustomerUiPrimitives.round("#E9F3FF",dp(24)));
        avatar.setClipToOutline(true);
        header.addView(avatar,new LinearLayout.LayoutParams(dp(40),dp(40)));
        LinearLayout identity=new LinearLayout(this);
        identity.setOrientation(LinearLayout.VERTICAL);
        identity.setPadding(dp(10),0,0,0);
        identity.addView(label("Tiva AI",18,"#10294A",true));
        driverIdentity=label("Trans Simpel · "+driverName,12,"#48637F",false);
        identity.addView(driverIdentity);
        header.addView(identity,new LinearLayout.LayoutParams(0,-2,1));
        page.addView(header);
        scroll=new ScrollView(this);
        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(14),dp(12),dp(14),dp(18));
        messages=new LinearLayout(this);
        messages.setOrientation(LinearLayout.VERTICAL);
        actions=new LinearLayout(this);
        actions.setOrientation(LinearLayout.VERTICAL);
        body.addView(messages);
        body.addView(actions);
        scroll.addView(body);
        page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        foodDock=new LinearLayout(this);
        boolean stack=getResources().getConfiguration().screenWidthDp<340
                || getResources().getConfiguration().fontScale>=1.3f;
        foodDock.setOrientation(stack?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        foodDock.setGravity(Gravity.CENTER_VERTICAL);
        foodDock.setPadding(dp(6),dp(6),dp(6),dp(6));
        foodDock.setBackground(CustomerUiPrimitives.roundStroke(this,"#FFFFFF","#CBDEF4",dp(16),1));
        cartDock=button("Keranjang",this::openCart);
        TivaActionStyle.apply(this,cartDock,0xff17483d,0xff117254,R.drawable.ic_food_cart_premium);
        checkoutDock=button("Checkout",this::beginFoodCheckout);
        TivaActionStyle.apply(this,checkoutDock,0xff153eac,0xff0766c5,R.drawable.tiva_service_food_3d);
        foodDock.addView(cartDock,new LinearLayout.LayoutParams(stack?-1:0,-2,stack?0:1.25f));
        LinearLayout.LayoutParams next=new LinearLayout.LayoutParams(stack?-1:0,-2,stack?0:1f);
        if (stack) next.topMargin=dp(5); else next.setMarginStart(dp(6));
        foodDock.addView(checkoutDock,next);
        LinearLayout.LayoutParams dockParams=new LinearLayout.LayoutParams(-1,-2);
        dockParams.setMargins(dp(12),dp(3),dp(12),dp(7));
        page.addView(foodDock,dockParams);
        setContentView(page);
        CustomerAppSettings.apply(this);
    }

    @Override protected void onResume() {
        super.onResume();
        if (completion!=null) return;
        visible=true;
        if (returningFromChat) {
            returningFromChat=false;
            serviceMenu=true;
            render();
        }
        if (!contact.isEmpty()) checkContact();
        else if ("food".equals(kind) && reviewFood && delivery!=null && foodQuote==null && !typing && problem.isEmpty()) quoteFood();
        else if (requiresRouteReview() && pickup!=null && delivery!=null && routeQuote==null
                && contact.isEmpty() && !typing && problem.isEmpty()) quoteRoute();
        else if (needsRideStopPolicy() && !stopPolicyChecked && !typing) loadRideStopPolicy();
        else if ("food".equals(kind) && !reviewFood && options.length()==0 && !loading && problem.isEmpty()) {
            loadFood(restaurant==null?0:restaurant.optInt("id"),0);
        }
    }

    @Override protected void onPause() {
        visible=false;
        main.removeCallbacks(poll);
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (completion!=null) completion.dismiss();
        main.removeCallbacksAndMessages(null);
        network.destroy();
        super.onDestroy();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (completion!=null) return;
        saveDraft(out);
        out.putInt("tiva.selected_driver",driver);
        out.putString("tiva.selected_driver_name",driverName);
        out.putBoolean("tiva.group_point",choosingGroupPoint);
        out.putBoolean("tiva.driver_busy",driverBusy);
        out.putString("tiva.contact",contact);
        out.putBoolean("tiva.opened",opened);
        out.putBoolean("tiva.service_menu",serviceMenu);
        out.putBoolean("tiva.returning_from_chat",returningFromChat);
        out.putInt("tiva.editing_stop",editingStop);
        save(out,"tiva.accepted_contact",acceptedContact);
        out.putString("tiva.contact_state",contactState);
        out.putString("tiva.status",status);
        out.putString("tiva.key",key);
    }

    private void saveDraft(Bundle out) {
        out.putString("tiva.kind",kind);
        out.putString("tiva.detail",detail);
        out.putString("tiva.receiver_name",receiverName);
        out.putString("tiva.receiver_phone",receiverPhone);
        out.putString("tiva.menu_search",menuSearch);
        out.putString("tiva.cart",foodCart.toString());
        out.putString("tiva.stops",stops.toString());
        out.putBoolean("tiva.review",reviewFood);
        save(out,"tiva.pickup",pickup);
        save(out,"tiva.delivery",delivery);
        save(out,"tiva.stop_pricing",stopPricing);
        save(out,"tiva.restaurant",restaurant);
    }

    private void restoreDraft(Bundle draft) {
        kind=draft.getString("tiva.kind","");
        detail=draft.getString("tiva.detail","");
        receiverName=draft.getString("tiva.receiver_name","");
        receiverPhone=draft.getString("tiva.receiver_phone","");
        menuSearch=draft.getString("tiva.menu_search","");
        pickup=parse(draft,"tiva.pickup");
        delivery=parse(draft,"tiva.delivery");
        stopPricing=parse(draft,"tiva.stop_pricing");
        stopPolicyChecked=stopPricing!=null;
        restaurant=parse(draft,"tiva.restaurant");
        try { foodCart=new JSONArray(draft.getString("tiva.cart","[]")); }
        catch (org.json.JSONException ignored) { foodCart=new JSONArray(); }
        for (int i=0;i<foodCart.length();i++) {
            JSONObject line=foodCart.optJSONObject(i);
            if (line!=null && !line.has("restaurant_id") && restaurant!=null) tagCartLine(line);
        }
        try { stops=new JSONArray(draft.getString("tiva.stops","[]")); }
        catch (org.json.JSONException ignored) { stops=new JSONArray(); }
        reviewFood=foodCart.length()>0 && draft.getBoolean("tiva.review");
    }

    private void chooseAnotherDriver() {
        Bundle draft=new Bundle();
        saveDraft(draft);
        setResult(RESULT_OK,new Intent().putExtra(EXTRA_DRAFT,draft));
        finish();
    }

    private static void save(Bundle state,String name,JSONObject value) {
        if (value!=null) state.putString(name,value.toString());
    }

    private static JSONObject parse(Bundle state,String name) {
        try { return new JSONObject(state.getString(name,"")); }
        catch (org.json.JSONException ignored) { return null; }
    }

    private void render() {
        currentBubbles.clear();
        renderContent();
        shownBubbles=new java.util.HashSet<>(currentBubbles);
    }

    private void renderContent() {
        messages.removeAllViews();
        actions.removeAllViews();
        updateCartDock();
        if (serviceMenu) foodDock.setVisibility(View.GONE);
        bubble("Hai! Mau kubantu pesan apa?",false);
        if (serviceMenu || kind.isEmpty()) {
            if (!contact.isEmpty()) {
                addPrimary(terminal()?"Lihat permintaan terakhir":"Lihat permintaan aktif",()->{
                    serviceMenu=false;
                    render();
                });
            }
            if (driverBusy) {
                bubble("Driver sedang sibuk. Ojek dan Belanja bisa masuk antrean setelah driver menyetujui permintaan dan kamu memesan.",false);
                serviceRow("ride","Pesan ojek",R.drawable.tiva_service_ride_3d,
                        "shop","Belanja",R.drawable.tiva_service_shop_3d);
            } else {
                serviceRow("food","Pesan makan",R.drawable.tiva_service_food_3d,
                        "ride","Pesan ojek",R.drawable.tiva_service_ride_3d);
                serviceRow("send","Kirim barang",R.drawable.tiva_service_send_3d,
                        "shop","Belanja",R.drawable.tiva_service_shop_3d);
            }
            scroll.scrollTo(0,0);
            return;
        }
        bubble(question(kind),true);
        if ("food".equals(kind)) {
            if (!reviewFood) {
                if (!loading && restaurant == null && menuSearch.isEmpty() && options.length() > 0) {
                    bubble("Ini restoran di sekitarmu.", false);
                }
                foodControls();
                return;
            }
            int selectedStores = cartStores().size();
            if (delivery==null || selectedStores!=1 || !contact.isEmpty()) showCart(contact.isEmpty() && !loading);
            if (selectedStores > 1 && contact.isEmpty()) {
                boolean groupAvailable = FoodDeliveryChoice.supportsGroup(selectedStores);
                bubble(groupAvailable ? "Pilih cara mengantar pesanan dari beberapa toko."
                        : FoodDeliveryChoice.STORE_LIMIT_HINT,false);
                if (!loading) {
                    if (groupAvailable) {
                        addPrimary(FoodDeliveryChoice.GROUP_LABEL,this::openGroupFood);
                        addAction(FoodDeliveryChoice.SPLIT_LABEL,this::confirmSplitDelivery);
                        addStyledAction("Bandingkan pengantaran",TivaActionStyle.Role.REVIEW,this::compareGroupFood);
                    } else addPrimary(FoodDeliveryChoice.SPLIT_LABEL,this::confirmSplitDelivery);
                    addStyledAction("Lacak pesanan gabungan",TivaActionStyle.Role.REVIEW,()->startActivity(new Intent(this,FoodGroupActivity.class)));
                }
                addStyledAction("Lanjut pilih menu",TivaActionStyle.Role.CART,this::editCart);
                return;
            }
            if (foodCart.length()==0 && contact.isEmpty()) {
                addStyledAction("Pilih menu",TivaActionStyle.Role.CART,this::editCart);
                return;
            }
            if (delivery==null) bubble("Mau diantar ke mana?",false);
        } else {
            boolean cargo=!"ride".equals(kind);
            if (cargo) {
                bubble("shop".equals(kind)?"Mau belanja apa? Tulis daftar belanjanya, ya.":"Barang apa yang mau kamu kirim?",false);
                if (detail.isEmpty()) { detailControls();return; }
                bubble(detail,true);
            }
            bubble("shop".equals(kind)?"Belanjanya di mana?":("send".equals(kind)?"Barangnya diambil dari mana?":"Siap! Kamu mau dijemput di mana?"),false);
            if (pickup==null) {
                addPointAction("shop".equals(kind)?"Ambil lokasi toko":"Ambil lokasi jemput",TivaPointStyle.PICKUP,()->pick(PICKUP));
                addStyledAction("Kembali ke layanan",TivaActionStyle.Role.BACK,this::reset);
                return;
            }
            bubble(pickup.optString("address"),true);
            if ("ride".equals(kind)) {
                for (int i=0; i<stops.length(); i++) {
                    JSONObject stop=stops.optJSONObject(i);
                    if (stop!=null) bubble("Singgah "+(i+1)+" · "+TivaSimpelReviewCard.shortAddress(stop.optString("address")),true);
                }
                if (delivery==null) {
                    showRideNextStep();
                    return;
                }
            } else bubble("Sudah aku catat. Mau diantar ke mana?",false);
        }
        if (delivery==null) {
            addPointAction("Tentukan alamat pengantaran",TivaPointStyle.DELIVERY,()->pick(DELIVERY));
            if ("food".equals(kind)) addStyledAction("Ubah keranjang",TivaActionStyle.Role.CART,this::editCart);
            addStyledAction("Kembali ke layanan",TivaActionStyle.Role.BACK,this::reset);
        } else {
            bubble(delivery.optString("address"),true);
            if (status.isEmpty() && problem.isEmpty() && contact.isEmpty() && !loading) {
                bubble("Cek dulu "+("ride".equals(kind)?"rutenya":"rinciannya")+", ya.",false);
            }
            if (!status.isEmpty()) bubble(status,false);
            if (!problem.isEmpty()) bubble(problem,false);
            if (contact.isEmpty() && "food".equals(kind)) addFoodSummary();
            if (contact.isEmpty() && requiresRouteReview()) renderReview(true);
            if (contact.isEmpty() && !loading) {
                if ("food".equals(kind) && foodQuote==null) addStyledAction("Hitung subtotal dan ongkir",TivaActionStyle.Role.REVIEW,this::quoteFood);
                else if (requiresRouteReview() && routeQuote==null) addStyledAction("Hitung estimasi ongkir",TivaActionStyle.Role.REVIEW,this::quoteRoute);
                else if ("send".equals(kind) && receiverPhone.isEmpty()) addPrimary("Isi penerima paket",this::askRecipient);
                else {
                    if(routeQuote!=null&&routeQuote.optBoolean("route_local_retry_pending"))
                        addStyledAction("Periksa ulang jalur lokal",TivaActionStyle.Role.REVIEW,this::quoteRoute);
                    addStyledAction("Kirim ke "+driverName,TivaActionStyle.Role.SEND,this::submit);
                }
                addServiceBack();
            }
            if (acceptedContact!=null) addStyledAction("Buka chat driver",TivaActionStyle.Role.CHAT,this::openDriverChat);
            else if (!contact.isEmpty() && !terminal()) addStyledAction("Batalkan permintaan",TivaActionStyle.Role.CANCEL,this::cancel);
            if (terminal()) {
                if (!"cancelled".equals(contactState)) addStyledAction("Sarankan driver terdekat",TivaActionStyle.Role.SEARCH,this::recommendDrivers);
                addStyledAction("Lihat semua driver",TivaActionStyle.Role.SEARCH,this::chooseAnotherDriver);
            }
        }
        scroll.post(()->scroll.smoothScrollTo(0,actions.getBottom()+dp(12)));
    }

    private static String question(String type) {
        switch (type) {
            case "food":return "Mau pesan makanan.";
            case "ride":return "Mau pesan ojek?";
            case "send":return "Mau kirim barang?";
            default:return "Mau belanja?";
        }
    }

    private void selectKind(String type) {
        if (terminal()) {
            contact="";
            contactState="";
            reset();
        }
        serviceMenu=false;
        kind=type;
        if ("food".equals(type)) loadFood(0,0);
        else render();
    }

    private void reset() {
        if (writingContact || !contact.isEmpty()) return;
        requestGeneration++;
        typingGeneration++;
        typing=false;
        loading=false;
        checkingDrivers=false;
        serviceMenu=true;
        editingStop=-1;
        stops=new JSONArray();
        stopPricing=null;
        stopPolicyChecked=false;
        kind="";detail="";problem="";status="";menuSearch="";
        receiverName="";receiverPhone="";quotedAt=0;
        restaurant=null;pickup=null;delivery=null;more=false;reviewFood=false;
        foodCart=new JSONArray();
        foodQuote=null;
        routeQuote=null;
        clearOptions();
        key=UUID.randomUUID().toString();
        render();
    }

    private void foodControls() {
        if (restaurant!=null) bubble("Kamu pilih "+restaurant.optString("name")+". Mau pesan menu apa?",false);
        if (loading) { bubble("Lagi memuat pilihan…",false);return; }
        if (restaurant==null) {
            addMenuSearch();
            if (!menuSearch.isEmpty()) addStyledAction("Hapus pencarian",TivaActionStyle.Role.SEARCH,()->{menuSearch="";loadFood(0,0);});
        }
        boolean searching=restaurant==null && !menuSearch.isEmpty();
        if (options.length()==0 && problem.isEmpty()) bubble(searching
                ? "Belum ada menu yang cocok pada halaman ini."
                : restaurant==null
                ?"Belum ada restoran yang tersedia di halaman ini.":"Menu di sini lagi kosong.",false);
        LinearLayout restaurants = null;
        if (options.length()>0) {
            TextView heading=label(searching?"Hasil untuk "+menuSearch:restaurant==null?"Restoran sekitar":"Menu "+restaurant.optString("name"),19,"#10294A",true);
            heading.setPadding(0,dp(6),0,dp(3));
            actions.addView(heading);
            if (!searching && restaurant == null) {
                restaurants = new LinearLayout(this);
                restaurants.setOrientation(LinearLayout.VERTICAL);
                restaurants.setBackground(CustomerUiPrimitives.roundStroke(this, "#FFFFFF", "#D8E8F8", dp(15), 1));
                restaurants.setClipToOutline(true);
                LinearLayout.LayoutParams panel = new LinearLayout.LayoutParams(-1, -2);
                panel.setMargins(0, dp(4), 0, dp(5));
                actions.addView(restaurants, panel);
            }
        }
        for (int i=0;i<options.length();i++) {
            JSONObject item=options.optJSONObject(i);
            if (item==null) continue;
            if (searching) {
                JSONObject store=item.optJSONObject("restaurant");
                if (store==null) continue;
                addFoodCard(null,item,store.optString("name")+" · "+menuPrice(item),
                        R.drawable.tiva_service_food_3d,()->{
                    restaurant=store;
                    clearOptions();
                    more=false;
                    startMenu(item);
                    loadFood(store.optInt("id"),0);
                });
            } else if (restaurant==null) {
                String distance=String.format(new java.util.Locale("id","ID"),"%.1f km",item.optDouble("distance_km",0));
                addFoodCard(restaurants,item,distance,R.drawable.tiva_service_food_3d,()->{
                    restaurant=item;
                    showTyping(()->loadFood(item.optInt("id"),0));
                });
            } else {
                addFoodCard(null,item,menuPrice(item),R.drawable.tiva_service_food_3d,()->startMenu(item));
            }
        }
        int restaurantId=restaurant==null?0:restaurant.optInt("id");
        if (more) addStyledAction("Tampilkan lainnya",TivaActionStyle.Role.SEARCH,()->loadFood(restaurantId,nextOffset));
        if (!problem.isEmpty()) addStyledAction("Muat ulang",TivaActionStyle.Role.SEARCH,()->loadFood(restaurantId,0));
        if (restaurant!=null) addStyledAction("Pilih restoran lain",TivaActionStyle.Role.RESTAURANT,this::changeRestaurant);
        addStyledAction("Kembali ke layanan",TivaActionStyle.Role.BACK,this::reset);
    }

    private void addMenuSearch() {
        LinearLayout searchRow = new LinearLayout(this);
        boolean stack = getResources().getConfiguration().screenWidthDp < 330
                || getResources().getConfiguration().fontScale > 1.25f;
        searchRow.setOrientation(stack ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.setPadding(dp(4), dp(3), dp(4), dp(3));
        searchRow.setBackground(CustomerUiPrimitives.roundStroke(this, "#FFFFFF", "#B9D3EF", dp(14), 1));

        EditText query = new EditText(this);
        query.setSingleLine(true);
        query.setHint("Contoh: bakso");
        query.setText(menuSearch);
        query.setTextSize(14);
        query.setTextColor(0xFF10294A);
        query.setHintTextColor(0xFF596F88);
        query.setPadding(dp(9), dp(4), dp(7), dp(4));
        query.setMinHeight(dp(48));
        query.setBackground(null);
        query.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_smart_search, 0, 0, 0);
        query.setCompoundDrawablePadding(dp(6));
        query.setFilters(new InputFilter[]{new InputFilter.LengthFilter(60)});
        query.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        searchRow.addView(query, new LinearLayout.LayoutParams(stack ? -1 : 0, -2, stack ? 0 : 1));

        Runnable search = () -> {
            android.view.inputmethod.InputMethodManager keyboard =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(query.getWindowToken(), 0);
            menuSearch = query.getText().toString().trim();
            loadFood(0, 0);
        };
        query.setOnEditorActionListener((view, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return false;
            search.run();
            return true;
        });
        Button submit = button("Cari menu", search);
        submit.setTextSize(13);
        TivaActionStyle.apply(this,submit,0xff153eac,0xff0766c5,0);
        searchRow.addView(submit, new LinearLayout.LayoutParams(stack ? -1 : -2, -2));
        actions.addView(searchRow, new LinearLayout.LayoutParams(-1, -2));
    }

    private String menuPrice(JSONObject item) {
        long price=item.optLong("price");
        String cost=price>0?"Rp "+java.text.NumberFormat.getIntegerInstance(new java.util.Locale("id","ID")).format(price):"";
        if (!item.optBoolean("requires_topping")) return cost;
        return cost.isEmpty()?"Pilih topping":"Mulai "+cost+" · pilih topping";
    }

    private LinearLayout detailCard(LinearLayout parent,String title,String color) {
        LinearLayout card=new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12),dp(9),dp(12),dp(9));
        card.setBackground(CustomerUiPrimitives.roundStroke(this,color,"#CDE0F5",dp(16),1));
        card.addView(label(title,16,"#153A60",true));
        LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(-1,-2);
        gap.bottomMargin=dp(7);
        parent.addView(card,gap);
        return card;
    }

    private void showCart(boolean editable) {
        LinearLayout card=detailCard(messages,"Ringkasan keranjang","#FFFFFF");
        renderCartRows(card, editable);
    }

    private void updateCartDock() {
        if (cartDock == null) return;
        foodDock.setVisibility("food".equals(kind) && !reviewFood && !serviceMenu && contact.isEmpty()
                && (restaurant != null || foodCart.length()>0) ? View.VISIBLE : View.GONE);
        int portions=0;
        long subtotal=0;
        boolean priced=true;
        for (int i=0;i<foodCart.length();i++) {
            JSONObject line=foodCart.optJSONObject(i);
            if (line==null) continue;
            portions+=line.optInt("qty");
            subtotal+=line.optInt("qty")*line.optLong("menu_unit_price");
            priced&=line.has("menu_unit_price");
        }
        String price=priced && portions>0?" · "+TivaFoodMenuDialog.money(subtotal):"";
                cartDock.setText(portions==0?"Keranjang kosong":"Keranjang ("+portions+")"+(price.isEmpty()?"":"\n"+TivaFoodMenuDialog.money(subtotal)));
        cartDock.setContentDescription("Keranjang · "+portions+" porsi"+price);
        boolean ready=portions>0 && !loading && !typing;
        cartDock.setEnabled(ready);
        checkoutDock.setEnabled(ready);
        cartDock.setAlpha(ready?1f:.62f);
        checkoutDock.setAlpha(ready?1f:.62f);
    }

    private void openCart() {
        if (loading || foodCart.length()==0) return;
        ScrollView list=new ScrollView(this);
        LinearLayout items=new LinearLayout(this);
        items.setOrientation(LinearLayout.VERTICAL);
        items.setPadding(dp(16),dp(6),dp(16),dp(10));
        list.addView(items);
        cartDialogItems=items;
        renderCartRows(items,true);
        AlertDialog dialog=new TransivaAlertDialogBuilder(this).setTitle("Keranjang")
                .setView(list).setNegativeButton("Pilih menu",null)
                .setPositiveButton("Checkout",(d,w)->beginFoodCheckout()).create();
        dialog.setOnDismissListener(d->cartDialogItems=null);
        dialog.show();
        TivaActionStyle.apply(this,dialog.getButton(AlertDialog.BUTTON_POSITIVE),0xff153eac,0xff0766c5,0);
    }

    private void beginFoodCheckout() {
        if (loading || typing || foodCart.length()==0 || !contact.isEmpty()) return;
        reviewFood=true;
        if (delivery==null || cartStores().size()!=1) render(); else quoteFood();
    }

    private void renderCartRows(LinearLayout card, boolean editable) {
        if (foodCart.length()==0) card.addView(label("Belum ada menu.",14,"#173A60",false));
        int previousStore = -1;
        for (int i=0;i<foodCart.length();i++) {
            JSONObject line=foodCart.optJSONObject(i);
            if (line==null) continue;
            int store = line.optInt("restaurant_id");
            if (store != previousStore) {
                card.addView(label(line.optString("restaurant_name","Restoran"),13,"#075ACB",true));
                previousStore = store;
            }
            int position=i;
            LinearLayout row=new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0,dp(4),0,dp(3));
            String copy=cartLabel(line);
            if (line.has("menu_unit_price")) copy+="\n"+TivaFoodMenuDialog.money(
                    line.optLong("menu_unit_price")*line.optInt("qty"));
            row.addView(label(copy,14,"#173A60",true),new LinearLayout.LayoutParams(0,-2,1));
            if (editable) {
                Button minus=button("−",()->changeQuantity(position,-1));
                minus.setContentDescription((line.optInt("qty")==1?"Hapus ":"Kurangi ")+line.optString("name"));
                Button plus=button("+",()->changeQuantity(position,1));
                plus.setContentDescription("Tambah "+line.optString("name"));
                plus.setEnabled(canIncrease(line));
                TivaActionStyle.apply(this,minus,0xff343f89,0xff4a59a9,0);
                TivaActionStyle.apply(this,plus,0xff075945,0xff087958,0);
                plus.setAlpha(plus.isEnabled()?1f:.55f);
                for (Button control:new Button[]{minus,plus}) {
                    control.setTextSize(17);
                    control.setGravity(Gravity.CENTER);
                    control.setPadding(0,0,0,0);
                    LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(dp(48),-2);
                    gap.setMarginStart(dp(4));
                    row.addView(control,gap);
                }
            }
            card.addView(row);
        }
    }

    private boolean canIncrease(JSONObject line) {
        if (line.optInt("qty")>=20) return false;
        int menuId=line.optInt("id");
        int stock=line.optInt("stock",Integer.MAX_VALUE);
        for (int i=0;i<options.length();i++) {
            JSONObject item=options.optJSONObject(i);
            if (item!=null && item.optInt("id")==menuId && !item.isNull("stock")) stock=item.optInt("stock");
        }
        int ordered=0;
        for (int i=0;i<foodCart.length();i++) {
            JSONObject item=foodCart.optJSONObject(i);
            if (item!=null && item.optInt("id")==menuId) ordered+=item.optInt("qty");
        }
        return ordered<stock;
    }

    private void changeQuantity(int position,int delta) {
        JSONObject line=foodCart.optJSONObject(position);
        if (line==null || loading || (delta>0 && !canIncrease(line))) return;
        int quantity=line.optInt("qty")+delta;
        if (quantity==0) foodCart.remove(position);
        else try {
            line.put("qty",quantity).put("label",cartLabel(line));
        } catch (org.json.JSONException error) { throw new IllegalStateException(error); }
        foodQuote=null;
        routeQuote=null;
        key=UUID.randomUUID().toString();
        if (cartDialogItems!=null) {
            cartDialogItems.removeAllViews();
            renderCartRows(cartDialogItems,true);
        }
        if (reviewFood && cartDialogItems==null) {
            if (foodCart.length()==0) reviewFood=false;
            status="";
            problem="";
            render();
        } else updateCartDock();
    }

    private String cartLabel(JSONObject line) {
        StringBuilder copy=new StringBuilder().append(line.optInt("qty")).append(" × ").append(line.optString("name"));
        JSONArray choices=line.optJSONArray("selected_options");
        if (choices!=null) for (int i=0;i<choices.length();i++) {
            JSONObject choice=choices.optJSONObject(i);
            if (choice!=null) copy.append(" · ").append(choice.optString("name"));
        }
        return copy.toString();
    }

    private boolean requiresRouteReview() {
        return "ride".equals(kind) || "shop".equals(kind) || "send".equals(kind);
    }

    private void quoteRoute() {
        if (!requiresRouteReview() || pickup==null || delivery==null || loading || !contact.isEmpty()) return;
        routeQuote=null;
        routeQuoteKey="";
        final String requestedKey=routeQuoteKey();
        status="Aku hitung estimasi ongkirnya dulu, ya.";
        if ("send".equals(kind)) {
            perform(()->{
                JSONObject result=TransSendContactClient.quote(this,pointIntent(pickup),pointIntent(delivery));
                return result.put("quote",new JSONObject().put("total",result.optLong("price")));
            },response->{
                status="";
                if(!requestedKey.equals(routeQuoteKey()))return;
                routeQuote=response.optJSONObject("quote");
                routeQuoteKey=requestedKey;
                quotedAt=android.os.SystemClock.elapsedRealtime();
            },true);
            return;
        }
        String quotedKind=kind;
        JSONObject quotedPickup=pickup, quotedDelivery=delivery;
        JSONArray quotedStops=stops;
        perform(()->TransivaHttpRepository.postJson(this,ApiConfig.server("trans_simpel.php"),
                new JSONObject().put("action","preview_route").put("kind",quotedKind)
                        .put("origin",new JSONObject().put("lat",lat).put("lng",lng))
                        .put("pickup",quotedPickup).put("delivery",quotedDelivery).put("stops",quotedStops),14000),response->{
            status="";
            if(!requestedKey.equals(routeQuoteKey()))return;
            routeQuote=response.optJSONObject("quote");
            routeQuoteKey=requestedKey;
            if ("ride".equals(quotedKind) && routeQuote!=null) stopPricing=routeQuote.optJSONObject("stop_pricing");
            quotedAt=android.os.SystemClock.elapsedRealtime();
            if (routeQuote==null) problem="Estimasi ongkir belum tersedia. Coba lagi.";
        },true);
    }

    private boolean needsRideStopPolicy() {
        return "ride".equals(kind) && pickup!=null && delivery==null && stopPricing==null && contact.isEmpty();
    }

    private void loadRideStopPolicy() {
        if (!needsRideStopPolicy() || loading) { render(); return; }
        stopPolicyChecked=true;
        perform(()->TransivaHttpRepository.postJson(this,ApiConfig.server("ride_stop_config.php"),
                new JSONObject().put("service_type","Transbike"),8000),response->{
            stopPricing=response.optJSONObject("stop_pricing");
            if (stopPricing==null) problem="Batas persinggahan belum tersedia.";
        },true);
    }

    private void showRideNextStep() {
        int limit=stopPricing==null?0:CustomerStopPricing.maxStops(stopPricing);
        boolean canAdd=stops.length()<limit;
        if (loading) {
            bubble("Aku cek pilihan singgah dulu, ya.",false);
            return;
        }
        if (stops.length()>0) renderReview(false);
        if (canAdd) {
            bubble(stops.length()==0?"Mau singgah dulu atau langsung ke tujuan?"
                    :"Mau tambah singgah atau lanjut ke tujuan?",false);
            addPointAction("Tambah singgah · "+stops.length()+"/"+limit,TivaPointStyle.STOP,()->pickStop(stops.length()));
            addPointAction(stops.length()==0?"Langsung ke tujuan":"Lanjut ke tujuan",TivaPointStyle.DELIVERY,()->pick(DELIVERY));
        } else {
            bubble(limit>0?"Semua titik singgah sudah dicatat. Sekarang pilih tujuan, ya."
                    :"Sekarang pilih tujuan, ya.",false);
            addPointAction(stops.length()==0?"Langsung ke tujuan":"Lanjut ke tujuan",TivaPointStyle.DELIVERY,()->pick(DELIVERY));
            if (stopPricing==null) {
                if (!problem.isEmpty()) bubble(problem,false);
                addStyledAction("Cek lagi pilihan singgah",TivaActionStyle.Role.REVIEW,this::loadRideStopPolicy);
            }
        }
        addServiceBack();
        scroll.post(()->scroll.smoothScrollTo(0,actions.getBottom()+dp(12)));
    }

    private void renderReview(boolean withDelivery) {
        boolean ride="ride".equals(kind), shop="shop".equals(kind);
        String heading=ride?(withDelivery?"Tinjau perjalanan":"Rute sementara"):shop?"Tinjau pesanan belanja":"Tinjau kiriman";
        String caption=ride?(stops.length()==0?"Ojek · Langsung ke tujuan":"Ojek · "+stops.length()+" titik singgah")
                :shop?"Belanja":"Kirim barang";
        TivaSimpelReviewCard card=new TivaSimpelReviewCard(this,actions,heading,caption);
        boolean editable=!loading;
        String from=shop?"Toko":ride?"Jemput":"Ambil barang";
        card.point(from,pickup.optString("address"),0,true,!withDelivery && stops.length()==0,
                editable?()->pick(PICKUP):null,false);
        for (int i=0; i<stops.length(); i++) {
            int position=i;
            JSONObject stop=stops.optJSONObject(position);
            if (stop!=null) card.point("Singgah "+(position+1),stop.optString("address"),position+1,
                    false,!withDelivery && i==stops.length()-1,editable?()->showStopMenu(position):null,true);
        }
        if (withDelivery) card.point("Antar",delivery.optString("address"),-1,false,true,
                editable?()->pick(DELIVERY):null,false);
        if (ride && withDelivery && editable && stopPricing!=null && stops.length()<CustomerStopPricing.maxStops(stopPricing)) {
            card.pointAction("+ Tambah titik singgah",TivaPointStyle.STOP,()->pickStop(stops.length()));
        }
        if (!ride) card.detail(shop?"Daftar belanja":"Isi kiriman",detail,editable?this::editOrderDetail:null);
        if (!ride && !shop && !receiverName.isEmpty()) {
            card.detail("Penerima",receiverName+" · "+receiverPhone,editable?this::askRecipient:null);
        }
        if (withDelivery && routeQuote!=null) {
            card.divider();
            card.money(ride?"Estimasi tarif":"Estimasi ongkir",routeQuote.optLong("total"),true);
            JSONObject pricing=routeQuote.optJSONObject("stop_pricing");
            if (stops.length()>0 && pricing!=null) card.money("Termasuk biaya singgah",pricing.optLong("total_stop_fee"),false);
            if (shop) card.note("Di luar harga barang belanjaan.");
        }
    }

    private void editOrderDetail() {
        boolean shopping="shop".equals(kind);
        EditText field=new EditText(this);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(shopping?2000:300)});
        field.setText(detail);
        field.setMinLines(2);
        field.setMaxLines(6);
        LinearLayout panel=new LinearLayout(this);
        panel.setPadding(dp(18),0,dp(18),0);
        panel.addView(field,new LinearLayout.LayoutParams(-1,-2));
        AlertDialog dialog=new TransivaAlertDialogBuilder(this)
                .setTitle(shopping?"Ubah daftar belanja":"Ubah isi kiriman")
                .setView(panel).setNegativeButton("Batal",null).setPositiveButton("Simpan",null).create();
        dialog.setOnShowListener(ignored->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String revised=field.getText().toString().trim();
            if (revised.isEmpty()) { field.setError("Isi dulu, ya."); return; }
            if (!revised.equals(detail)) {
                detail=revised;
                key=UUID.randomUUID().toString();
            }
            dialog.dismiss();
            render();
        }));
        dialog.show();
    }

    private void showStopMenu(int position) {
        new TransivaAlertDialogBuilder(this).setTitle("Singgah "+(position+1))
                .setItems(new String[]{"Ubah titik","Hapus titik"},(dialog,choice)->{
                    if (choice==0) pickStop(position);
                    else updateStop(position,null);
                }).setNegativeButton("Tutup",null).show();
    }

    private void quoteFood() {
        java.util.Set<Integer> stores = cartStores();
        if (!reviewFood || stores.size()!=1 || delivery==null || loading) return;
        int store = stores.iterator().next();
        foodQuote=null;
        routeQuote=null;
        status="Menghitung subtotal dan ongkir…";
        perform(()->{
            JSONObject draft=new JSONObject().put("restaurant_id",store)
                    .put("origin",new JSONObject().put("lat",lat).put("lng",lng).put("address","Lokasi pencarian"))
                    .put("delivery",delivery).put("food_items",foodCart);
            return TransivaHttpRepository.postJson(this,ApiConfig.server("create_food_order.php"),
                    new JSONObject().put("quote_only",true).put("tiva_preview",draft),14000);
        },response->{
            status="";
            foodQuote=response.optJSONObject("quote");
            quotedAt=android.os.SystemClock.elapsedRealtime();
            if (foodQuote==null) problem="Rincian harga belum tersedia. Coba lagi.";
        },true);
    }

    private void addFoodSummary() {
        TivaSimpelReviewCard card=new TivaSimpelReviewCard(this,actions,"Tinjau pesanan makan","Pesan makan");
        JSONObject first=foodCart.optJSONObject(0);
        String store=first==null?"Restoran":first.optString("restaurant_name","Restoran");
        boolean sameStore=restaurant!=null && first!=null && restaurant.optInt("id")==first.optInt("restaurant_id");
        JSONObject storePoint=sameStore?restaurant.optJSONObject("pickup"):null;
        card.point(store,storePoint==null?"Titik ambil makanan":storePoint.optString("address"),0,true,false,null,false);
        card.point("Antar",delivery.optString("address"),-1,false,true,!loading?()->pick(DELIVERY):null,false);
        card.divider();
        renderCartRows(card.view(),false);
        if (!loading) card.link("Ubah keranjang",this::editCart);
        if (foodQuote==null) return;
        card.divider();
        card.money("Subtotal menu",foodQuote.optLong("food_total"),false);
        card.money("Ongkir",foodQuote.optLong("delivery_fee"),false);
        card.money("Total estimasi",foodQuote.optLong("total"),true);
        String eta=FoodTripEstimate.checkoutLabel(foodQuote);
        if (!eta.isEmpty()) card.note(eta);
    }

    private void serviceRow(String leftKind,String leftLabel,int leftArt,
                            String rightKind,String rightLabel,int rightArt) {
        LinearLayout row=new LinearLayout(this);
        actions.addView(row,new LinearLayout.LayoutParams(-1,-2));
        addService(row,leftKind,leftLabel,leftArt,0);
        addService(row,rightKind,rightLabel,rightArt,8);
    }

    private void addService(LinearLayout row,String service,String title,int art,int gap) {
        LinearLayout card=new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setPadding(dp(5),dp(5),dp(7),dp(5));
        card.setMinimumHeight(dp(58));
        card.setGravity(Gravity.CENTER_VERTICAL);
        int start=0xff153ea5,end=0xff076acb;
        if ("food".equals(service)) { start=0xff8f3717; end=0xffad4c12; }
        else if ("send".equals(service)) { start=0xff56318b; end=0xff7643a4; }
        else if ("shop".equals(service)) { start=0xff075945; end=0xff087958; }
        android.graphics.drawable.GradientDrawable gradient=new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,new int[]{start,end});
        gradient.setCornerRadius(dp(14));
        gradient.setStroke(dp(1),0x42ffffff);
        card.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x32ffffff),gradient,null));
        ImageView image=new ImageView(this);
        image.setImageResource(art);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(image,new LinearLayout.LayoutParams(dp(45),dp(45)));
        TextView name=label(title,14,"#FFFFFF",true);
        name.setPaddingRelative(dp(4),0,0,0);
        card.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        card.setContentDescription(title);
        card.setFocusable(true);
        String accessService = "shop".equals(service) ? "titip" : service;
        card.setOnClickListener(v -> openCustomerService(accessService,
                () -> showTyping(() -> selectKind(service))));
        boolean serviceAvailable=contact.isEmpty() || terminal();
        card.setEnabled(serviceAvailable);
        card.setAlpha(serviceAvailable?1f:.55f);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);
        lp.topMargin=dp(8);
        lp.setMarginStart(dp(gap));
        row.addView(card,lp);
    }

    private void addFoodCard(LinearLayout restaurants, JSONObject item, String caption, int placeholder, Runnable click) {
        boolean store = restaurants != null;
        LinearLayout row=new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8),dp(7),dp(9),dp(7));
        row.setMinimumHeight(dp(store ? 58 : 66));
        if (!store) row.setBackground(CustomerUiPrimitives.roundStroke(this,"#FFFFFF","#D8E8F8",dp(15),1));

        ImageView photo=new ImageView(this);
        photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        photo.setImageResource(placeholder);
        photo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        photo.setBackground(CustomerUiPrimitives.round("#E6F1FD",dp(11)));
        photo.setClipToOutline(true);
        String url=ImageUrlResolver.resolve(item.optString("image"));
        if (url!=null && !url.isEmpty()) RemoteImageLoader.loadCenterCrop(photo,url,placeholder);
        int photoSize = dp(store ? 42 : 48);
        LinearLayout.LayoutParams photoParams=new LinearLayout.LayoutParams(photoSize,photoSize);
        photoParams.rightMargin=dp(10);
        row.addView(photo,photoParams);
        LinearLayout labels=new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.addView(label(item.optString("name"),store ? 14 : 16,"#242A34",true));
        if (!store && !caption.isEmpty()) labels.addView(label(caption,13,"#215D43",true));
        row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        if (store) {
            TextView distance=label(caption,13,"#16513F",true);
            distance.setPadding(dp(6),dp(3),dp(6),dp(3));
            distance.setBackground(CustomerUiPrimitives.round("#DEF6EB",dp(16)));
            row.addView(distance);
        }
        TextView arrow=label(store?"›":"+",18,"#FFFFFF",true);
        arrow.setGravity(Gravity.CENTER);
        arrow.setBackground(CustomerUiPrimitives.gradient("#1541A8","#086ACC",dp(9)));
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams arrowSize=new LinearLayout.LayoutParams(dp(27),dp(27));
        arrowSize.setMarginStart(dp(6));
        row.addView(arrow,arrowSize);
        row.setFocusable(true);
        row.setForeground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x24075ACB), null,
                new android.graphics.drawable.ColorDrawable(android.graphics.Color.WHITE)));
        row.setOnClickListener(v->click.run());
        LinearLayout.LayoutParams space=new LinearLayout.LayoutParams(-1,-2);
        if (store) {
            if (restaurants.getChildCount() > 0) {
                View divider = new View(this);
                divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                divider.setBackgroundColor(0xFFD8E8F8);
                LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, dp(1));
                line.setMargins(dp(8), 0, dp(8), 0);
                restaurants.addView(divider, line);
            }
            restaurants.addView(row, space);
        } else {
            space.topMargin = dp(6);
            actions.addView(row, space);
        }
    }

    private void showTyping(Runnable reply) {
        if (typing || loading || opened) return;
        serviceMenu=false;
        typing=true;
        int generation = ++typingGeneration;
        actions.removeAllViews();
        TextView indicator=label("Tiva AI sedang mengetik •",13,"#526E90",false);
        indicator.setPadding(dp(8),dp(7),dp(8),dp(7));
        indicator.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        messages.addView(indicator);
        scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));
        main.postDelayed(()->indicator.setText("Tiva AI sedang mengetik ••"),220);
        main.postDelayed(()->indicator.setText("Tiva AI sedang mengetik •••"),440);
        main.postDelayed(()->{
            if (generation != typingGeneration || isFinishing() || isDestroyed()) return;
            typing=false;
            messages.removeView(indicator);
            reply.run();
        },650);
    }

    private void editCart() {
        reviewFood=false;
        problem="";
        status="";
        if (options.length()==0) loadFood(restaurant==null?0:restaurant.optInt("id"),0);
        else render();
    }

    private void changeRestaurant() {
        restaurant=null;
        foodQuote=null;
        routeQuote=null;
        key=UUID.randomUUID().toString();
        loadFood(0,0);
    }

    private void startMenu(JSONObject item) {
        int linesLeft=MAX_CART_LINES-foodCart.length();
        if (linesLeft<1) {
            toast("Keranjang maksimal 10 pilihan menu.");
            return;
        }
        long remaining=item.optLong("stock", Integer.MAX_VALUE);
        for (int i=0;i<foodCart.length();i++) {
            JSONObject line=foodCart.optJSONObject(i);
            if (line!=null && line.optInt("id")==item.optInt("id")) remaining-=line.optInt("qty");
        }
        if (remaining<1) {
            toast("Stok menu ini sudah masuk keranjang semua.");
            return;
        }
        new TivaFoodMenuDialog(this,item,linesLeft,remaining,this::addCartLines).show();
    }

    private void addCartLines(JSONArray lines) {
        for (int i=0;i<lines.length();i++) {
            JSONObject line=lines.optJSONObject(i);
            if (line==null) continue;
            tagCartLine(line);
            try { foodCart.put(line.put("label",cartLabel(line))); }
            catch (org.json.JSONException error) { throw new IllegalStateException(error); }
        }
        foodQuote=null;
        routeQuote=null;
        key=UUID.randomUUID().toString();
        problem="";
        // Keep the customer on the current menu as the dock updates.
        updateCartDock();
    }

    private void tagCartLine(JSONObject line) {
        try {
            line.put("restaurant_id",restaurant.optInt("id"))
                    .put("restaurant_name",restaurant.optString("name"));
        } catch (org.json.JSONException error) { throw new IllegalStateException(error); }
    }

    private java.util.Set<Integer> cartStores() {
        java.util.Set<Integer> stores = new java.util.LinkedHashSet<>();
        for (int i=0;i<foodCart.length();i++) {
            JSONObject line=foodCart.optJSONObject(i);
            if (line!=null && line.optInt("restaurant_id")>0) stores.add(line.optInt("restaurant_id"));
        }
        return stores;
    }

    private void previewFoodPlan() {
        if (loading || cartStores().size()<2 || cartStores().size()>4) return;
        if (delivery==null) { pick(DELIVERY); return; }
        JSONArray ids=new JSONArray(cartStores());
        perform(()->TransivaHttpRepository.postJson(this,ApiConfig.server("tiva_simpel_food_plan.php"),
                new JSONObject().put("driver_id",driver).put("restaurant_ids",ids)
                        .put("origin",new JSONObject().put("lat",lat).put("lng",lng).put("address","Lokasi pencarian"))
                        .put("delivery",delivery),15000), response->{
            JSONArray stops=response.optJSONArray("stops");
            StringBuilder text=new StringBuilder();
            for (int i=0;stops!=null && i<stops.length();i++) {
                JSONObject point=stops.optJSONObject(i);
                if (point!=null) text.append(i+1).append(". ").append(point.optString("name")).append('\n');
            }
            text.append("Tujuan akhir: ").append(delivery.optString("address")).append("\n\n")
                    .append("driver_position".equals(response.optString("starting_point"))
                            ?"Urutan dari posisi driver pilihan. ":"Urutan dari titik pencarian. ")
                    .append(FoodTripEstimate.checkoutLabel(response));
            JSONArray unavailable=response.optJSONArray("unavailable_ids");
            if (unavailable!=null && unavailable.length()>0) text.append("\nSebagian toko sedang tidak tersedia.");
            new TransivaAlertDialogBuilder(this).setTitle("Referensi rute satu perjalanan")
                    .setMessage(text).setPositiveButton("Tutup",null).show();
        },true);
    }

    private void confirmSplitDelivery() {
        new TransivaAlertDialogBuilder(this).setTitle("Pisah pengantaran")
                .setMessage("Setiap toko akan memiliki ongkir, estimasi waktu, dan driver sendiri. Driver awal tidak otomatis ditugaskan. Periksa semua estimasi di checkout.")
                .setNegativeButton("Kembali",null)
                .setPositiveButton("Lihat checkout",(dialog,which)->openMultiCheckout()).show();
    }

    private void recommendDrivers() {
        if (!terminal() || checkingDrivers || loading) return;
        checkingDrivers=true;
        JSONObject firstPickup=pickup!=null?pickup:restaurant==null?null:restaurant.optJSONObject("pickup");
        double originLat=firstPickup==null?lat:firstPickup.optDouble("lat",lat);
        double originLng=firstPickup==null?lng:firstPickup.optDouble("lng",lng);
        int excluded=driver;
        String previousContactState=contactState;
        perform(() -> TransivaHttpRepository.postJson(this,ApiConfig.server("customer_transsend_couriers.php"),
                new JSONObject().put("service","trans_simpel").put("idle_only",true)
                        .put("exclude_driver_id",excluded).put("lat",originLat).put("lng",originLng),8000),
                response -> {
                    checkingDrivers=false;
                    if (!terminal() || !previousContactState.equals(contactState)) return;
                    JSONArray candidates=response.optJSONArray("couriers");
                    ArrayList<JSONObject> rows=new ArrayList<>();
                    ArrayList<String> names=new ArrayList<>();
                    for (int i=0;candidates!=null && i<candidates.length();i++) {
                        JSONObject row=candidates.optJSONObject(i);
                        if (row==null || !"idle".equals(row.optString("driver_state")) || row.optInt("id")<=0) continue;
                        int km=row.optInt("distance_band_km",-1);
                        rows.add(row);
                        names.add(row.optString("name")+(km<0?"":km==0?" · < 1 km":" · "+km+"–"+(km+1)+" km"));
                    }
                    if (rows.isEmpty()) {
                        toast("Belum ada driver kosong di dekat titik jemput.");
                        return;
                    }
                    new TransivaAlertDialogBuilder(this).setTitle("Driver tersedia dekat titik jemput")
                            .setItems(names.toArray(new String[0]),(dialog,index)->switchRecommendedDriver(rows.get(index)))
                            .setNegativeButton("Tutup",null).show();
                },true);
    }

    private void switchRecommendedDriver(JSONObject next) {
        if (!terminal() || loading) return;
        driver=next.optInt("id");
        driverName=next.optString("name");
        driverBusy=false;
        contact="";
        contactState="";
        acceptedContact=null;
        opened=false;
        key=UUID.randomUUID().toString();
        status="";
        problem="";
        driverIdentity.setText("Trans Simpel · "+driverName);
        render();
    }

    private JSONArray groupedStores() throws org.json.JSONException {
        java.util.Map<Integer,JSONObject> stores=new java.util.LinkedHashMap<>();
        for(int i=0;i<foodCart.length();i++) {
            JSONObject item=foodCart.getJSONObject(i);
            int restaurantId=item.optInt("restaurant_id");
            JSONObject store=stores.get(restaurantId);
            if (store==null) {
                store=new JSONObject().put("restaurant_id",restaurantId)
                        .put("name",item.optString("restaurant_name","Toko")).put("items",new JSONArray());
                stores.put(restaurantId,store);
            }
            store.getJSONArray("items").put(item);
        }
        return new JSONArray(stores.values());
    }

    private void compareGroupFood() {
        if (loading || !contact.isEmpty()) return;
        JSONObject saved = DeliveryAddressGate.point(this);
        JSONObject point = delivery == null ? saved : delivery;
        boolean sameAddress = point != null && saved != null
                && Math.abs(point.optDouble("lat") - saved.optDouble("lat")) < 0.00001
                && Math.abs(point.optDouble("lng") - saved.optDouble("lng")) < 0.00001;
        try {
            FoodDeliveryChoice.show(this, groupedStores(), point, driver, sameAddress, () -> {
                if (delivery == null && sameAddress) delivery = point;
                openGroupFood();
            }, this::confirmSplitDelivery);
        } catch (org.json.JSONException invalid) { toast("Keranjang belum dapat dibuka."); }
    }

    private void openGroupFood() {
        if (loading || !contact.isEmpty() || !FoodDeliveryChoice.supportsGroup(cartStores().size())) return;
        if (delivery==null) delivery=DeliveryAddressGate.point(this);
        if (delivery==null) {
            choosingGroupPoint=true;
            pick(DELIVERY);
            return;
        }
        try {
            startActivityForResult(new Intent(this,FoodGroupActivity.class)
                    .putExtra("stores",groupedStores().toString()).putExtra("trans_simpel",true)
                    .putExtra("delivery",delivery.toString()).putExtra("driver_id",driver)
                    .putExtra("driver_name",driverName),FoodGroupActivity.REQUEST);
        } catch (org.json.JSONException invalid) { toast("Keranjang belum dapat dibuka."); }
    }

    private void openMultiCheckout() {
        if (!contact.isEmpty() || loading || cartStores().size()<2) return;
        if (!DeliveryAddressGate.valid(this)) {
            DeliveryAddressGate.require(this,"TransFood");
            return;
        }
        SessionManager session=new SessionManager(this);
        int user;
        try { user=Integer.parseInt(CallPeerIdentity.first(session.getId(),session.getUserId())); }
        catch (NumberFormatException invalid) { toast("Masuk kembali untuk membuka checkout."); return; }
        ArrayList<String> lines=new FoodCartStore(this,user).importSimpel(foodCart);
        if (lines.isEmpty()) { toast("Keranjang belum dapat dipindahkan. Coba lagi."); return; }
        foodCart=new JSONArray();
        reviewFood=false;
        foodQuote=null;
        render();
        Intent checkout=new Intent(this,TransFoodActivity.class)
                .putStringArrayListExtra(TransFoodActivityScreenCore.EXTRA_SIMPEL_LINES,lines)
                .putExtra(TransFoodActivityScreenCore.EXTRA_SIMPEL_DRIVER_ID,driver)
                .putExtra(TransFoodActivityScreenCore.EXTRA_SIMPEL_DRIVER_NAME,driverName);
        if (delivery!=null) checkout.putExtra(TransFoodActivityScreenCore.EXTRA_SIMPEL_DELIVERY,delivery.toString());
        startActivity(checkout);
    }

    private void toast(String text) {
        android.widget.Toast.makeText(this,text,android.widget.Toast.LENGTH_SHORT).show();
    }

    private void detailControls() {
        EditText field=new EditText(this);
        field.setHint("Misalnya dua bungkus roti");
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter("shop".equals(kind)?2000:300)});
        field.setMaxLines(3);
        actions.addView(field,new LinearLayout.LayoutParams(-1,-2));
        addAction("Lanjut",()->{
            String value=field.getText().toString().trim();
            if (value.isEmpty()) {field.setError("Isi dulu, ya.");return;}
            if (!detail.equals(value)) key=UUID.randomUUID().toString();
            detail=value;
            routeQuote=null;
            ((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(field.getWindowToken(),0);
            showTyping(requiresRouteReview() && pickup!=null && delivery!=null?this::quoteRoute:this::render);
        });
        addStyledAction("Kembali ke layanan",TivaActionStyle.Role.BACK,this::reset);
    }

    private void pickStop(int position) {
        if (loading || !"ride".equals(kind) || position<0 || position>stops.length()) return;
        if (position==stops.length() && (stopPricing==null || position>=CustomerStopPricing.maxStops(stopPricing))) return;
        editingStop=position;
        pick(STOP);
    }

    private void updateStop(int position,JSONObject point) {
        if (loading || !"ride".equals(kind) || position<0 || position>stops.length() || position>=3) return;
        JSONArray updated=new JSONArray();
        for (int i=0;i<stops.length();i++) {
            JSONObject value=i==position?point:stops.optJSONObject(i);
            if (value!=null) updated.put(value);
        }
        if (position==stops.length() && point!=null) updated.put(point);
        stops=updated;
        routeQuote=null;
        quotedAt=0;
        key=UUID.randomUUID().toString();
        if (delivery==null) showTyping(this::render);
        else quoteRoute();
    }

    private static boolean samePoint(JSONObject first,JSONObject second) {
        return first!=null && second!=null
                && Math.round(first.optDouble("lat")*1e6)==Math.round(second.optDouble("lat")*1e6)
                && Math.round(first.optDouble("lng")*1e6)==Math.round(second.optDouble("lng")*1e6);
    }

    private boolean duplicatePoint(int request,JSONObject point) {
        if ((request!=PICKUP && samePoint(pickup,point)) || (request!=DELIVERY && samePoint(delivery,point))) return true;
        for (int i=0;i<stops.length();i++) {
            if ((request!=STOP || i!=editingStop) && samePoint(stops.optJSONObject(i),point)) return true;
        }
        return false;
    }

    private void pick(int request) {
        boolean isPickup=request==PICKUP;
        JSONObject seed=request==STOP?stops.optJSONObject(editingStop):isPickup?pickup:delivery;
        if (seed==null && (request==STOP || (request==DELIVERY && "ride".equals(kind)))) {
            seed=stops.length()>0?stops.optJSONObject(stops.length()-1):pickup;
        }
        Intent picker=new Intent(this,TransSendContactPointActivity.class)
                .putExtra("point_kind",request==STOP?"stop":isPickup?"pickup":"delivery")
                .putExtra("editing_stop",request==STOP?editingStop:-1)
                .putExtra("tiva_picker",true)
                .putExtra("saved_stops",stops.toString())
                .putExtra("lat",seed==null?lat:seed.optDouble("lat"))
                .putExtra("lng",seed==null?lng:seed.optDouble("lng"));
        JSONObject origin=pickup!=null?pickup:restaurant==null?null:restaurant.optJSONObject("pickup");
        if (origin!=null) picker.putExtra("saved_pickup",origin.toString());
        if (delivery!=null) picker.putExtra("saved_delivery",delivery.toString());
        startActivityForResult(picker,request);
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request==FoodGroupActivity.REQUEST) {
            if (result==RESULT_OK) {
                foodCart=new JSONArray();
                foodQuote=null;
                reviewFood=false;
                render();
                addStyledAction("Lacak pesanan gabungan",TivaActionStyle.Role.REVIEW,()->startActivity(new Intent(this,FoodGroupActivity.class)));
            }
            return;
        }
        boolean openGroup=request==DELIVERY && choosingGroupPoint;
        if (openGroup) choosingGroupPoint=false;
        if ((request!=PICKUP && request!=DELIVERY && request!=STOP) || result!=RESULT_OK || data==null) {
            if (request==STOP) editingStop=-1;
            return;
        }
        try {
            JSONObject point=new JSONObject().put("lat",data.getDoubleExtra("lat",0))
                    .put("lng",data.getDoubleExtra("lng",0)).put("address",data.getStringExtra("address"));
            if (duplicatePoint(request,point)) {
                editingStop=-1;
                android.widget.Toast.makeText(this,"Pilih lokasi yang berbeda untuk setiap titik.",android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            if (request==STOP) {
                int position=editingStop;
                editingStop=-1;
                updateStop(position,point);
                return;
            }
            if (request==PICKUP) {
                if (pickup!=null && !pickup.toString().equals(point.toString())) key=UUID.randomUUID().toString();
                pickup=point;
                routeQuote=null;
                if (needsRideStopPolicy()) showTyping(this::loadRideStopPolicy);
                else showTyping(requiresRouteReview() && delivery!=null?this::quoteRoute:this::render);
            }
            else {
                if (delivery!=null && !delivery.toString().equals(point.toString())) key=UUID.randomUUID().toString();
                delivery=point;
                routeQuote=null;
                if (openGroup) {openGroupFood();return;}
                showTyping("food".equals(kind)?(cartStores().size()==1?this::quoteFood:this::previewFoodPlan):requiresRouteReview()?this::quoteRoute:this::submit);
            }
        } catch (org.json.JSONException error) {
            problem="Titik belum tersimpan. Coba pilih lagi.";
            render();
        }
    }

    private void loadFood(int restaurantId,int offset) {
        if (loading) return;
        if (offset==0) {clearOptions();more=false;}
        String search=restaurantId==0?menuSearch:"";
        perform(()->{
            JSONObject data=new JSONObject().put("lat",lat).put("lng",lng)
                    .put("restaurant_id",restaurantId).put("offset",offset).put("q",search);
            return TransivaHttpRepository.postJson(this,ApiConfig.server("tiva_simpel_catalog.php"),data,9000);
        },response->{
            JSONArray page=response.optJSONArray(restaurantId==0 && search.isEmpty()?"stores":"menus");
            if (page!=null) for (int i=0;i<page.length();i++) options.put(page.opt(i));
            more=response.optBoolean("more");
            nextOffset=response.optInt("next_offset");
        },true);
    }

    private void clearOptions() {
        for (int i=options.length()-1;i>=0;i--) options.remove(i);
    }

    private Intent pointIntent(JSONObject point) {
        return new Intent().putExtra("lat",point.optDouble("lat")).putExtra("lng",point.optDouble("lng"));
    }

    private void askRecipient() {
        LinearLayout fields=new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(20),dp(4),dp(20),0);
        android.widget.EditText name=new android.widget.EditText(this);
        name.setHint("Nama penerima");
        name.setText(receiverName);
        android.widget.EditText phone=new android.widget.EditText(this);
        phone.setHint("Nomor HP penerima");
        phone.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
        phone.setText(receiverPhone);
        fields.addView(name);fields.addView(phone);
        android.app.AlertDialog dialog=new TransivaAlertDialogBuilder(this).setTitle("Penerima paket")
                .setView(fields).setNegativeButton("Kembali",null).setPositiveButton("Simpan penerima",null).create();
        dialog.setOnShowListener(ignored->dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String label=name.getText().toString().trim();
            String number=phone.getText().toString().trim().replace(" ","").replace("-","");
            if (label.isEmpty() || label.length()>100) { name.setError("Nama penerima wajib diisi"); return; }
            if (!number.matches("[+]?[0-9]{8,16}")) { phone.setError("Periksa nomor HP penerima"); return; }
            if (!label.equals(receiverName) || !number.equals(receiverPhone)) key=UUID.randomUUID().toString();
            receiverName=label;receiverPhone=number;
            dialog.dismiss();
            render();
        }));
        dialog.show();
    }

    private void submit() {
        if (loading || !contact.isEmpty()) return;
        int stores = "food".equals(kind) ? cartStores().size() : 0;
        if (stores > 1) {
            if (FoodDeliveryChoice.supportsGroup(stores)) compareGroupFood();
            else confirmSplitDelivery();
            return;
        }
        if (delivery==null) return;
        if (driverBusy && ("food".equals(kind) || "send".equals(kind))) {
            problem="Pilih driver yang siap menerima untuk layanan ini.";
            render();
            return;
        }
        if ("food".equals(kind) && stores!=1) return;
        if ("food".equals(kind) && (foodQuote==null || android.os.SystemClock.elapsedRealtime()-quotedAt>120000L)) {
            quoteFood();
            return;
        }
        if (requiresRouteReview() && (routeQuote==null || !routeQuoteKey.equals(routeQuoteKey()) || android.os.SystemClock.elapsedRealtime()-quotedAt>120000L)) {
            quoteRoute();
            return;
        }
        if ("send".equals(kind) && receiverPhone.isEmpty()) {
            askRecipient();
            return;
        }
        long total=("food".equals(kind)?foodQuote:routeQuote).optLong("total");
        if (total<=0) {
            problem="Tarif belum tersedia. Hitung kembali.";
            render();
            return;
        }
        status="Sedang mengirim pesanan ke "+driverName+"…";
        writingContact=true;
        perform(()->{
            JSONObject draft=new JSONObject().put("key",key).put("kind",kind).put("delivery",delivery).put("authorized_total",total);
            if ("food".equals(kind)) draft.put("restaurant_id",cartStores().iterator().next())
                    .put("food_items",foodCart);
            else draft.put("pickup",pickup).put("detail",detail);
            if (stops.length()>0) draft.put("stops",stops);
            if ("send".equals(kind)) draft.put("receiver_name",receiverName).put("receiver_phone",receiverPhone);
            JSONObject data=TransSendContactClient.action("invite","").put("service","trans_simpel")
                    .put("driver_id",driver).put("lat",lat).put("lng",lng).put("tiva",draft).put("queue_capable",true);
            return TransivaHttpRepository.postJsonIdempotent(this,ApiConfig.server("transsend_contact.php"),data,8000,key);
        },this::acceptResponse,true);
    }

    private void checkContact() {
        if (!visible || loading || contact.isEmpty() || terminal() || opened) return;
        perform(()->TransSendContactClient.contact(this,TransSendContactClient.action("get",contact)),
                this::acceptResponse,false);
    }

    private void cancel() {
        perform(()->TransSendContactClient.contact(this,TransSendContactClient.action("cancel",contact)),
                this::acceptResponse,true);
    }

    private String contactState="";

    private boolean terminal() {
        return "rejected".equals(contactState) || "expired".equals(contactState) || "cancelled".equals(contactState);
    }

    private void acceptResponse(JSONObject response) {
        JSONObject entry=response.optJSONObject("contact");
        if (entry==null) return;
        contact=entry.optString("id");
        contactState=entry.optString("state");
        switch (contactState) {
            case "accepted":
            case "ordered":
                status="Driver sudah menerima permintaanmu.";
                acceptedContact=entry;
                if (visible && !serviceMenu && !opened && !entry.optString("room_id").isEmpty()) {
                    openDriverChat();
                }
                break;
            case "rejected":status="Driver belum bisa menerima. Kamu bisa pilih driver lain.";break;
            case "expired":status="Waktu menunggu sudah habis. Kamu bisa pilih driver lain.";break;
            case "cancelled":status="Permintaan sudah dibatalkan.";break;
            default:status="Sudah kukirim. Kita tunggu jawaban "+driverName+", ya.";
        }
    }

    private void openDriverChat() {
        opened=true;
        returningFromChat=true;
        TransSendContactClient.openChat(this,acceptedContact);
    }

    private interface Request { JSONObject run() throws Exception; }
    private interface Response { void show(JSONObject result); }

    private void perform(Request request,Response done,boolean redraw) {
        if (loading || opened) return;
        loading=true;
        int generation = ++requestGeneration;
        problem="";
        if (redraw) render();
        network.execute(()->{
            try {
                JSONObject result=request.run();
                if (!result.optBoolean("success")) throw new IllegalStateException(result.optString("message"));
                network.post(main,()->completed(generation,done,result,"",redraw));
            } catch (Exception error) {
                String shown=error instanceof IllegalStateException || error instanceof TransivaHttpRepository.ServerResponseException
                        ? CallPeerIdentity.first(error.getMessage(),"Belum berhasil. Coba lagi, ya.")
                        : "Koneksi terputus. Coba lagi, ya.";
                network.post(main,()->completed(generation,done,null,shown,redraw));
            }
        },()->network.post(main,()->completed(generation,done,null,"Coba lagi sebentar, ya.",redraw)));
    }

    private void completed(int generation,Response done,JSONObject result,String error,boolean redraw) {
        if (generation != requestGeneration || isFinishing() || isDestroyed()) return;
        loading=false;
        writingContact=false;
        checkingDrivers=false;
        String before=contactState;
        if (result!=null) done.show(result);
        if (!error.isEmpty() && redraw) {problem=error;if (contact.isEmpty()) status="";}
        if (redraw || !before.equals(contactState)) render();
        main.removeCallbacks(poll);
        if (visible && !contact.isEmpty() && !terminal() && !opened) main.postDelayed(poll,TransivaNetworkMonitor.isOnline()?2500L:10000L);
    }

    private void bubble(String copy,boolean mine) {
        boolean dark=CustomerAppSettings.isDarkMode(this);
        TextView view=label(copy,14,mine?"#FFFFFF":dark?"#EAF2FC":"#162E4A",false);
        view.setPadding(dp(11),dp(8),dp(11),dp(8));
        view.setLineSpacing(dp(2),1f);
        view.setBackground(SimpelChatBubble.background(this,mine,dark));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
        lp.gravity=mine?Gravity.END:Gravity.START;
        lp.setMarginStart(mine?dp(36):0);
        lp.setMarginEnd(mine?0:dp(32));
        lp.bottomMargin=dp(7);
        messages.addView(view,lp);
        String identity=(mine?"customer:":"tiva:")+copy;
        String bubbleKey=identity;
        for (int occurrence=2;!currentBubbles.add(bubbleKey);occurrence++) bubbleKey=identity+"\u0001"+occurrence;
        if (!shownBubbles.contains(bubbleKey)) SimpelChatBubble.reveal(view);
    }

    private void addPointAction(String title,TivaPointStyle style,Runnable click) {
        Button point=button(title,click);
        TivaActionStyle.apply(this,point,style.start,style.accent,R.drawable.ic_checkout_pin);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.topMargin=dp(5);
        actions.addView(point,params);
    }

    private void addAction(String name,Runnable click) {
        addStyledAction(name,TivaActionStyle.Role.REVIEW,click);
    }

    private void addServiceBack() {
        addStyledAction("Kembali ke layanan",TivaActionStyle.Role.BACK,this::reset);
    }

    private void addPrimary(String name,Runnable click) {
        addStyledAction(name,TivaActionStyle.Role.CONTINUE,click);
    }

    private void addStyledAction(String name,TivaActionStyle.Role role,Runnable click) {
        Button action=button(name,click);
        role.style(this,action);
        LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(-1,-2);
        gap.topMargin=dp(5);
        actions.addView(action,gap);
    }

    private Button button(String name,Runnable click) {
        Button button=new Button(this);
        button.setAllCaps(false);
        button.setTextColor(0xFF084992);
        button.setText(name);
        button.setTypeface(null,android.graphics.Typeface.BOLD);
        button.setMinHeight(dp(46));
        button.setPadding(dp(12),dp(6),dp(12),dp(6));
        button.setBackground(CustomerUiPrimitives.roundStroke(this,"#FFFFFF","#B9D3EF",dp(13),1));
        button.setOnClickListener(v->click.run());
        return button;
    }

    private TextView label(String title,int size,String color,boolean bold) {
        return CustomerUiPrimitives.text(this,title,size,color,bold);
    }

    private int dp(int value) {return CustomerUiPrimitives.dp(this,value);}
}
