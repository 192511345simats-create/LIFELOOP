package com.lifeloop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lifeloop.reminder.ReminderSchedulerService;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
class ReminderIntegrationTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ReminderSchedulerService schedulerService;

    private Cookie registerAndLogin(String prefix) throws Exception {
        String email = prefix + "+" + UUID.randomUUID().toString().substring(0, 8) + "@lifeloop.local";
        String password = "ReminderUser#2026";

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
    void requiresAuthAndValidatesDates() throws Exception {
        mockMvc.perform(get("/api/reminders"))
                .andExpect(status().isUnauthorized());

        Cookie session = registerAndLogin("rem-val");

        mockMvc.perform(post("/api/reminders")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "   ",
                                "recurrenceType", "ONCE",
                                "startDate", "2027-01-10"
                        ))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/reminders")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Bad dates",
                                "recurrenceType", "DAILY",
                                "startDate", "2027-02-10",
                                "endDate", "2027-02-01"
                        ))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void recurringReminderCompletesWithoutDisablingPreventsDuplicatesAndHandlesFollowUps() throws Exception {
        Cookie alice = registerAndLogin("rem-alice");
        Cookie bob = registerAndLogin("rem-bob");

        LocalDate start = LocalDate.now(IST);
        MvcResult createRes = mockMvc.perform(post("/api/reminders")
                        .with(csrf())
                        .cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("title", "Monthly Electricity Bill"),
                                Map.entry("message", "Pay EB bill online"),
                                Map.entry("category", "BILL"),
                                Map.entry("recurrenceType", "MONTHLY"),
                                Map.entry("recurrenceInterval", 1),
                                Map.entry("startDate", start.toString()),
                                Map.entry("dueTime", "09:00:00"),
                                Map.entry("timezone", "Asia/Kolkata"),
                                Map.entry("followUpEnabled", true),
                                Map.entry("followUpIntervalMinutes", 60),
                                Map.entry("maxFollowUpAttempts", 2)
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn();
        long reminderId = objectMapper.readTree(createRes.getResponse().getContentAsString()).path("id").asLong();

        Instant dueInstant = ZonedDateTime.of(start, LocalTime.of(9, 0), IST).toInstant();

        // Trigger scheduler TWICE at the exact same instant -> must produce ONLY ONE notification!
        schedulerService.processDueRemindersAt(dueInstant.plusSeconds(10));
        schedulerService.processDueRemindersAt(dueInstant.plusSeconds(20));

        MvcResult notifRes = mockMvc.perform(get("/api/notifications").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.unreadCount").value(1))
                .andExpect(jsonPath("$.items[0].type").value("REMINDER_DUE"))
                .andReturn();
        long notifId = objectMapper.readTree(notifRes.getResponse().getContentAsString()).path("items").get(0).path("id").asLong();

        // Verify next month's occurrence was automatically scheduled
        MvcResult histBeforeComplete = mockMvc.perform(get("/api/reminders/" + reminderId + "/history").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andReturn();
        JsonNode histNodes = objectMapper.readTree(histBeforeComplete.getResponse().getContentAsString());
        long firstOccId = histNodes.get(1).path("id").asLong(); // history sorted DESC by scheduledDate
        assertThat(histNodes.get(1).path("status").asText()).isEqualTo("SENT");
        assertThat(histNodes.get(0).path("status").asText()).isEqualTo("PENDING");

        // Advance +61 mins -> follow-up #1 fires
        schedulerService.processDueRemindersAt(dueInstant.plus(65, ChronoUnit.MINUTES));
        mockMvc.perform(get("/api/notifications").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].type").value("REMINDER_FOLLOW_UP"));

        // Mark occurrence COMPLETED -> recurring reminder MUST remain ACTIVE and follow-ups MUST stop!
        mockMvc.perform(post("/api/reminders/occurrences/" + firstOccId + "/complete")
                        .with(csrf())
                        .cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("notes", "Paid via UPI"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        mockMvc.perform(get("/api/reminders/" + reminderId).cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // Running scheduler later (+3 hours) must NOT fire any more follow-ups for the completed occurrence
        schedulerService.processDueRemindersAt(dueInstant.plus(180, ChronoUnit.MINUTES));
        mockMvc.perform(get("/api/notifications").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2));

        // Mark notification read
        mockMvc.perform(post("/api/notifications/" + notifId + "/read")
                        .with(csrf())
                        .cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.read").value(true));

        // Pause & Resume
        mockMvc.perform(post("/api/reminders/" + reminderId + "/pause").with(csrf()).cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAUSED"));

        mockMvc.perform(post("/api/reminders/" + reminderId + "/resume").with(csrf()).cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // Cross-user isolation: Bob cannot see or touch Alice's reminders or notifications
        mockMvc.perform(get("/api/reminders").cookie(bob))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(get("/api/reminders/" + reminderId).cookie(bob))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/reminders/" + reminderId + "/pause").with(csrf()).cookie(bob))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/reminders/occurrences/" + firstOccId + "/complete").with(csrf()).cookie(bob))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/notifications").cookie(bob))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
        mockMvc.perform(delete("/api/reminders/" + reminderId).with(csrf()).cookie(bob))
                .andExpect(status().isNotFound());

        // Update & Delete
        mockMvc.perform(put("/api/reminders/" + reminderId)
                        .with(csrf())
                        .cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Monthly Electricity Bill (Updated)",
                                "category", "BILL",
                                "recurrenceType", "MONTHLY",
                                "recurrenceInterval", 1,
                                "startDate", start.toString(),
                                "dueTime", "10:00:00"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Monthly Electricity Bill (Updated)"));

        mockMvc.perform(delete("/api/reminders/" + reminderId).with(csrf()).cookie(alice))
                .andExpect(status().isNoContent());
    }

    @Test
    void handlesMissedExecutionsAfterDowntimeAndSnoozing() throws Exception {
        Cookie session = registerAndLogin("rem-miss");
        LocalDate twoDaysAgo = LocalDate.now(IST).minusDays(2);

        MvcResult createRes = mockMvc.perform(post("/api/reminders")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Water Tank Cleaning",
                                "recurrenceType", "ONCE",
                                "startDate", twoDaysAgo.toString(),
                                "dueTime", "08:00:00",
                                "followUpEnabled", false
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long reminderId = objectMapper.readTree(createRes.getResponse().getContentAsString()).path("id").asLong();

        // Scheduler runs after >24h downtime -> marks MISSED with REMINDER_MISSED alert
        schedulerService.processDueRemindersAt(Instant.now());

        MvcResult histRes = mockMvc.perform(get("/api/reminders/" + reminderId + "/history").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("MISSED"))
                .andReturn();
        long occId = objectMapper.readTree(histRes.getResponse().getContentAsString()).get(0).path("id").asLong();

        mockMvc.perform(get("/api/notifications").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].type").value("REMINDER_MISSED"));

        // Snooze into future
        Instant snoozeTarget = Instant.now().plus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
        mockMvc.perform(post("/api/reminders/occurrences/" + occId + "/snooze")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("snoozeUntil", snoozeTarget.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SNOOZED"));

        // Before snooze target -> stays SNOOZED
        schedulerService.processDueRemindersAt(snoozeTarget.minusSeconds(30));
        mockMvc.perform(get("/api/reminders/" + reminderId + "/history").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("SNOOZED"));
    }

    @Test
    void reusesImportantDaysWithoutDuplicatesAndSupportsAiAssistantFlow() throws Exception {
        Cookie session = registerAndLogin("rem-ai");

        // 1. Create Important Day and link it into Reminder Engine twice -> second returns same schedule
        MvcResult eventRes = mockMvc.perform(post("/api/important-days")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Mom's Birthday",
                                "eventDate", "1975-08-15",
                                "category", "BIRTHDAY",
                                "recurrenceType", "YEARLY",
                                "reminderOffsetDays", 1
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long eventId = objectMapper.readTree(eventRes.getResponse().getContentAsString()).path("id").asLong();

        MvcResult link1 = mockMvc.perform(post("/api/reminders/from-important-day/" + eventId)
                        .with(csrf())
                        .cookie(session))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.linkedImportantDayId").value(eventId))
                .andExpect(jsonPath("$.recurrenceType").value("YEARLY"))
                .andReturn();
        long linkedId1 = objectMapper.readTree(link1.getResponse().getContentAsString()).path("id").asLong();

        MvcResult link2 = mockMvc.perform(post("/api/reminders/from-important-day/" + eventId)
                        .with(csrf())
                        .cookie(session))
                .andExpect(status().isCreated())
                .andReturn();
        long linkedId2 = objectMapper.readTree(link2.getResponse().getContentAsString()).path("id").asLong();
        assertThat(linkedId2).isEqualTo(linkedId1);

        // 2. AI Assistant natural-language recurring reminder creation
        MvcResult aiRes = mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "Remind me to pay my electricity bill on the 5th of every month.",
                                "preferredLanguage", "auto",
                                "source", "text"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.module").value("REMINDERS"))
                .andExpect(jsonPath("$.moduleReady").value(true))
                .andExpect(jsonPath("$.requiresConfirmation").value(true))
                .andExpect(jsonPath("$.pendingAction.actionType").value("CREATE_REMINDER"))
                .andExpect(jsonPath("$.pendingAction.reminderRecurrence").value("MONTHLY"))
                .andExpect(jsonPath("$.pendingAction.reminderCategory").value("BILL"))
                .andReturn();

        JsonNode pending = objectMapper.readTree(aiRes.getResponse().getContentAsString()).path("pendingAction");
        assertThat(pending.path("reminderStartDate").asText()).endsWith("-05");

        // Confirm & Save
        mockMvc.perform(post("/api/assistant/confirm")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "actionType", "CREATE_REMINDER",
                                "title", pending.path("title").asText(),
                                "content", pending.path("content").asText(),
                                "reminderCategory", pending.path("reminderCategory").asText(),
                                "reminderRecurrence", pending.path("reminderRecurrence").asText(),
                                "reminderInterval", pending.path("reminderInterval").asInt(1),
                                "reminderStartDate", pending.path("reminderStartDate").asText(),
                                "reminderDueTime", pending.path("reminderDueTime").asText(),
                                "reminderTimezone", pending.path("reminderTimezone").asText()
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.executed").value(true))
                .andExpect(jsonPath("$.route").value("/reminders"));

        // Verify persisted (Mom's Birthday linked + AI Electricity Bill = 2 schedules)
        mockMvc.perform(get("/api/reminders").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void pauseAndRepeatedOrConcurrentResumeNeverDuplicatePendingOccurrences() throws Exception {
        Cookie session = registerAndLogin("rem-resume");
        LocalDate futureStart = LocalDate.now(IST).plusDays(12);

        MvcResult createRes = mockMvc.perform(post("/api/reminders")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Monthly Rent",
                                "category", "BILL",
                                "recurrenceType", "MONTHLY",
                                "recurrenceInterval", 1,
                                "startDate", futureStart.toString(),
                                "dueTime", "09:00:00",
                                "timezone", "Asia/Kolkata"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long reminderId = objectMapper.readTree(createRes.getResponse().getContentAsString()).path("id").asLong();

        // Capture initial PENDING occurrence ID & date
        MvcResult initialHist = mockMvc.perform(get("/api/reminders/" + reminderId + "/history").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("PENDING"))
                .andReturn();
        long originalOccId = objectMapper.readTree(initialHist.getResponse().getContentAsString()).get(0).path("id").asLong();

        // Pause then resume repeatedly -> must keep strictly the SAME 1 PENDING occurrence
        mockMvc.perform(post("/api/reminders/" + reminderId + "/pause").with(csrf()).cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAUSED"));

        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/reminders/" + reminderId + "/resume").with(csrf()).cookie(session))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("ACTIVE"));
        }

        // Dashboard upcoming must still be 1 (not 2!)
        mockMvc.perform(get("/api/reminders/dashboard").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeScheduleCount").value(1))
                .andExpect(jsonPath("$.upcoming.length()").value(1))
                .andExpect(jsonPath("$.upcoming[0].id").value(originalOccId))
                .andExpect(jsonPath("$.upcoming[0].scheduledDate").value(futureStart.toString()));

        // Complete the first occurrence -> historical COMPLETED row + 1 new PENDING row
        mockMvc.perform(post("/api/reminders/occurrences/" + originalOccId + "/complete")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("notes", "Paid first month"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        // Pause again before concurrent resume storm
        mockMvc.perform(post("/api/reminders/" + reminderId + "/pause").with(csrf()).cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAUSED"));

        // Fire 4 concurrent resume requests simultaneously
        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch startGate = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    ready.countDown();
                    startGate.await(5, TimeUnit.SECONDS);
                    return mockMvc.perform(post("/api/reminders/" + reminderId + "/resume")
                                    .with(csrf())
                                    .cookie(session))
                            .andReturn().getResponse().getStatus();
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            startGate.countDown();
            for (Future<Integer> f : results) {
                assertThat(f.get(15, TimeUnit.SECONDS)).isEqualTo(200);
            }
        } finally {
            pool.shutdownNow();
        }

        // Verify strictly 1 COMPLETED history row + 1 PENDING upcoming row (no duplicates, no deleted history)
        MvcResult finalHist = mockMvc.perform(get("/api/reminders/" + reminderId + "/history").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andReturn();
        JsonNode rows = objectMapper.readTree(finalHist.getResponse().getContentAsString());
        assertThat(rows.get(0).path("status").asText()).isEqualTo("PENDING");
        assertThat(rows.get(1).path("status").asText()).isEqualTo("COMPLETED");
        assertThat(rows.get(1).path("id").asLong()).isEqualTo(originalOccId);

        mockMvc.perform(get("/api/reminders/dashboard").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.upcoming.length()").value(1));
    }
}
