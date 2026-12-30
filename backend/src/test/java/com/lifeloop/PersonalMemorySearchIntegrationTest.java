package com.lifeloop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lifeloop.ai.AiProviderClient;
import com.lifeloop.ai.AiProviderClient.ProviderUnavailableException;
import com.lifeloop.ai.AssistantDtos.AssistantMessageRequest;
import com.lifeloop.ai.AssistantDtos.AssistantMessageResponse;
import com.lifeloop.ai.CompositeAssistantStrategy;
import com.lifeloop.ai.ConversationContextStore;
import com.lifeloop.ai.ConversationContextStore.ClarificationOption;
import com.lifeloop.ai.LocalRuleAssistantStrategy;
import com.lifeloop.ai.PersonalMemorySearchService;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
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
class PersonalMemorySearchIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private LocalRuleAssistantStrategy localStrategy;

    @Autowired
    private PersonalMemorySearchService personalSearchService;

    @Autowired
    private ConversationContextStore contextStore;

    private Cookie registerAndLogin(String prefix) throws Exception {
        String email = prefix + "+" + UUID.randomUUID().toString().substring(0, 8) + "@lifeloop.local";
        String password = "SearchUser#2026";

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

    private JsonNode ask(Cookie session, String message) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", message, "preferredLanguage", "auto"))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    @Test
    void retrievesAcrossAllFiveModulesWithFiltersClarificationAndStrictIsolation() throws Exception {
        Cookie alice = registerAndLogin("ps-alice");
        Cookie bob = registerAndLogin("ps-bob");

        LocalDate docExpiry = LocalDate.now().plusDays(45);
        LocalDate remDate = LocalDate.now().plusDays(5);
        LocalDate eventDate = LocalDate.now().plusDays(10);

        // Seed My Memory (1 general + 1 PRIVATE note)
        mockMvc.perform(post("/api/notes").with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Rahul Contact",
                                "content", "Rahul shifted to Velachery apartment",
                                "category", "PERSONAL"
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/notes").with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Private Locker Hint",
                                "content", "SUPER-SECRET-LOCKER-CODE-9876",
                                "category", "PRIVATE"
                        ))))
                .andExpect(status().isCreated());

        // Seed Secure Document (metadata only — PDF magic bytes)
        byte[] pdfBytes = "%PDF-1.4\n%Bike insurance test file\n%%EOF\n".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile file = new MockMultipartFile("file", "bike-insurance.pdf", "application/pdf", pdfBytes);
        mockMvc.perform(multipart("/api/documents")
                        .file(file)
                        .param("displayName", "Bike Insurance Policy")
                        .param("category", "INSURANCE")
                        .param("expiryDate", docExpiry.toString())
                        .with(csrf())
                        .cookie(alice))
                .andExpect(status().isCreated());

        // Seed Money Management (2 records: one > 1500, one < 1500)
        mockMvc.perform(post("/api/money/records").with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "recordType", "LENT",
                                "personName", "Rahul",
                                "amount", 2000.00,
                                "transactionDate", LocalDate.now().toString(),
                                "description", "Bike repair help"
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/money/records").with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "recordType", "EXPENSE",
                                "amount", 450.00,
                                "transactionDate", LocalDate.now().toString(),
                                "description", "Coffee and snacks"
                        ))))
                .andExpect(status().isCreated());

        // Seed Important Day
        mockMvc.perform(post("/api/important-days").with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Laptop Warranty Review",
                                "eventDate", eventDate.toString(),
                                "category", "CUSTOM",
                                "recurrenceType", "NONE"
                        ))))
                .andExpect(status().isCreated());

        // Seed Reminder (BILL)
        mockMvc.perform(post("/api/reminders").with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Pay Electricity Bill",
                                "category", "BILL",
                                "recurrenceType", "MONTHLY",
                                "startDate", remDate.toString(),
                                "dueTime", "09:00:00"
                        ))))
                .andExpect(status().isCreated());

        // 1. Cross-module document query ("Where did I save my bike insurance?")
        JsonNode docRes = ask(alice, "Where did I save my bike insurance?");
        assertThat(docRes.path("intent").asText()).isEqualTo("PERSONAL_SEARCH");
        assertThat(docRes.path("module").asText()).isEqualTo("DOCUMENTS");
        assertThat(docRes.path("reply").asText()).contains("Bike Insurance Policy").contains(docExpiry.toString());

        // 2. Money lent query (English & Tanglish)
        JsonNode lentRes = ask(alice, "How much money did I lend Rahul?");
        assertThat(lentRes.path("module").asText()).isEqualTo("MONEY");
        assertThat(lentRes.path("reply").asText()).contains("2000.00").contains("Rahul");

        JsonNode tanglishLent = ask(alice, "Rahul-ku evlo kuduthen?");
        assertThat(tanglishLent.path("detectedLanguage").asText()).isEqualTo("tanglish");
        assertThat(tanglishLent.path("reply").asText()).contains("2000.00").contains("Rahul");

        // 3. Multiple matches across modules -> asks clarification!
        JsonNode multi = ask(alice, "Find everything about Rahul");
        assertThat(multi.path("intent").asText()).isEqualTo("SEARCH_CLARIFICATION");
        assertThat(multi.path("missingSlot").asText()).isEqualTo("clarification");
        assertThat(multi.path("reply").asText()).contains("Rahul Contact").contains("2000.00");

        // 4. Amount filtering (> 1500 rupees)
        JsonNode amt = ask(alice, "Show my records over 1500 rupees");
        assertThat(amt.path("intent").asText()).isEqualTo("PERSONAL_SEARCH");
        assertThat(amt.path("reply").asText()).contains("2000.00").doesNotContain("450.00");

        // 5. Date filtering
        JsonNode dateHit = ask(alice, "What is due on " + remDate);
        assertThat(dateHit.path("reply").asText()).contains("Pay Electricity Bill").contains(remDate.toString());

        // 6. Pending bills
        JsonNode bills = ask(alice, "What bills are pending?");
        assertThat(bills.path("reply").asText()).contains("Pay Electricity Bill");

        // 7. Missing record -> honest NOT FOUND (never invents)
        JsonNode missing = ask(alice, "Where did I save my scuba diving permit?");
        assertThat(missing.path("intent").asText()).isEqualTo("PERSONAL_SEARCH_EMPTY");
        assertThat(missing.path("reply").asText()).containsIgnoringCase("couldn't find");

        // 8. Private note content is MASKED and flagged sensitive
        JsonNode priv = ask(alice, "Where did I save locker?");
        assertThat(priv.path("sensitive").asBoolean()).isTrue();
        assertThat(priv.path("reply").asText()).doesNotContain("SUPER-SECRET-LOCKER-CODE-9876");

        // 9. Cross-user isolation: Bob sees ZERO of Alice's data!
        JsonNode bobBike = ask(bob, "Where did I save my bike insurance?");
        assertThat(bobBike.path("intent").asText()).isEqualTo("PERSONAL_SEARCH_EMPTY");
        JsonNode bobRahul = ask(bob, "How much money did I lend Rahul?");
        assertThat(bobRahul.path("intent").asText()).isEqualTo("PERSONAL_SEARCH_EMPTY");

        // 10. Grounded Ollama phrasing: NON-sensitive hit sends facts to LLM; PRIVATE hit NEVER calls LLM!
        MvcResult meRes = mockMvc.perform(get("/api/auth/me").cookie(alice)).andExpect(status().isOk()).andReturn();
        long aliceId = objectMapper.readTree(meRes.getResponse().getContentAsString()).path("user").path("id").asLong();

        AiProviderClient mockOllama = Mockito.mock(AiProviderClient.class);
        Mockito.when(mockOllama.isEnabled()).thenReturn(true);
        Mockito.when(mockOllama.providerName()).thenReturn("ollama");
        Mockito.when(mockOllama.generateReply(Mockito.anyString(), Mockito.anyString()))
                .thenReturn("Your Bike Insurance Policy expires on " + docExpiry + ".");

        CompositeAssistantStrategy hybrid = new CompositeAssistantStrategy(localStrategy, mockOllama, personalSearchService);
        AssistantMessageResponse grounded = hybrid.processMessage(
                aliceId, new AssistantMessageRequest("Where did I save my bike insurance?", "en-IN", "text"), "127.0.0.1"
        );
        assertThat(grounded.providerUsed()).isEqualTo("ollama");
        assertThat(grounded.reply()).contains(docExpiry.toString());

        ArgumentCaptor<String> promptCap = ArgumentCaptor.forClass(String.class);
        Mockito.verify(mockOllama, Mockito.times(1)).generateReply(Mockito.anyString(), promptCap.capture());
        assertThat(promptCap.getValue()).contains("Bike Insurance Policy").contains(docExpiry.toString());

        // PRIVATE note search MUST NOT call Ollama
        hybrid.processMessage(aliceId, new AssistantMessageRequest("Where did I save locker?", "en-IN", "text"), "127.0.0.1");
        Mockito.verify(mockOllama, Mockito.times(1)).generateReply(Mockito.anyString(), Mockito.anyString());

        // When Ollama is unavailable during grounded search, exact deterministic DB answer is preserved
        Mockito.when(mockOllama.generateReply(Mockito.anyString(), Mockito.anyString()))
                .thenThrow(new ProviderUnavailableException("down", false));
        AssistantMessageResponse fallback = hybrid.processMessage(
                aliceId, new AssistantMessageRequest("Where did I save my bike insurance?", "en-IN", "text"), "127.0.0.1"
        );
        assertThat(fallback.degradedMode()).isTrue();
        assertThat(fallback.providerUsed()).isEqualTo("local-fallback");
        assertThat(fallback.reply()).contains("Bike Insurance Policy").contains(docExpiry.toString());

        // False refusal from small LLM MUST be discarded in favor of exact DB answer
        Mockito.doReturn("I cannot provide that information as it is not available in the retrieved facts.")
                .when(mockOllama).generateReply(Mockito.anyString(), Mockito.anyString());
        AssistantMessageResponse guardRes = hybrid.processMessage(
                aliceId, new AssistantMessageRequest("Where did I save my bike insurance?", "en-IN", "text"), "127.0.0.1"
        );
        assertThat(guardRes.providerUsed()).isEqualTo("local-grounded");
        assertThat(guardRes.reply()).contains("Bike Insurance Policy").contains(docExpiry.toString());
    }

    @Test
    void handlesClarificationNumberedSelectionInvalidExpiryIsolationAndSafetyGuards() throws Exception {
        Cookie alice = registerAndLogin("clar-alice");
        Cookie bob = registerAndLogin("clar-bob");

        MvcResult aliceMe = mockMvc.perform(get("/api/auth/me").cookie(alice)).andExpect(status().isOk()).andReturn();
        long aliceId = objectMapper.readTree(aliceMe.getResponse().getContentAsString()).path("user").path("id").asLong();

        // Seed 2 matching "Kiran" records (1 Note + 1 Money Lent) and 2 matching "VaultHint" items (1 PRIVATE note + 1 Money)
        MvcResult noteRes = mockMvc.perform(post("/api/notes").with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Kiran Address",
                                "content", "Kiran lives near Anna Nagar",
                                "category", "PERSONAL"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long noteId = objectMapper.readTree(noteRes.getResponse().getContentAsString()).path("id").asLong();

        mockMvc.perform(post("/api/money/records").with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "recordType", "LENT",
                                "personName", "Kiran",
                                "amount", 1500.00,
                                "transactionDate", LocalDate.now().toString(),
                                "description", "Book purchase"
                        ))))
                .andExpect(status().isCreated());

        // 1. Trigger SEARCH_CLARIFICATION
        JsonNode clarify = ask(alice, "Find everything about Kiran");
        assertThat(clarify.path("intent").asText()).isEqualTo("SEARCH_CLARIFICATION");
        assertThat(clarify.path("missingSlot").asText()).isEqualTo("clarification");
        assertThat(clarify.path("extractedEntities").path("Options").asText()).isEqualTo("1–2");

        // 2. Invalid numbers ("0", "-1", "99") keep context active and return helpful error
        for (String bad : new String[]{"0", "-1", "99"}) {
            JsonNode inv = ask(alice, bad);
            assertThat(inv.path("intent").asText()).isEqualTo("SEARCH_CLARIFICATION_INVALID");
            assertThat(inv.path("missingSlot").asText()).isEqualTo("clarification");
            assertThat(inv.path("reply").asText()).contains("1 and 2");
        }

        // 3. Cross-user isolation: Bob sending "1" MUST NOT access Alice's clarification options
        JsonNode bobAttempt = ask(bob, "1");
        assertThat(bobAttempt.path("intent").asText()).isEqualTo("SEARCH_CLARIFICATION_EXPIRED");
        assertThat(bobAttempt.path("reply").asText()).doesNotContain("Kiran").doesNotContain("1500");

        // 4. Valid selection ("2") still works for Alice and resolves to the Money record
        JsonNode pick2 = ask(alice, "option 2");
        assertThat(pick2.path("intent").asText()).isEqualTo("PERSONAL_SEARCH_SELECTED");
        assertThat(pick2.path("module").asText()).isEqualTo("MONEY");
        assertThat(pick2.path("reply").asText()).contains("1500.00").contains("Kiran").contains("Book purchase");

        // 5. Context is cleared after selection -> repeating "1" returns expired/no active list
        JsonNode afterClear = ask(alice, "1");
        assertThat(afterClear.path("intent").asText()).isEqualTo("SEARCH_CLARIFICATION_EXPIRED");

        // 6. Expired context (TTL already elapsed) returns SEARCH_CLARIFICATION_EXPIRED
        contextStore.putClarification(
                aliceId,
                List.of(new ClarificationOption("MY_MEMORY", "/memory", noteId, "Kiran Address", "Note", null, null, "PERSONAL", false)),
                "en-IN",
                Duration.ofSeconds(-5)
        );
        JsonNode expired = ask(alice, "1");
        assertThat(expired.path("intent").asText()).isEqualTo("SEARCH_CLARIFICATION_EXPIRED");

        // 7. Deleted record between clarification and selection fails cleanly
        JsonNode clarifyAgain = ask(alice, "Find everything about Kiran");
        assertThat(clarifyAgain.path("intent").asText()).isEqualTo("SEARCH_CLARIFICATION");
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/notes/" + noteId)
                        .with(csrf()).cookie(alice))
                .andExpect(status().isNoContent());
        JsonNode deletedPick = ask(alice, "1");
        assertThat(deletedPick.path("intent").asText()).isEqualTo("SEARCH_SELECTION_MISSING");
        assertThat(deletedPick.path("reply").asText()).containsIgnoringCase("couldn't access");

        // 8. Defensive safety guard: PASSWORD_VAULT option can never be resolved in chat
        AssistantMessageResponse vaultBlocked = personalSearchService.resolveSelection(
                aliceId,
                new ClarificationOption("PASSWORD_VAULT", "/vault", 1L, "Gmail", "secret", null, null, "VAULT", true),
                "en-IN",
                "127.0.0.1"
        );
        assertThat(vaultBlocked.sensitive()).isTrue();
        assertThat(vaultBlocked.intent()).isEqualTo("VAULT_ACCESS");
        assertThat(vaultBlocked.reply()).doesNotContain("secret");

        // 9. Private note selected via clarification stays strictly masked
        MvcResult privNoteRes = mockMvc.perform(post("/api/notes").with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "SafeHint Private",
                                "content", "TOP-SECRET-9999",
                                "category", "PRIVATE"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long privNoteId = objectMapper.readTree(privNoteRes.getResponse().getContentAsString()).path("id").asLong();
        AssistantMessageResponse privSelected = personalSearchService.resolveSelection(
                aliceId,
                new ClarificationOption("MY_MEMORY", "/memory", privNoteId, "SafeHint Private", "masked", null, null, "PRIVATE", true),
                "en-IN",
                "127.0.0.1"
        );
        assertThat(privSelected.sensitive()).isTrue();
        assertThat(privSelected.reply()).doesNotContain("TOP-SECRET-9999").contains("Private note");
    }
}
