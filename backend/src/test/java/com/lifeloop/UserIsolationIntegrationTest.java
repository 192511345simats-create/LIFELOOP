package com.lifeloop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lifeloop.enums.AuditAction;
import com.lifeloop.repository.AuditLogRepository;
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
class UserIsolationIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AuditLogRepository auditLogRepository;

    private record SignedInUser(Long id, Cookie cookie) {}

    private SignedInUser registerAndLogin(String prefix) throws Exception {
        String email = prefix + "+" + UUID.randomUUID().toString().substring(0, 8) + "@lifeloop.local";
        String password = "UserIsoPass#2026";

        MvcResult reg = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", prefix + " User",
                                "email", email,
                                "password", password
                        ))))
                .andExpect(status().isCreated())
                .andReturn();

        Long userId = objectMapper.readTree(reg.getResponse().getContentAsString()).path("user").path("id").asLong();

        Cookie cookie = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", password,
                                "rememberMe", false
                        ))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("LIFELOOP_SESSION");

        return new SignedInUser(userId, cookie);
    }

    @Test
    void usersCannotAccessModifyDeleteOrListEachOthersPrivateRecords() throws Exception {
        SignedInUser alice = registerAndLogin("alice");
        SignedInUser bob = registerAndLogin("bob");

        // Unauthenticated blocked
        mockMvc.perform(get("/api/notes"))
                .andExpect(status().isUnauthorized());

        // Alice creates a private note
        MvcResult createRes = mockMvc.perform(post("/api/notes")
                        .with(csrf())
                        .cookie(alice.cookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Alice Private Address",
                                "content", "12 Private Lane",
                                "category", "ADDRESS",
                                "pinned", true
                        ))))
                .andExpect(status().isCreated())
                .andReturn();

        long aliceNoteId = objectMapper.readTree(createRes.getResponse().getContentAsString()).path("id").asLong();

        // Bob's list must be empty
        mockMvc.perform(get("/api/notes").cookie(bob.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // Bob cannot read Alice's note by ID
        mockMvc.perform(get("/api/notes/" + aliceNoteId).cookie(bob.cookie()))
                .andExpect(status().isNotFound());

        // Bob cannot update Alice's note by ID
        mockMvc.perform(put("/api/notes/" + aliceNoteId)
                        .with(csrf())
                        .cookie(bob.cookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Hacked",
                                "content", "Tampered"
                        ))))
                .andExpect(status().isNotFound());

        // Bob cannot delete Alice's note by ID
        mockMvc.perform(delete("/api/notes/" + aliceNoteId)
                        .with(csrf())
                        .cookie(bob.cookie()))
                .andExpect(status().isNotFound());

        // Alice's note is completely untouched
        mockMvc.perform(get("/api/notes/" + aliceNoteId).cookie(alice.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Alice Private Address"))
                .andExpect(jsonPath("$.content").value("12 Private Lane"));

        // Bob cannot revoke Alice's active session
        MvcResult aliceSessionsRes = mockMvc.perform(get("/api/auth/sessions").cookie(alice.cookie()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode aliceSessions = objectMapper.readTree(aliceSessionsRes.getResponse().getContentAsString());
        long aliceSessionId = aliceSessions.get(0).path("id").asLong();

        mockMvc.perform(delete("/api/auth/sessions/" + aliceSessionId)
                        .with(csrf())
                        .cookie(bob.cookie()))
                .andExpect(status().isNotFound());

        // Audit logs recorded Bob's unauthorized access attempts
        boolean auditRecorded = auditLogRepository.findTop50ByUserIdOrderByCreatedAtDesc(bob.id()).stream()
                .anyMatch(entry -> entry.getAction() == AuditAction.UNAUTHORIZED_ACCESS_ATTEMPT);
        assertThat(auditRecorded).isTrue();
    }
}
