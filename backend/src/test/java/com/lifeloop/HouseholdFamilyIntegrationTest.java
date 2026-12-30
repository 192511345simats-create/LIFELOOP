package com.lifeloop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lifeloop.entity.HouseholdInvitation;
import com.lifeloop.enums.AuditAction;
import com.lifeloop.repository.AuditLogRepository;
import com.lifeloop.repository.HouseholdInvitationRepository;
import com.lifeloop.repository.ReminderRepository;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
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
class HouseholdFamilyIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private HouseholdInvitationRepository invitationRepository;

    @Autowired
    private ReminderRepository reminderRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    private record TestUser(String email, Long userId, String fullName, Cookie session) {}

    private TestUser registerAndLogin(String prefix, String fullName) throws Exception {
        String email = prefix + "+" + UUID.randomUUID().toString().substring(0, 8) + "@lifeloop.local";
        String password = "FamilyUserPass#2026!";

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", fullName,
                                "email", email,
                                "password", password
                        ))))
                .andExpect(status().isCreated());

        MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", password,
                                "rememberMe", false
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        Cookie cookie = loginRes.getResponse().getCookie("LIFELOOP_SESSION");
        Long userId = objectMapper.readTree(loginRes.getResponse().getContentAsString()).path("user").path("id").asLong();
        assertThat(userId).isPositive();

        return new TestUser(email, userId, fullName, cookie);
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    @Test
    void unauthenticatedRequestsAreRejected() throws Exception {
        mockMvc.perform(get("/api/household/summary")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/household/assets")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/household/items")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/family/households")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/family/invitations/pending")).andExpect(status().isUnauthorized());
    }

    @Test
    void invitationsEnforceHashedTokensEmailMatchRevocationAndRolePermissions() throws Exception {
        TestUser alice = registerAndLogin("alice", "Alice Sharma");
        TestUser bob = registerAndLogin("bob", "Bob Sharma");
        TestUser carol = registerAndLogin("carol", "Carol Sharma");
        TestUser dave = registerAndLogin("dave", "Dave Outsider");

        // Alice creates household (OWNER)
        MvcResult createRes = mockMvc.perform(post("/api/family/households")
                        .cookie(alice.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Sharma Home",
                                "description", "Main family household",
                                "currency", "INR"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.myRole").value("OWNER"))
                .andExpect(jsonPath("$.memberCount").value(1))
                .andReturn();
        long householdId = json(createRes).path("id").asLong();

        // Alice invites Bob as MEMBER
        MvcResult bobInvRes = mockMvc.perform(post("/api/family/households/" + householdId + "/invitations")
                        .cookie(alice.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", bob.email(),
                                "role", "MEMBER"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode bobInvJson = json(bobInvRes);
        String bobToken = bobInvJson.path("inviteToken").asText();
        long bobInviteId = bobInvJson.path("invitation").path("id").asLong();
        assertThat(bobToken).isNotBlank();

        // Raw token must NEVER be stored in DB or exposed in GET detail
        HouseholdInvitation stored = invitationRepository.findById(bobInviteId).orElseThrow();
        assertThat(stored.getTokenHash()).hasSize(64).isNotEqualTo(bobToken);

        String detailBody = mockMvc.perform(get("/api/family/households/" + householdId)
                        .cookie(alice.session()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(detailBody).doesNotContain(bobToken);

        // Wrong user (Dave) cannot accept Bob's invitation token -> 403
        mockMvc.perform(post("/api/family/invitations/accept")
                        .cookie(dave.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", bobToken))))
                .andExpect(status().isForbidden());

        // Bob sees pending invite and accepts by token
        mockMvc.perform(get("/api/family/invitations/pending")
                        .cookie(bob.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].householdId").value(householdId));

        mockMvc.perform(post("/api/family/invitations/accept")
                        .cookie(bob.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", bobToken))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.myRole").value("MEMBER"))
                .andExpect(jsonPath("$.memberCount").value(2));

        // MEMBER (Bob) cannot update household, invite others, change roles, or remove members
        mockMvc.perform(put("/api/family/households/" + householdId)
                        .cookie(bob.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Hacked Home"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/family/households/" + householdId + "/invitations")
                        .cookie(bob.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", carol.email(), "role", "MEMBER"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/family/households/" + householdId + "/members/" + bob.userId() + "/role")
                        .cookie(bob.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("role", "ADMIN"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/family/households/" + householdId)
                        .cookie(bob.session()).with(csrf()))
                .andExpect(status().isForbidden());

        // Alice invites Carol as ADMIN, Carol accepts by ID
        MvcResult carolInvRes = mockMvc.perform(post("/api/family/households/" + householdId + "/invitations")
                        .cookie(alice.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", carol.email(), "role", "ADMIN"))))
                .andExpect(status().isCreated())
                .andReturn();
        long carolInviteId = json(carolInvRes).path("invitation").path("id").asLong();

        mockMvc.perform(post("/api/family/invitations/" + carolInviteId + "/accept")
                        .cookie(carol.session()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.myRole").value("ADMIN"));

        // ADMIN (Carol) cannot invite another ADMIN or delete the household
        mockMvc.perform(post("/api/family/households/" + householdId + "/invitations")
                        .cookie(carol.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", dave.email(), "role", "ADMIN"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/family/households/" + householdId)
                        .cookie(carol.session()).with(csrf()))
                .andExpect(status().isForbidden());

        // Revoked invitation cannot be accepted
        MvcResult daveInvRes = mockMvc.perform(post("/api/family/households/" + householdId + "/invitations")
                        .cookie(alice.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", dave.email(), "role", "MEMBER"))))
                .andExpect(status().isCreated())
                .andReturn();
        long daveInviteId = json(daveInvRes).path("invitation").path("id").asLong();
        String daveToken = json(daveInvRes).path("inviteToken").asText();

        mockMvc.perform(delete("/api/family/households/" + householdId + "/invitations/" + daveInviteId)
                        .cookie(alice.session()).with(csrf()))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/family/invitations/accept")
                        .cookie(dave.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", daveToken))))
                .andExpect(status().isBadRequest());

        // Outsider (Dave) gets 404 on household detail (IDOR protection)
        mockMvc.perform(get("/api/family/households/" + householdId)
                        .cookie(dave.session()))
                .andExpect(status().isNotFound());

        // Audit trail records invites, accepts, and revocations
        var auditEvents = auditLogRepository.findTop30ByResourceTypeAndResourceIdOrderByCreatedAtDesc(
                "Household", String.valueOf(householdId));
        assertThat(auditEvents).extracting("action").contains(
                AuditAction.HOUSEHOLD_CREATED,
                AuditAction.HOUSEHOLD_INVITE_SENT,
                AuditAction.HOUSEHOLD_INVITE_ACCEPTED,
                AuditAction.HOUSEHOLD_INVITE_REVOKED
        );

        // OWNER can delete household
        mockMvc.perform(delete("/api/family/households/" + householdId)
                        .cookie(alice.session()).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/family/households/" + householdId)
                        .cookie(alice.session()))
                .andExpect(status().isNotFound());
    }

    @Test
    void householdAssetsSharingPrivacyRepairsBillsRemindersAiAndRemovalCleanupWorkEndToEnd() throws Exception {
        TestUser alice = registerAndLogin("alice-hh", "Alice Owner");
        TestUser bob = registerAndLogin("bob-hh", "Bob Member");
        TestUser dave = registerAndLogin("dave-hh", "Dave Outsider");

        // Create household and add Bob
        long householdId = json(mockMvc.perform(post("/api/family/households")
                        .cookie(alice.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Green Villa"))))
                .andExpect(status().isCreated())
                .andReturn()).path("id").asLong();

        String bobToken = json(mockMvc.perform(post("/api/family/households/" + householdId + "/invitations")
                        .cookie(alice.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", bob.email(), "role", "MEMBER"))))
                .andExpect(status().isCreated())
                .andReturn()).path("inviteToken").asText();

        mockMvc.perform(post("/api/family/invitations/accept")
                        .cookie(bob.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", bobToken))))
                .andExpect(status().isOk());

        // Alice creates a PRIVATE note and uploads a PRIVATE invoice PDF (must never leak to Bob!)
        mockMvc.perform(post("/api/notes")
                        .cookie(alice.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Alice Secret Diary",
                                "content", "Very private note",
                                "category", "PRIVATE"
                        ))))
                .andExpect(status().isCreated());

        byte[] minimalPdf = "%PDF-1.4\n1 0 obj << /Type /Catalog >> endobj\ntrailer << /Root 1 0 R >>\n%%EOF\n"
                .getBytes(StandardCharsets.US_ASCII);
        MockMultipartFile invoiceFile = new MockMultipartFile("file", "fridge-invoice.pdf", "application/pdf", minimalPdf);
        long invoiceDocId = json(mockMvc.perform(multipart("/api/documents")
                        .file(invoiceFile)
                        .param("displayName", "Fridge Invoice PDF")
                        .param("category", "WARRANTIES")
                        .cookie(alice.session()).with(csrf()))
                .andExpect(status().isCreated())
                .andReturn()).path("id").asLong();

        // Bob cannot link Alice's private document to Bob's asset -> 404
        mockMvc.perform(post("/api/household/assets")
                        .cookie(bob.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Bob Attempt",
                                "category", "APPLIANCE",
                                "invoiceDocumentId", invoiceDocId
                        ))))
                .andExpect(status().isNotFound());

        // Alice creates a SHARED Refrigerator asset with warranty expiry in 30 days + warranty reminder + private invoice + serial
        LocalDate fridgeWarranty = LocalDate.now().plusDays(30);
        MvcResult fridgeRes = mockMvc.perform(post("/api/household/assets")
                        .cookie(alice.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("name", "LG Refrigerator"),
                                Map.entry("category", "APPLIANCE"),
                                Map.entry("brand", "LG"),
                                Map.entry("model", "GL-T322"),
                                Map.entry("serialNumber", "SN-SECRET-999"),
                                Map.entry("purchaseDate", LocalDate.now().minusMonths(11).toString()),
                                Map.entry("purchasePrice", new BigDecimal("42000.00")),
                                Map.entry("warrantyExpiryDate", fridgeWarranty.toString()),
                                Map.entry("seller", "Croma"),
                                Map.entry("invoiceDocumentId", invoiceDocId),
                                Map.entry("householdId", householdId),
                                Map.entry("sharedWithHousehold", true),
                                Map.entry("createWarrantyReminder", true),
                                Map.entry("warrantyReminderDaysBefore", 14)
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode fridgeJson = json(fridgeRes);
        long fridgeId = fridgeJson.path("id").asLong();
        long warrantyReminderId = fridgeJson.path("warrantyReminderId").asLong();
        assertThat(warrantyReminderId).isPositive();
        assertThat(reminderRepository.findById(warrantyReminderId)).isPresent();
        assertThat(fridgeJson.path("serialNumber").asText()).isEqualTo("SN-SECRET-999");
        assertThat(fridgeJson.path("invoiceDocumentId").asLong()).isEqualTo(invoiceDocId);
        assertThat(fridgeJson.path("canOpenInvoiceDocument").asBoolean()).isTrue();

        // Alice also creates an UNSHARED private asset
        long privateLaptopId = json(mockMvc.perform(post("/api/household/assets")
                        .cookie(alice.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Alice Personal Laptop",
                                "category", "ELECTRONICS",
                                "purchasePrice", new BigDecimal("80000.00"),
                                "sharedWithHousehold", false
                        ))))
                .andExpect(status().isCreated())
                .andReturn()).path("id").asLong();

        // PRIVACY CHECK: Bob sees shared LG Refrigerator WITHOUT serialNumber, invoiceDocumentId, or invoiceDocumentName,
        // and does NOT see Alice's unshared laptop, private note, or private document!
        JsonNode bobAssets = json(mockMvc.perform(get("/api/household/assets").cookie(bob.session()))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(bobAssets).hasSize(1);
        JsonNode bobFridge = bobAssets.get(0);
        assertThat(bobFridge.path("id").asLong()).isEqualTo(fridgeId);
        assertThat(bobFridge.path("serialNumber").isNull()).isTrue();
        assertThat(bobFridge.path("invoiceDocumentId").isNull()).isTrue();
        assertThat(bobFridge.path("invoiceDocumentName").isNull()).isTrue();
        assertThat(bobFridge.path("canOpenInvoiceDocument").asBoolean()).isFalse();
        assertThat(bobFridge.path("warrantyReminderId").isNull()).isTrue();

        mockMvc.perform(get("/api/household/assets/" + privateLaptopId).cookie(bob.session()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/notes").cookie(bob.session()))
                .andExpect(status().isOk())
                .andExpect(content().string("[]"));
        mockMvc.perform(get("/api/documents").cookie(bob.session()))
                .andExpect(status().isOk())
                .andExpect(content().string("[]"));

        // Alice logs a PENDING repair on LG Refrigerator
        long repairId = json(mockMvc.perform(post("/api/household/assets/" + fridgeId + "/repairs")
                        .cookie(alice.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Replace Door Gasket",
                                "serviceDate", LocalDate.now().plusDays(2).toString(),
                                "cost", new BigDecimal("1850.00"),
                                "serviceProvider", "LG Service Center",
                                "status", "PENDING"
                        ))))
                .andExpect(status().isCreated())
                .andReturn()).path("id").asLong();

        // Bob can see the pending repair on the shared asset
        mockMvc.perform(get("/api/household/repairs/pending").cookie(bob.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(repairId))
                .andExpect(jsonPath("$[0].title").value("Replace Door Gasket"));

        // Outsider Dave gets 404 on asset and pending repairs empty
        mockMvc.perform(get("/api/household/assets/" + fridgeId).cookie(dave.session()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/household/repairs/pending").cookie(dave.session()))
                .andExpect(status().isOk())
                .andExpect(content().string("[]"));

        // Alice creates a shared Electricity Bill assigned to Bob (monthly ₹2,400) + a Netflix subscription (monthly ₹649)
        long billId = json(mockMvc.perform(post("/api/household/items")
                        .cookie(alice.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "itemType", "BILL",
                                "title", "Electricity Bill",
                                "amount", new BigDecimal("2400.00"),
                                "dueDate", LocalDate.now().plusDays(5).toString(),
                                "recurrenceType", "MONTHLY",
                                "status", "PENDING",
                                "householdId", householdId,
                                "assignedToUserId", bob.userId(),
                                "sharedWithHousehold", true
                        ))))
                .andExpect(status().isCreated())
                .andReturn()).path("id").asLong();

        mockMvc.perform(post("/api/household/items")
                        .cookie(alice.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "itemType", "SUBSCRIPTION",
                                "title", "Fiber Internet",
                                "amount", new BigDecimal("999.00"),
                                "recurrenceType", "MONTHLY",
                                "status", "PENDING",
                                "sharedWithHousehold", false
                        ))))
                .andExpect(status().isCreated());

        // Household expense summary uses exact BigDecimal math
        JsonNode summary = json(mockMvc.perform(get("/api/household/summary").cookie(alice.session()))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(summary.path("totalAssets").asInt()).isEqualTo(2);
        assertThat(summary.path("warrantyExpiringSoonCount").asInt()).isEqualTo(1);
        assertThat(summary.path("pendingRepairCount").asInt()).isEqualTo(1);
        assertThat(summary.path("pendingBillCount").asInt()).isEqualTo(2);
        assertThat(summary.path("totalAssetValue").decimalValue()).isEqualByComparingTo("122000.00");
        assertThat(summary.path("totalRepairSpend").decimalValue()).isEqualByComparingTo("1850.00");
        assertThat(summary.path("recurringBillsMonthlyEstimate").decimalValue()).isEqualByComparingTo("2400.00");
        assertThat(summary.path("recurringSubscriptionsMonthlyEstimate").decimalValue()).isEqualByComparingTo("999.00");

        // Share warranty reminder with Bob
        mockMvc.perform(post("/api/family/households/" + householdId + "/reminders/share")
                        .cookie(alice.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "reminderId", warrantyReminderId,
                                "assignedToUserId", bob.userId()
                        ))))
                .andExpect(status().isCreated());
        mockMvc.perform(get("/api/family/shared-reminders").cookie(bob.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].reminderId").value(warrantyReminderId));

        // ---- AI ASSISTANT INTEGRATION: ALL 4 REQUIRED PROMPTS ----
        // 1. Warranty expiry query (works for Alice & Bob, NOT Dave)
        JsonNode aiWarrantyBob = json(mockMvc.perform(post("/api/assistant/message")
                        .cookie(bob.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "When does our refrigerator warranty expire?"))))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(aiWarrantyBob.path("intent").asText()).isEqualTo("HOUSEHOLD_WARRANTY");
        assertThat(aiWarrantyBob.path("reply").asText())
                .contains("LG Refrigerator")
                .contains(fridgeWarranty.toString());

        JsonNode aiWarrantyDave = json(mockMvc.perform(post("/api/assistant/message")
                        .cookie(dave.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "When does our refrigerator warranty expire?"))))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(aiWarrantyDave.path("reply").asText()).doesNotContain("LG Refrigerator");

        // 2. Pending repairs query
        JsonNode aiRepairs = json(mockMvc.perform(post("/api/assistant/message")
                        .cookie(bob.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "Show pending household repairs."))))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(aiRepairs.path("intent").asText()).isEqualTo("HOUSEHOLD_REPAIRS");
        assertThat(aiRepairs.path("reply").asText()).contains("Replace Door Gasket");

        // 3. Reminder creation requires confirmation / missing date-time slot filling (never silently saves!)
        long reminderCountBefore = reminderRepository.count();
        JsonNode aiService = json(mockMvc.perform(post("/api/assistant/message")
                        .cookie(alice.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "Remind me to service the AC next month."))))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(aiService.path("intent").asText()).startsWith("CREATE_REMINDER");
        assertThat(reminderRepository.count()).isEqualTo(reminderCountBefore);

        // 4. Responsibility query
        JsonNode aiResp = json(mockMvc.perform(post("/api/assistant/message")
                        .cookie(alice.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "Who is responsible for paying the electricity bill?"))))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(aiResp.path("intent").asText()).isEqualTo("HOUSEHOLD_RESPONSIBILITY");
        assertThat(aiResp.path("reply").asText()).contains("Electricity Bill").contains("Bob Member");

        // Update repair status to COMPLETED -> no longer pending
        mockMvc.perform(patch("/api/household/repairs/" + repairId + "/status")
                        .cookie(alice.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "COMPLETED"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        mockMvc.perform(get("/api/household/repairs/pending").cookie(bob.session()))
                .andExpect(status().isOk())
                .andExpect(content().string("[]"));

        // Removing Bob revokes access to shared asset, bill, assignment, and shared reminder immediately
        mockMvc.perform(delete("/api/family/households/" + householdId + "/members/" + bob.userId())
                        .cookie(alice.session()).with(csrf()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/household/assets").cookie(bob.session()))
                .andExpect(status().isOk())
                .andExpect(content().string("[]"));
        mockMvc.perform(get("/api/household/items").cookie(bob.session()))
                .andExpect(status().isOk())
                .andExpect(content().string("[]"));
        mockMvc.perform(get("/api/family/shared-reminders").cookie(bob.session()))
                .andExpect(status().isOk())
                .andExpect(content().string("[]"));

        // Verify Bob's assignment was cleared on Alice's Electricity Bill
        JsonNode aliceItems = json(mockMvc.perform(get("/api/household/items").cookie(alice.session()))
                .andExpect(status().isOk())
                .andReturn());
        JsonNode billAfter = null;
        for (JsonNode n : aliceItems) {
            if (n.path("id").asLong() == billId) {
                billAfter = n;
                break;
            }
        }
        assertThat(billAfter).isNotNull();
        assertThat(billAfter.path("assignedToUserId").isNull()).isTrue();
    }
}
