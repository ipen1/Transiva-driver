package com.transiva.app;

import android.content.Context;
import android.content.res.Configuration;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.crypto.tink.KeysetHandle;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class E2eeChatRegressionTest {
    @Test public void recoveryDialogShowsBothVerificationActionsAndCancel() {
        android.app.Instrumentation i=InstrumentationRegistry.getInstrumentation();
        android.app.Activity activity=i.startActivitySync(new android.content.Intent(i.getTargetContext(),TestHarnessActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        java.util.concurrent.atomic.AtomicInteger selected=new java.util.concurrent.atomic.AtomicInteger();
        try {
            for (int choice : new int[]{android.content.DialogInterface.BUTTON_POSITIVE,
                    android.content.DialogInterface.BUTTON_NEUTRAL,android.content.DialogInterface.BUTTON_NEGATIVE}) {
                selected.set(0);
                i.runOnMainSync(() -> {
                    android.app.AlertDialog dialog=E2eeRecovery.transferDialog(activity,
                            () -> selected.set(1),() -> selected.set(2));
                    dialog.show();
                    try {
                        for (int button : new int[]{android.content.DialogInterface.BUTTON_POSITIVE,
                                android.content.DialogInterface.BUTTON_NEUTRAL,android.content.DialogInterface.BUTTON_NEGATIVE}) {
                            assertNotNull(dialog.getButton(button));
                            assertEquals(View.VISIBLE,dialog.getButton(button).getVisibility());
                            assertTrue(dialog.getButton(button).isEnabled());
                        }
                        assertEquals("Sandi akun",dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).getText().toString());
                        assertEquals("PIN Transiva",dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).getText().toString());
                        assertTrue(dialog.getButton(choice).performClick());
                    } finally { dialog.dismiss(); }
                });
                i.waitForIdleSync();
                assertEquals(choice==android.content.DialogInterface.BUTTON_POSITIVE?1:
                        choice==android.content.DialogInterface.BUTTON_NEUTRAL?2:0,selected.get());
            }
        } finally { i.runOnMainSync(activity::finish); }
    }

    @Test public void identityAndEncryptedHistorySurviveStoreReopen() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String uid="99"+new java.math.BigInteger(java.util.UUID.randomUUID().toString().replace("-",""),16).toString();
        String room="order:identity-continuity-test";
        String id="9ae781aae88d4a749d6918e6b82b4871";
        String original,stable;
        try {
            try (E2eeLocalStore local=new E2eeLocalStore(context,uid)) {
                original=E2eeProtocol.fingerprint(local.identity);
                byte[] bytes=E2eeProtocol.unb64(local.identity.getString("encryption"));
                byte[] variant=java.util.Arrays.copyOf(bytes,bytes.length+3);
                variant[bytes.length]=(byte)0xa0;variant[bytes.length+1]=6;variant[bytes.length+2]=1;
                JSONObject existing=new JSONObject(local.identity.toString()).put("encryption",E2eeProtocol.b64(variant));
                assertTrue(local.adoptRegisteredIdentity(existing));
                stable=E2eeProtocol.fingerprint(local.identity);
                assertNotEquals(original,stable);
                assertTrue(local.save(room,id,uid,new JSONObject().put("type","text").put("text","identity history test"),null));
                local.confirm("42",existing);
            }
            try (E2eeLocalStore reopened=new E2eeLocalStore(context,uid)) {
                assertEquals(stable,E2eeProtocol.fingerprint(reopened.identity));
                assertEquals(stable,E2eeProtocol.fingerprint(reopened.pin("42")));
                assertEquals("identity history test",reopened.messages(room,5).get(0).getString("text"));
                JSONObject wrong=new JSONObject(reopened.identity.toString()).put("signing","different");
                assertFalse(reopened.adoptRegisteredIdentity(wrong));
                assertEquals(stable,E2eeProtocol.fingerprint(reopened.identity));
            }
        } finally {
            java.security.KeyStore store=java.security.KeyStore.getInstance("AndroidKeyStore");
            store.load(null);
            store.deleteEntry("transiva.e2ee.sign."+uid);
            store.deleteEntry("transiva.e2ee.local."+uid);
            deleteIdentityTestFiles(new java.io.File(context.getNoBackupFilesDir(),"secure-chat-"+uid));
        }
    }

    private static void deleteIdentityTestFiles(java.io.File f) {
        java.io.File[] children=f.listFiles();
        if(children!=null) for(java.io.File child:children) deleteIdentityTestFiles(child);
        f.delete();
    }

    @Test public void encryptedTextPhotoAndVoiceBindToRoomAndReceiver() throws Exception {
        KeysetHandle recipient=E2eeProtocol.newEncryptionKey();
        KeysetHandle otherDevice=E2eeProtocol.newEncryptionKey();
        KeyPairGenerator generator=KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair signing=generator.generateKeyPair();
        JSONObject sender=new JSONObject().put("signing",E2eeProtocol.b64(signing.getPublic().getEncoded()));
        JSONObject peer=new JSONObject().put("encryption",E2eeProtocol.b64(E2eeProtocol.encodeKey(recipient.getPublicKeysetHandle())))
                .put("signing",sender.getString("signing"));
        for (String channel:new String[]{"order","merchant","barber"}) {
            for (String type:new String[]{"text","image","voice"}) {
                JSONObject envelope=new JSONObject().put("room",channel+":11").put("id","9ae781aae88d4a749d6918e6b82b4871")
                        .put("sender","2").put("recipient","3").put("sender_fingerprint","test-sender")
                        .put("recipient_fingerprint",E2eeProtocol.fingerprint(peer));
                byte[] text=new JSONObject().put("type",type).put("text","Pesan percobaan")
                        .put("data",E2eeProtocol.b64(new byte[]{0,1,2,3})).toString().getBytes(StandardCharsets.UTF_8);
                E2eeProtocol.seal(envelope,peer,signing.getPrivate(),text);
                assertArrayEquals(text,E2eeProtocol.open(envelope,sender,recipient));
                assertRejected(envelope,sender,otherDevice);
                assertRejected(new JSONObject(envelope.toString()).put("room","order:99"),sender,recipient);
            }
        }
    }

    private static void assertRejected(JSONObject envelope,JSONObject sender,KeysetHandle key) throws Exception {
        try {
            E2eeProtocol.open(envelope,sender,key);
            fail("An envelope must stay bound to the original room and device");
        } catch (java.security.GeneralSecurityException | SecurityException expected) {
            // Keep the original envelope out of an unrelated transcript.
        }
    }

    @Test public void typingFollowsLastRowWithKeyboardHeightLargeTextAndDarkTheme() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Context base=InstrumentationRegistry.getInstrumentation().getTargetContext();
            for (int night:new int[]{Configuration.UI_MODE_NIGHT_NO,Configuration.UI_MODE_NIGHT_YES}) {
                Configuration configuration=new Configuration(base.getResources().getConfiguration());
                configuration.fontScale=1.6f;
                configuration.uiMode=(configuration.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)|night;
                Context context=new ContextThemeWrapper(base.createConfigurationContext(configuration),android.R.style.Theme_Material);
                ScrollView scroll=new ScrollView(context);
                scroll.setFillViewport(true);
                LinearLayout rows=new LinearLayout(context);
                rows.setOrientation(LinearLayout.VERTICAL);
                scroll.addView(rows);
                EditText input=new EditText(context);
                new E2eeTyping(rows,scroll,input,() -> null,() -> null,() -> false);
                for (int i=0;i<4;i++) {
                    TextView text=new TextView(context);
                    text.setText("Isi percakapan Transiva "+i);
                    text.setTextSize(16);
                    rows.addView(text);
                }
                LinearLayout thread=(LinearLayout)scroll.getChildAt(0);
                View dots=thread.getChildAt(1);
                assertSame(rows,thread.getChildAt(0));
                assertEquals(View.GONE,dots.getVisibility());
                dots.setVisibility(View.VISIBLE);
                for (int height:new int[]{200,480}) {
                    int width=320;
                    scroll.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
                    scroll.layout(0,0,width,height);
                    assertTrue(dots.getTop()>=rows.getBottom());
                    assertTrue(dots.getMeasuredWidth()<width);
                    assertTrue(dots.getMeasuredHeight()>0);
                }
            }
        });
    }

    @Test public void policyLabelsIdentifyOfflinePausedAndStaffModes() throws Exception {
        assertTrue(E2eeChatControls.label(null,false,false,false,false,false).startsWith("Offline"));
        JSONObject paused=new JSONObject().put("secure_paused",true);
        assertTrue(E2eeChatControls.label(paused,false,false,false,false,true).contains("dijeda"));
        JSONObject staff=new JSONObject().put("staff_chat",true).put("staff_chat_read_only",true);
        assertTrue(E2eeChatControls.label(staff,false,false,false,false,true).contains("hanya dapat dibaca"));
        assertTrue(E2eeChatControls.label(null,false,false,true,false,true).contains("Identitas kontak berubah"));
    }
}
