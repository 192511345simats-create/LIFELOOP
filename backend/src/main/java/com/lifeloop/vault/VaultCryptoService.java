package com.lifeloop.vault;

import com.lifeloop.config.VaultProperties;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;
import org.springframework.stereotype.Service;

/**
 * Cryptographic engine for LIFELOOP Secure Password Vault:
 * - Key derivation: Argon2id (with per-user CSPRNG salt + optional server pepper)
 * - Authenticated encryption: AES-256-GCM with fresh random 12-byte nonce per encryption & AAD binding
 * - Fingerprinting: HMAC-SHA256 keyed by the user's DEK (enables duplicate & reuse checks without plaintext)
 *
 * Never uses Base64 as encryption and never hardcodes encryption keys.
 */
@Service
public class VaultCryptoService {

    private static final String AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int KEY_BYTES = 32; // 256-bit
    private static final int SALT_BYTES = 16; // 128-bit
    private static final int NONCE_BYTES = 12; // 96-bit recommended for GCM
    private static final int GCM_TAG_BITS = 128;

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private final byte[] pepperBytes;

    public record EncryptedField(String ciphertextBase64, String nonceBase64) {}

    public VaultCryptoService(VaultProperties vaultProperties) {
        String pepper = vaultProperties.getMasterPepper();
        if (pepper != null && !pepper.isBlank()) {
            this.pepperBytes = pepper.trim().getBytes(StandardCharsets.UTF_8);
        } else {
            this.pepperBytes = new byte[0];
        }
    }

    public byte[] generateSalt() {
        byte[] salt = new byte[SALT_BYTES];
        SECURE_RANDOM.nextBytes(salt);
        return salt;
    }

    public byte[] generateDek() {
        byte[] dek = new byte[KEY_BYTES];
        SECURE_RANDOM.nextBytes(dek);
        return dek;
    }

    public byte[] deriveKek(char[] masterPassword, byte[] salt, int memoryKb, int iterations, int parallelism) {
        byte[] passwordBytes = toUtf8Bytes(masterPassword);
        try {
            Argon2Parameters.Builder builder = new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                    .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                    .withSalt(salt)
                    .withMemoryAsKB(memoryKb)
                    .withIterations(iterations)
                    .withParallelism(parallelism);

            if (pepperBytes.length > 0) {
                builder.withSecret(pepperBytes);
            }

            Argon2BytesGenerator generator = new Argon2BytesGenerator();
            generator.init(builder.build());

            byte[] kek = new byte[KEY_BYTES];
            generator.generateBytes(passwordBytes, kek, 0, kek.length);
            return kek;
        } finally {
            wipe(passwordBytes);
        }
    }

    public EncryptedField encryptBytes(byte[] key, byte[] plaintext, byte[] aad) {
        byte[] nonce = new byte[NONCE_BYTES];
        SECURE_RANDOM.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION);
            SecretKeySpec keySpec = new SecretKeySpec(key, "AES");
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, new GCMParameterSpec(GCM_TAG_BITS, nonce));
            if (aad != null && aad.length > 0) {
                cipher.updateAAD(aad);
            }
            byte[] ciphertext = cipher.doFinal(plaintext);
            return new EncryptedField(
                    Base64.getEncoder().encodeToString(ciphertext),
                    Base64.getEncoder().encodeToString(nonce)
            );
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Vault encryption failed", e);
        }
    }

    public byte[] decryptBytes(byte[] key, String ciphertextBase64, String nonceBase64, byte[] aad)
            throws GeneralSecurityException {
        byte[] ciphertext = Base64.getDecoder().decode(ciphertextBase64);
        byte[] nonce = Base64.getDecoder().decode(nonceBase64);
        if (nonce.length != NONCE_BYTES) {
            throw new GeneralSecurityException("Invalid nonce length");
        }
        Cipher cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION);
        SecretKeySpec keySpec = new SecretKeySpec(key, "AES");
        cipher.init(Cipher.DECRYPT_MODE, keySpec, new GCMParameterSpec(GCM_TAG_BITS, nonce));
        if (aad != null && aad.length > 0) {
            cipher.updateAAD(aad);
        }
        return cipher.doFinal(ciphertext);
    }

    public EncryptedField encryptString(byte[] key, String plaintext, byte[] aad) {
        byte[] bytes = plaintext.getBytes(StandardCharsets.UTF_8);
        try {
            return encryptBytes(key, bytes, aad);
        } finally {
            wipe(bytes);
        }
    }

    public String decryptString(byte[] key, String ciphertextBase64, String nonceBase64, byte[] aad)
            throws GeneralSecurityException {
        if (ciphertextBase64 == null || nonceBase64 == null) {
            return null;
        }
        byte[] plain = decryptBytes(key, ciphertextBase64, nonceBase64, aad);
        try {
            return new String(plain, StandardCharsets.UTF_8);
        } finally {
            wipe(plain);
        }
    }

    public String hmacFingerprint(byte[] dek, String value, boolean caseInsensitive) {
        if (value == null || value.isBlank()) return null;
        String normalized = caseInsensitive ? value.trim().toLowerCase(Locale.ROOT) : value;
        byte[] input = normalized.getBytes(StandardCharsets.UTF_8);
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(dek, "HmacSHA256"));
            byte[] digest = mac.doFinal(input);
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Vault fingerprinting failed", e);
        } finally {
            wipe(input);
        }
    }

    public byte[] dekAad(Long userId) {
        return ("lifeloop:vault:v2:dek:user:" + userId).getBytes(StandardCharsets.UTF_8);
    }

    public byte[] fieldAad(Long userId, String fieldName) {
        return ("lifeloop:vault:v2:user:" + userId + ":field:" + fieldName).getBytes(StandardCharsets.UTF_8);
    }

    public int calculateStrengthScore(String password) {
        if (password == null || password.isEmpty()) return 0;
        int score = 0;
        if (password.length() >= 8) score++;
        if (password.length() >= 12) score++;
        boolean hasUpper = password.chars().anyMatch(Character::isUpperCase);
        boolean hasLower = password.chars().anyMatch(Character::isLowerCase);
        boolean hasDigit = password.chars().anyMatch(Character::isDigit);
        boolean hasSymbol = password.chars().anyMatch(c -> !Character.isLetterOrDigit(c));
        int classes = (hasUpper ? 1 : 0) + (hasLower ? 1 : 0) + (hasDigit ? 1 : 0) + (hasSymbol ? 1 : 0);
        if (classes >= 3) score++;
        if (classes == 4 && password.length() >= 10) score++;
        return Math.min(4, score);
    }

    public String encodeBase64(byte[] data) {
        return Base64.getEncoder().encodeToString(data);
    }

    public byte[] decodeBase64(String b64) {
        return Base64.getDecoder().decode(b64);
    }

    public static void wipe(byte[] bytes) {
        if (bytes != null) Arrays.fill(bytes, (byte) 0);
    }

    public static void wipe(char[] chars) {
        if (chars != null) Arrays.fill(chars, '\0');
    }

    private static byte[] toUtf8Bytes(char[] chars) {
        CharBuffer cb = CharBuffer.wrap(chars);
        ByteBuffer bb = StandardCharsets.UTF_8.encode(cb);
        byte[] out = new byte[bb.remaining()];
        bb.get(out);
        if (bb.hasArray()) Arrays.fill(bb.array(), (byte) 0);
        return out;
    }
}
