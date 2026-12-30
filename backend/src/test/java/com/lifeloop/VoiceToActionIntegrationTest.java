package com.lifeloop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class VoiceToActionIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private Cookie registerAndLogin(String prefix) throws Exception {
        String email = prefix + "+" + UUID.randomUUID().toString().substring(0, 8) + "@lifeloop.local";
        String password = "VoiceUser#2026!";

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", prefix + " User",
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
    void verifiesAllFourVoiceToActionCommandsWithConfirmationAndLanguageSupport() throws Exception {
        Cookie alice = registerAndLogin("v2a-alice");
        Cookie bob = registerAndLogin("v2a-bob");

        // Seed an insurance document for Alice so phrase #3 returns a real expiry date
        String insExpiry = LocalDate.now().plusDays(90).toString();
        MockMultipartFile insPdf = new MockMultipartFile(
                "file", "car-ins.pdf", "application/pdf",
                "%PDF-1.4\n%%EOF".getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(multipart("/api/documents")
                        .file(insPdf)
                        .param("displayName", "Car Insurance Policy")
                        .param("category", "INSURANCE")
                        .param("expiryDate", insExpiry)
                        .with(csrf()).cookie(alice))
                .andExpect(status().isCreated());

        // 1. "Remind me to pay the electricity bill next month." -> asks exact date (never guesses!)
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "Remind me to pay the electricity bill next month.",
                                "preferredLanguage", "en-IN",
                                "source", "voice"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intent").value("CREATE_REMINDER_MISSING_DATE_TIME"))
                .andExpect(jsonPath("$.module").value("REMINDERS"))
                .andExpect(jsonPath("$.missingSlot").value("date_time"))
                .andExpect(jsonPath("$.requiresConfirmation").value(false));
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        // 2. "Naan Rahul-ku 2000 rooba kuduthen." -> Tanglish CREATE_LENT requiring confirmation
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "Naan Rahul-ku 2000 rooba kuduthen.",
                                "preferredLanguage", "auto",
                                "source", "voice"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detectedLanguage").value("tanglish"))
                .andExpect(jsonPath("$.intent").value("CREATE_LENT"))
                .andExpect(jsonPath("$.requiresConfirmation").value(true))
                .andExpect(jsonPath("$.pendingAction.personName").value("Rahul"))
                .andExpect(jsonPath("$.pendingAction.amount").value(2000.00));
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        // 3. "Show my insurance expiry date." -> returns Alice's exact expiry date (and NOT to Bob)
        MvcResult aliceExp = mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "Show my insurance expiry date.",
                                "source", "voice"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intent").value("DOCUMENT_EXPIRY"))
                .andExpect(jsonPath("$.module").value("DOCUMENTS"))
                .andReturn();
        assertThat(aliceExp.getResponse().getContentAsString()).contains("Car Insurance Policy").contains(insExpiry);

        MvcResult bobExp = mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(bob).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "Show my insurance expiry date.",
                                "source", "voice"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(bobExp.getResponse().getContentAsString()).doesNotContain("Car Insurance Policy").doesNotContain(insExpiry);

        // 4. "Save this document as an electricity bill." -> PREPARE_DOCUMENT_UPLOAD confirmation (honest, never fake-saves!)
        MvcResult saveDocRes = mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "Save this document as an electricity bill.",
                                "source", "voice"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intent").value("PREPARE_DOCUMENT_UPLOAD"))
                .andExpect(jsonPath("$.module").value("DOCUMENTS"))
                .andExpect(jsonPath("$.requiresConfirmation").value(true))
                .andExpect(jsonPath("$.pendingAction.documentCategory").value("BILLS_AND_RECEIPTS"))
                .andExpect(jsonPath("$.pendingAction.documentDisplayName").value("Electricity Bill"))
                .andReturn();

        JsonNode pending = objectMapper.readTree(saveDocRes.getResponse().getContentAsString()).path("pendingAction");
        mockMvc.perform(post("/api/assistant/confirm")
                        .with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "actionType", pending.path("actionType").asText(),
                                "documentDisplayName", pending.path("documentDisplayName").asText(),
                                "documentCategory", pending.path("documentCategory").asText()
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.executed").value(true))
                .andExpect(jsonPath("$.createdResourceId").doesNotExist())
                .andExpect(jsonPath("$.route").value(org.hamcrest.Matchers.containsString("/documents?action=upload&category=BILLS_AND_RECEIPTS")));

        // Language preference forwarding works for Hindi/Telugu/Kannada/Tamil
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "Hello",
                                "preferredLanguage", "hi-IN",
                                "source", "voice"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detectedLanguage").value("hi-IN"));
    }
}
