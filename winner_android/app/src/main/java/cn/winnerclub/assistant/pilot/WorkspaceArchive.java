package cn.winnerclub.assistant.pilot;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Versioned, authenticated portable archive. Password never written to storage. */
final class WorkspaceArchive {
    static final int LIMIT=8200000;
    private static final byte[] MAGIC="WSPACE31".getBytes(StandardCharsets.US_ASCII);
    private static Cipher cipher(int mode,String pass,byte[] salt,byte[] iv)throws Exception{
        if(pass.length()<12||pass.length()>160)throw new IOException();
        PBEKeySpec params=new PBEKeySpec(pass.toCharArray(),salt,600000,256);
        byte[] bytes;
        try{bytes=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(params).getEncoded();}
        finally{params.clearPassword();}
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        try{c.init(mode,new SecretKeySpec(bytes,"AES"),new GCMParameterSpec(128,iv));}
        finally{Arrays.fill(bytes,(byte)0);}
        c.updateAAD(MAGIC);return c;
    }
    static byte[] seal(String value,String pass)throws Exception{
        byte[] bytes=value.getBytes(StandardCharsets.UTF_8);
        if(bytes.length>LIMIT-52)throw new IOException();
        SecureRandom rng=new SecureRandom();byte[] salt=new byte[16],iv=new byte[12];
        rng.nextBytes(salt);rng.nextBytes(iv);
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        out.write(MAGIC);out.write(salt);out.write(iv);
        out.write(cipher(Cipher.ENCRYPT_MODE,pass,salt,iv).doFinal(bytes));
        return out.toByteArray();
    }
    static String open(byte[] raw,String pass)throws Exception{
        if(raw.length<52||raw.length>LIMIT||!Arrays.equals(MAGIC,Arrays.copyOf(raw,8)))throw new IOException();
        return new String(cipher(Cipher.DECRYPT_MODE,pass,Arrays.copyOfRange(raw,8,24),
            Arrays.copyOfRange(raw,24,36)).doFinal(raw,36,raw.length-36),StandardCharsets.UTF_8);
    }
}
