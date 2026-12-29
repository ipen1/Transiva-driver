#!/usr/bin/env python3
"""Host JVM: production identity reconciliation + actual vendored Tink crypto.
Android Base64, network and disk store are substituted; device/HTTP tests remain separate."""
import os, subprocess, tempfile
from pathlib import Path
root=Path(__file__).resolve().parents[2]
app=root/'app/src/main/java/com/transiva/app'
jsonjar=root/'tools/reliability/vendor/json-20240303.jar'
tink=root/'tools/vendor/maven/com/google/crypto/tink/tink-android/1.16.0/tink-android-1.16.0.jar'
cp=os.pathsep.join(map(str,[jsonjar,tink]))
sources={
'android/util/Base64.java':'''package android.util;public class Base64 {public static final int NO_WRAP=2,DEFAULT=0;public static String encodeToString(byte[] b,int f){return java.util.Base64.getEncoder().encodeToString(b);}public static byte[] decode(String s,int f){return java.util.Base64.getDecoder().decode(s);}}''',
'com/transiva/app/E2eeApi.java':'''package com.transiva.app;import org.json.JSONObject;class E2eeApi {
 String fp;String action="";int calls;boolean reject;void requireCurrent(){}
 JSONObject request(JSONObject body)throws Exception{calls++;action=body.getString("action");if(reject)throw new SecurityException("proof rejected");return new JSONObject().put("own_fingerprint",fp).put("device_verified",true);}
 static class HttpFailure extends Exception {String code="",ownFingerprint="";}
}''',
'com/transiva/app/E2eeLocalStore.java':'''package com.transiva.app;import org.json.JSONObject;import com.google.crypto.tink.KeysetHandle;
class E2eeLocalStore {JSONObject identity,generated;KeysetHandle key;int adopted;
 E2eeLocalStore(JSONObject i,KeysetHandle k){identity=generated=i;key=k;}
 boolean adoptRegisteredIdentity(JSONObject c)throws Exception{if(!E2eeIdentityEngine.sameLocalKeys(generated,c,key))return false;identity=c;adopted++;return true;}
}''',
'com/transiva/app/IdentityRegression.java':'''package com.transiva.app;
import com.google.crypto.tink.KeysetHandle;import org.json.JSONObject;
class IdentityRegression {
 static int n;
 static void check(boolean ok,String text){if(!ok)throw new AssertionError(text);n++;System.out.println("PASS "+text);}
 static JSONObject pub(KeysetHandle k,String signing)throws Exception{return new JSONObject().put("encryption",E2eeProtocol.b64(E2eeProtocol.encodeKey(k.getPublicKeysetHandle()))).put("signing",signing);}
 static JSONObject state(JSONObject key,boolean verified)throws Exception{return new JSONObject().put("identity_v10",true).put("own_key",key).put("own_fingerprint",key==null?"":E2eeProtocol.fingerprint(key)).put("device_verified",verified);}
 public static void main(String[] args)throws Exception{
 KeysetHandle k=E2eeProtocol.newEncryptionKey(),other=E2eeProtocol.newEncryptionKey();
 JSONObject same=pub(k,"signing-1"),different=pub(other,"signing-1");String fp=E2eeProtocol.fingerprint(same);
 check(E2eeIdentityEngine.sameLocalKeys(same,same,k),"exact registered key remains stable");
 check(!E2eeIdentityEngine.sameLocalKeys(same,different,k),"different encryption key rejected despite same signing identity");
 check(!E2eeIdentityEngine.sameLocalKeys(same,pub(k,"signing-2"),k),"different signing identity rejected despite same encryption key");
 byte[] old=E2eeProtocol.unb64(same.getString("encryption"));byte[] bytes=java.util.Arrays.copyOf(old,old.length+3);
 bytes[old.length]=(byte)0xa0;bytes[old.length+1]=6;bytes[old.length+2]=1;
 JSONObject alternate=new JSONObject(same.toString()).put("encryption",E2eeProtocol.b64(bytes));
 check(!fp.equals(E2eeProtocol.fingerprint(alternate)),"different protobuf serialization has different legacy fingerprint");
 check(E2eeIdentityEngine.sameLocalKeys(same,alternate,k),"actual Tink challenge proves same encryption private key");
 check(!E2eeIdentityEngine.sameLocalKeys(same,new JSONObject(same.toString()).put("encryption","invalid"),k),"malformed public encoding rejected");
 E2eeApi api=new E2eeApi();api.fp=fp;E2eeLocalStore local=new E2eeLocalStore(same,k);
 E2eeIdentityEngine.Enrollment e=E2eeIdentityEngine.reconcile(api,local,state(same,true));
 check(fp.equals(e.fingerprint)&&api.calls==0,"verified signed probe needs no extra network request");
 e=E2eeIdentityEngine.reconcile(api,local,state(same,false));
 check(fp.equals(e.fingerprint)&&"verify_identity".equals(api.action)&&api.calls==1,"unconfirmed same device proves possession silently");
 e=E2eeIdentityEngine.reconcile(api,local,state(null,false));
 check(fp.equals(e.fingerprint)&&"register".equals(api.action),"new registration requires confirmed server response");
 api.fp=E2eeProtocol.fingerprint(alternate);
 e=E2eeIdentityEngine.reconcile(api,local,state(alternate,true));
 check(e.fingerprint.equals(api.fp)&&local.adopted==1,"adopt previously registered bytes without changing key on server");
 int calls=api.calls;
 e=E2eeIdentityEngine.reconcile(api,local,state(different,false));
 check(e.fingerprint.isEmpty()&&!e.recovery.isEmpty()&&api.calls==calls,"real device replacement stays manual");
 JSONObject forged=state(different,true).put("own_fingerprint",fp);
 e=E2eeIdentityEngine.reconcile(api,local,forged);
 check(e.fingerprint.isEmpty()&&!e.recovery.isEmpty(),"advertised fingerprint must bind exact public identity");
 api.reject=true;
 try{E2eeIdentityEngine.reconcile(api,local,state(alternate,false));throw new AssertionError("proof bypass");}
 catch(SecurityException expected){check(true,"failed proof blocks readiness");}
 try{E2eeIdentityEngine.reconcile(api,local,new JSONObject().put("own_fingerprint",fp));throw new AssertionError("old server accepted");}
 catch(IllegalStateException expected){check(true,"unsupported server fails closed");}
 System.out.println(n+" V10 identity checks passed");
 }
}'''
}
with tempfile.TemporaryDirectory() as d:
 p=Path(d)
 for name,src in sources.items():
  f=p/name;f.parent.mkdir(parents=True,exist_ok=True);f.write_text(src)
 subprocess.run([os.environ.get('JAVAC_BIN','javac'),'-cp',cp,'-d',d,*map(str,p.rglob('*.java')),str(app/'E2eeProtocol.java'),str(app/'E2eeIdentityEngine.java')],check=True)
 subprocess.run(['java','-cp',d+os.pathsep+cp,'com.transiva.app.IdentityRegression'],check=True)

