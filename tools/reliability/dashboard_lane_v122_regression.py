#!/usr/bin/env python3
"""Exercise the actual bounded dashboard read lane, not a fake queue."""
from pathlib import Path
import subprocess,tempfile,os
root=Path(__file__).resolve().parents[2]
with tempfile.TemporaryDirectory() as tmp:
 p=Path(tmp);f=p/'android/util/Log.java';f.parent.mkdir(parents=True)
 f.write_text('package android.util;public class Log{public static int w(String t,String m){return 0;}}')
 (p/'Probe.java').write_text('''import com.transiva.app.DriverNetworkExecutor;import java.util.concurrent.*;
 class Probe{
 static void ck(boolean b,String msg){if(!b)throw new AssertionError(msg);System.out.println("PASS "+msg);}
 public static void main(String[] a)throws Exception{
  CountDownLatch running=new CountDownLatch(2), release=new CountDownLatch(1),action=new CountDownLatch(1);
  for(int i=0;i<2;i++){FutureTask<Void> task=new FutureTask<>(()->{running.countDown();release.await();return null;});ck(DriverNetworkExecutor.executeDashboardRead(task),"dashboard worker admitted");}
  ck(running.await(3,TimeUnit.SECONDS),"dashboard workers occupied independently");
  FutureTask<?>[] queued=new FutureTask<?>[8];for(int i=0;i<8;i++){queued[i]=new FutureTask<Void>(()->null);ck(DriverNetworkExecutor.executeDashboardRead(queued[i]),"bounded read queue admits available slot");}
  FutureTask<Void> next=new FutureTask<>(()->null);ck(!DriverNetworkExecutor.executeDashboardRead(next),"dashboard saturation rejects safely");
  DriverNetworkExecutor.cancelDashboardRead(queued[0]);
  ck(queued[0].isCancelled()&&DriverNetworkExecutor.executeDashboardRead(next),"canceled dashboard removed immediately");
  ck(DriverNetworkExecutor.executeOrderAction(action::countDown)&&action.await(3,TimeUnit.SECONDS),"order lane remains available under dashboard saturation");
  release.countDown();next.get(3,TimeUnit.SECONDS);
  ck(!queued[0].isDone()||queued[0].isCancelled(),"canceled read never runs");
 }
 }''')
 subprocess.run([os.getenv('JAVAC_BIN','javac'),'-d',str(p/'classes'),str(f),str(p/'Probe.java'),str(root/'app/src/main/java/com/transiva/app/DriverNetworkExecutor.java')],check=True)
 subprocess.run([os.getenv('JAVA_BIN','java'),'-cp',str(p/'classes'),'Probe'],check=True,timeout=15)
