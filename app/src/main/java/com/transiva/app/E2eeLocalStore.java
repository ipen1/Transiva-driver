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
    volatile JSONObject identity;
    private final JSONObject generatedIdentity;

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
            AtomicFile publicFile = new AtomicFile(new File(directory, "public-identity-v10.sealed"));
            if (hasAtomic(publicFile) && !hasAtomic(identityFile))
                throw new SecurityException("Kunci perangkat lama tidak tersedia.");
            if (hasAtomic(identityFile) && (!keystore.containsAlias(vaultAlias) || !keystore.containsAlias(signingAlias))) {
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
            if (hasAtomic(identityFile)) {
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
            generatedIdentity = new JSONObject()
                    .put("encryption", E2eeProtocol.b64(E2eeProtocol.encodeKey(encryption.getPublicKeysetHandle())))
                    .put("signing", E2eeProtocol.b64(keystore.getCertificate(signingAlias).getPublicKey().getEncoded()));
            if (hasAtomic(publicFile)) {
                JSONObject saved=new JSONObject(new String(decrypt("public-identity-v10",publicFile.readFully()),StandardCharsets.UTF_8));
                if (!E2eeIdentityEngine.sameLocalKeys(generatedIdentity,saved,encryption))
                    throw new SecurityException("Identitas tersimpan tidak cocok dengan kunci perangkat.");
                identity=saved;
            } else {
                identity=generatedIdentity;
                savePublicIdentity(publicFile,identity);
            }
        }
        db=SQLiteDatabase.openOrCreateDatabase(new File(directory,"history.db"),null);
        db.execSQL("CREATE TABLE IF NOT EXISTS pins (peer TEXT PRIMARY KEY, fingerprint TEXT NOT NULL, identity BLOB NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS messages (room TEXT NOT NULL, id TEXT NOT NULL, author TEXT NOT NULL, time INTEGER NOT NULL, metadata BLOB NOT NULL, attachment BLOB, outgoing BLOB, failed INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(room,id,author))");
        db.execSQL("CREATE INDEX IF NOT EXISTS by_room ON messages(room,time)");
        db.execSQL("CREATE TABLE IF NOT EXISTS secure_receipts (peer TEXT NOT NULL, id TEXT NOT NULL, state INTEGER NOT NULL, PRIMARY KEY(peer,id))");
        db.execSQL("CREATE TABLE IF NOT EXISTS secure_seen (sender TEXT NOT NULL, id TEXT NOT NULL, uploaded INTEGER NOT NULL DEFAULT 0, saved_at INTEGER NOT NULL, PRIMARY KEY(sender,id))");
        db.execSQL("CREATE TABLE IF NOT EXISTS secure_seen_retry (sender TEXT NOT NULL,id TEXT NOT NULL,after_ms INTEGER NOT NULL,PRIMARY KEY(sender,id))");
        db.execSQL("CREATE TABLE IF NOT EXISTS secure_sync_state (name TEXT PRIMARY KEY,value TEXT NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS secure_send_failures (room TEXT NOT NULL,id TEXT NOT NULL,author TEXT NOT NULL,attempts INTEGER NOT NULL,PRIMARY KEY(room,id,author))");
        db.execSQL("CREATE TABLE IF NOT EXISTS secure_send_retry (room TEXT NOT NULL,id TEXT NOT NULL,author TEXT NOT NULL,after_ms INTEGER NOT NULL,PRIMARY KEY(room,id,author))");
        db.execSQL("CREATE TABLE IF NOT EXISTS secure_receipt_check (peer TEXT NOT NULL,id TEXT NOT NULL,checked INTEGER NOT NULL,PRIMARY KEY(peer,id))");
        db.execSQL("CREATE TABLE IF NOT EXISTS secure_notify (room TEXT NOT NULL,id TEXT NOT NULL,author TEXT NOT NULL,created INTEGER NOT NULL,PRIMARY KEY(room,id,author))");
        db.execSQL("CREATE TABLE IF NOT EXISTS room_context (request_id TEXT PRIMARY KEY, payload BLOB NOT NULL)");
    }

    private static boolean hasAtomic(AtomicFile file) {
        return file.getBaseFile().exists() || new File(file.getBaseFile()+".bak").exists();
    }

    private void savePublicIdentity(AtomicFile file,JSONObject value) throws Exception {
        FileOutputStream out=file.startWrite();
        try {
            out.write(encrypt("public-identity-v10",value.toString().getBytes(StandardCharsets.UTF_8)));
            file.finishWrite(out);
        } catch (Exception failure) {
            file.failWrite(out);
            throw failure;
        }
    }

    boolean adoptRegisteredIdentity(JSONObject candidate) throws Exception {
        synchronized (KEY_LOCK) {
            if (!E2eeIdentityEngine.sameLocalKeys(generatedIdentity,candidate,encryption)) return false;
            JSONObject stable=new JSONObject().put("encryption",candidate.getString("encryption"))
                    .put("signing",candidate.getString("signing"));
            savePublicIdentity(new AtomicFile(new File(directory,"public-identity-v10.sealed")),stable);
            identity=stable;
            return true;
        }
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

    private String voicePrefix(String room) { return "voice-draft-"+room+"-"; }

    File voiceDraft(String room) {
        File[] drafts=directory.listFiles((dir,name)->name.startsWith(voicePrefix(room)) && name.endsWith(".sealed"));
        if (drafts==null || drafts.length==0) return null;
        Arrays.sort(drafts,(first,second)->first.getName().compareTo(second.getName()));
        return drafts[0];
    }

    File saveVoiceDraft(String room,String id,JSONObject message) throws Exception {
        String prefix=voicePrefix(room);
        File[] existing=directory.listFiles((dir,name)->name.startsWith(prefix) && name.endsWith("-"+id+".sealed"));
        if (existing!=null && existing.length>0) return existing[0];
        File draft=new File(directory,prefix+System.currentTimeMillis()+"-"+id+".sealed");
        AtomicFile file=new AtomicFile(draft);
        FileOutputStream stream=file.startWrite();
        try {
            JSONObject data=new JSONObject().put("id",id).put("message",message);
            stream.write(encrypt(draft.getName(),data.toString().getBytes(StandardCharsets.UTF_8)));
            file.finishWrite(stream);
            return draft;
        } catch (Exception failure) {
            file.failWrite(stream);
            throw failure;
        }
    }

    JSONObject readVoiceDraft(File draft) throws Exception {
        byte[] clear=decrypt(draft.getName(),new AtomicFile(draft).readFully());
        return new JSONObject(new String(clear,StandardCharsets.UTF_8));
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

    void replacePin(String peer,String expected,JSONObject identity) throws Exception {
        if (!peer.matches("[1-9][0-9]*") || !expected.matches("[a-f0-9]{64}")) throw new SecurityException("Kode lama belum tersedia.");
        ContentValues value=new ContentValues();
        value.put("fingerprint",E2eeProtocol.fingerprint(identity));
        value.put("identity",encrypt("pin:"+peer,identity.toString().getBytes(StandardCharsets.UTF_8)));
        if (db.update("pins",value,"peer=? AND fingerprint=?",new String[]{peer,expected})!=1) {
            throw new SecurityException("Kode lama sudah berubah. Buka kembali info keamanan.");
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
        db.beginTransaction();
        try {
            long inserted=db.insertWithOnConflict("messages",null,values,SQLiteDatabase.CONFLICT_IGNORE);
            if (inserted==-1 && !contains(room,id,author)) throw new IllegalStateException("Pesan belum tersimpan di perangkat.");
            if (inserted!=-1 && pending==null && metadata.optJSONObject("delivery_route")!=null) {
                db.execSQL("INSERT INTO secure_notify(room,id,author,created) VALUES(?,?,?,?)",
                        new Object[]{room,id,author,now});
            }
            db.setTransactionSuccessful();
            return inserted!=-1;
        } finally { db.endTransaction(); }
    }

    String inboxCursor() {
        try (Cursor cursor=db.rawQuery("SELECT value FROM secure_sync_state WHERE name='inbox_cursor'",null)) {
            return cursor.moveToFirst()?cursor.getString(0):"";
        }
    }

    void inboxCursor(String value) {
        db.execSQL("INSERT OR REPLACE INTO secure_sync_state(name,value) VALUES('inbox_cursor',?)",new Object[]{value});
    }

    long receiptChecked(String peer,String id) {
        try (Cursor cursor=db.rawQuery("SELECT checked FROM secure_receipt_check WHERE peer=? AND id=?",new String[]{peer,id})) {
            return cursor.moveToFirst()?cursor.getLong(0):0;
        }
    }

    void receiptChecked(String peer,String id,long when) {
        db.execSQL("INSERT OR REPLACE INTO secure_receipt_check(peer,id,checked) VALUES(?,?,?)",new Object[]{peer,id,when});
    }

    List<JSONObject> pendingNotices() throws Exception {
        List<JSONObject> items=new ArrayList<>();
        List<String[]> unreadable=new ArrayList<>();
        long cutoff=System.currentTimeMillis()-24*60*60*1000L;
        db.execSQL("DELETE FROM secure_notify WHERE created<? OR EXISTS (SELECT 1 FROM secure_seen s WHERE s.sender=secure_notify.author AND s.id=secure_notify.id)",new Object[]{cutoff});
        String sql="SELECT n.room,n.id,n.author,m.metadata FROM secure_notify n JOIN messages m "
                +"ON n.room=m.room AND n.id=m.id AND n.author=m.author ORDER BY n.rowid LIMIT 12";
        try (Cursor cursor=db.rawQuery(sql,null)) {
            while (cursor.moveToNext()) {
                String room=cursor.getString(0),id=cursor.getString(1),author=cursor.getString(2);
                try {
                    JSONObject message=new JSONObject(new String(decrypt("message:"+room+":"+id+":"+author,cursor.getBlob(3)),StandardCharsets.UTF_8));
                    items.add(new JSONObject().put("room",room).put("id",id).put("author",author).put("message",message));
                } catch (Exception unavailable) {
                    unreadable.add(new String[]{room,id,author});
                }
            }
        }
        for (String[] key:unreadable) {
            db.execSQL("UPDATE secure_notify SET rowid=(SELECT MAX(rowid)+1 FROM secure_notify) WHERE room=? AND id=? AND author=?",key);
        }
        return items;
    }

    void finishNotice(String room,String id,String author) {
        db.execSQL("DELETE FROM secure_notify WHERE room=? AND id=? AND author=?",new Object[]{room,id,author});
    }

    boolean contains(String room,String id,String author) {
        try (Cursor cursor=db.rawQuery("SELECT 1 FROM messages WHERE room=? AND id=? AND author=?",new String[]{room,id,author})) {
            return cursor.moveToFirst();
        }
    }

    List<JSONObject> messages(String room,int limit) throws Exception {
        return messages(room,limit,0,0);
    }

    List<JSONObject> messages(String room,int limit,long beforeTime,long beforeRow) throws Exception {
        List<JSONObject> rows=new ArrayList<>();
        boolean older=beforeRow>0;
        String where=older?"room=? AND (time<? OR (time=? AND rowid<?))":"room=?";
        String stamp=Long.toString(beforeTime);
        String[] params=older?new String[]{room,stamp,stamp,Long.toString(beforeRow)}:new String[]{room};
        String query="SELECT id,author,metadata,outgoing IS NOT NULL,failed,time,rowid FROM messages WHERE "
                +where+" ORDER BY time DESC,rowid DESC LIMIT "+limit;
        try (Cursor cursor=db.rawQuery(query,params)) {
            while (cursor.moveToNext()) {
                String id=cursor.getString(0), author=cursor.getString(1);
                JSONObject metadata=new JSONObject(new String(decrypt("message:"+room+":"+id+":"+author,cursor.getBlob(2)),StandardCharsets.UTF_8));
                rows.add(metadata.put("id",id).put("author",author).put("pending",cursor.getInt(3)!=0)
                        .put("failed",cursor.getInt(4)!=0).put("local_time",cursor.getLong(5)).put("local_row",cursor.getLong(6)));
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
        long now=System.currentTimeMillis();
        String sql="SELECT s.sender,s.id FROM secure_seen s LEFT JOIN secure_seen_retry r "
                +"ON s.sender=r.sender AND s.id=r.id WHERE s.uploaded=0 AND s.saved_at>? "
                +"AND (r.after_ms IS NULL OR r.after_ms<=?) ORDER BY s.rowid LIMIT 40";
        try (Cursor c=db.rawQuery(sql,new String[]{
                Long.toString(now-java.util.concurrent.TimeUnit.DAYS.toMillis(7)),Long.toString(now)})) {
            while (c.moveToNext()) items.put(c.getString(0)+"-"+c.getString(1));
        }
        return items;
    }

    void seenFinished(org.json.JSONArray keys,int state) {
        for (int i=0;keys!=null && i<keys.length();i++) {
            String key=keys.optString(i);
            int split=key.indexOf('-');
            if (split<=0) continue;
            String sender=key.substring(0,split),id=key.substring(split+1);
            db.execSQL("UPDATE secure_seen SET uploaded=? WHERE sender=? AND id=?",new Object[]{state,sender,id});
            db.execSQL("DELETE FROM secure_seen_retry WHERE sender=? AND id=?",new Object[]{sender,id});
        }
    }

    void deferSeen(org.json.JSONArray keys) {
        long after=System.currentTimeMillis()+30000L;
        for (int i=0;keys!=null && i<keys.length();i++) {
            String key=keys.optString(i);
            int split=key.indexOf('-');
            if (split>0) db.execSQL("INSERT OR REPLACE INTO secure_seen_retry(sender,id,after_ms) VALUES(?,?,?)",
                    new Object[]{key.substring(0,split),key.substring(split+1),after});
        }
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
        String sql="SELECT m.room,m.id,m.author FROM messages m LEFT JOIN secure_send_retry r "
                +"ON m.room=r.room AND m.id=r.id AND m.author=r.author WHERE m.outgoing IS NOT NULL AND m.failed=0 "
                +"AND (r.after_ms IS NULL OR r.after_ms<=?) AND NOT EXISTS (SELECT 1 FROM messages earlier "
                +"WHERE earlier.room=m.room AND earlier.outgoing IS NOT NULL AND earlier.failed=0 AND earlier.rowid<m.rowid) "
                +"ORDER BY m.rowid LIMIT 4";
        try (Cursor cursor=db.rawQuery(sql,new String[]{Long.toString(System.currentTimeMillis())})) {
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

    boolean hasOutgoing() {
        try (Cursor cursor=db.rawQuery("SELECT 1 FROM messages WHERE outgoing IS NOT NULL AND failed=0 LIMIT 1",null)) {
            return cursor.moveToFirst();
        }
    }

    void deferSend(String room,String id,String author,long wait) {
        db.execSQL("INSERT OR REPLACE INTO secure_send_retry(room,id,author,after_ms) VALUES(?,?,?,?)",
                new Object[]{room,id,author,System.currentTimeMillis()+wait});
    }

    boolean networkSendFailed(String room,String id,String author) {
        db.beginTransaction();
        try {
            String[] key={room,id,author};
            db.execSQL("INSERT OR IGNORE INTO secure_send_failures(room,id,author,attempts) VALUES(?,?,?,0)",key);
            db.execSQL("UPDATE secure_send_failures SET attempts=attempts+1 WHERE room=? AND id=? AND author=?",key);
            int attempts;
            try (Cursor row=db.rawQuery("SELECT attempts FROM secure_send_failures WHERE room=? AND id=? AND author=?",key)) {
                attempts=row.moveToFirst()?row.getInt(0):1;
            }
            if (attempts>=5) failed(room,id,author);
            else deferSend(room,id,author,Math.min(120000L,10000L<<attempts));
            db.setTransactionSuccessful();
            return attempts>=5;
        } finally { db.endTransaction(); }
    }

    private void clearSendRetry(String room,String id,String author) {
        db.execSQL("DELETE FROM secure_send_retry WHERE room=? AND id=? AND author=?",new Object[]{room,id,author});
        db.execSQL("DELETE FROM secure_send_failures WHERE room=? AND id=? AND author=?",new Object[]{room,id,author});
    }

    void sent(String room,String id,String author) {
        db.execSQL("UPDATE messages SET outgoing=NULL WHERE room=? AND id=? AND author=?",new String[]{room,id,author});
        clearSendRetry(room,id,author);
    }

    void failed(String room,String id,String author) {
        db.execSQL("UPDATE messages SET failed=1 WHERE room=? AND id=? AND author=?",new String[]{room,id,author});
        clearSendRetry(room,id,author);
    }

    boolean retry(String room,String id,String author,String fingerprint) throws Exception {
        db.beginTransaction();
        try {
            byte[] encoded=messageBlob("outgoing",room,id,author);
            if (encoded==null) return false;
            JSONObject request=new JSONObject(new String(
                    decrypt("outgoing:"+room+":"+id+":"+author,encoded),StandardCharsets.UTF_8));
            if (!fingerprint.equals(request.optString("peer_fingerprint"))) return false;
            ContentValues values=new ContentValues();
            values.put("failed",0);
            boolean updated=db.update("messages",values,"room=? AND id=? AND author=? AND failed=1",
                    new String[]{room,id,author})==1;
            if (updated) clearSendRetry(room,id,author);
            db.setTransactionSuccessful();
            return updated;
        } finally { db.endTransaction(); }
    }

    @Override public void close() { db.close(); }
}
