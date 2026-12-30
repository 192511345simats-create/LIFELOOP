package com.lifeloop.notification;

import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Production HTTP/2 Web Push sender using Java 21 HttpClient.
 * Compatible with Chrome (FCM), Edge (WNS), Firefox (Autopush), and Safari Web Push endpoints.
 */
@Component
public class HttpWebPushTransportClient implements WebPushTransportClient {

    private static final Logger log = LoggerFactory.getLogger(HttpWebPushTransportClient.class);

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    @Override
    public PushSendResult send(String endpointUrl, byte[] encryptedBody, String authorizationHeader, int ttlSeconds) {
        if (!isSafeEndpoint(endpointUrl)) {
            return new PushSendResult(400, false, true, "Blocked unsafe push endpoint URL.");
        }
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpointUrl))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/octet-stream")
                    .header("Content-Encoding", "aes128gcm")
                    .header("TTL", String.valueOf(Math.max(60, Math.min(2_419_200, ttlSeconds))))
                    .header("Urgency", "normal")
                    .header("Authorization", authorizationHeader)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(encryptedBody))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            int code = response.statusCode();

            if (code >= 200 && code < 300) {
                return new PushSendResult(code, true, false, null);
            }
            if (code == 404 || code == 410) {
                return new PushSendResult(code, false, true, "Subscription expired or unsubscribed (HTTP " + code + ")");
            }
            if (code == 401 || code == 403) {
                return new PushSendResult(code, false, false, "Push service rejected VAPID authorization (HTTP " + code + ")");
            }
            if (code == 429) {
                return new PushSendResult(code, false, false, "Push service rate limit reached (HTTP 429)");
            }
            return new PushSendResult(code, false, false, "Push service returned HTTP " + code);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new PushSendResult(0, false, false, "Push delivery interrupted");
        } catch (Exception ex) {
            log.debug("Web Push transport failed: {}", ex.getClass().getSimpleName());
            return new PushSendResult(0, false, false, "Push network error: " + ex.getClass().getSimpleName());
        }
    }

    /**
     * Prevents SSRF by requiring HTTPS for external push services and blocking
     * private/link-local/metadata IP ranges (allowing localhost only for local dev testing).
     */
    static boolean isSafeEndpoint(String url) {
        if (url == null || url.isBlank()) return false;
        try {
            URI uri = URI.create(url.trim());
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null) return false;

            boolean isLocalhost = "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host);
            if ("http".equalsIgnoreCase(scheme)) {
                return isLocalhost;
            }
            if (!"https".equalsIgnoreCase(scheme)) {
                return false;
            }
            if (isLocalhost) return true;

            // Block raw private/link-local/loopback IP literals targeting internal infrastructure
            if (host.matches("\\d+\\.\\d+\\.\\d+\\.\\d+") || host.contains(":")) {
                InetAddress addr = InetAddress.getByName(host);
                return !(addr.isAnyLocalAddress()
                        || addr.isLoopbackAddress()
                        || addr.isLinkLocalAddress()
                        || addr.isSiteLocalAddress());
            }
            return true;
        } catch (Exception ex) {
            return false;
        }
    }
}
