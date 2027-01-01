#!/usr/bin/env python3
"""Compile actual Driver dashboard presenter and repository against deterministic collaborators."""
from pathlib import Path
import tempfile,os,subprocess
root=Path(__file__).resolve().parents[2]
app=root/'app/src/main/java/com/transiva/app'
files={
'com/transiva/app/SmartTrafficV103.java':'package com.transiva.app;public class SmartTrafficV103{public static long remaining(String s){return 0;}}',
'com/transiva/app/DriverCircuitBreaker.java':'package com.transiva.app;public class DriverCircuitBreaker{public static long remainingMs(String s){return 0;}}',
'android/content/Context.java':'package android.content;public class Context{public Context getApplicationContext(){return this;}}',
'android/os/SystemClock.java':'package android.os;public class SystemClock{public static long now=1000;public static long elapsedRealtime(){return now;}}',
'android/os/Looper.java':'package android.os;public class Looper{public static Looper getMainLooper(){return new Looper();}}',
'android/os/Handler.java':'''package android.os;import java.util.*;public class Handler{static List<Runnable> q=new ArrayList<>();static Map<Runnable,Long> timers=new LinkedHashMap<>();public Handler(Looper l){} public boolean post(Runnable r){q.add(r);return true;}public boolean postDelayed(Runnable r,long n){timers.put(r,SystemClock.now+n);return true;}public void removeCallbacks(Runnable r){timers.remove(r);q.remove(r);}public void removeCallbacksAndMessages(Object o){timers.clear();q.clear();}public static void drain(){while(!q.isEmpty())q.remove(0).run();}public static void advance(long n){SystemClock.now+=n;for(Runnable r:new ArrayList<>(timers.keySet()))if(timers.containsKey(r)&&timers.get(r)<=SystemClock.now){timers.remove(r);r.run();}drain();}}''',
'com/transiva/app/DriverRequestGate.java':'package com.transiva.app;public class DriverRequestGate{public static boolean enter(String k){return true;}public static void leave(String k){}}',
'com/transiva/app/DriverSessionOwner.java':'package com.transiva.app;public class DriverSessionOwner{boolean closed;public static DriverSessionOwner capture(android.content.Context c){return new DriverSessionOwner();}public boolean current(){return !closed;}public void close(){closed=true;}public boolean runIfCurrent(Runnable r){if(closed)return false;r.run();return true;}}',
'com/transiva/app/DriverOrderTelemetry.java':'package com.transiva.app;public class DriverOrderTelemetry{public static void offer(android.content.Context c,String a,String b,String d,String e,long f,long g){}public static String deviceContext(android.content.Context c){return "";}public static void local(android.content.Context c,String s){}}',
'com/transiva/app/SessionManager.java':'package com.transiva.app;public class SessionManager{public int updates;public android.content.Context getContext(){return new android.content.Context();}public String getId(){return "1";}public String getUserId(){return "1";}public void updateDriverRuntime(org.json.JSONObject j){updates++;}public void put(String a,String b){}}',
'com/transiva/app/DriverNetworkExecutor.java':'package com.transiva.app;public class DriverNetworkExecutor{public static java.util.List<Runnable> q=new java.util.ArrayList<>();public static boolean execute(Runnable r){q.add(r);return true;}public static boolean executeOrderAction(Runnable r){return execute(r);}public static boolean executeDashboardRead(java.util.concurrent.FutureTask<?> r){return execute(r);}public static void cancelDashboardRead(java.util.concurrent.FutureTask<?> r){if(r!=null){r.cancel(true);q.remove(r);}}public static void drain(){while(!q.isEmpty())q.remove(0).run();}}',
'com/transiva/app/DriverOrderActions.java':'package com.transiva.app;import com.transiva.app.driver.data.DriverApiClient;import com.transiva.app.driver.domain.DriverOrder;public class DriverOrderActions{public static DriverOrder accept(DriverApiClient a,String b,String c,String d){return new DriverOrder();}public static String cancel(DriverApiClient a,SessionManager s,String b,String c,String d,String e,long f,long g,String h){return "ok";}}',
'com/transiva/app/DriverBubbleOrders.java':'package com.transiva.app;public class DriverBubbleOrders{public static void resolve(android.content.Context c,String a,String b){}}',
'com/transiva/app/driver/domain/DriverDashboardState.java':'package com.transiva.app.driver.domain;public class DriverDashboardState{}',
'com/transiva/app/driver/domain/DriverOrder.java':'package com.transiva.app.driver.domain;public class DriverOrder{}',
'com/transiva/app/driver/data/DriverDashboardMapper.java':'package com.transiva.app.driver.data;public class DriverDashboardMapper{static com.transiva.app.driver.domain.DriverDashboardState map(org.json.JSONObject j){return new com.transiva.app.driver.domain.DriverDashboardState();}}',
'com/transiva/app/driver/data/DriverApiClient.java':'''package com.transiva.app.driver.data;import org.json.*;import com.transiva.app.SessionManager;import java.util.*;
public class DriverApiClient{public static List<DriverApiClient> all=new ArrayList<>();public static int reads;public boolean closed;public DriverApiClient(SessionManager s){all.add(this);}public DriverApiClient(SessionManager s,boolean fast){this(s);}public static class Result{public final int status=200;public final JSONObject body;Result(JSONObject b){body=b;}}public static class ApiException extends Exception{public int status;public String code;}public Result get(String x)throws ApiException{if(closed)throw new ApiException();reads++;return new Result(new JSONObject().put("driver",new JSONObject()));}public Result getOnce(String x)throws ApiException{return get(x);}public Result postIdempotent(String e,JSONObject p){return new Result(p);}public void shutdown(){closed=true;}public boolean applyIfCurrent(Runnable r){if(closed)return false;r.run();return true;}}''',
'Probe.java':'''import com.transiva.app.*;import com.transiva.app.driver.data.*;import com.transiva.app.driver.domain.*;import com.transiva.app.driver.presentation.*;import android.os.*;import java.util.*;
class Probe{
 static int n;static void ck(boolean b,String s){if(!b)throw new AssertionError(s);n++;System.out.println("PASS "+s);}
 static class View implements DriverDashboardContract.View{int shown,actions;public void showLoading(boolean v){}public void showDashboard(DriverDashboardState s){shown++;}public void showActionLoading(String a,boolean b){}public void showMessage(String m){}public void showSessionExpired(){}public void openTrip(DriverOrder o){}}
 static class Repo implements DriverDashboardRepository{int loads,cancels;boolean lastFresh;DashboardCallback old;List<DashboardCallback> cb=new ArrayList<>();ActionCallback action;public void loadDashboard(boolean fresh,DashboardCallback c){loads++;lastFresh=fresh;cb.add(c);}public void cancelDashboardRead(){cancels++;}public void setOnline(boolean o,String t,ActionCallback c){action=c;}public void acceptOrder(String a,String b,String t,ActionCallback c){action=c;}public void cancelOrder(String a,String b,String d,String r,ActionCallback c){action=c;}public void destroy(){}}
 public static void main(String[] a){
 View v=new View();Repo r=new Repo();DriverDashboardPresenter p=new DriverDashboardPresenter(r,v);
 p.load(false);p.pauseDashboard();SystemClock.now+=3*3600*1000L;p.resumeDashboard();p.load(false);
 ck(r.loads==2&&r.cancels==1,"long background cancels obsolete read gate");
 r.cb.get(0).onSuccess(new DriverDashboardState());Handler.drain();ck(v.shown==0,"late pre-sleep callback discarded");
 r.cb.get(1).onSuccess(new DriverDashboardState());Handler.drain();ck(v.shown==1,"fresh response displayed");
 p.load(false);Handler.advance(35000);p.load(false);ck(r.loads==4,"watchdog releases stuck read");
 p.setOnline(true,"bike");int before=r.loads;p.pauseDashboard();SystemClock.now+=7200000;p.resumeDashboard();p.load(false);ck(r.loads==before&&r.action!=null,"sleep recovery does not unlock mutation");
 r.action.onSuccess("ok",null);Handler.drain();ck(r.loads==before+1,"only confirmed action permits next read");
 p.refreshOrders();p.pauseDashboard();SystemClock.now+=16000;p.resumeDashboard();p.load(false);ck(r.lastFresh,"canceled fresh-order intent survives resume");p.destroy();
 View rv=new View();Repo rr=new Repo();DriverDashboardPresenter rp=new DriverDashboardPresenter(rr,rv);rp.load(false);rr.cb.get(0).onError(503,"TRAFFIC_COOLDOWN","busy");Handler.drain();Handler.advance(2000);ck(rr.loads==2,"transient driver read recovers automatically");rr.cb.get(1).onError(503,"TRAFFIC_COOLDOWN","busy");Handler.drain();rp.pauseDashboard();Handler.advance(100000);ck(rr.loads==2,"driver recovery stops in background");rp.destroy();
 SessionManager session=new SessionManager();DriverDashboardRepositoryImpl real=new DriverDashboardRepositoryImpl(session);int[] callbacks={0};
 DriverDashboardRepository.DashboardCallback cb=new DriverDashboardRepository.DashboardCallback(){public void onSuccess(DriverDashboardState s){callbacks[0]++;}public void onError(int h,String c,String m){}};
 real.loadDashboard(false,cb);DriverApiClient first=DriverApiClient.all.get(2);real.cancelDashboardRead();ck(DriverNetworkExecutor.q.isEmpty(),"obsolete dashboard task removed from worker queue");real.loadDashboard(false,cb);
 DriverNetworkExecutor.drain();
 ck(first.closed&&callbacks[0]==1&&session.updates==1&&DriverApiClient.reads==1,"canceled queued read never reaches network or runtime profile");
 ck(!DriverApiClient.all.get(0).closed&&!DriverApiClient.all.get(1).closed,"cancel read preserves both mutation clients");
 real.destroy();System.out.println("DRIVER RESUME: "+n+" checks PASS");
 }}'''
}
with tempfile.TemporaryDirectory() as t:
 p=Path(t)
 for k,v in files.items():
  f=p/k;f.parent.mkdir(parents=True,exist_ok=True);f.write_text(v)
 jar=root/'tools/reliability/vendor/json-20240303.jar'
 production=[app/n for n in ['driver/domain/DriverDashboardRepository.java','driver/presentation/DriverDashboardContract.java','driver/presentation/DriverDashboardPresenter.java','driver/data/DriverDashboardRepositoryImpl.java']]
 subprocess.run([os.getenv('JAVAC_BIN','javac'),'-cp',str(jar),'-d',str(p/'classes'),*map(str,p.rglob('*.java')),*map(str,production)],check=True)
 subprocess.run([os.getenv('JAVA_BIN','java'),'-cp',str(p/'classes')+os.pathsep+str(jar),'Probe'],check=True)
