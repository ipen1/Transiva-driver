package com.transiva.app;

import com.google.crypto.tink.BinaryKeysetReader;
import com.google.crypto.tink.BinaryKeysetWriter;
import com.google.crypto.tink.CleartextKeysetHandle;
import com.google.crypto.tink.HybridDecrypt;
import com.google.crypto.tink.HybridEncrypt;
import com.google.crypto.tink.KeyTemplates;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.hybrid.HybridConfig;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;

final class E2eeProtocol {
    static final int MAX_ATTACHMENT = 1700000;
    private static boolean initialized;
    private E2eeProtocol() {}

    private static synchronized void initialize() throws Exception {
        if (!initialized) {
            HybridConfig.register();
            initialized = true;
        }
    }

    static KeysetHandle newEncryptionKey() throws Exception {
        initialize();
        return KeysetHandle.generateNew(KeyTemplates.get("DHKEM_X25519_HKDF_SHA256_HKDF_SHA256_AES_256_GCM"));
    }

    static byte[] encodeKey(KeysetHandle key) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        CleartextKeysetHandle.write(key, BinaryKeysetWriter.withOutputStream(out));
        return out.toByteArray();
    }

    static KeysetHandle readKey(byte[] bytes) throws Exception {
        initialize();
        return CleartextKeysetHandle.read(BinaryKeysetReader.withBytes(bytes));
    }

    private static KeysetHandle readPublicKey(byte[] bytes) throws Exception {
        initialize();
        return KeysetHandle.readNoSecret(BinaryKeysetReader.withBytes(bytes));
    }

    static String b64(byte[] bytes) {
        return android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP);
    }

    static byte[] unb64(String text) {
        return android.util.Base64.decode(text, android.util.Base64.DEFAULT);
    }

    static String hexHash(String text) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder(64);
        for (byte b : digest) hex.append(Character.forDigit((b & 255) >>> 4, 16)).append(Character.forDigit(b & 15, 16));
        return hex.toString();
    }

    static String fingerprint(JSONObject publicIdentity) throws Exception {
        return hexHash(publicIdentity.getString("encryption") + "\n" + publicIdentity.getString("signing"));
    }

    private static byte[] encode(String... fields) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream data = new DataOutputStream(bytes)) {
            for (String value : fields) {
                byte[] field = value.getBytes(StandardCharsets.UTF_8);
                data.writeInt(field.length);
                data.write(field);
            }
        }
        return bytes.toByteArray();
    }

    private static byte[] context(JSONObject envelope) throws Exception {
        return encode("Transiva secure chat v1",envelope.getString("room"),envelope.getString("id"),
                envelope.getString("sender"),envelope.getString("recipient"),envelope.getString("sender_fingerprint"),
                envelope.getString("recipient_fingerprint"));
    }

    static JSONObject seal(JSONObject envelope, JSONObject peer, PrivateKey signer, byte[] body) throws Exception {
        HybridEncrypt encryption = readPublicKey(unb64(peer.getString("encryption"))).getPrimitive(HybridEncrypt.class);
        byte[] associated = context(envelope);
        byte[] cipher = encryption.encrypt(body, associated);
        Signature signature = Signature.getInstance("SHA256withECDSA");
        signature.initSign(signer);
        signature.update(associated);
        signature.update(cipher);
        return envelope.put("ciphertext", b64(cipher)).put("signature", b64(signature.sign()));
    }

    static byte[] open(JSONObject envelope, JSONObject peer, KeysetHandle own) throws Exception {
        byte[] associated = context(envelope);
        byte[] cipher = unb64(envelope.getString("ciphertext"));
        Signature signature = Signature.getInstance("SHA256withECDSA");
        signature.initVerify(KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(unb64(peer.getString("signing")))));
        signature.update(associated);
        signature.update(cipher);
        if (!signature.verify(unb64(envelope.getString("signature")))) throw new SecurityException("Tanda tangan pesan tidak cocok.");
        return own.getPrimitive(HybridDecrypt.class).decrypt(cipher, associated);
    }
}
