package com.lifeloop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lifeloop.ai.AiProviderClient;
import com.lifeloop.ai.AiProviderClient.ProviderUnavailableException;
import com.lifeloop.ai.AssistantDtos.AssistantMessageRequest;
import com.lifeloop.ai.AssistantDtos.AssistantMessageResponse;
import com.lifeloop.ai.CompositeAssistantStrategy;
import com.lifeloop.ai.LocalRuleAssistantStrategy;
import com.lifeloop.ai.PersonalMemorySearchService;
import jakarta.servlet.http.Cookie;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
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
class AdvancedAssistantIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private LocalRuleAssistantStrategy localStrategy;

    @Autowired
    private PersonalMemorySearchService personalSearchService;

    private Cookie registerAndLogin(String prefix) throws Exception {
        String email = prefix + "+" + UUID.randomUUID().toString().substring(0, 8) + "@lifeloop.local";
        String password = "AiPhase5User#2026";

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
    void multiTurnMoneySlotFillingAndConversationalConfirmation() throws Exception {
        Cookie alice = registerAndLogin("ai5-money-alice");
        Cookie bob = registerAndLogin("ai5-money-bob");

        // Turn 1: Missing amount -> AI asks follow-up question
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "I lent Rahul money"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.module").value("MONEY"))
                .andExpect(jsonPath("$.missingSlot").value("amount"))
                .andExpect(jsonPath("$.requiresConfirmation").value(false))
                .andExpect(jsonPath("$.extractedEntities.Person").value("Rahul"));

        // Bob's message "2000 rupees" MUST NOT inherit Alice's slot-filling context!
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(bob)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "2000 rupees"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requiresConfirmation").value(false));

        // Turn 2: Alice supplies missing amount -> AI produces confirmation draft (NOT saved yet)
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "2000 rupees"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requiresConfirmation").value(true))
                .andExpect(jsonPath("$.pendingAction.actionType").value("CREATE_LENT"))
                .andExpect(jsonPath("$.pendingAction.personName").value("Rahul"))
                .andExpect(jsonPath("$.pendingAction.amount").value(2000.00));

        // Verify NOT persisted yet before confirmation
        mockMvc.perform(get("/api/money/records").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // Turn 3: Alice replies "yes" -> real backend save occurs!
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "yes"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intent").value("CONFIRMED_CREATE_LENT"))
                .andExpect(jsonPath("$.route").value("/money"));

        // Verify persisted for Alice and isolated from Bob
        mockMvc.perform(get("/api/money/records").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        mockMvc.perform(get("/api/money/records").cookie(bob))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void multiTurnEventCancelAndReminderSlotFillingAndReset() throws Exception {
        Cookie session = registerAndLogin("ai5-slots");

        // Important Day missing date -> follow-up -> provide date -> cancel saves nothing
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(session).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "My sister's birthday is coming up"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.module").value("IMPORTANT_DAYS"))
                .andExpect(jsonPath("$.missingSlot").value("date"));

        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(session).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "March 12"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requiresConfirmation").value(true))
                .andExpect(jsonPath("$.pendingAction.actionType").value("CREATE_EVENT"))
                .andExpect(jsonPath("$.pendingAction.eventCategory").value("BIRTHDAY"));

        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(session).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "cancel"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intent").value("CANCELLED"));

        mockMvc.perform(get("/api/important-days").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // Reminder missing date/time -> follow-up -> provide "tomorrow at 8:30 AM"
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(session).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "Remind me to call Mom"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.module").value("REMINDERS"))
                .andExpect(jsonPath("$.missingSlot").value("date_time"));

        MvcResult remDraft = mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(session).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "tomorrow at 8:30 AM"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requiresConfirmation").value(true))
                .andExpect(jsonPath("$.pendingAction.actionType").value("CREATE_REMINDER"))
                .andExpect(jsonPath("$.pendingAction.reminderDueTime").value("08:30:00"))
                .andReturn();
        JsonNode remPending = objectMapper.readTree(remDraft.getResponse().getContentAsString()).path("pendingAction");
        assertThat(remPending.path("title").asText()).containsIgnoringCase("Call Mom");

        // Reset endpoint clears pending state cleanly
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reset").value(true));

        // Saying "yes" after reset MUST NOT execute anything
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(session).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "yes"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intent").value("GENERAL"));

        mockMvc.perform(get("/api/reminders").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void enforcesSensitiveDocumentAndVaultGuardsAndDailyBriefingAndStatus() throws Exception {
        Cookie session = registerAndLogin("ai5-sec");

        // Status endpoint honestly reports no paid API required
        mockMvc.perform(get("/api/assistant/status").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requiresPaidApi").value(false))
                .andExpect(jsonPath("$.multiTurnEnabled").value(true));

        // Sensitive document content guard
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(session).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "Read out my Aadhaar number"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sensitive").value(true))
                .andExpect(jsonPath("$.module").value("DOCUMENTS"))
                .andExpect(jsonPath("$.intent").value("DOCUMENT_PRIVATE_GUARD"));

        // Daily briefing returns real live zero counts (no invented records)
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(session).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "Give me my daily briefing"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intent").value("DAILY_BRIEFING"))
                .andExpect(jsonPath("$.extractedEntities.Overdue").value("0"))
                .andExpect(jsonPath("$.extractedEntities['Due Today']").value("0"));
    }

    @Test
    void degradesGracefullyWhenExternalAiProviderIsUnavailableOrRateLimited() throws Exception {
        Cookie session = registerAndLogin("ai5-fallback");
        MvcResult meRes = mockMvc.perform(get("/api/auth/me").cookie(session))
                .andExpect(status().isOk())
                .andReturn();
        long realUserId = objectMapper.readTree(meRes.getResponse().getContentAsString()).path("user").path("id").asLong();

        AiProviderClient rateLimitedProvider = Mockito.mock(AiProviderClient.class);
        Mockito.when(rateLimitedProvider.isEnabled()).thenReturn(true);
        Mockito.when(rateLimitedProvider.providerName()).thenReturn("ollama");
        Mockito.when(rateLimitedProvider.generateReply(Mockito.anyString(), Mockito.anyString()))
                .thenThrow(new ProviderUnavailableException("HTTP 429", true));

        CompositeAssistantStrategy composite = new CompositeAssistantStrategy(localStrategy, rateLimitedProvider, personalSearchService);
        AssistantMessageResponse response = composite.processMessage(
                realUserId,
                new AssistantMessageRequest("Tell me something interesting about time management", "en-IN", "text"),
                "127.0.0.1"
        );

        assertThat(response.degradedMode()).isTrue();
        assertThat(response.providerUsed()).isEqualTo("local-fallback");
        assertThat(response.providerNotice()).containsIgnoringCase("rate limit");
        assertThat(response.reply()).isNotBlank();
    }
}
