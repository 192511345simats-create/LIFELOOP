package com.lifeloop.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigInteger;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import org.bouncycastle.asn1.ASN1Integer;
import org.bouncycastle.asn1.ASN1Sequence;
import org.bouncycastle.jce.ECNamedCurveTable;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.jce.spec.ECParameterSpec;
import org.bouncycastle.jce.spec.ECPrivateKeySpec;
import org.bouncycastle.jce.spec.ECPublicKeySpec;
import org.bouncycastle.math.ec.ECPoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * RFC 8292 VAPID (Voluntary Application Server Identification) key management and ES256 JWT signing.
 *
 * Security guarantees:
 * - Reads keys strictly from environment variables (never hardcoded).
 * - Never logs or exposes the private key.
 * - Uses Bouncy Castle secp256r1 curve arithmetic and produces standards-compliant
 *   raw 64-byte IEEE P1363 (R || S) ES256 signatures.
 */
@Service
public class VapidKeyService {

    private static final Logger log = LoggerFactory.getLogger(VapidKeyService.class);
    private static final Base64.Encoder B64_URL = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64_URL_DEC = Base64.getUrlDecoder();
    private static final ECParameterSpec P256_SPEC = ECNamedCurveTable.getParameterSpec("secp256r1");
    private static final BouncyCastleProvider BC_PROVIDER = new BouncyCastleProvider();
    private static final long TOKEN_TTL_SECONDS = 12 * 3600L; // 12 hours (RFC 8292 max is 24h)

    private final ObjectMapper objectMapper;
    private final String publicKeyBase64Url;
    private final String subject;
    private final PublicKey publicKey;
    private final PrivateKey privateKey;
    private final boolean configured;

    public record GeneratedVapidKeys(String publicKeyBase64Url, String privateKeyBase64Url) {}

    public VapidKeyService(
            ObjectMapper objectMapper,
            @Value("${lifeloop.notifications.vapid.public-key:}") String publicKeyBase64Url,
            @Value("${lifeloop.notifications.vapid.private-key:}") String privateKeyBase64Url,
            @Value("${lifeloop.notifications.vapid.subject:mailto:noreply@lifeloop.local}") String subject
    ) {
        this.objectMapper = objectMapper;
        this.subject = (subject == null || subject.isBlank()) ? "mailto:noreply@lifeloop.local" : subject.trim();
        String pub = publicKeyBase64Url == null ? "" : publicKeyBase64Url.trim();
        String priv = privateKeyBase64Url == null ? "" : privateKeyBase64Url.trim();

        PublicKey parsedPub = null;
        PrivateKey parsedPriv = null;
        boolean ok = false;

        if (!pub.isEmpty() && !priv.isEmpty()) {
            try {
                byte[] pubBytes = decodeBase64Url(pub);
                byte[] privBytes = decodeBase64Url(priv);
                if (pubBytes.length == 65 && pubBytes[0] == 0x04 && privBytes.length >= 31 && privBytes.length <= 32) {
                    KeyFactory kf = KeyFactory.getInstance("EC", BC_PROVIDER);
                    ECPoint q = P256_SPEC.getCurve().decodePoint(pubBytes);
                    parsedPub = kf.generatePublic(new ECPublicKeySpec(q, P256_SPEC));
                    BigInteger d = new BigInteger(1, privBytes);
                    parsedPriv = kf.generatePrivate(new ECPrivateKeySpec(d, P256_SPEC));
                    // Canonicalize public key string without padding
                    pub = B64_URL.encodeToString(pubBytes);
                    ok = true;
                } else {
                    log.warn("Invalid VAPID key length detected (public={} bytes, private={} bytes). Web Push disabled.",
                            pubBytes.length, privBytes.length);
                }
            } catch (Exception ex) {
                log.warn("Failed to load configured VAPID keys ({}). Web Push disabled.", ex.getClass().getSimpleName());
            }
        }

        this.publicKeyBase64Url = ok ? pub : "";
        this.publicKey = parsedPub;
        this.privateKey = parsedPriv;
        this.configured = ok;
    }

    public boolean isConfigured() {
        return configured;
    }

    public String getPublicKeyBase64Url() {
        return publicKeyBase64Url;
    }

    public String getSubject() {
        return subject;
    }

    PublicKey getPublicKey() {
        return publicKey;
    }

