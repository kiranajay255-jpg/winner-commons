package cn.winnerclub.assistant.pilot;

import android.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Called only by the embedded Python transport. Never exposed to WebView. */
public final class WireCipher {
    private WireCipher() {}
    public static String transform(boolean encrypt, String key, String nonce, String data) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE,
                new SecretKeySpec(Base64.decode(key, Base64.NO_WRAP), "AES"),
                new GCMParameterSpec(128, Base64.decode(nonce, Base64.NO_WRAP)));
        return Base64.encodeToString(cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)), Base64.NO_WRAP);
    }
}
