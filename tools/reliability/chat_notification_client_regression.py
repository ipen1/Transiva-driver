#!/usr/bin/env python3
"""Execute production Android notification classes with host Context/HTTP/notification collaborators.
Usage: JSON_JAR=/path/org-json.jar python3 chat_notification_client_regression.py
This does not replace an emulator/device test.
"""
import os,subprocess,tempfile
from pathlib import Path
root=Path(__file__).resolve().parents[2];app=root/'app/src/main/java/com/transiva/app'
jar=os.environ['JSON_JAR'];javac=os.environ.get('JAVAC_BIN','javac')
files={
'com/transiva/app/DriverBubbleOverlayService.java':'package com.transiva.app;final class DriverBubbleOverlayService {static void refreshBadge() {}}',
'com/transiva/app/driver/domain/DriverOrder.java':'package com.transiva.app.driver.domain;public class DriverOrder {public String id, source; public int remainingSeconds; public org.json.JSONObject raw;}',
'com/transiva/app/driver/domain/DriverDashboardState.java':'package com.transiva.app.driver.domain;public class DriverDashboardState {public boolean online; public java.util.List<DriverOrder> activeOrders, offers;}',
'com/transiva/app/ChatNotificationAck.java':'package com.transiva.app;final class ChatNotificationAck{static void postedFromPoll(android.content.Context c,org.json.JSONObject m,String channel){}}',
'android/Manifest.java':'package android;public class Manifest{public static class permission{public static final String POST_NOTIFICATIONS="post";}}',
'android/content/pm/PackageManager.java':'package android.content.pm;public class PackageManager{public static final int PERMISSION_GRANTED=0;}',
'android/content/pm/ApplicationInfo.java':'package android.content.pm;public class ApplicationInfo{public int icon=1;}',
'android/content/res/Resources.java':'package android.content.res;public class Resources{public int getIdentifier(String a,String b,String c){return 1;}}',
'android/content/SharedPreferences.java':'''package android.content;import java.util.*;public class SharedPreferences{
 public final Map<String,Object> values=new java.util.concurrent.ConcurrentHashMap<>();public Map<String,?> getAll(){return new HashMap<>(values);}public boolean contains(String k){return values.containsKey(k);}
 @SuppressWarnings("unchecked") public Set<String> getStringSet(String k,Set<String> d){return (Set<String>) values.getOrDefault(k,d);}public long getLong(String k,long d){return (Long)values.getOrDefault(k,d);}public int getInt(String k,int d){return (Integer)values.getOrDefault(k,d);}public String getString(String k,String d){return (String)values.getOrDefault(k,d);}public boolean getBoolean(String k,boolean d){return (Boolean)values.getOrDefault(k,d);}public boolean getBoolean(String k){return getBoolean(k,false);}public Editor edit(){return new Editor();}
 public class Editor{Map<String,Object> set=new HashMap<>();Set<String> remove=new HashSet<>();public Editor putLong(String k,long v){set.put(k,v);return this;}public Editor putStringSet(String k,Set<String> v){set.put(k,new HashSet<>(v));return this;}public Editor putInt(String k,int v){set.put(k,v);return this;}public Editor putString(String k,String v){set.put(k,v);return this;}public Editor putBoolean(String k,boolean v){set.put(k,v);return this;}public Editor remove(String k){remove.add(k);return this;}public boolean commit(){for(String k:remove)values.remove(k);values.putAll(set);return true;}public void apply(){commit();}}
}''',
'android/content/Context.java':'''package android.content;public class Context{public static final int MODE_PRIVATE=0;public static final String NOTIFICATION_SERVICE="notification";static final java.util.Map<String,SharedPreferences> prefs=new java.util.concurrent.ConcurrentHashMap<>();public Context getApplicationContext(){return this;}public void sendBroadcast(Intent i){}public SharedPreferences getSharedPreferences(String n,int m){return prefs.computeIfAbsent(n,k->new SharedPreferences());}public Object getSystemService(String n){return new android.app.NotificationManager();}public String getPackageName(){return "com.transiva.driver";}public android.content.res.Resources getResources(){return new android.content.res.Resources();}public android.content.pm.ApplicationInfo getApplicationInfo(){return new android.content.pm.ApplicationInfo();}}''',
'android/content/Intent.java':'package android.content;public class Intent{public static final int FLAG_ACTIVITY_NEW_TASK=1,FLAG_ACTIVITY_CLEAR_TOP=2;public Intent(Context c,Class<?> cl){}public Intent(String action){}public Intent setPackage(String name){return this;}public Intent putExtra(String k,String v){return this;}public Intent addFlags(int f){return this;}}',
'android/app/Activity.java':'package android.app;public class Activity extends android.content.Context{public void requestPermissions(String[] p,int n){}}',
'android/app/NotificationChannel.java':'package android.app;public class NotificationChannel{public NotificationChannel(String a,String b,int c){}public void enableVibration(boolean b){}}',
'android/app/NotificationManager.java':'package android.app;public class NotificationManager{public static final int IMPORTANCE_HIGH=4;public static int count;public void notify(int id,Object n){count++;}public void createNotificationChannel(NotificationChannel n){}}',
'android/app/PendingIntent.java':'package android.app;public class PendingIntent{public static final int FLAG_UPDATE_CURRENT=1,FLAG_IMMUTABLE=2;public static PendingIntent getActivity(android.content.Context c,int i,android.content.Intent n,int f){return new PendingIntent();}}',
'android/os/Build.java':'package android.os;public class Build{public static class VERSION{public static int SDK_INT=36;}}',
'android/os/SystemClock.java':'package android.os;public class SystemClock{public static long elapsedRealtime(){return System.nanoTime()/1000000;}}',
'android/os/Looper.java':'package android.os;public class Looper{public static Looper getMainLooper(){return new Looper();}}',
'android/os/Handler.java':'package android.os;public class Handler{public Handler(Looper l){}public void post(Runnable r){}public void postDelayed(Runnable r,long d){}public void removeCallbacks(Runnable r){}public void removeCallbacksAndMessages(Object o){}}',
'androidx/core/content/ContextCompat.java':'package androidx.core.content;public class ContextCompat{public static int permission=0;public static int checkSelfPermission(android.content.Context c,String p){return permission;}}',
'androidx/core/app/NotificationCompat.java':'''package androidx.core.app;public class NotificationCompat{public static String lastText;public static final int PRIORITY_HIGH=1;public static final String CATEGORY_MESSAGE="message";public static class BigTextStyle{public BigTextStyle bigText(String s){return this;}}public static class Builder{public Builder(android.content.Context c,String ch){}public Builder setSmallIcon(int i){return this;}public Builder setContentTitle(String s){return this;}public Builder setContentText(String s){lastText=s;return this;}public Builder setStyle(BigTextStyle s){return this;}public Builder setAutoCancel(boolean b){return this;}public Builder setPriority(int i){return this;}public Builder setCategory(String s){return this;}public Builder setContentIntent(android.app.PendingIntent p){return this;}public Object build(){return this;}}}''',
'com/transiva/app/SessionManager.java':'package com.transiva.app;public class SessionManager{static String id="1",token="A",role="driver";static boolean logged=true;public SessionManager(android.content.Context c){}public boolean isLoggedIn(){return logged;}public String getToken(){return token;}public String getId(){return id;}public String getUserId(){return id;}public String getRole(){return role;}public String normalizeRole(String r){return r;}}',
'com/transiva/app/FcmTokenCoordinator.java':'package com.transiva.app;public class FcmTokenCoordinator{static String hash(String token){return "hash:"+token;}}',
'com/transiva/app/DeviceIdentityManager.java':'package com.transiva.app;public class DeviceIdentityManager{public static String getInstallationUuid(android.content.Context c){return "device";}}',
'com/transiva/app/DriverNetworkExecutor.java':'package com.transiva.app;public class DriverNetworkExecutor{static Runnable task;static boolean reject;public static boolean execute(Runnable r){if(reject)return false;task=r;return true;}static void flush(){Runnable r=task;task=null;r.run();}}',
'com/transiva/app/DriverMessageApi.java':'package com.transiva.app;public class DriverMessageApi{static String url;static org.json.JSONObject next;public static org.json.JSONObject get(SessionManager s,String u,DriverSessionOwner o)throws Exception{url=u;o.check();return next;}}',
'com/transiva/app/DriverChatRoomActivity.java':'package com.transiva.app;public class DriverChatRoomActivity{}',
'com/transiva/app/WaveLoadGuard.java':'package com.transiva.app;public class WaveLoadGuard{public static long jitter(long n){return n;}}',
'com/transiva/app/DriverPollingCoordinator.java':'package com.transiva.app;public class DriverPollingCoordinator{public static long interval(android.content.Context c,long n){return n;}}',
'com/transiva/app/TransivaDriverCrashReporter.java':'package com.transiva.app;public class TransivaDriverCrashReporter{public static void nonFatal(String s,Exception e){throw new RuntimeException(e);}}',
'com/transiva/app/TransivaDiagnostics.java':'package com.transiva.app;public class TransivaDiagnostics{public static void error(android.content.Context c,String a,String b,Throwable t){throw new RuntimeException(t);}}',
'com/transiva/app/DriverApiConfig.java':'package com.transiva.app;public class DriverApiConfig{public static String endpoint(String s){return "https://transiva.my.id/server/"+s;}}',
'com/transiva/app/driver/data/DriverConnectionRepository.java':'''package com.transiva.app.driver.data;import java.net.*;import java.io.*;public class DriverConnectionRepository{
 public static String reply="{}";public static int status=200;public static boolean changeSession;public static HttpURLConnection last;
 public static HttpURLConnection open(String url)throws Exception{last=new HttpURLConnection(new URL(url)){public void connect(){}public boolean usingProxy(){return false;}public void disconnect(){}public int getResponseCode(){return status;}public InputStream getInputStream(){if(changeSession)try{Class<?> c=Class.forName("com.transiva.app.SessionManager");java.lang.reflect.Field f=c.getDeclaredField("token");f.setAccessible(true);f.set(null,"B");}catch(Exception e){throw new RuntimeException(e);}return new ByteArrayInputStream(reply.getBytes(java.nio.charset.StandardCharsets.UTF_8));}};return last;}
}''',
'com/transiva/app/NoticeProbe.java':'''package com.transiva.app;
import java.util.*;import android.content.*;import org.json.*;import com.transiva.app.driver.data.DriverConnectionRepository;
public class NoticeProbe{
 static int checks;static Context context=new Context();
 static void check(boolean v,String s){if(!v)throw new AssertionError(s);checks++;System.out.println("PASS "+s);}
 static void poll(JSONObject response)throws Exception{DriverMessageApi.next=response;java.lang.reflect.Method m=DriverChatNotificationPoller.class.getDeclaredMethod("check");m.setAccessible(true);m.invoke(null);DriverNetworkExecutor.flush();}
 static JSONObject update(int id,String status)throws Exception{return new JSONObject().put("success",true).put("notification_policy",2).put("last_id",id).put("messages",new JSONArray().put(new JSONObject().put("id",id).put("room_id","ROOM-1").put("order_id","1").put("status",status)));}
 static Map<String,String> push(int id){Map<String,String> p=new HashMap<>();p.put("chat_id",""+id);p.put("room_id","ROOM-2");return p;}
 static void response(int id,boolean eligible){DriverConnectionRepository.reply="{\\"success\\":true,\\"eligible\\":"+eligible+",\\"chat_id\\":"+id+"}";}
 public static void main(String[] args)throws Exception{
  for(String t:new String[]{"webrtc_call","transiva_order","driver_global_mention","merchant_driver_chat","wallet_transfer","general"})check(!DriverChatNotificationPolicy.guarded(t),"existing category route unchanged: "+t);
  check(DriverChatNotificationPolicy.guarded("CHAT_MESSAGE"),"customer order chat gets dedicated validation");
  for(String s:new String[]{"finished","cancelled","expired","rejected","completed",""})check(!DriverChatNotificationPolicy.active(s),"terminal state rejected: "+s);
  for(String s:new String[]{"driver_accepted","arrived_pickup","on_delivery","arrived_delivery"})check(DriverChatNotificationPolicy.active(s),"order state preserved: "+s);
  DriverSessionOwner a=DriverSessionOwner.capture(context);java.util.concurrent.atomic.AtomicInteger wins=new java.util.concurrent.atomic.AtomicInteger();List<Thread> threads=new ArrayList<>();
  for(int i=0;i<40;i++){Thread t=new Thread(()->{if(DriverChatNotificationState.claim(context,a,100))wins.incrementAndGet();});threads.add(t);t.start();}for(Thread t:threads)t.join();
  check(wins.get()==1,"FCM/poller concurrency has exactly one durable winner");check(!DriverChatNotificationState.claim(new Context(),DriverSessionOwner.capture(new Context()),100),"receipt survives host/context recreation");
  SessionManager.id="2";check(!DriverChatNotificationState.claim(context,a,101),"old owner cannot claim new-account notification");check(DriverChatNotificationState.claim(context,DriverSessionOwner.capture(context),100),"receipt isolated by account");SessionManager.id="1";
  context.getSharedPreferences("transiva_message_unread_v1",0).edit().putInt("order_OLD",4).commit();check(DriverMessageUnreadRepository.totalUnread(context)==0,"ownerless legacy badges are ignored");DriverMessageUnreadRepository.markUnread(context,"1","ROOM-1");check(DriverMessageUnreadRepository.totalUnread(context)==1,"current account unread works");SessionManager.id="2";check(DriverMessageUnreadRepository.totalUnread(context)==0,"badge cannot leak across accounts");SessionManager.id="1";
  DriverChatNotificationPoller.start(context);poll(update(200,"driver_accepted"));check(android.app.NotificationManager.count==0&&DriverMessageApi.url.contains("bootstrap=1"),"fresh-install history is silent");poll(update(201,"driver_accepted"));check(android.app.NotificationManager.count==1&&DriverMessageApi.url.contains("bootstrap=0"),"new unread chat notifies after bootstrap");poll(update(201,"driver_accepted"));check(android.app.NotificationManager.count==1,"repeated cursor response is silent");
  check(DriverMessageUnreadRepository.totalUnread(context)==2,"poll-only chat updates the same unread count once");DriverMessageUnreadRepository.markRead(context,"different-order-alias","ROOM-1");check(DriverMessageUnreadRepository.totalUnread(context)==0,"opening the room through a different order alias clears the poll-only badge");
  DriverChatNotificationState.claim(context,a,202);poll(update(202,"driver_accepted"));check(android.app.NotificationManager.count==1,"poller cannot repeat message already notified by FCM");poll(update(203,"finished"));check(android.app.NotificationManager.count==1,"client rejects terminal order defensively");DriverChatNotificationPoller.setOpenRoom("ROOM-1");poll(update(204,"driver_accepted"));check(android.app.NotificationManager.count==1,"currently open room stays silent");DriverChatNotificationPoller.clearOpenRoom("ROOM-1");
  DriverMessageUnreadRepository.markUnread(context,"5","ROOM-5",290);
  DriverMessageUnreadRepository.markUnread(context,"5","ROOM-5",291);
  DriverMessageUnreadRepository.markUnread(context,"5","ROOM-5",291);
  check(DriverMessageUnreadRepository.unreadCount(context,"5","ROOM-5")==2,"event IDs deduplicate all input paths");
  DriverMessageUnreadRepository.markReadThrough(context,"5","ROOM-5",290);
  DriverMessageUnreadRepository.markUnread(context,"5","ROOM-5",290);
  check(DriverMessageUnreadRepository.unreadCount(context,"5","ROOM-5")==1,"delayed already-read FCM stays cleared and newer unread survives");
  DriverMessageUnreadRepository.markReadThrough(context,"5","ROOM-5",291);
  check(DriverMessageUnreadRepository.unreadCount(context,"5","ROOM-5")==0,"read receipt clears only the confirmed messages");
  long beforeOffer=System.currentTimeMillis()-1;
  check(DriverBubbleOrders.offer(context,"816","orders",30_000),"offer creates a bubble badge");
  DriverBubbleOrders.reconcile(context,new JSONArray(),beforeOffer);
  check(DriverBubbleOrders.count(context)==1,"snapshot cannot remove a newer push");
  DriverBubbleOrders.reconcile(context,new JSONArray(),System.currentTimeMillis()+1);
  check(DriverBubbleOrders.count(context)==0,"fresh empty snapshot clears a withdrawn offer");
  DriverBubbleOrders.offer(context,"817","pickup_orders",30_000);
  JSONArray activeOffers=new JSONArray().put(new JSONObject().put("id","817").put("source","pickup_orders").put("remaining_seconds",25));
  DriverBubbleOrders.reconcile(context,activeOffers,System.currentTimeMillis()+1);
  check(DriverBubbleOrders.count(context)==1,"snapshot keeps an actionable offer");
  DriverBubbleOrders.resolve(context,"817","pickup_orders");
  check(DriverBubbleOrders.count(context)==0,"accepting clears the offer badge");
  long serverExpiry=System.currentTimeMillis()/1000L+20;
  JSONObject fromSignal=new JSONObject().put("id","818").put("source","orders")
    .put("remaining_seconds",20).put("offer_expires_epoch",serverExpiry);
  JSONObject anotherSource=new JSONObject().put("id","818").put("source","pickup_orders").put("remaining_seconds",20);
  long signalRequested=System.currentTimeMillis()+1;
  DriverBubbleOrders.reconcile(context,new JSONArray().put(fromSignal).put(anotherSource),signalRequested);
  check(DriverBubbleOrders.count(context)==2,"signal adds missed offers even when starting from zero, with source-safe keys");
  DriverBubbleOrders.reconcile(context,new JSONArray().put(fromSignal).put(anotherSource),signalRequested+1);
  check(DriverBubbleOrders.count(context)==2,"duplicate snapshots do not raise the badge");
  DriverBubbleOrders.resolve(context,"818","orders");
  check(DriverBubbleOrders.count(context)==1,"accepting one of two offers decrements count");
  DriverBubbleOrders.reconcile(context,new JSONArray().put(fromSignal).put(anotherSource),signalRequested+2);
  check(DriverBubbleOrders.count(context)==1,"in-flight snapshot cannot revive accepted offer");
  check(!DriverBubbleOrders.offer(context,"818","orders",20_000),"delayed FCM cannot revive accepted offer");
  DriverBubbleOrders.resolve(context,"818","pickup_orders");
  check(DriverBubbleOrders.count(context)==0,"accepting the last offer hides the badge");
  DriverBubbleOrders.reconcile(context,new JSONArray().put(new JSONObject().put("id","819").put("source","orders")
    .put("queued",true).put("remaining_seconds",20)),signalRequested+3);
  check(DriverBubbleOrders.count(context)==0,"confirmed queued orders do not count as unanswered offers");
  check(DriverBubbleOrders.offer(context,"820","orders",20_000,4),"numbered offer creates a badge");
  long beforeResolve=System.currentTimeMillis();
  DriverBubbleOrders.resolve(context,"820","orders",4);
  JSONObject sameBatch=new JSONObject().put("id","820").put("source","orders").put("remaining_seconds",20).put("batch_no",4);
  long afterResolve=System.currentTimeMillis()+1;
  DriverBubbleOrders.reconcile(context,new JSONArray().put(sameBatch),afterResolve);
  check(DriverBubbleOrders.count(context)==0,"same batch stays resolved even in a later snapshot");
  JSONObject nextBatch=new JSONObject(sameBatch.toString()).put("batch_no",5);
  DriverBubbleOrders.reconcile(context,new JSONArray().put(nextBatch),beforeResolve);
  check(DriverBubbleOrders.count(context)==0,"snapshot started before resolution cannot reopen the badge");
  DriverBubbleOrders.reconcile(context,new JSONArray().put(nextBatch),afterResolve);
  check(DriverBubbleOrders.count(context)==1,"later snapshot can advertise an explicitly newer batch");
  check(!DriverBubbleOrders.offer(context,"820","orders",20_000,4),"old push cannot replace a newer batch");
  DriverBubbleOrders.resolve(context,"820","orders",4);
  check(DriverBubbleOrders.count(context)==1,"a delayed resolution cannot clear a newer batch");
  DriverBubbleOrders.resolve(context,"820","orders",5);
  check(DriverBubbleOrders.count(context)==0,"resolving the current batch clears the badge");
  Map<String,String> melani=Map.of("type","melani_reminder","target_session_hash","session-A","reminder_id","melani:rest:1:100");
  check(DriverFcmPolicy.dedupeKey("attempt-A",melani).equals(DriverFcmPolicy.dedupeKey("attempt-B",melani)),
    "Melani delivery retries share a session-scoped receipt");
  response(300,true);check(DriverChatNotificationGate.dispatch(context,push(300),()->{}),"valid new FCM message accepted");check(DriverConnectionRepository.last.getConnectTimeout()==3000&&DriverConnectionRepository.last.getReadTimeout()==4000&&!DriverConnectionRepository.last.getInstanceFollowRedirects(),"FCM validation uses bounded transport and no credential redirects");check(!DriverChatNotificationGate.dispatch(context,push(300),()->{}),"FCM retry cannot replay same chat ID");
  response(301,false);check(!DriverChatNotificationGate.dispatch(context,push(301),()->{}),"server read/terminal rejection suppresses FCM");response(302,true);Map<String,String> wrong=push(302);wrong.put("target_user_id","2");check(!DriverChatNotificationGate.dispatch(context,wrong,()->{}),"wrong target account rejected");wrong=push(302);wrong.put("target_app_scope","customer");check(!DriverChatNotificationGate.dispatch(context,wrong,()->{}),"wrong app scope rejected");
  DriverConnectionRepository.status=503;check(!DriverChatNotificationGate.dispatch(context,push(302),()->{}),"server outage never promotes an unverified old alert");DriverConnectionRepository.status=200;check(DriverChatNotificationGate.dispatch(context,push(302),()->{}),"verification failure does not consume receipt; later retry works");
  response(304,true);check(!DriverChatNotificationGate.dispatch(context,push(303),()->{}),"mismatched server message ID rejected");response(305,true);DriverConnectionRepository.changeSession=true;check(!DriverChatNotificationGate.dispatch(context,push(305),()->{}),"session replacement during validation rejected");DriverConnectionRepository.changeSession=false;SessionManager.token="A";
  Map<String,String> fresh=push(306);long now=System.currentTimeMillis()/1000L;
  fresh.put("type","chat_message");fresh.put("sender_role","customer");fresh.put("target_user_id","1");
  fresh.put("target_app_scope","driver");fresh.put("target_session_hash","hash:A");
  fresh.put("chat_verified_epoch",Long.toString(now));fresh.put("chat_expires_epoch",Long.toString(now+300));
  DriverConnectionRepository.status=503;
  check(DriverChatNotificationGate.dispatch(context,fresh,()->{}),"fresh bound push does not wait for a second HTTP request");
  check(!DriverChatNotificationGate.dispatch(context,fresh,()->{}),"fresh push shares the durable replay ledger");
  fresh.put("chat_id","307");fresh.put("target_session_hash","hash:OLD");
  check(!DriverChatNotificationGate.dispatch(context,fresh,()->{}),"previous session cannot claim a fresh push");
  fresh.put("target_session_hash","hash:A");fresh.put("chat_verified_epoch",Long.toString(now-30));
  check(!DriverChatNotificationGate.dispatch(context,fresh,()->{}),"delayed push still requires online validation");
  fresh.put("chat_verified_epoch",Long.toString(now));
  DriverChatNotificationPoller.setOpenRoom("ROOM-2");
  check(!DriverChatNotificationGate.dispatch(context,fresh,()->{}),"fresh push refreshes an open room without another alert");
  DriverChatNotificationPoller.clearOpenRoom("ROOM-2");DriverConnectionRepository.status=200;
  DriverNetworkExecutor.reject=true;java.lang.reflect.Method chk=DriverChatNotificationPoller.class.getDeclaredMethod("check");chk.setAccessible(true);chk.invoke(null);java.lang.reflect.Field inFlight=DriverChatNotificationPoller.class.getDeclaredField("IN_FLIGHT");inFlight.setAccessible(true);check(!((java.util.concurrent.atomic.AtomicBoolean)inFlight.get(null)).get(),"saturated executor releases poller busy flag");DriverNetworkExecutor.reject=false;poll(update(205,"driver_accepted"));check(android.app.NotificationManager.count==2,"polling recovers after queue rejection");
  java.lang.reflect.Method show=DriverChatNotificationPoller.class.getDeclaredMethod("show",Context.class,JSONObject.class);show.setAccessible(true);
  show.invoke(null,context,new JSONObject().put("id",400).put("message","[[STICKER]]ts_v1_01"));
  check("🐻 Customer mengirim stiker Travi & Siva".equals(androidx.core.app.NotificationCompat.lastText),"sticker notification is readable without loading sticker UI");
  show.invoke(null,context,new JSONObject().put("id",401).put("message","[[STICKER]]ts_v2_99"));
  check(!androidx.core.app.NotificationCompat.lastText.contains("[[STICKER]]"),"future sticker ID does not expose protocol in notification");
  show.invoke(null,context,new JSONObject().put("id",404).put("message","[[STICKER]]sp_0123456789abcdef01234567"));
  check("🐻 Customer mengirim stiker".equals(androidx.core.app.NotificationCompat.lastText),"store sticker uses generic notification without loading sticker UI");
  show.invoke(null,context,new JSONObject().put("id",402).put("message","[[IMAGE2]]preview|hd"));
  check("📷 Customer mengirim foto".equals(androidx.core.app.NotificationCompat.lastText),"photo notification preview preserved");
  show.invoke(null,context,new JSONObject().put("id",403).put("message","Sudah sampai kak"));
  check("Sudah sampai kak".equals(androidx.core.app.NotificationCompat.lastText),"plain text notification preview preserved");
  DriverChatNotificationPoller.stop();System.out.println("ANDROID CHAT NOTIFICATION: "+checks+" checks PASS");
 }
}'''
}
with tempfile.TemporaryDirectory(prefix='transiva-notice-client-') as temp:
 d=Path(temp)
 for n,s in files.items():p=d/n;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(s)
 sources=list(d.rglob('*.java'))+[app/(n+'.java') for n in ['DriverSessionOwner','NetworkSafetyRules','DriverChatNotificationPolicy','DriverChatNotificationState','DriverChatNotificationGate','FreshChatPush','DriverChatNotificationPoller','DriverMessageUnreadRepository','DriverBubbleOrders','PushExpiryPolicy','DriverFcmPolicy','SmartTrafficV103','RealtimePolicyV120']]
 subprocess.run([javac,'-cp',jar,'-d',str(d/'classes'),*map(str,sources)],check=True)
 subprocess.run(['java','-cp',str(d/'classes')+os.pathsep+jar,'com.transiva.app.NoticeProbe'],check=True)