    /**
     * Generates a standards-compliant P-256 VAPID key pair encoded as unpadded Base64URL.
     * Uncompressed public key is 65 bytes (0x04 || X || Y); private scalar is 32 bytes unsigned.
     */
    public static GeneratedVapidKeys generateKeyPair() {
        try {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC", BC_PROVIDER);
            kpg.initialize(new ECGenParameterSpec("secp256r1"), new SecureRandom());
            KeyPair kp = kpg.generateKeyPair();

            org.bouncycastle.jce.interfaces.ECPublicKey bcPub = (org.bouncycastle.jce.interfaces.ECPublicKey) kp.getPublic();
            org.bouncycastle.jce.interfaces.ECPrivateKey bcPriv = (org.bouncycastle.jce.interfaces.ECPrivateKey) kp.getPrivate();

            byte[] pubBytes = bcPub.getQ().getEncoded(false);
            byte[] privBytes = toFixed32Bytes(bcPriv.getD());
            return new GeneratedVapidKeys(B64_URL.encodeToString(pubBytes), B64_URL.encodeToString(privBytes));
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to generate VAPID P-256 key pair", ex);
        }
    }

    /**
     * Builds the RFC 8292 Authorization header value: {@code vapid t=<jwt>, k=<publicKey>}.
     */
    public String buildAuthorizationHeader(String endpointUrl) {
        if (!configured) {
            throw new IllegalStateException("VAPID keys are not configured.");
        }
        try {
            String audience = extractOrigin(endpointUrl);
            long exp = Instant.now().getEpochSecond() + TOKEN_TTL_SECONDS;

            Map<String, Object> header = new LinkedHashMap<>();
            header.put("typ", "JWT");
            header.put("alg", "ES256");

            Map<String, Object> claims = new LinkedHashMap<>();
            claims.put("aud", audience);
            claims.put("exp", exp);
            claims.put("sub", subject);

            String headerB64 = B64_URL.encodeToString(objectMapper.writeValueAsBytes(header));
            String payloadB64 = B64_URL.encodeToString(objectMapper.writeValueAsBytes(claims));
            String signingInput = headerB64 + "." + payloadB64;

            Signature sig = Signature.getInstance("SHA256withECDSA", BC_PROVIDER);
            sig.initSign(privateKey);
            sig.update(signingInput.getBytes(StandardCharsets.US_ASCII));
            byte[] derSig = sig.sign();
            byte[] p1363Sig = derToP1363(derSig);

            String jwt = signingInput + "." + B64_URL.encodeToString(p1363Sig);
            return "vapid t=" + jwt + ", k=" + publicKeyBase64Url;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign VAPID JWT", ex);
        }
    }

    /**
     * Converts ASN.1 DER ECDSA signature to fixed 64-byte IEEE P1363 (R || S) format required by JWS ES256.
     */
    static byte[] derToP1363(byte[] derSignature) {
        ASN1Sequence seq = ASN1Sequence.getInstance(derSignature);
        BigInteger r = ((ASN1Integer) seq.getObjectAt(0)).getValue();
        BigInteger s = ((ASN1Integer) seq.getObjectAt(1)).getValue();

        byte[] rBytes = toFixed32Bytes(r);
        byte[] sBytes = toFixed32Bytes(s);
        byte[] out = new byte[64];
        System.arraycopy(rBytes, 0, out, 0, 32);
        System.arraycopy(sBytes, 0, out, 32, 32);
        return out;
    }

    static byte[] toFixed32Bytes(BigInteger value) {
        byte[] raw = value.toByteArray();
        if (raw.length == 32) return raw;
        byte[] fixed = new byte[32];
        if (raw.length > 32) {
            // Strip leading sign byte(s)
            System.arraycopy(raw, raw.length - 32, fixed, 0, 32);
        } else {
            System.arraycopy(raw, 0, fixed, 32 - raw.length, raw.length);
        }
        return fixed;
    }

    static String extractOrigin(String endpointUrl) {
        URI uri = URI.create(endpointUrl.trim());
        String scheme = uri.getScheme();
        String host = uri.getHost();
        int port = uri.getPort();
        if (scheme == null || host == null) {
            throw new IllegalArgumentException("Invalid push endpoint URI.");
        }
        if (port == -1 || ("https".equalsIgnoreCase(scheme) && port == 443) || ("http".equalsIgnoreCase(scheme) && port == 80)) {
            return scheme + "://" + host;
        }
        return scheme + "://" + host + ":" + port;
    }

    static byte[] decodeBase64Url(String input) {
        String normalized = input.trim().replace('+', '-').replace('/', '_').replaceAll("=+$", "");
        return B64_URL_DEC.decode(normalized);
    }

    static byte[] concat(byte[]... parts) {
        int len = 0;
        for (byte[] p : parts) len += p.length;
        byte[] out = new byte[len];
        int pos = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, pos, p.length);
            pos += p.length;
        }
        return out;
    }

    static byte[] copyZeroed(byte[] src) {
        byte[] copy = Arrays.copyOf(src, src.length);
        return copy;
    }
}
