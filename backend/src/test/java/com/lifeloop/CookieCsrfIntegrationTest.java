package com.lifeloop;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

/**
 * Verifies real CookieCsrfTokenRepository + stateless session behavior over HTTP
 * (without MockMvc's TestCsrfTokenRepository overriding the filter chain).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class CookieCsrfIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper objectMapper;

    private String baseUrl() {
        return "http://localhost:" + port;
    }

    private String findCookie(CookieManager cookies, String name) {
        return cookies.getCookieStore().getCookies().stream()
                .filter(c -> name.equals(c.getName()))
                .map(HttpCookie::getValue)
                .findFirst()
                .orElse(null);
    }

    @Test
    void cookieCsrfTokenRemainsStableAcrossSequentialMutations() throws Exception {
        CookieManager cookieManager = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        HttpClient client = HttpClient.newBuilder().cookieHandler(cookieManager).build();
        String email = "csrf-live+" + UUID.randomUUID().toString().substring(0, 8) + "@lifeloop.local";

        // 1. Fetch CSRF cookie
        HttpResponse<String> csrfRes = client.send(
                HttpRequest.newBuilder(URI.create(baseUrl() + "/api/auth/csrf")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(csrfRes.statusCode()).isEqualTo(200);
        String xsrfToken = findCookie(cookieManager, "XSRF-TOKEN");
        assertThat(xsrfToken).isNotBlank();

        // 2. Register & login
        HttpResponse<String> regRes = client.send(
                HttpRequest.newBuilder(URI.create(baseUrl() + "/api/auth/register"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(Map.of(
                                "fullName", "Live CSRF User",
                                "email", email,
                                "password", "CsrfStable#2026"
                        ))))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(regRes.statusCode()).isEqualTo(201);

        HttpResponse<String> loginRes = client.send(
                HttpRequest.newBuilder(URI.create(baseUrl() + "/api/auth/login"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", "CsrfStable#2026",
                                "rememberMe", false
                        ))))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(loginRes.statusCode()).isEqualTo(200);
        assertThat(findCookie(cookieManager, "LIFELOOP_SESSION")).isNotBlank();

        // Re-read token after login (in case login didn't touch it, it should match)
        String tokenAfterLogin = findCookie(cookieManager, "XSRF-TOKEN");
        assertThat(tokenAfterLogin).isEqualTo(xsrfToken);

        // 3. First mutating request: POST /api/notes
        HttpResponse<String> noteRes = client.send(
                HttpRequest.newBuilder(URI.create(baseUrl() + "/api/notes"))
                        .header("Content-Type", "application/json")
                        .header("X-XSRF-TOKEN", tokenAfterLogin)
                        .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(Map.of(
                                "title", "First Note",
                                "content", "Testing CSRF stability"
                        ))))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(noteRes.statusCode()).isEqualTo(201);
        assertThat(findCookie(cookieManager, "XSRF-TOKEN")).isEqualTo(tokenAfterLogin);

        // 4. Second mutating request: POST /api/auth/logout with the SAME token
        HttpResponse<String> logoutRes = client.send(
                HttpRequest.newBuilder(URI.create(baseUrl() + "/api/auth/logout"))
                        .header("X-XSRF-TOKEN", tokenAfterLogin)
                        .POST(HttpRequest.BodyPublishers.noBody())
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(logoutRes.statusCode()).isEqualTo(200);

        // 5. Verify session is revoked
        HttpResponse<String> meRes = client.send(
                HttpRequest.newBuilder(URI.create(baseUrl() + "/api/auth/me")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(meRes.statusCode()).isEqualTo(401);
    }
}
