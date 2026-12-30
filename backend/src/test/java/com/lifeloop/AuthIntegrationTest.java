package com.lifeloop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lifeloop.entity.User;
import com.lifeloop.entity.UserSession;
import com.lifeloop.repository.UserRepository;
import com.lifeloop.repository.UserSessionRepository;
import com.lifeloop.security.TokenUtils;
import jakarta.servlet.http.Cookie;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserSessionRepository sessionRepository;

    private String uniqueEmail(String prefix) {
        return prefix + "+" + UUID.randomUUID().toString().substring(0, 8) + "@lifeloop.local";
    }

    @Test
    void registerHashesPasswordWithArgon2idAndRejectsDuplicatesAndWeakPasswords() throws Exception {
        String email = uniqueEmail("argon");

        // Weak password rejected
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "Test User",
                                "email", email,
                                "password", "short"
                        ))))
                .andExpect(status().isBadRequest());

        // Valid registration
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "Ananya Rao",
                                "email", email,
                                "mobileNumber", "9876543210",
                                "password", "StrongPass#2026"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.email").value(email))
                .andExpect(jsonPath("$.user.emailVerified").value(false))
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist())
                .andReturn();

        User saved = userRepository.findByEmailIgnoreCase(email).orElseThrow();
        assertThat(saved.getPasswordHash()).startsWith("$argon2id$");
        assertThat(saved.getPasswordHash()).doesNotContain("StrongPass#2026");

        // Duplicate email rejected
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "Duplicate User",
                                "email", email.toUpperCase(),
                                "password", "AnotherStrong#1"
                        ))))
                .andExpect(status().isConflict());

        // Email verification token works once and fails reuse
        String devToken = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("devVerificationToken").asText();
        assertThat(devToken).isNotBlank();

        mockMvc.perform(post("/api/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", devToken))))
                .andExpect(status().isOk());

        assertThat(userRepository.findByEmailIgnoreCase(email).orElseThrow().isEmailVerified()).isTrue();

        mockMvc.perform(post("/api/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", devToken))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void loginCreatesHashedHttpOnlySessionMeAndLogoutRevokesSession() throws Exception {
        String email = uniqueEmail("session");

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "Karthik S",
                                "email", email,
                                "password", "SecureLoop!2026"
                        ))))
                .andExpect(status().isCreated());

        // Unauthenticated /me fails
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized());

        // Login returns HTTP-only session cookie
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", "SecureLoop!2026",
                                "rememberMe", true
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value(email))
                .andReturn();

        Cookie sessionCookie = loginResult.getResponse().getCookie("LIFELOOP_SESSION");
        assertThat(sessionCookie).isNotNull();
        assertThat(sessionCookie.isHttpOnly()).isTrue();

        // DB stores SHA-256 hash, never the raw token
        String rawToken = sessionCookie.getValue();
        UserSession storedSession = sessionRepository.findByTokenHash(TokenUtils.sha256Hex(rawToken)).orElseThrow();
        assertThat(storedSession.getTokenHash()).isNotEqualTo(rawToken);
        assertThat(storedSession.isRememberMe()).isTrue();

        // Authenticated /me succeeds
        mockMvc.perform(get("/api/auth/me").cookie(sessionCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.fullName").value("Karthik S"));

        // Logout revokes session
        mockMvc.perform(post("/api/auth/logout").with(csrf()).cookie(sessionCookie))
                .andExpect(status().isOk());

        // Reusing revoked cookie fails
        mockMvc.perform(get("/api/auth/me").cookie(sessionCookie))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void accountLocksAfterFiveConsecutiveFailedLogins() throws Exception {
        String email = uniqueEmail("lockout");

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "Lock Test",
                                "email", email,
                                "password", "CorrectPass#99"
                        ))))
                .andExpect(status().isCreated());

        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "email", email,
                                    "password", "WrongPass#00",
                                    "rememberMe", false
                            ))))
                    .andExpect(status().isUnauthorized());
        }

        // Even correct password is blocked while locked
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", "CorrectPass#99",
                                "rememberMe", false
                        ))))
                .andExpect(status().isLocked());
    }

    @Test
    void passwordResetRevokesExistingSessionsAndWorksOnce() throws Exception {
        String email = uniqueEmail("reset");

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "Reset User",
                                "email", email,
                                "password", "OldPassword#1"
                        ))))
                .andExpect(status().isCreated());

        Cookie oldSession = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", "OldPassword#1",
                                "rememberMe", false
                        ))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("LIFELOOP_SESSION");

        MvcResult forgotRes = mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email))))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode forgotJson = objectMapper.readTree(forgotRes.getResponse().getContentAsString());
        String resetToken = forgotJson.path("devToken").asText();
        assertThat(resetToken).isNotBlank();

        // Reset password
        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", resetToken,
                                "newPassword", "NewPassword#2"
                        ))))
                .andExpect(status().isOk());

        // Old session revoked
        mockMvc.perform(get("/api/auth/me").cookie(oldSession))
                .andExpect(status().isUnauthorized());

        // Token cannot be reused
        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", resetToken,
                                "newPassword", "AnotherPassword#3"
                        ))))
                .andExpect(status().isBadRequest());

        // New password works, old fails
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", "OldPassword#1",
                                "rememberMe", false
                        ))))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", "NewPassword#2",
                                "rememberMe", false
                        ))))
                .andExpect(status().isOk());
    }

    @Test
    void csrfProtectionBlocksAuthenticatedMutationWithoutToken() throws Exception {
        String email = uniqueEmail("csrf");

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "CSRF Test",
                                "email", email,
                                "password", "CsrfPass#2026"
                        ))))
                .andExpect(status().isCreated());

        Cookie session = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", "CsrfPass#2026",
                                "rememberMe", false
                        ))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("LIFELOOP_SESSION");

        // Missing CSRF token -> 403
        mockMvc.perform(post("/api/notes")
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Blocked",
                                "content", "Should fail without CSRF"
                        ))))
                .andExpect(status().isForbidden());

        // With CSRF token -> 201
        mockMvc.perform(post("/api/notes")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Allowed",
                                "content", "Works with CSRF"
                        ))))
                .andExpect(status().isCreated());
    }
}
