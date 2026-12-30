package com.lifeloop.notification;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.bouncycastle.jce.ECNamedCurveTable;
import org.bouncycastle.jce.interfaces.ECPublicKey;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.jce.spec.ECParameterSpec;
import org.bouncycastle.jce.spec.ECPublicKeySpec;
import org.bouncycastle.math.ec.ECPoint;
import org.springframework.stereotype.Service;

/**
 * Standards-compliant RFC 8291 ("aes128gcm") Web Push payload encryption.
 *
 * Wire format produced (RFC 8188 single-record aes128gcm content coding):
 *   salt (16B) || rs (4B big-endian = 4096) || idlen (1B = 65) || keyid (65B uncompressed P-256 pubkey)
 *   || AES-128-GCM ciphertext(payload || 0x02) || 16B auth tag
 *
 * Tested via full encrypt -> decrypt round-trip acting as a browser user-agent.
 */
@Service
public class WebPushCryptoService {

    private static final ECParameterSpec P256_SPEC = ECNamedCurveTable.getParameterSpec("secp256r1");
    private static final BouncyCastleProvider BC_PROVIDER = new BouncyCastleProvider();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int RECORD_SIZE = 4096;
    private static final int MAX_PAYLOAD_BYTES = 3800; // Safe margin inside single RFC 8291 record
    private static final byte[] INFO_WEBPUSH_PREFIX = "WebPush: info\0".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] INFO_CEK = "Content-Encoding: aes128gcm\0".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] INFO_NONCE = "Content-Encoding: nonce\0".getBytes(StandardCharsets.US_ASCII);

    public byte[] encrypt(String plaintextJson, String uaPublicKeyBase64Url, String uaAuthBase64Url) {
        if (plaintextJson == null || plaintextJson.isEmpty()) {
            throw new IllegalArgumentException("Push payload cannot be empty.");
        }
        byte[] payload = plaintextJson.getBytes(StandardCharsets.UTF_8);
        if (payload.length > MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("Push payload exceeds safe RFC 8291 single-record limit.");
        }

        byte[] uaPublicBytes = VapidKeyService.decodeBase64Url(uaPublicKeyBase64Url);
        byte[] authSecret = VapidKeyService.decodeBase64Url(uaAuthBase64Url);
        if (uaPublicBytes.length != 65 || uaPublicBytes[0] != 0x04) {
            throw new IllegalArgumentException("Invalid subscription p256dh public key (expected 65-byte uncompressed P-256 key).");
        }
        if (authSecret.length < 16) {
            throw new IllegalArgumentException("Invalid subscription auth secret (expected >= 16 bytes).");
        }

        try {
            KeyFactory kf = KeyFactory.getInstance("EC", BC_PROVIDER);
            ECPoint uaPoint = P256_SPEC.getCurve().decodePoint(uaPublicBytes);
            PublicKey uaPublicKey = kf.generatePublic(new ECPublicKeySpec(uaPoint, P256_SPEC));

            // Ephemeral application server key pair (fresh per push notification!)
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC", BC_PROVIDER);
            kpg.initialize(new ECGenParameterSpec("secp256r1"), RANDOM);
            KeyPair asKeyPair = kpg.generateKeyPair();
            byte[] asPublicBytes = ((ECPublicKey) asKeyPair.getPublic()).getQ().getEncoded(false);

            // ECDH shared secret
            byte[] sharedSecret = computeEcdh(asKeyPair.getPrivate(), uaPublicKey);

            // RFC 8291 Section 3.4 key schedule
            byte[] keyInfo = VapidKeyService.concat(INFO_WEBPUSH_PREFIX, uaPublicBytes, asPublicBytes);
            byte[] ikm = hkdf(authSecret, sharedSecret, keyInfo, 32);

            byte[] salt = new byte[16];
            RANDOM.nextBytes(salt);

            byte[] cek = hkdf(salt, ikm, INFO_CEK, 16);
            byte[] nonce = hkdf(salt, ikm, INFO_NONCE, 12);

            // Append RFC 8188 final-record delimiter 0x02
            byte[] paddedPlaintext = Arrays.copyOf(payload, payload.length + 1);
            paddedPlaintext[payload.length] = 0x02;

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(cek, "AES"), new GCMParameterSpec(128, nonce));
            byte[] ciphertext = cipher.doFinal(paddedPlaintext);

            // Build aes128gcm content-coding header: salt(16) || rs(4) || idlen(1) || as_public(65)
            ByteBuffer header = ByteBuffer.allocate(16 + 4 + 1 + asPublicBytes.length);
            header.put(salt);
            header.putInt(RECORD_SIZE);
            header.put((byte) asPublicBytes.length);
            header.put(asPublicBytes);

            Arrays.fill(sharedSecret, (byte) 0);
            Arrays.fill(ikm, (byte) 0);
            Arrays.fill(cek, (byte) 0);
            Arrays.fill(nonce, (byte) 0);

            return VapidKeyService.concat(header.array(), ciphertext);
        } catch (Exception ex) {
            throw new IllegalStateException("Web Push RFC 8291 encryption failed", ex);
        }
    }

    /**
     * Decrypts an RFC 8291 aes128gcm body acting as the receiving browser user-agent.
     * Used in unit tests to mathematically prove end-to-end standards compliance.
     */
    String decryptAsUserAgent(byte[] encryptedBody, PrivateKey uaPrivateKey, byte[] uaPublicBytes, byte[] authSecret) {
        try {
            ByteBuffer buf = ByteBuffer.wrap(encryptedBody);
            byte[] salt = new byte[16];
            buf.get(salt);
            int rs = buf.getInt();
            if (rs <= 0) throw new IllegalArgumentException("Invalid record size");
            int idLen = buf.get() & 0xFF;
            byte[] asPublicBytes = new byte[idLen];
            buf.get(asPublicBytes);
            byte[] ciphertext = new byte[buf.remaining()];
            buf.get(ciphertext);

            KeyFactory kf = KeyFactory.getInstance("EC", BC_PROVIDER);
            PublicKey asPublicKey = kf.generatePublic(
                    new ECPublicKeySpec(P256_SPEC.getCurve().decodePoint(asPublicBytes), P256_SPEC)
            );

            byte[] sharedSecret = computeEcdh(uaPrivateKey, asPublicKey);
            byte[] keyInfo = VapidKeyService.concat(INFO_WEBPUSH_PREFIX, uaPublicBytes, asPublicBytes);
            byte[] ikm = hkdf(authSecret, sharedSecret, keyInfo, 32);
            byte[] cek = hkdf(salt, ikm, INFO_CEK, 16);
            byte[] nonce = hkdf(salt, ikm, INFO_NONCE, 12);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(cek, "AES"), new GCMParameterSpec(128, nonce));
            byte[] padded = cipher.doFinal(ciphertext);

            // Strip trailing 0x00 padding bytes and final 0x02 delimiter
            int end = padded.length - 1;
            while (end >= 0 && padded[end] == 0x00) end--;
            if (end < 0 || padded[end] != 0x02) {
                throw new IllegalStateException("Invalid RFC 8188 record delimiter");
            }
            return new String(padded, 0, end, StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new IllegalStateException("Web Push decryption failed", ex);
        }
    }

    private static byte[] computeEcdh(PrivateKey privateKey, PublicKey peerPublicKey) throws Exception {
        KeyAgreement ka = KeyAgreement.getInstance("ECDH", BC_PROVIDER);
        ka.init(privateKey);
        ka.doPhase(peerPublicKey, true);
        return ka.generateSecret();
    }

    private static byte[] hkdf(byte[] salt, byte[] ikm, byte[] info, int length) throws Exception {
        byte[] prk = hmacSha256(salt, ikm);
        // RFC 5869 single block (length <= 32)
        byte[] input = VapidKeyService.concat(info, new byte[] { 0x01 });
        byte[] okm = hmacSha256(prk, input);
        return Arrays.copyOf(okm, length);
    }

    private static byte[] hmacSha256(byte[] key, byte[] data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }
}
