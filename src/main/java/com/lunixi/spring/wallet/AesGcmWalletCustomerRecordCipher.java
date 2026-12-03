package com.lunixi.spring.wallet;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * AES-256-GCM with a random 96-bit nonce per record. The customer key's SHA-256 is the additional authenticated data,
 * so a record copied under another customer does not open. Output: {@code v1.} + base64url(nonce ‖ ciphertext ‖ tag).
 */
public final class AesGcmWalletCustomerRecordCipher implements WalletCustomerRecordCipher {

    private static final String PREFIX = "v1.";
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    /**
     * @param key a random 32-byte key, kept apart from other secrets
     */
    public AesGcmWalletCustomerRecordCipher(byte[] key) {
        if (key == null || key.length != 32) {
            throw new IllegalArgumentException("lunixi.wallet.customer-session.encryption-key must be a base64-encoded 32-byte key.");
        }
        this.key = new SecretKeySpec(Arrays.copyOf(key, key.length), "AES");
    }

    /**
     * @param base64Key a base64-encoded random 32-byte key
     * @return the cipher
     */
    public static AesGcmWalletCustomerRecordCipher fromBase64(String base64Key) {
        if (base64Key == null || base64Key.isBlank()) {
            throw new IllegalArgumentException("Set lunixi.wallet.customer-session.encryption-key (a base64-encoded random 32-byte key) or declare a WalletCustomerRecordCipher bean.");
        }
        try {
            return new AesGcmWalletCustomerRecordCipher(Base64.getDecoder().decode(base64Key.trim()));
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("lunixi.wallet.customer-session.encryption-key must be a base64-encoded 32-byte key.");
        }
    }

    @Override
    public String seal(String customerKey, String plaintext) {
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(associatedData(customerKey));
            byte[] sealed = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[NONCE_BYTES + sealed.length];
            System.arraycopy(nonce, 0, out, 0, NONCE_BYTES);
            System.arraycopy(sealed, 0, out, NONCE_BYTES, sealed.length);
            return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(out);
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("AES-GCM is not available.", failure);
        }
    }

    @Override
    public String open(String customerKey, String sealed) {
        if (sealed == null || !sealed.startsWith(PREFIX)) {
            throw new IllegalArgumentException("Not a sealed wallet customer session record.");
        }
        byte[] raw;
        try {
            raw = Base64.getUrlDecoder().decode(sealed.substring(PREFIX.length()));
        } catch (IllegalArgumentException damaged) {
            throw new IllegalArgumentException("Not a sealed wallet customer session record.");
        }
        if (raw.length <= NONCE_BYTES + TAG_BITS / 8) {
            throw new IllegalArgumentException("Not a sealed wallet customer session record.");
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, raw, 0, NONCE_BYTES));
            cipher.updateAAD(associatedData(customerKey));
            return new String(cipher.doFinal(raw, NONCE_BYTES, raw.length - NONCE_BYTES), StandardCharsets.UTF_8);
        } catch (javax.crypto.AEADBadTagException refused) {
            throw new IllegalArgumentException("The wallet customer session record does not open with this key for this customer.");
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("AES-GCM is not available.", failure);
        }
    }

    static String customerHash(String customerKey) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(customerKey.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("SHA-256 is not available.", missing);
        }
    }

    private static byte[] associatedData(String customerKey) {
        return ("lunixi.wallet.customer-session.v1|" + customerHash(customerKey)).getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public String toString() {
        return "AesGcmWalletCustomerRecordCipher[key=[REDACTED]]";
    }
}
