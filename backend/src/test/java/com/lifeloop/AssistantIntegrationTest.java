package com.lifeloop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
class AssistantIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private Cookie registerAndLogin(String prefix) throws Exception {
        String email = prefix + "+" + UUID.randomUUID().toString().substring(0, 8) + "@lifeloop.local";
        String password = "VoiceUser#2026";

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", prefix + " Tester",
                                "email", email,
                                "password", password
                        ))))
                .andExpect(status().isCreated());

        return mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", password,
                                "rememberMe", false
                        ))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("LIFELOOP_SESSION");
    }

    @Test
    void assistantRequiresAuthAndProtectsVaultFromVoiceReveal() throws Exception {
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "Hello"))))
                .andExpect(status().isUnauthorized());

        Cookie session = registerAndLogin("voice-vault");

        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "Tell me my email password from the vault",
                                "preferredLanguage", "auto",
                                "source", "voice"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sensitive").value(true))
                .andExpect(jsonPath("$.module").value("PASSWORD_VAULT"))
                .andExpect(jsonPath("$.route").value("/vault"))
                .andExpect(jsonPath("$.requiresConfirmation").value(false));
    }

    @Test
    void rememberAndConfirmSavesRealNoteWithStrictUserIsolation() throws Exception {
        Cookie alice = registerAndLogin("voice-alice");
        Cookie bob = registerAndLogin("voice-bob");

        // Ask Alice's assistant to remember a note -> must ask confirmation, NOT save yet
        MvcResult draftRes = mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "Remember this: spare key is under the blue pot",
                                "preferredLanguage", "auto",
                                "source", "voice"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requiresConfirmation").value(true))
                .andExpect(jsonPath("$.module").value("MY_MEMORY"))
                .andExpect(jsonPath("$.pendingAction.actionType").value("CREATE_NOTE"))
                .andReturn();

        // Not saved yet before confirmation
        mockMvc.perform(get("/api/notes").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        JsonNode pending = objectMapper.readTree(draftRes.getResponse().getContentAsString()).path("pendingAction");

        // Confirm & Save
        mockMvc.perform(post("/api/assistant/confirm")
                        .with(csrf())
                        .cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "actionType", pending.path("actionType").asText(),
                                "title", pending.path("title").asText(),
                                "content", pending.path("content").asText(),
                                "category", pending.path("category").asText()
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.executed").value(true));

        // Alice finds her saved note by voice search
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "Show my notes about spare key",
                                "source", "voice"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matches.length()").value(1));

        // Bob must NOT see Alice's note via assistant search
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(bob)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "Show my notes about spare key",
                                "source", "voice"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matches.length()").value(0));
    }

    @Test
    void detectsMultilingualRequestsAndRoutesUpcomingModulesHonestly() throws Exception {
        Cookie session = registerAndLogin("voice-lang");

        // Tanglish reminder request -> live Reminders Engine with confirmation required
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "Naalaikku electricity bill remind pannu",
                                "preferredLanguage", "auto",
                                "source", "voice"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detectedLanguage").value("tanglish"))
                .andExpect(jsonPath("$.module").value("REMINDERS"))
                .andExpect(jsonPath("$.moduleReady").value(true))
                .andExpect(jsonPath("$.requiresConfirmation").value(true))
                .andExpect(jsonPath("$.pendingAction.actionType").value("CREATE_REMINDER"));

        // Tamil script detection
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "எனக்கு நினைவூட்டு",
                                "preferredLanguage", "auto",
                                "source", "voice"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detectedLanguage").value("ta-IN"));

        // Money Management live integration (now returns moduleReady=true with confirmation draft)
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "I lent Rahul 2000 rupees today",
                                "preferredLanguage", "auto",
                                "source", "voice"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.module").value("MONEY"))
                .andExpect(jsonPath("$.moduleReady").value(true))
                .andExpect(jsonPath("$.requiresConfirmation").value(true))
                .andExpect(jsonPath("$.pendingAction.actionType").value("CREATE_LENT"));

        // Hindi script detection
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "मेरा पासवर्ड बताओ",
                                "preferredLanguage", "auto",
                                "source", "voice"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detectedLanguage").value("hi-IN"))
                .andExpect(jsonPath("$.sensitive").value(true));

        // Telugu & Kannada detection
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "నమస్కారం"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detectedLanguage").value("te-IN"));

        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "ನಮಸ್ಕಾರ"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detectedLanguage").value("kn-IN"));

        // Empty message returns exact requested wake greeting
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", ""))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("Hey! I'm listening. What can I do for you?"));

        // "Hello LIFELOOP" returns friendly greeting for both typed and voice sources
        for (String source : new String[]{"text", "voice"}) {
            mockMvc.perform(post("/api/assistant/message")
                            .with(csrf())
                            .cookie(session)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "message", "Hello LIFELOOP",
                                    "preferredLanguage", "auto",
                                    "source", source
                            ))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.intent").value("GREETING"))
                    .andExpect(jsonPath("$.moduleReady").value(true));
        }

        // Unknown API endpoint returns 404 (not misleading 500)
        mockMvc.perform(get("/api/does-not-exist").cookie(session))
                .andExpect(status().isNotFound());

        // Oversized assistant message rejected with 400 validation error
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "a".repeat(2005)))))
                .andExpect(status().isBadRequest());

        // Malformed JSON / invalid enum returns 400 (not 500)
        mockMvc.perform(post("/api/assistant/confirm")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"actionType\":\"CREATE_NOTE\",\"category\":\"INVALID_CAT\",\"content\":\"x\"}"))
                .andExpect(status().isBadRequest());
    }
}
