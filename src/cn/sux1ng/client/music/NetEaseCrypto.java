package cn.sux1ng.client.music;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Pure JDK 8 implementation of NetEase Cloud Music's {@code weapi} request envelope
 * (two-stage AES-128-CBC + RSA-1024 {@code BigInteger.modPow}).
 */
public final class NetEaseCrypto {
    private static final String PRESET_KEY = "0CoJUm6Qyw8W8jud";
    private static final String IV_SPEC = "0102030405060708";
    private static final String BASE62 = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    private static final BigInteger RSA_EXP = new BigInteger("010001", 16);
    private static final BigInteger RSA_MOD = new BigInteger(
            "00e0b509f6259df8642dbc35662901477df22677ec152b5ff68ace615bb7b725152b3ab17a876aea8a5aa76d2e417629ec4ee341f56135fccf695280104e0312ecbda92557c93870114af6c9d05c4f7f0c3685b7a46bee255932575cce10b424d813cfe4875d3e82047b97ddef52741d546b8e289dc6935b3ece0462db0a22b8e7",
            16);

    private static final SecureRandom RNG = new SecureRandom();

    public static final class WeapiPayload {
        public final String params;
        public final String encSecKey;

        WeapiPayload(String params, String encSecKey) {
            this.params = params;
            this.encSecKey = encSecKey;
        }
    }

    private NetEaseCrypto() {
    }

    public static WeapiPayload encryptWeapi(String jsonText) {
        try {
            String secretKey = randomSecretKey();
            String first = aesCbcBase64(jsonText, PRESET_KEY);
            String params = aesCbcBase64(first, secretKey);
            String encSecKey = rsaEncrypt(reverse(secretKey));
            return new WeapiPayload(params, encSecKey);
        } catch (Exception e) {
            throw new RuntimeException("NetEase weapi encryption failed", e);
        }
    }

    private static String randomSecretKey() {
        StringBuilder sb = new StringBuilder(16);
        for (int i = 0; i < 16; i++) {
            sb.append(BASE62.charAt(RNG.nextInt(BASE62.length())));
        }
        return sb.toString();
    }

    private static String aesCbcBase64(String plain, String key) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        SecretKeySpec keySpec = new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "AES");
        IvParameterSpec ivSpec = new IvParameterSpec(IV_SPEC.getBytes(StandardCharsets.UTF_8));
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, ivSpec);
        byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(encrypted);
    }

    private static String rsaEncrypt(String reversedKey) {
        byte[] bytes = reversedKey.getBytes(StandardCharsets.UTF_8);
        BigInteger input = new BigInteger(1, bytes);
        BigInteger enc = input.modPow(RSA_EXP, RSA_MOD);
        String hex = enc.toString(16);
        if (hex.length() >= 256) return hex;
        StringBuilder padded = new StringBuilder(256);
        for (int i = hex.length(); i < 256; i++) padded.append('0');
        padded.append(hex);
        return padded.toString();
    }

    private static String reverse(String s) {
        return new StringBuilder(s).reverse().toString();
    }
}
