package cn.winnerclub.assistant.pilot;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.*;

/** One authenticated SQLite snapshot per generation. Never write a cleartext temporary database. */
final class ClubVault {
    static final int LIMIT = 48 * 1024 * 1024;
    private static final byte[] MAGIC = "WINM1".getBytes(StandardCharsets.US_ASCII);
    private final AtomicFile file, backup;
    private final SecureRandom random = new SecureRandom();
    private final byte[] salt = new byte[16];
    private SecretKey key;

    ClubVault(Context context, boolean pc) {
        file = new AtomicFile(new File(context.getNoBackupFilesDir(), pc ? "club-pc-v1.enc" : "club-v1.enc"));
        backup = new AtomicFile(new File(context.getNoBackupFilesDir(),pc ? "pc-before.enc" : "local-before.enc"));
    }

    String focusNamespace(){return android.util.Base64.encodeToString(salt,android.util.Base64.NO_WRAP);}

    boolean exists() {
        return file.getBaseFile().exists() || new File(file.getBaseFile() + ".bak").exists();
    }

    private static SecretKey derive(String password, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 600000, 256);
        try {
            return new SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded(), "AES");
        } finally {
            spec.clearPassword();
        }
    }

    private static byte[] decrypt(byte[] bytes, String password) throws Exception {
        if (bytes.length < 49 || bytes.length > LIMIT || !Arrays.equals(MAGIC, Arrays.copyOf(bytes, 5)))
            throw new IOException("交换包格式或大小有误");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, derive(password, Arrays.copyOfRange(bytes, 5, 21)),
                new GCMParameterSpec(128, bytes, 21, 12));
        cipher.updateAAD(MAGIC);
        return cipher.doFinal(bytes, 33, bytes.length - 33);
    }

    String unlock(String password, InputStream replacement) throws Exception {
        byte[] data = null;
        if (exists()) {
            byte[] current = file.readFully();
            data = decrypt(current, password);
            System.arraycopy(current, 5, salt, 0, salt.length);
        } else {
            random.nextBytes(salt);
        }
        key = derive(password, salt);
        if (replacement != null) {
            byte[] imported = decrypt(PublicLibrary.read(replacement, LIMIT), password);
            if (data != null) {
                org.json.JSONObject old = new org.json.JSONObject(new String(data, StandardCharsets.UTF_8));
                org.json.JSONObject next = new org.json.JSONObject(new String(imported, StandardCharsets.UTF_8));
                if (!old.getString("host").equals(next.getString("host")))
                    throw new IOException("当前手机库属于另一主机，请使用独立设备");
            }
            data = imported;
        }
        return data == null ? "" : new String(data, StandardCharsets.UTF_8);
    }

    synchronized void save(String document) throws Exception {
        byte[] raw = document.getBytes(StandardCharsets.UTF_8);
        if (raw.length + 49 > LIMIT) throw new IOException("本机加密库超出48 MiB");
        byte[] iv = new byte[12];
        random.nextBytes(iv);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
        cipher.updateAAD(MAGIC);
        byte[] encrypted = cipher.doFinal(raw);
        FileOutputStream out = file.startWrite();
        try {
            out.write(MAGIC);
            out.write(salt);
            out.write(iv);
            out.write(encrypted);
            file.finishWrite(out);
        } catch (IOException failure) {
            file.failWrite(out);
            throw failure;
        }
    }

    boolean hasBackup() { return backup.getBaseFile().isFile(); }

    synchronized void saveWithBackup(String document) throws IOException {
        byte[] before = file.readFully();
        FileOutputStream out = backup.startWrite();
        try {
            out.write(before);
            backup.finishWrite(out);
        } catch (IOException e) {
            backup.failWrite(out);
            throw e;
        }
        try { save(document); }
        catch (Exception e) { throw new IOException(e); }
    }

    synchronized void exportBackup(OutputStream out) throws IOException {
        out.write(backup.readFully());
        out.flush();
    }

    synchronized void export(OutputStream out) throws IOException {
        out.write(file.readFully());
        out.flush();
    }
}
