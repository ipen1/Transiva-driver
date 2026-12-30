import pathlib, tempfile, subprocess, os
root=pathlib.Path(__file__).resolve().parents[2]
source=root/'app/src/main/java/com/transiva/app/SmartTrafficV103.java'
with tempfile.TemporaryDirectory() as tmp:
    d=pathlib.Path(tmp)
    clock=d/'android/os/SystemClock.java';clock.parent.mkdir(parents=True)
    clock.write_text('package android.os; public class SystemClock { public static long now=1000; public static long elapsedRealtime(){return now;} }')
    probe=d/'TrafficProbe.java'
    probe.write_text("""import com.transiva.app.SmartTrafficV103;
import android.os.SystemClock;
import java.net.*;
public class TrafficProbe {
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 static HttpURLConnection response(String scope,String retry)throws Exception {
 return new HttpURLConnection(new URL("https://example.invalid")) {
 public String getHeaderField(String name){return name.equals("Retry-After")?retry:name.equals("X-Transiva-Traffic-Scope")?scope:null;}
 public void connect(){} public void disconnect(){} public boolean usingProxy(){return false;}
 }; }
 public static void main(String[] args)throws Exception {
 String a="check_order_status.php", b="driver_navigation_state.php";
 check(SmartTrafficV103.poll(a));check(SmartTrafficV103.poll("https://example.invalid/"+b+"?x=/write.php"));
 check(!SmartTrafficV103.poll("createOrder.php"));check(!SmartTrafficV103.poll("sendChat.php"));
 SmartTrafficV103.observe(response(null," 2 "),429,0,"",a);
 check(SmartTrafficV103.remaining(a)==2000);check(SmartTrafficV103.remaining(b)==0);check(SmartTrafficV103.remaining()==0);
 SmartTrafficV103.observe(response(null,"3"),503,0,"ROUTE_ERROR","ride_payment_quote.php");
 check(SmartTrafficV103.remaining()==0);
 SmartTrafficV103.observe(response("database","4"),503,0,"",a);
 check(SmartTrafficV103.remaining()==4000);check(SmartTrafficV103.remaining(a)==4000);
 check(SmartTrafficV103.remaining(b)==2000); // V11.1 live recovery bypasses unrelated global delay, never its own endpoint deadline.
 check(SmartTrafficV103.remaining("getChat.php")==4000);
 SystemClock.now+=4001;check(SmartTrafficV103.remaining(a)==0);
 check(SmartTrafficV103.retrySeconds(response(null,"100"),0)==60);
 check(SmartTrafficV103.interval(a,1000)>=1000);
 // V15: an advisory successful idle response must never postpone a live request or a write.
 HttpURLConnection hint=new HttpURLConnection(new URL("https://example.invalid")){
 public String getHeaderField(String name){return name.equals("X-Transiva-Idle-Poll-Jitter-Ms")?"1000":null;}
 public void connect(){} public void disconnect(){} public boolean usingProxy(){return false;}
 };
 String idle="get_customer_chat_updates.php";
 SmartTrafficV103.observe(hint,200,0,"",idle);
 check(SmartTrafficV103.remaining(idle)==0);check(SmartTrafficV103.remaining(a)==0);
 for(int i=0;i<100;i++){
   long live=SmartTrafficV103.interval(a,1000), notification=SmartTrafficV103.interval(idle,1000);
   check(live>=1000&&live<1100);check(notification>=1000&&notification<=2099);
 }
 SystemClock.now+=60001;
 for(int i=0;i<20;i++)check(SmartTrafficV103.interval(idle,1000)<1100);

 // Explicit endpoint overload must not pause unrelated traffic.
 HttpURLConnection queued=response("endpoint","3");
 SmartTrafficV103.observe(queued,503,0,"DATABASE_CONNECTION_FAILED","getChat.php");
 check(SmartTrafficV103.remaining()==0);check(SmartTrafficV103.remaining("getChat.php")==3000);
 check(SmartTrafficV103.remaining("driver_order_signal.php")==0);
 SmartTrafficV103.Lease foreground=SmartTrafficV103.claim("order-status","alice","order1",0);
 check(foreground!=null);check(SmartTrafficV103.claim("order-status","alice","order1",0)==null);
 SmartTrafficV103.Lease other=SmartTrafficV103.claim("order-status","bob","order1",0);
 check(other!=null);other.close();foreground.success();foreground.close();
 check(SmartTrafficV103.claim("order-status","alice","order1",4500)==null);
 SystemClock.now+=4501;
 SmartTrafficV103.Lease next=SmartTrafficV103.claim("order-status","alice","order1",4500);
 check(next!=null);foreground.close();
 check(SmartTrafficV103.claim("order-status","alice","order1",0)==null);
 next.close();
 SmartTrafficV103.Lease retry=SmartTrafficV103.claim("order-status","alice","order1",4500);
 check(retry!=null);retry.close();
 System.out.println("PASS V10.5 lease isolation, release, stale owner, endpoint-only queue"); 
 System.out.println("PASS scoped backoff, read-only policy, DB retry, expiry");
 }}""")
    subprocess.run([os.environ.get('JAVAC_BIN','javac'),'-d',tmp,str(clock),str(probe),str(source)],check=True)
    subprocess.run(['java','-cp',tmp,'TrafficProbe'],check=True)
