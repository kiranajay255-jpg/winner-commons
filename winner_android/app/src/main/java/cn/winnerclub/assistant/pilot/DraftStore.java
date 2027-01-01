package cn.winnerclub.assistant.pilot;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONObject;

/** Private, encrypted, atomic local drafts. No tokens or cloud synchronization. */
public final class DraftStore {
    private final File folder;
    // AtomicFile needs mutual exclusion across instances opening the same store.
    private static final Object DISK=new Object();
    private Context owner;
    private static final String ALIAS="winner.local.drafts.v1";
    public DraftStore(Context context) { this(context,false); }
    DraftStore(Context context,boolean downloads) { folder=new File(context.getFilesDir(),downloads?"download-vault":"draft-vault");folder.mkdirs(); }
    DraftStore(Context context,String namespace) {
        owner=context.getApplicationContext();
        folder=new File(context.getNoBackupFilesDir(),namespace);
        folder.mkdirs();
    }
    public static String hash(String text) throws Exception {
        byte[] bytes=MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        StringBuilder out=new StringBuilder();for(byte b:bytes) out.append(String.format("%02x",b&255));return out.toString();
    }
    private static synchronized SecretKey key() throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if(!store.containsAlias(ALIAS)) {
            KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            generator.generateKey();
        }
        return (SecretKey)store.getKey(ALIAS,null);
    }
    private AtomicFile file(String scope) throws Exception { return new AtomicFile(new File(folder,hash(scope)+".json")); }
    public synchronized void save(String scope,String value) throws Exception {
        if(value.length()>(folder.getName().startsWith("cloud45-")?6500000:folder.getName().equals("personal-auto37")?2250000:(folder.getName().equals("campus-v1")||folder.getName().equals("study-inbox"))?2000000:folder.getName().equals("winner-circles-v1")?160000:64000)) throw new IllegalArgumentException("本机存储内容过长");
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());
        cipher.updateAAD(scope.getBytes(StandardCharsets.UTF_8));
        JSONObject record=new JSONObject().put("schema",1).put("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP))
            .put("body",Base64.encodeToString(cipher.doFinal(value.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP));
        synchronized(DISK){
        AtomicFile target=file(scope);FileOutputStream stream=target.startWrite();
        try { stream.write(record.toString().getBytes(StandardCharsets.UTF_8));target.finishWrite(stream); }
        catch(Exception error) { target.failWrite(stream);throw error; }
        }
        if(owner!=null)PersonalSnapshots.changed(owner,folder.getName(),scope);
    }
    public synchronized String load(String scope) throws Exception {
        byte[] bytes;
        synchronized(DISK){
            AtomicFile target=file(scope);
            try{bytes=target.readFully();}
            catch(java.io.FileNotFoundException missing){
                File base=target.getBaseFile();
                if(base.exists()||new File(base.getPath()+".bak").exists())throw missing;
                return "";
            }
        }
        JSONObject record=new JSONObject(new String(bytes,StandardCharsets.UTF_8));
        if(record.getInt("schema")!=1) throw new IllegalArgumentException("草稿版本无法读取，已保留原文件");
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(record.getString("iv"),Base64.NO_WRAP)));
        cipher.updateAAD(scope.getBytes(StandardCharsets.UTF_8));
        return new String(cipher.doFinal(Base64.decode(record.getString("body"),Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }
    public synchronized void remove(String scope) throws Exception { synchronized(DISK){file(scope).delete();} }
    public synchronized void clear() { synchronized(DISK){File[] list=folder.listFiles();if(list!=null) for(File f:list) if(f.isFile())f.delete();} }
}
