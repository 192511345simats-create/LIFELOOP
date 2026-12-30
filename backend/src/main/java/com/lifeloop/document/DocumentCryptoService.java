package com.lifeloop.document;

import com.lifeloop.config.DocumentProperties;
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
import org.springframework.stereotype.Service;

/**
 * Envelope encryption for Secure Documents using AES-256-GCM.
 * - Loads master KEK strictly from environment variable DOC_ENCRYPTION_KEY (no hardcoded key).
 * - Generates a fresh random 256-bit DEK per document.
 * - Uses unique random 12-byte GCM nonces and AAD bound to userId & purpose for every operation.
 */
@Service
public class DocumentCryptoService {

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int KEY_BYTES = 32;
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final byte[] masterKeyBytes;

    public record EncryptedPayload(byte[] ciphertext, String nonceBase64) {}

    public DocumentCryptoService(DocumentProperties properties) {
        String configured = properties.getEncryptionKey();
        if (configured == null || configured.isBlank()) {
            this.masterKeyBytes = new byte[0];
        } else {
            byte[] decoded;
            try {
                decoded = Base64.getDecoder().decode(configured.trim());
            } catch (IllegalArgumentException e) {
                throw new IllegalStateException("DOC_ENCRYPTION_KEY must be valid Base64 encoding a 32-byte key.", e);
            }
            if (decoded.length != KEY_BYTES) {
                throw new IllegalStateException("DOC_ENCRYPTION_KEY must decode to exactly 32 bytes (256 bits) for AES-256-GCM.");
            }
            this.masterKeyBytes = decoded;
        }
    }

    public byte[] generateDek() {
        byte[] dek = new byte[KEY_BYTES];
        RANDOM.nextBytes(dek);
        return dek;
    }

    public EncryptedPayload encrypt(byte[] key, byte[] plaintext, byte[] aad) {
        requireKey(key);
        byte[] nonce = new byte[NONCE_BYTES];
        RANDOM.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, nonce));
            if (aad != null && aad.length > 0) cipher.updateAAD(aad);
            byte[] ciphertext = cipher.doFinal(plaintext);
            return new EncryptedPayload(ciphertext, Base64.getEncoder().encodeToString(nonce));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Document encryption failed", e);
        }
    }

    public byte[] decrypt(byte[] key, byte[] ciphertext, String nonceBase64, byte[] aad)
            throws GeneralSecurityException {
        requireKey(key);
        byte[] nonce = Base64.getDecoder().decode(nonceBase64);
        if (nonce.length != NONCE_BYTES) {
            throw new GeneralSecurityException("Invalid nonce length");
        }
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, nonce));
        if (aad != null && aad.length > 0) cipher.updateAAD(aad);
        return cipher.doFinal(ciphertext);
    }

    public EncryptedPayload wrapDek(byte[] dek, Long userId) {
        requireMasterKey();
        return encrypt(masterKeyBytes, dek, aad(userId, "dek"));
    }

    public byte[] unwrapDek(String wrappedCiphertextBase64, String wrappedNonceBase64, Long userId)
            throws GeneralSecurityException {
        requireMasterKey();
        return decrypt(masterKeyBytes, Base64.getDecoder().decode(wrappedCiphertextBase64), wrappedNonceBase64, aad(userId, "dek"));
    }

    public byte[] aad(Long userId, String purpose) {
        return ("lifeloop:doc:v4:user:" + userId + ":purpose:" + purpose).getBytes(StandardCharsets.UTF_8);
    }

    public String sha256Hex(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public String toBase64(byte[] data) {
        return Base64.getEncoder().encodeToString(data);
    }

    public byte[] fromBase64(String b64) {
        return Base64.getDecoder().decode(b64);
    }

    public static void wipe(byte[] bytes) {
        if (bytes != null) Arrays.fill(bytes, (byte) 0);
    }

    private void requireMasterKey() {
        if (masterKeyBytes.length != KEY_BYTES) {
            throw new IllegalStateException("DOC_ENCRYPTION_KEY environment variable is not configured.");
        }
    }

    private void requireKey(byte[] key) {
        if (key == null || key.length != KEY_BYTES) {
            throw new IllegalStateException("Invalid encryption key length.");
        }
    }
}