# Guard stable storage and integration surface against accidental upgrade regressions.
store=(app/'E2eeLocalStore.java').read_text()
for invariant in ('getNoBackupFilesDir()', '"identity.sealed"', 'transiva.e2ee.sign.', 'transiva.e2ee.local.', '"public-identity-v10.sealed"'):
 assert invariant in store, invariant
assert 'E2eeIdentityEngine.reconcile(' in (app/'E2eeEntry.java').read_text()
assert 'E2eeIdentityEngine.enroll(' in (app/'E2eeSync.java').read_text()
assert 'android:allowBackup="false"' in (app.parents[3]/'AndroidManifest.xml').read_text()
print("PASS stable Keystore aliases, local storage paths and identity-engine integration")

# V14 FIX: post-login enrollment is session-bound, before the dashboard, not a manual chat action.
worker=(app/'E2eeWorker.java').read_text()
pin=(app/'PinActivityLayer1.java').read_text()
assert 'E2eeWorker.enroll(this);' in pin
assert pin.index('E2eeWorker.enroll(this);') < pin.index('DashboardActivity.class',pin.index('E2eeWorker.enroll(this);'))
for invariant in ('api.sessionTagV140()', 'ExistingWorkPolicy.KEEP', 'expectedSession.equals(api.sessionTagV140())', 'E2eeSync.register(api, local)', 'E2eeIdentityEngine.RecoveryRequired'):
 assert invariant in worker, invariant
assert 'putString("credential"' not in worker and 'putString("password"' not in worker
print("PASS post-login session-bound enrollment integration guards")
