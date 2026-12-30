package com.lifeloop.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lifeloop.entity.NotificationPreference;
import com.lifeloop.notification.VapidKeyService.GeneratedVapidKeys;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Base64;
import org.bouncycastle.asn1.ASN1EncodableVector;
import org.bouncycastle.asn1.ASN1Integer;
import org.bouncycastle.asn1.DERSequence;
import org.bouncycastle.jce.interfaces.ECPublicKey;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.Test;

class WebPushCryptoAndVapidTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final WebPushCryptoService cryptoService = new WebPushCryptoService();

    @Test
    void generatesVapidKeysSignsEs256JwtAndVerifiesSignature() throws Exception {
        GeneratedVapidKeys keys = VapidKeyService.generateKeyPair();
        assertThat(VapidKeyService.decodeBase64Url(keys.publicKeyBase64Url())).hasSize(65);
        assertThat(VapidKeyService.decodeBase64Url(keys.privateKeyBase64Url())).hasSize(32);

        VapidKeyService vapid = new VapidKeyService(
                objectMapper, keys.publicKeyBase64Url(), keys.privateKeyBase64Url(), "mailto:security@lifeloop.local"
        );
        assertThat(vapid.isConfigured()).isTrue();

        String authHeader = vapid.buildAuthorizationHeader("https://fcm.googleapis.com/fcm/send/abc123token");
        assertThat(authHeader).startsWith("vapid t=").contains(", k=" + keys.publicKeyBase64Url());

        String jwt = authHeader.substring("vapid t=".length(), authHeader.indexOf(", k="));
        String[] parts = jwt.split("\\.");
        assertThat(parts).hasSize(3);

        JsonNode header = objectMapper.readTree(VapidKeyService.decodeBase64Url(parts[0]));
        JsonNode claims = objectMapper.readTree(VapidKeyService.decodeBase64Url(parts[1]));
        assertThat(header.path("alg").asText()).isEqualTo("ES256");
        assertThat(claims.path("aud").asText()).isEqualTo("https://fcm.googleapis.com");
        assertThat(claims.path("sub").asText()).isEqualTo("mailto:security@lifeloop.local");
        assertThat(claims.path("exp").asLong()).isGreaterThan(Instant.now().getEpochSecond());

        byte[] p1363Sig = VapidKeyService.decodeBase64Url(parts[2]);
        assertThat(p1363Sig).hasSize(64);

        // Convert IEEE P1363 back to DER to verify cryptographically with JCA
        ASN1EncodableVector v = new ASN1EncodableVector();
        v.add(new ASN1Integer(new BigInteger(1, Arrays.copyOfRange(p1363Sig, 0, 32))));
        v.add(new ASN1Integer(new BigInteger(1, Arrays.copyOfRange(p1363Sig, 32, 64))));
        byte[] derSig = new DERSequence(v).getEncoded();

        PublicKey pubKey = vapid.getPublicKey();
        Signature verifier = Signature.getInstance("SHA256withECDSA", new BouncyCastleProvider());
        verifier.initVerify(pubKey);
        verifier.update((parts[0] + "." + parts[1]).getBytes());
        assertThat(verifier.verify(derSig)).isTrue();
    }

    @Test
    void encryptsAndDecryptsRfc8291Aes128GcmPayloadRoundTripAndRejectsTampering() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC", new BouncyCastleProvider());
        kpg.initialize(new ECGenParameterSpec("secp256r1"), new SecureRandom());
        KeyPair uaKeys = kpg.generateKeyPair();
        byte[] uaPublicBytes = ((ECPublicKey) uaKeys.getPublic()).getQ().getEncoded(false);
        byte[] authSecret = new byte[16];
        new SecureRandom().nextBytes(authSecret);

        Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
        String json = "{\"title\":\"EB Bill Due\",\"body\":\"Pay electricity bill today\",\"route\":\"/reminders\"}";

        byte[] encrypted = cryptoService.encrypt(json, b64.encodeToString(uaPublicBytes), b64.encodeToString(authSecret));
        assertThat(encrypted.length).isGreaterThan(86 + json.length());

        String decrypted = cryptoService.decryptAsUserAgent(encrypted, uaKeys.getPrivate(), uaPublicBytes, authSecret);
        assertThat(decrypted).isEqualTo(json);

        // Tampering with ciphertext MUST fail AES-GCM auth tag check
        byte[] tampered = encrypted.clone();
        tampered[tampered.length - 1] ^= 0xFF;
        assertThatThrownBy(() -> cryptoService.decryptAsUserAgent(tampered, uaKeys.getPrivate(), uaPublicBytes, authSecret))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void blocksUnsafePushEndpointsForSsrfProtection() {
        assertThat(HttpWebPushTransportClient.isSafeEndpoint("https://fcm.googleapis.com/fcm/send/xyz")).isTrue();
        assertThat(HttpWebPushTransportClient.isSafeEndpoint("https://updates.push.services.mozilla.com/wpush/v2/abc")).isTrue();
        assertThat(HttpWebPushTransportClient.isSafeEndpoint("https://wns2-bn3p.notify.windows.com/w/?token=123")).isTrue();
        assertThat(HttpWebPushTransportClient.isSafeEndpoint("http://localhost:8089/push")).isTrue();

        assertThat(HttpWebPushTransportClient.isSafeEndpoint("http://evil.example.com/push")).isFalse();
        assertThat(HttpWebPushTransportClient.isSafeEndpoint("https://169.254.169.254/latest/meta-data/")).isFalse();
        assertThat(HttpWebPushTransportClient.isSafeEndpoint("https://10.0.0.5/internal")).isFalse();
        assertThat(HttpWebPushTransportClient.isSafeEndpoint("https://192.168.1.10/internal")).isFalse();
        assertThat(HttpWebPushTransportClient.isSafeEndpoint("ftp://fcm.googleapis.com/x")).isFalse();
    }

    @Test
    void evaluatesOvernightAndSameDayQuietHoursInUserTimezone() {
        ZoneId ist = ZoneId.of("Asia/Kolkata");
        NotificationPreference overnight = new NotificationPreference();
        overnight.setQuietHoursEnabled(true);
        overnight.setQuietHoursStart(LocalTime.of(22, 0));
        overnight.setQuietHoursEnd(LocalTime.of(7, 0));
        overnight.setTimezone("Asia/Kolkata");

        Instant at2330Ist = LocalDate.of(2026, 12, 28).atTime(23, 30).atZone(ist).toInstant();
        Instant at0630Ist = LocalDate.of(2026, 12, 28).atTime(6, 30).atZone(ist).toInstant();
        Instant at1200Ist = LocalDate.of(2026, 12, 28).atTime(12, 0).atZone(ist).toInstant();

        assertThat(WebPushNotificationChannel.isInQuietHours(overnight, at2330Ist)).isTrue();
        assertThat(WebPushNotificationChannel.isInQuietHours(overnight, at0630Ist)).isTrue();
        assertThat(WebPushNotificationChannel.isInQuietHours(overnight, at1200Ist)).isFalse();

        NotificationPreference sameDay = new NotificationPreference();
        sameDay.setQuietHoursEnabled(true);
        sameDay.setQuietHoursStart(LocalTime.of(13, 0));
        sameDay.setQuietHoursEnd(LocalTime.of(15, 0));
        sameDay.setTimezone("Asia/Kolkata");

        Instant at1400Ist = LocalDate.of(2026, 12, 28).atTime(14, 0).atZone(ist).toInstant();
        assertThat(WebPushNotificationChannel.isInQuietHours(sameDay, at1400Ist)).isTrue();
        assertThat(WebPushNotificationChannel.isInQuietHours(sameDay, at1200Ist)).isFalse();

        overnight.setQuietHoursEnabled(false);
        assertThat(WebPushNotificationChannel.isInQuietHours(overnight, at2330Ist)).isFalse();
    }
}
