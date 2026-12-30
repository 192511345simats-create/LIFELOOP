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
import com.lifeloop.ai.AssistantDtos.AssistantMessageRequest;
import com.lifeloop.ai.AssistantDtos.AssistantMessageResponse;
import com.lifeloop.ai.CompositeAssistantStrategy;
import com.lifeloop.ai.LocalRuleAssistantStrategy;
import com.lifeloop.ai.PersonalMemorySearchService;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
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
class HybridAssistantIntegrationTest {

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
        String password = "HybridUser#2026";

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
    void verifiesAllFiveHybridMessagesWithConfirmationAndUserIsolation() throws Exception {
        Cookie alice = registerAndLogin("hyb-alice");
        Cookie bob = registerAndLogin("hyb-bob");

        // 1. "Remind me to pay EB bill every month."
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "Remind me to pay EB bill every month."))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intent").value("CREATE_REMINDER"))
                .andExpect(jsonPath("$.module").value("REMINDERS"))
                .andExpect(jsonPath("$.route").value("/reminders"))
                .andExpect(jsonPath("$.requiresConfirmation").value(true))
                .andExpect(jsonPath("$.pendingAction.reminderRecurrence").value("MONTHLY"))
                .andExpect(jsonPath("$.pendingAction.reminderCategory").value("BILL"))
                .andExpect(jsonPath("$.pendingAction.title").value("Pay EB bill"));
        // Reset before next independent phrase test
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        // 2. "Naan Rahul-ku 2000 rooba kuduthen." (Tanglish money lent)
        MvcResult lentRes = mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "Naan Rahul-ku 2000 rooba kuduthen."))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detectedLanguage").value("tanglish"))
                .andExpect(jsonPath("$.intent").value("CREATE_LENT"))
                .andExpect(jsonPath("$.module").value("MONEY"))
                .andExpect(jsonPath("$.route").value("/money"))
                .andExpect(jsonPath("$.requiresConfirmation").value(true))
                .andExpect(jsonPath("$.pendingAction.personName").value("Rahul"))
                .andExpect(jsonPath("$.pendingAction.amount").value(2000.00))
                .andReturn();

        // Confirm it so Test #5 sees a REAL persisted pending payment for Alice (and NOT Bob!)
        JsonNode lentPending = objectMapper.readTree(lentRes.getResponse().getContentAsString()).path("pendingAction");
        mockMvc.perform(post("/api/assistant/confirm")
                        .with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "actionType", lentPending.path("actionType").asText(),
                                "personName", lentPending.path("personName").asText(),
                                "amount", lentPending.path("amount").decimalValue(),
                                "transactionDate", lentPending.path("transactionDate").asText()
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.executed").value(true));

        // 3. "Enakku naalaiku meeting irukku." (Tanglish meeting event)
        mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "Enakku naalaiku meeting irukku."))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detectedLanguage").value("tanglish"))
                .andExpect(jsonPath("$.intent").value("CREATE_EVENT"))
                .andExpect(jsonPath("$.module").value("IMPORTANT_DAYS"))
                .andExpect(jsonPath("$.route").value("/important-days"))
                .andExpect(jsonPath("$.requiresConfirmation").value(true))
                .andExpect(jsonPath("$.pendingAction.eventCategory").value("MEETING"))
                .andExpect(jsonPath("$.pendingAction.title").value("Meeting"))
                .andExpect(jsonPath("$.pendingAction.eventDate").value(LocalDate.now().plusDays(1).toString()));
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        // 4. "Explain what LIFELOOP does." -> GENERAL intent, routed to LLM provider when enabled
        MvcResult meRes = mockMvc.perform(get("/api/auth/me").cookie(alice)).andExpect(status().isOk()).andReturn();
        long aliceId = objectMapper.readTree(meRes.getResponse().getContentAsString()).path("user").path("id").asLong();

        AiProviderClient mockOllama = Mockito.mock(AiProviderClient.class);
        Mockito.when(mockOllama.isEnabled()).thenReturn(true);
        Mockito.when(mockOllama.providerName()).thenReturn("ollama");
        Mockito.when(mockOllama.generateReply(Mockito.anyString(), Mockito.eq("Explain what LIFELOOP does.")))
                .thenReturn("LIFELOOP is your personal and household life-management assistant.");

        CompositeAssistantStrategy hybrid = new CompositeAssistantStrategy(localStrategy, mockOllama, personalSearchService);
        AssistantMessageResponse explainRes = hybrid.processMessage(
                aliceId, new AssistantMessageRequest("Explain what LIFELOOP does.", "auto", "text"), "127.0.0.1"
        );
        assertThat(explainRes.intent()).isEqualTo("GENERAL");
        assertThat(explainRes.providerUsed()).isEqualTo("ollama");
        assertThat(explainRes.degradedMode()).isFalse();
        assertThat(explainRes.requiresConfirmation()).isFalse();
        Mockito.verify(mockOllama, Mockito.times(1)).generateReply(Mockito.anyString(), Mockito.eq("Explain what LIFELOOP does."));

        // Structured intent MUST NEVER invoke the LLM provider
        hybrid.processMessage(aliceId, new AssistantMessageRequest("Remind me to pay EB bill every month.", "auto", "text"), "127.0.0.1");
        Mockito.verify(mockOllama, Mockito.times(1)).generateReply(Mockito.anyString(), Mockito.anyString());

        // 5. "What payments are still pending?" -> live DB MONEY_PENDING (Alice sees Rahul ₹2000; Bob sees none!)
        MvcResult alicePending = mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "What payments are still pending?"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intent").value("MONEY_PENDING"))
                .andExpect(jsonPath("$.module").value("MONEY"))
                .andExpect(jsonPath("$.route").value("/money"))
                .andExpect(jsonPath("$.requiresConfirmation").value(false))
                .andReturn();
        String aliceReply = objectMapper.readTree(alicePending.getResponse().getContentAsString()).path("reply").asText();
        assertThat(aliceReply).contains("Rahul").contains("2000");

        MvcResult bobPending = mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(bob).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "What payments are still pending?"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intent").value("MONEY_PENDING"))
                .andReturn();
        String bobReply = objectMapper.readTree(bobPending.getResponse().getContentAsString()).path("reply").asText();
        assertThat(bobReply).doesNotContain("Rahul").containsIgnoringCase("no pending repayments");
    }
}
