package com.transiva.app;

import com.google.crypto.tink.HybridDecrypt;
import com.google.crypto.tink.HybridEncrypt;
import com.google.crypto.tink.KeysetHandle;
import org.json.JSONObject;
import java.security.MessageDigest;
import java.security.SecureRandom;

/** V10 identity continuity. Never rotates server keys or accepts a new device silently. */
final class E2eeIdentityEngine {
    private E2eeIdentityEngine() {}
    static final class RecoveryRequired extends SecurityException {
        RecoveryRequired() { super("Verifikasi pemilik akun diperlukan."); }
    }
    static final class Enrollment {
        final String fingerprint, recovery;
        Enrollment(String fingerprint,String recovery) {
            this.fingerprint=fingerprint; this.recovery=recovery;
        }
    }

    // Public serialization may change in a later Tink version. Prove that the
    // previously registered primary encryption key still decrypts locally;
    // signing identity must also be identical. No key material leaves the device.
    static boolean sameLocalKeys(JSONObject generated,JSONObject candidate,KeysetHandle privateKey) throws Exception {
        if (!generated.getString("signing").equals(candidate.optString("signing"))) return false;
        String encoded=candidate.optString("encryption");
        if (encoded.isEmpty() || encoded.length()>4096) return false;
        if (generated.getString("encryption").equals(encoded)) return true;
        byte[] challenge=new byte[32];
        new SecureRandom().nextBytes(challenge);
        byte[] context="transiva-identity-continuity-v10".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try {
            HybridEncrypt encrypt=E2eeProtocol.readPublicKey(E2eeProtocol.unb64(encoded)).getPrimitive(HybridEncrypt.class);
            HybridDecrypt decrypt=privateKey.getPrimitive(HybridDecrypt.class);
            return MessageDigest.isEqual(challenge,decrypt.decrypt(encrypt.encrypt(challenge,context),context));
        } catch (Exception incompatible) {
            return false;
        }
    }

    static Enrollment reconcile(E2eeApi api,E2eeLocalStore local,JSONObject state) throws Exception {
        api.requireCurrent();
        String localFp=E2eeProtocol.fingerprint(local.identity);
        String remote=state.optString("own_fingerprint");
        if (!state.optBoolean("identity_v10")) throw new IllegalStateException("Server identitas V10 belum tersedia.");
        if (!remote.isEmpty() && !remote.equals(localFp)) {
            JSONObject remoteKey=state.optJSONObject("own_key");
            if (remoteKey==null || !remote.equals(E2eeProtocol.fingerprint(remoteKey))
                    || !local.adoptRegisteredIdentity(remoteKey)) return new Enrollment("",remote);
            localFp=E2eeProtocol.fingerprint(local.identity);
        }
        if (remote.isEmpty()) {
            try {
                JSONObject registered=api.request(new JSONObject(local.identity.toString())
                        .put("action","register").put("identity_version",10));
                if (!localFp.equals(registered.optString("own_fingerprint")) || !registered.optBoolean("device_verified"))
                    throw new SecurityException("Registrasi perangkat belum terkonfirmasi.");
            } catch (E2eeApi.HttpFailure failure) {
                if ("E2EE_DEVICE_RECOVERY".equals(failure.code) && !failure.ownFingerprint.isEmpty())
                    return new Enrollment("",failure.ownFingerprint);
                throw failure;
            }
        } else if (!state.optBoolean("device_verified")) {
            JSONObject verified=api.request(new JSONObject().put("action","verify_identity").put("fingerprint",localFp));
            if (!localFp.equals(verified.optString("own_fingerprint")) || !verified.optBoolean("device_verified"))
                throw new SecurityException("Bukti perangkat belum terkonfirmasi.");
        }
        api.requireCurrent();
        state.put("own_fingerprint",localFp);
        state.put("device_verified",true);
        return new Enrollment(localFp,"");
    }

    static JSONObject enroll(E2eeApi api,E2eeLocalStore local) throws Exception {
        JSONObject state=api.request(new JSONObject().put("action","identity_status"));
        Enrollment result=reconcile(api,local,state);
        if (!result.recovery.isEmpty()) throw new RecoveryRequired();
        return state;
    }
}
