#!/usr/bin/env python3
"""Host JVM regression of production readiness/clock helpers; no Android keystore or live backend."""
import os, subprocess, tempfile
from pathlib import Path
root=Path(__file__).resolve().parents[2]
app=root/'app/src/main/java/com/transiva/app'
jar=root/'tools/reliability/vendor/json-20240303.jar'
sources={
'E2eeLocalStore.java':'''package com.transiva.app;
import org.json.JSONObject;
final class E2eeLocalStore {
 final JSONObject identity=new JSONObject().put("fingerprint","local");
 int confirmations; boolean changed;
 void confirm(String peer,JSONObject key) { confirmations++; if(changed)throw new SecurityException("changed"); }
}''',
'E2eeProtocol.java':'''package com.transiva.app;
import org.json.JSONObject;
final class E2eeProtocol { static String fingerprint(JSONObject key){return key.getString("fingerprint");} }''',
'E2eeDeviceRegression.java':'''package com.transiva.app;
import org.json.JSONObject;
final class E2eeDeviceRegression {
 static int count;
 static void check(boolean passed,String title){if(!passed)throw new AssertionError(title);count++;System.out.println("PASS "+title);}
 static JSONObject room(String remote){return new JSONObject().put("enabled",true).put("writable",true).put("peer","22").put("peer_key",new JSONObject()).put("own_fingerprint",remote).put("registered_device","local");}
 static boolean denies(boolean active,boolean blocked,JSONObject state){try{E2eeDeviceReadiness.requireWritable(active,blocked,state);return false;}catch(SecurityException expected){return true;}}
 public static void main(String[] args)throws Exception{
 E2eeLocalStore local=new E2eeLocalStore();
 JSONObject mismatch=room("different");
 check(E2eeDeviceReadiness.requiresTransfer("local","different"),"different device requires explicit transfer");
 check(!E2eeDeviceReadiness.prepare(local,mismatch,"local") && mismatch.optString("registered_device").isEmpty() && local.confirmations==0,"stale cached registration cannot override server fingerprint");
 check(denies(true,true,mismatch),"transfer blocks send");
 JSONObject noEnrollment=room("");
 check(!E2eeDeviceReadiness.prepare(local,noEnrollment,"") && denies(true,false,noEnrollment),"unregistered own device cannot send");
 JSONObject ready=room("local");
 check(E2eeDeviceReadiness.prepare(local,ready,"local") && !denies(true,false,ready),"same registered device can send");
 JSONObject missing=room("local");missing.remove("peer_key");
 check(!E2eeDeviceReadiness.prepare(local,missing,"local") && denies(true,false,missing),"missing recipient key blocks send");
 check(denies(true,false,room("local").put("writable",false)),"closed room stays read-only");
 check(denies(false,false,ready)&&denies(true,false,null),"inactive or missing room fails closed");
 local.changed=true;
 try{E2eeDeviceReadiness.prepare(local,ready,"local");throw new AssertionError("changed peer accepted");}catch(SecurityException expected){check(denies(true,true,ready),"changed peer still requires manual trust");}
 E2eeServerClock clock=new E2eeServerClock();
 check(!clock.fresh(1000)&&clock.now(1000,123)==123,"no server time initially uses wall fallback");
 clock.observe(1790000000L,10000);
 check(clock.fresh(11000)&&clock.now(12000,1)==1790000002L,"server time corrects device drift");
 clock.observe(0,13000);check(clock.now(14000,1)==1790000004L,"invalid server time cannot replace good sample");
 check(!clock.fresh(9999)&&!clock.fresh(310001)&&clock.now(310001,456)==456,"expired or reversed monotonic sample falls back");
 clock.observe(1790000100L,40000);clock.observe(1790000000L,20000);
 check(clock.now(41000,1)==1790000101L,"older response does not replace newer clock observation");
 System.out.println(count+" device readiness and clock checks passed");
 }
}'''
}
with tempfile.TemporaryDirectory() as d:
 p=Path(d)
 for name,src in sources.items():(p/name).write_text(src)
 subprocess.run([os.environ.get('JAVAC_BIN','javac'),'-cp',str(jar),'-d',d,*map(str,p.glob('*.java')),str(app/'E2eeDeviceReadiness.java'),str(app/'E2eeServerClock.java')],check=True)
 subprocess.run(['java','-cp',d+os.pathsep+str(jar),'com.transiva.app.E2eeDeviceRegression'],check=True)


# Compile the real production field declarations and constructor assignments.
# This isolates Java definite-assignment rules from Android SDK dependencies.
# The original V9.2.1 field lambda fails javac with chatControls uninitialized.
import re
entry=(app/'E2eeEntry.java').read_text()
controls=re.search(r'private final E2eeChatControls chatControls;',entry).group()
listener=re.search(r'private final android\.view\.ViewTreeObserver\.OnScrollChangedListener earlierScroll(?:\s*=\s*\(\) -> \{.*?\})?;',entry,re.S).group()
start=entry.index('private E2eeEntry(')
end=entry.index('banner.addOnAttachStateChangeListener(this);',start)
constructor=entry[start:end]
controls_init=re.search(r'chatControls\s*=\s*new E2eeChatControls\([^;]+\);',constructor).group()
listener_init=re.search(r'earlierScroll\s*=\s*\(\) -> \{.*?\};',constructor,re.S)
assignments=[(constructor.index(controls_init),controls_init)]
if listener_init:
 assignments.append((listener_init.start(),listener_init.group()))
fragment="\n".join(value for _,value in sorted(assignments))
with tempfile.TemporaryDirectory() as d:
 p=Path(d)/'ScrollInitRegression.java'
 p.write_text("""
public class ScrollInitRegression {
 static class android { static class view { static class ViewTreeObserver {
 interface OnScrollChangedListener { void onScrollChanged(); }
 }}}
 static class E2eeChatControls {
 E2eeChatControls(Object... args) {}
 void onScroll() { sequence += "C"; }
 }
 static String sequence="";
 """+controls+"\n"+listener+"""
 ScrollInitRegression() {
 Object host=null,page=null,scroll=null,banner=null;
 """+fragment+"""
 }
 void loadEarlierOnScroll() { sequence += "H"; }
 void scheduleVisible() { sequence += "R"; }
 public static void main(String[] args) {
 new ScrollInitRegression().earlierScroll.onScrollChanged();
 if (!"HRC".equals(sequence)) throw new AssertionError(sequence);
 System.out.println("PASS E2eeEntry production scroll listener assignment and callback order");
 }
}
""")
 subprocess.run([os.environ.get('JAVAC_BIN','javac'),'-d',d,str(p)],check=True)
 subprocess.run(['java','-cp',d,'ScrollInitRegression'],check=True)
