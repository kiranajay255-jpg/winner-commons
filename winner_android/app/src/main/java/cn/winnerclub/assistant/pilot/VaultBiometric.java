package cn.winnerclub.assistant.pilot;

import android.app.Activity;
import android.hardware.biometrics.*;
import android.os.*;
import android.security.keystore.*;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.function.Consumer;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** A per-vault, device-bound key. Each operation requires a fresh system prompt. */
final class VaultBiometric {
    private static String alias(String slot){return "winner.vault43."+slot;}
    static boolean enabled(Activity a,String slot){
        return a.getSharedPreferences("vault43",0).contains(slot);
    }
    static void clear(Activity a,String slot){
        a.getSharedPreferences("vault43",0).edit().remove(slot).commit();
        try{
            KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);ks.deleteEntry(alias(slot));
        }catch(Exception ignored){}
    }
    static boolean available(Activity a){
        if(Build.VERSION.SDK_INT<28)return false;
        try{
            if(Build.VERSION.SDK_INT>=30)return a.getSystemService(BiometricManager.class)
                .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)==BiometricManager.BIOMETRIC_SUCCESS;
            if(Build.VERSION.SDK_INT==29)return a.getSystemService(BiometricManager.class).canAuthenticate()==0;
            return true;
        }catch(Exception e){return false;}
    }
    static void prompt(Activity a,String slot,String password,CancellationSignal signal,Consumer<String> callback){
        boolean setup=password!=null;
        try{
            if(!available(a))throw new IllegalStateException();
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            String key=alias(slot);
            final byte[] input;
            if(setup){
                clear(a,slot);
                KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");
                KeyGenParameterSpec.Builder spec=new KeyGenParameterSpec.Builder(key,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setUserAuthenticationRequired(true).setInvalidatedByBiometricEnrollment(true);
                if(Build.VERSION.SDK_INT>=30)spec.setUserAuthenticationParameters(0,KeyProperties.AUTH_BIOMETRIC_STRONG);
                gen.init(spec.build());
                cipher.init(Cipher.ENCRYPT_MODE,gen.generateKey());
                input=password.getBytes(StandardCharsets.UTF_8);
            }else{
                String[] pair=a.getSharedPreferences("vault43",0).getString(slot,"").split(":");
                KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
                cipher.init(Cipher.DECRYPT_MODE,ks.getKey(key,null),new GCMParameterSpec(128,Base64.decode(pair[0],Base64.NO_WRAP)));
                input=Base64.decode(pair[1],Base64.NO_WRAP);
            }
            BiometricPrompt.Builder builder=new BiometricPrompt.Builder(a)
                .setTitle(setup?"启用本机库生物识别":"解锁本机管理室")
                .setSubtitle(slot.equals("pcExport")?"电脑同步库":"手机独立库")
                .setNegativeButton("取消",a.getMainExecutor(),(dialog,i)->callback.accept(null));
            if(Build.VERSION.SDK_INT>=30)builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG);
            builder.build().authenticate(new BiometricPrompt.CryptoObject(cipher),signal,a.getMainExecutor(),new BiometricPrompt.AuthenticationCallback(){
                @Override public void onAuthenticationError(int code,CharSequence msg){java.util.Arrays.fill(input,(byte)0);callback.accept(null);}
                @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result){
                    String value=null;
                    try{
                        if(signal.isCanceled()||result.getCryptoObject().getCipher()!=cipher)throw new IllegalStateException();
                        cipher.updateAAD(key.getBytes(StandardCharsets.UTF_8));
                        byte[] output=cipher.doFinal(input);
                        if(setup){
                            String wrapped=Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(output,Base64.NO_WRAP);
                            if(a.getSharedPreferences("vault43",0).edit().putString(slot,wrapped).commit())value="";
                        }else value=new String(output,StandardCharsets.UTF_8);
                        java.util.Arrays.fill(output,(byte)0);
                    }catch(Exception ignored){}finally{java.util.Arrays.fill(input,(byte)0);}
                    callback.accept(value);
                }
            });
        }catch(Exception e){if(!setup)clear(a,slot);callback.accept(null);}
    }
}
