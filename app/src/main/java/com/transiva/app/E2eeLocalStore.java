package com.transiva.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;

import com.google.crypto.tink.KeysetHandle;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.spec.ECGenParameterSpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class E2eeLocalStore implements AutoCloseable {
    private static final Object KEY_LOCK = new Object();
    private final File directory;
    private final SecretKey vault;
    private final String signingAlias;
    private final SQLiteDatabase db;
    final KeysetHandle encryption;
    final PrivateKey signing;
    final JSONObject identity;

    E2eeLocalStore(Context context, String userId) throws Exception {
        if (!userId.matches("[1-9][0-9]*")) throw new IllegalStateException("Sesi akun tidak tersedia.");
        directory = new File(context.getNoBackupFilesDir(), "secure-chat-" + userId);
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) throw new IllegalStateException("Penyimpanan chat belum tersedia.");
        signingAlias = "transiva.e2ee.sign." + userId;
        String vaultAlias = "transiva.e2ee.local." + userId;
        synchronized (KEY_LOCK) {
            KeyStore keystore = KeyStore.getInstance("AndroidKeyStore");
            keystore.load(null);
            AtomicFile identityFile = new AtomicFile(new File(directory, "identity.sealed"));
            if (identityFile.getBaseFile().exists() && (!keystore.containsAlias(vaultAlias) || !keystore.containsAlias(signingAlias))) {
                throw new SecurityException("Kunci perangkat lama tidak tersedia.");
            }
            if (!keystore.containsAlias(vaultAlias)) {
                KeyGenerator generator = KeyGenerator.getInstance("AES", "AndroidKeyStore");
                generator.init(new KeyGenParameterSpec.Builder(vaultAlias, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                        .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
                generator.generateKey();
            }
            vault = (SecretKey) keystore.getKey(vaultAlias, null);
            if (!keystore.containsAlias(signingAlias)) {
                KeyPairGenerator generator = KeyPairGenerator.getInstance("EC", "AndroidKeyStore");
                generator.initialize(new KeyGenParameterSpec.Builder(signingAlias, KeyProperties.PURPOSE_SIGN)
                        .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_SHA256).build());
                generator.generateKeyPair();
            }
            signing = (PrivateKey)keystore.getKey(signingAlias, null);
            if (identityFile.getBaseFile().exists() || new File(identityFile.getBaseFile()+".bak").exists()) {
                encryption = E2eeProtocol.readKey(decrypt("identity",identityFile.readFully()));
            } else {
                encryption = E2eeProtocol.newEncryptionKey();
                FileOutputStream out=identityFile.startWrite();
                try {
                    out.write(encrypt("identity", E2eeProtocol.encodeKey(encryption)));
                    identityFile.finishWrite(out);
                } catch (Exception error) {
                    identityFile.failWrite(out);
                    throw error;
                }
            }
            identity = new JSONObject()
                    .put("encryption", E2eeProtocol.b64(E2eeProtocol.encodeKey(encryption.getPublicKeysetHandle())))
                    .put("signing", E2eeProtocol.b64(keystore.getCertificate(signingAlias).getPublicKey().getEncoded()));
        }
        db=SQLiteDatabase.openOrCreateDatabase(new File(directory,"history.db"),null);
        db.execSQL("CREATE TABLE IF NOT EXISTS pins (peer TEXT PRIMARY KEY, fingerprint TEXT NOT NULL, identity BLOB NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS messages (room TEXT NOT NULL, id TEXT NOT NULL, author TEXT NOT NULL, time INTEGER NOT NULL, metadata BLOB NOT NULL, attachment BLOB, outgoing BLOB, failed INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(room,id,author))");
        db.execSQL("CREATE INDEX IF NOT EXISTS by_room ON messages(room,time)");
        db.execSQL("CREATE TABLE IF NOT EXISTS secure_receipts (peer TEXT NOT NULL, id TEXT NOT NULL, state INTEGER NOT NULL, PRIMARY KEY(peer,id))");
        db.execSQL("CREATE TABLE IF NOT EXISTS secure_seen (sender TEXT NOT NULL, id TEXT NOT NULL, uploaded INTEGER NOT NULL DEFAULT 0, saved_at INTEGER NOT NULL, PRIMARY KEY(sender,id))");
        db.execSQL("CREATE TABLE IF NOT EXISTS room_context (request_id TEXT PRIMARY KEY, payload BLOB NOT NULL)");
    }

    private byte[] encrypt(String context,byte[] data) throws Exception {
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,vault);
        cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
        byte[] sealed=cipher.doFinal(data);
        byte[] iv=cipher.getIV();
        if (iv.length!=12) throw new SecurityException("Format penyimpanan tidak didukung.");
        byte[] all=Arrays.copyOf(iv,iv.length+sealed.length);
        System.arraycopy(sealed,0,all,iv.length,sealed.length);
        return all;
    }

    private byte[] decrypt(String context,byte[] data) throws Exception {
        if (data.length<28) throw new SecurityException("Catatan lokal tidak valid.");
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,vault,new GCMParameterSpec(128,data,0,12));
        cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
        return cipher.doFinal(data,12,data.length-12);
    }

    void saveRoom(String request,JSONObject value) throws Exception {
        ContentValues cv = new ContentValues();
        cv.put("request_id",request);
        cv.put("payload",encrypt("room:"+request,value.toString().getBytes(StandardCharsets.UTF_8)));
        db.insertWithOnConflict("room_context",null,cv,SQLiteDatabase.CONFLICT_REPLACE);
    }

    JSONObject room(String request) throws Exception {
        try (Cursor cursor=db.rawQuery("SELECT payload FROM room_context WHERE request_id=?",new String[]{request})) {
            return cursor.moveToFirst() ? new JSONObject(new String(decrypt("room:"+request,cursor.getBlob(0)),StandardCharsets.UTF_8)) : null;
        }
    }

    JSONObject pin(String peer) throws Exception {
        try (Cursor cursor=db.rawQuery("SELECT identity FROM pins WHERE peer=?",new String[]{peer})) {
            return cursor.moveToFirst() ? new JSONObject(new String(decrypt("pin:"+peer,cursor.getBlob(0)),StandardCharsets.UTF_8)) : null;
        }
    }

    void confirm(String peer,JSONObject key) throws Exception {
        String fingerprint=E2eeProtocol.fingerprint(key);
        ContentValues values=new ContentValues();
        values.put("peer",peer);
        values.put("fingerprint",fingerprint);
        values.put("identity",encrypt("pin:"+peer,key.toString().getBytes(StandardCharsets.UTF_8)));
        db.insertWithOnConflict("pins",null,values,SQLiteDatabase.CONFLICT_IGNORE);
        JSONObject saved=pin(peer);
        if (saved==null || !E2eeProtocol.fingerprint(saved).equals(fingerprint)) {
            throw new SecurityException("Kode keamanan kontak berubah. Verifikasi ulang melalui dukungan.");
        }
    }

    boolean save(String room,String id,String author,JSONObject content,JSONObject pending) throws Exception {
        String context=room+":"+id+":"+author;
        String binary=content.optString("data","");
        JSONObject metadata=new JSONObject(content.toString());
        metadata.remove("data");
        ContentValues values=new ContentValues();
        values.put("room",room);
        values.put("id",id);
        values.put("author",author);
        long now = System.currentTimeMillis();
        long sentAt = content.optLong("client_time", now);
        long oldest = now - java.util.concurrent.TimeUnit.DAYS.toMillis(8);
        values.put("time", sentAt >= oldest && sentAt <= now + 60000L ? sentAt : now);
        values.put("metadata",encrypt("message:"+context,metadata.toString().getBytes(StandardCharsets.UTF_8)));
        if (!binary.isEmpty()) values.put("attachment",encrypt("attachment:"+context,E2eeProtocol.unb64(binary)));
        if (pending!=null) values.put("outgoing",encrypt("outgoing:"+context,pending.toString().getBytes(StandardCharsets.UTF_8)));
        long inserted=db.insertWithOnConflict("messages",null,values,SQLiteDatabase.CONFLICT_IGNORE);
        if (inserted==-1 && !contains(room,id,author)) throw new IllegalStateException("Pesan belum tersimpan di perangkat.");
        return inserted != -1;
    }

    boolean contains(String room,String id,String author) {
        try (Cursor cursor=db.rawQuery("SELECT 1 FROM messages WHERE room=? AND id=? AND author=?",new String[]{room,id,author})) {
            return cursor.moveToFirst();
        }
    }

    List<JSONObject> messages(String room,int limit) throws Exception {
        List<JSONObject> rows=new ArrayList<>();
        try (Cursor cursor=db.rawQuery("SELECT id,author,metadata,outgoing IS NOT NULL,failed,time FROM messages WHERE room=? ORDER BY time DESC,rowid DESC LIMIT "+limit,
                new String[]{room})) {
            while (cursor.moveToNext()) {
                String id=cursor.getString(0), author=cursor.getString(1);
                JSONObject metadata=new JSONObject(new String(decrypt("message:"+room+":"+id+":"+author,cursor.getBlob(2)),StandardCharsets.UTF_8));
                rows.add(metadata.put("id",id).put("author",author).put("pending",cursor.getInt(3)!=0).put("failed",cursor.getInt(4)!=0).put("local_time",cursor.getLong(5)));
            }
        }
        Collections.reverse(rows);
        return rows;
    }

    int receipt(String peer, String id) {
        try (Cursor c=db.rawQuery("SELECT state FROM secure_receipts WHERE peer=? AND id=?",new String[]{peer,id})) {
            return c.moveToFirst() ? c.getInt(0) : 1;
        }
    }

    void applyReceipt(String peer, String id, int state) {
        db.execSQL("INSERT OR IGNORE INTO secure_receipts(peer,id,state) VALUES(?,?,?)",new Object[]{peer,id,state});
        db.execSQL("UPDATE secure_receipts SET state=? WHERE peer=? AND id=? AND state<?",new Object[]{state,peer,id,state});
    }

    boolean seen(String sender, String id) {
        try (Cursor c=db.rawQuery("SELECT 1 FROM secure_seen WHERE sender=? AND id=?",new String[]{sender,id})) {
            return c.moveToFirst();
        }
    }

    boolean markSeen(String room, String sender, String id) {
        if (!contains(room,id,sender)) return false;
        ContentValues values = new ContentValues();
        values.put("sender",sender);
        values.put("id",id);
        values.put("saved_at",System.currentTimeMillis());
        return db.insertWithOnConflict("secure_seen",null,values,SQLiteDatabase.CONFLICT_IGNORE) != -1;
    }

    org.json.JSONArray pendingSeen() {
        org.json.JSONArray items=new org.json.JSONArray();
        try (Cursor c=db.rawQuery("SELECT sender,id FROM secure_seen WHERE uploaded=0 AND saved_at>? ORDER BY rowid LIMIT 40",
                new String[]{Long.toString(System.currentTimeMillis()-java.util.concurrent.TimeUnit.DAYS.toMillis(7))})) {
            while (c.moveToNext()) items.put(c.getString(0)+"-"+c.getString(1));
        }
        return items;
    }

    void seenUploaded(String key) {
        int split=key.indexOf('-');
        if (split>0) db.execSQL("UPDATE secure_seen SET uploaded=1 WHERE sender=? AND id=?",
                new Object[]{key.substring(0,split),key.substring(split+1)});
    }

    JSONObject latestUnseen(String room,String own) throws Exception {
        try (Cursor c=db.rawQuery("SELECT id,author,metadata,time FROM messages WHERE room=? AND author<>? "
                +"AND NOT EXISTS (SELECT 1 FROM secure_seen WHERE sender=messages.author AND secure_seen.id=messages.id) "
                +"ORDER BY time DESC,rowid DESC LIMIT 1",new String[]{room,own})) {
            if (!c.moveToFirst()) return null;
            String id=c.getString(0), author=c.getString(1);
            return new JSONObject(new String(decrypt("message:"+room+":"+id+":"+author,c.getBlob(2)),StandardCharsets.UTF_8))
                    .put("secure_id",id).put("secure_author",author).put("secure_room",room).put("at",c.getLong(3));
        }
    }

    byte[] attachment(String room,String id,String author) throws Exception {
        byte[] blob = messageBlob("attachment", room, id, author);
        return blob == null ? null : decrypt("attachment:"+room+":"+id+":"+author, blob);
    }

    private byte[] messageBlob(String column, String room, String id, String author) {
        // Read in pieces so large encrypted envelopes never exceed a CursorWindow row.
        String location = " FROM messages WHERE room=? AND id=? AND author=?";
        try (Cursor cursor = db.rawQuery("SELECT length(" + column + ")" + location,
                new String[]{room, id, author})) {
            if (!cursor.moveToFirst() || cursor.isNull(0)) return null;
            int length = cursor.getInt(0);
            if (length < 1 || length > 3300000) throw new IllegalStateException("Ukuran lampiran lokal tidak valid.");
            byte[] data = new byte[length];
            for (int offset = 0; offset < length; ) {
                int size = Math.min(length - offset, 384 * 1024);
                try (Cursor part = db.rawQuery("SELECT substr(" + column + ",?,?)" + location,
                        new String[]{Integer.toString(offset + 1), Integer.toString(size), room, id, author})) {
                    if (!part.moveToFirst() || part.isNull(0)) return null;
                    byte[] chunk = part.getBlob(0);
                    if (chunk.length != size) return null;
                    System.arraycopy(chunk, 0, data, offset, size);
                    offset += size;
                }
            }
            return data;
        }
    }

    List<JSONObject> pending() throws Exception {
        List<JSONObject> items=new ArrayList<>();
        try (Cursor cursor=db.rawQuery("SELECT room,id,author FROM messages WHERE outgoing IS NOT NULL ORDER BY time LIMIT 4",null)) {
            while (cursor.moveToNext()) {
                String room=cursor.getString(0), id=cursor.getString(1), author=cursor.getString(2);
                byte[] sealed = messageBlob("outgoing", room, id, author);
                if (sealed == null) continue;
                JSONObject payload=new JSONObject(new String(decrypt("outgoing:"+room+":"+id+":"+author,sealed),StandardCharsets.UTF_8));
                items.add(new JSONObject().put("room",room).put("id",id).put("author",author).put("payload",payload));
            }
        }
        return items;
    }

    void sent(String room,String id,String author) {
        db.execSQL("UPDATE messages SET outgoing=NULL WHERE room=? AND id=? AND author=?",new String[]{room,id,author});
    }

    void failed(String room,String id,String author) {
        db.execSQL("UPDATE messages SET failed=1,outgoing=NULL WHERE room=? AND id=? AND author=?",new String[]{room,id,author});
    }

    @Override public void close() { db.close(); }
}
