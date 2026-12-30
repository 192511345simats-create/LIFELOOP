package com.lifeloop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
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
class MoneyIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private Cookie registerAndLogin(String prefix) throws Exception {
        String email = prefix + "+" + UUID.randomUUID().toString().substring(0, 8) + "@lifeloop.local";
        String password = "MoneyUser#2026!";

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
    void lentBorrowedPartialAndFullRepaymentsPreserveHistoryAndSummary() throws Exception {
        mockMvc.perform(get("/api/money/summary")).andExpect(status().isUnauthorized());

        Cookie alice = registerAndLogin("money-flow");
        String today = LocalDate.now().toString();
        String dueNextMonth = LocalDate.now().plusMonths(1).toString();

        // Negative amount rejected
        mockMvc.perform(post("/api/money/records")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "recordType", "LENT",
                                "personName", "Rahul",
                                "amount", "-100.00",
                                "transactionDate", today
                        ))))
                .andExpect(status().isBadRequest());

        // Expected repayment date before transaction date rejected
        mockMvc.perform(post("/api/money/records")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "recordType", "LENT",
                                "personName", "Rahul",
                                "amount", "1000.00",
                                "transactionDate", today,
                                "expectedRepaymentDate", LocalDate.now().minusDays(2).toString()
                        ))))
                .andExpect(status().isBadRequest());

        // Lent Rahul ₹10,000.00
        MvcResult lentRes = mockMvc.perform(post("/api/money/records")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "recordType", "LENT",
                                "personName", "Rahul",
                                "amount", "10000.00",
                                "transactionDate", today,
                                "expectedRepaymentDate", dueNextMonth,
                                "description", "Medical help",
                                "paymentMethod", "UPI"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.outstandingAmount").value(10000.00))
                .andReturn();
        long rahulId = objectMapper.readTree(lentRes.getResponse().getContentAsString()).path("id").asLong();

        // Borrowed Kumar ₹4,000.00
        MvcResult borrowRes = mockMvc.perform(post("/api/money/records")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "recordType", "BORROWED",
                                "personName", "Kumar",
                                "amount", "4000.00",
                                "transactionDate", today,
                                "description", "Laptop repair"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long kumarId = objectMapper.readTree(borrowRes.getResponse().getContentAsString()).path("id").asLong();

        // Partial repayment 1: ₹2,000.00 (with idempotency key)
        mockMvc.perform(post("/api/money/records/" + rahulId + "/repayments")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "amount", "2000.00",
                                "repaymentDate", today,
                                "paymentMethod", "UPI",
                                "notes", "First payment",
                                "idempotencyKey", "rahul-pay-1"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.record.repaidAmount").value(2000.00))
                .andExpect(jsonPath("$.record.outstandingAmount").value(8000.00))
                .andExpect(jsonPath("$.record.status").value("PARTIALLY_REPAID"))
                .andExpect(jsonPath("$.repayments.length()").value(1));

        // Duplicate idempotency key rejected (409)
        mockMvc.perform(post("/api/money/records/" + rahulId + "/repayments")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "amount", "2000.00",
                                "repaymentDate", today,
                                "idempotencyKey", "rahul-pay-1"
                        ))))
                .andExpect(status().isConflict());

        // Partial repayment 2: ₹3,000.00 -> total received ₹5,000, remaining ₹5,000, 2 immutable rows
        mockMvc.perform(post("/api/money/records/" + rahulId + "/repayments")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "amount", "3000.00",
                                "repaymentDate", today,
                                "notes", "Second payment",
                                "idempotencyKey", "rahul-pay-2"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.record.repaidAmount").value(5000.00))
                .andExpect(jsonPath("$.record.outstandingAmount").value(5000.00))
                .andExpect(jsonPath("$.record.status").value("PARTIALLY_REPAID"))
                .andExpect(jsonPath("$.repayments.length()").value(2));

        // Over-balance repayment rejected (₹5,000.01 > ₹5,000.00)
        mockMvc.perform(post("/api/money/records/" + rahulId + "/repayments")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "amount", "5000.01",
                                "repaymentDate", today
                        ))))
                .andExpect(status().isBadRequest());

        // Repayment date before transaction date rejected
        mockMvc.perform(post("/api/money/records/" + rahulId + "/repayments")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "amount", "500.00",
                                "repaymentDate", LocalDate.now().minusDays(5).toString()
                        ))))
                .andExpect(status().isBadRequest());

        // Cannot reduce original amount below repaid amount
        mockMvc.perform(put("/api/money/records/" + rahulId)
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "recordType", "LENT",
                                "personName", "Rahul",
                                "amount", "4000.00",
                                "transactionDate", today
                        ))))
                .andExpect(status().isBadRequest());

        // Repay Kumar partially: ₹1,500.50
        mockMvc.perform(post("/api/money/records/" + kumarId + "/repayments")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "amount", "1500.50",
                                "repaymentDate", today
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.record.outstandingAmount").value(2499.50));

        // Income & Expense with custom category
        MvcResult catRes = mockMvc.perform(post("/api/money/categories")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Pet Care",
                                "categoryType", "EXPENSE"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long petCatId = objectMapper.readTree(catRes.getResponse().getContentAsString()).path("id").asLong();

        mockMvc.perform(post("/api/money/records")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "recordType", "INCOME",
                                "amount", "50000.00",
                                "transactionDate", today,
                                "description", "Monthly salary"
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/money/records")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "recordType", "EXPENSE",
                                "amount", "1200.25",
                                "transactionDate", today,
                                "categoryId", petCatId,
                                "description", "Vet visit"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.categoryName").value("Pet Care"));

        // Verify exact BigDecimal summary calculations
        mockMvc.perform(get("/api/money/summary").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalLent").value(10000.00))
                .andExpect(jsonPath("$.totalReceivedBack").value(5000.00))
                .andExpect(jsonPath("$.outstandingToReceive").value(5000.00))
                .andExpect(jsonPath("$.totalBorrowed").value(4000.00))
                .andExpect(jsonPath("$.totalRepaid").value(1500.50))
                .andExpect(jsonPath("$.outstandingToPay").value(2499.50))
                .andExpect(jsonPath("$.totalIncome").value(50000.00))
                .andExpect(jsonPath("$.totalExpense").value(1200.25))
                .andExpect(jsonPath("$.netCashFlow").value(48799.75))
                .andExpect(jsonPath("$.upcomingRepayments.length()").value(1));

        // Search & filter
        mockMvc.perform(get("/api/money/records?type=LENT&q=rahul&status=PARTIALLY_REPAID").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        // Final full repayment for Rahul -> REPAID, 3 history rows intact
        mockMvc.perform(post("/api/money/records/" + rahulId + "/repayments")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "amount", "5000.00",
                                "repaymentDate", today,
                                "notes", "Final settlement"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.record.status").value("REPAID"))
                .andExpect(jsonPath("$.record.outstandingAmount").value(0.00))
                .andExpect(jsonPath("$.repayments.length()").value(3));
    }

    @Test
    void enforcesUserIsolationAndAiAssistantConfirmationFlow() throws Exception {
        Cookie alice = registerAndLogin("money-ai-a");
        Cookie bob = registerAndLogin("money-ai-b");

        // 1. AI Assistant extracts Lent draft — must NOT save before confirmation!
        MvcResult draftRes = mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "I gave Rahul 2000 rupees yesterday.",
                                "preferredLanguage", "auto",
                                "source", "text"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requiresConfirmation").value(true))
                .andExpect(jsonPath("$.pendingAction.actionType").value("CREATE_LENT"))
                .andExpect(jsonPath("$.pendingAction.personName").value("Rahul"))
                .andExpect(jsonPath("$.pendingAction.amount").value(2000.00))
                .andReturn();

        // Still 0 records before confirmation
        mockMvc.perform(get("/api/money/records").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // Confirm CREATE_LENT
        JsonNode pending = objectMapper.readTree(draftRes.getResponse().getContentAsString()).path("pendingAction");
        MvcResult confirmed = mockMvc.perform(post("/api/assistant/confirm")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "actionType", pending.path("actionType").asText(),
                                "personName", pending.path("personName").asText(),
                                "amount", pending.path("amount").asText(),
                                "transactionDate", pending.path("transactionDate").asText(),
                                "content", pending.path("content").asText()
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.executed").value(true))
                .andReturn();
        long aliceRecordId = objectMapper.readTree(confirmed.getResponse().getContentAsString()).path("createdResourceId").asLong();

        // 2. AI Assistant repayment draft ("Rahul returned 1000 rupees today") -> confirm
        MvcResult retDraftRes = mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "Rahul returned 1000 rupees today.",
                                "source", "voice"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requiresConfirmation").value(true))
                .andExpect(jsonPath("$.pendingAction.actionType").value("RECORD_REPAYMENT"))
                .andExpect(jsonPath("$.pendingAction.financialRecordId").value(aliceRecordId))
                .andReturn();

        JsonNode retPending = objectMapper.readTree(retDraftRes.getResponse().getContentAsString()).path("pendingAction");
        mockMvc.perform(post("/api/assistant/confirm")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "actionType", retPending.path("actionType").asText(),
                                "financialRecordId", retPending.path("financialRecordId").asLong(),
                                "amount", retPending.path("amount").asText(),
                                "transactionDate", retPending.path("transactionDate").asText()
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.executed").value(true));

        // 3. AI live balance query ("How much money do I need to collect?")
        MvcResult collectRes = mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "How much money do I need to collect?"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intent").value("MONEY_SUMMARY_COLLECT"))
                .andReturn();
        assertThat(collectRes.getResponse().getContentAsString()).contains("1000.00");

        // 4. Cross-user isolation: Bob sees 0 records, ₹0.00 to collect, 404 on Alice's record
        mockMvc.perform(get("/api/money/records").cookie(bob))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(get("/api/money/records/" + aliceRecordId).cookie(bob))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/money/records/" + aliceRecordId + "/repayments")
                        .with(csrf()).cookie(bob)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "amount", "100.00",
                                "repaymentDate", LocalDate.now().toString()
                        ))))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/money/records/" + aliceRecordId)
                        .with(csrf()).cookie(bob))
                .andExpect(status().isNotFound());
    }
}
