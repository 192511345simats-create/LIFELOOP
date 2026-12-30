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
import com.lifeloop.enums.EventRecurrence;
import com.lifeloop.events.ImportantDayServiceImpl;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.time.ZoneId;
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
class ImportantDayIntegrationTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private Cookie registerAndLogin(String prefix) throws Exception {
        String email = prefix + "+" + UUID.randomUUID().toString().substring(0, 8) + "@lifeloop.local";
        String password = "EventsUser#2026";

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
    void leapYearYearlyRecurrenceMapsFeb29ToFeb28InNonLeapYears() {
        LocalDate leapBirthday = LocalDate.of(2000, 2, 29);

        LocalDate in2025 = ImportantDayServiceImpl.computeNextOccurrence(
                leapBirthday, EventRecurrence.YEARLY, LocalDate.of(2025, 1, 10)
        );
        assertThat(in2025).isEqualTo(LocalDate.of(2025, 2, 28));

        LocalDate in2028 = ImportantDayServiceImpl.computeNextOccurrence(
                leapBirthday, EventRecurrence.YEARLY, LocalDate.of(2028, 1, 10)
        );
        assertThat(in2028).isEqualTo(LocalDate.of(2028, 2, 29));

        LocalDate afterPassed = ImportantDayServiceImpl.computeNextOccurrence(
                leapBirthday, EventRecurrence.YEARLY, LocalDate.of(2028, 3, 1)
        );
        assertThat(afterPassed).isEqualTo(LocalDate.of(2029, 2, 28));
    }

    @Test
    void requiresAuthAndValidatesInput() throws Exception {
        mockMvc.perform(get("/api/important-days"))
                .andExpect(status().isUnauthorized());

        Cookie session = registerAndLogin("ev-val");

        mockMvc.perform(post("/api/important-days")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "   ",
                                "eventDate", "2027-01-15",
                                "category", "EXAM"
                        ))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/important-days")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Invalid negative offset",
                                "eventDate", "2027-01-15",
                                "category", "MEETING",
                                "reminderOffsetDays", -1
                        ))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/important-days")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Invalid large offset",
                                "eventDate", "2027-01-15",
                                "category", "MEETING",
                                "reminderOffsetDays", 366
                        ))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void fullCrudChronologicalOrderPastFilteringAndUserIsolation() throws Exception {
        Cookie alice = registerAndLogin("ev-alice");
        Cookie bob = registerAndLogin("ev-bob");

        LocalDate today = LocalDate.now(IST);
        LocalDate in5Days = today.plusDays(5);
        LocalDate in20Days = today.plusDays(20);
        LocalDate pastOneTime = today.minusDays(10);
        LocalDate pastYearBirthday = today.minusYears(25).minusDays(3);

        // Create exam in 20 days (offset 7 days)
        MvcResult examRes = mockMvc.perform(post("/api/important-days")
                        .with(csrf())
                        .cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "OOAD Final Exam",
                                "description", "Room 304",
                                "eventDate", in20Days.toString(),
                                "eventTime", "09:30:00",
                                "category", "EXAM",
                                "recurrenceType", "NONE",
                                "reminderOffsetDays", 7
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reminderTargetDate").value(in20Days.minusDays(7).toString()))
                .andExpect(jsonPath("$.daysUntil").value(20))
                .andReturn();
        long examId = objectMapper.readTree(examRes.getResponse().getContentAsString()).path("id").asLong();

        // Create meeting in 5 days (offset 1 day)
        mockMvc.perform(post("/api/important-days")
                        .with(csrf())
                        .cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Guide Review Meeting",
                                "eventDate", in5Days.toString(),
                                "category", "MEETING",
                                "recurrenceType", "NONE",
                                "reminderOffsetDays", 1
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reminderTargetDate").value(in5Days.minusDays(1).toString()));

        // Create past one-time appointment
        mockMvc.perform(post("/api/important-days")
                        .with(csrf())
                        .cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Old Dentist Visit",
                                "eventDate", pastOneTime.toString(),
                                "category", "APPOINTMENT",
                                "recurrenceType", "NONE"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.past").value(true));

        // Create yearly birthday (recurrence omitted -> defaults to YEARLY, stays upcoming)
        mockMvc.perform(post("/api/important-days")
                        .with(csrf())
                        .cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Sister Birthday",
                                "eventDate", pastYearBirthday.toString(),
                                "category", "BIRTHDAY",
                                "reminderOffsetDays", 2
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.recurrenceType").value("YEARLY"))
                .andExpect(jsonPath("$.past").value(false));

        // Default list excludes past one-time event and sorts chronologically
        MvcResult listRes = mockMvc.perform(get("/api/important-days").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].title").value("Guide Review Meeting"))
                .andExpect(jsonPath("$[1].title").value("OOAD Final Exam"))
                .andExpect(jsonPath("$[2].title").value("Sister Birthday"))
                .andReturn();
        assertThat(listRes.getResponse().getContentAsString()).doesNotContain("Old Dentist Visit");

        // includePast=true shows all 4
        mockMvc.perform(get("/api/important-days").param("includePast", "true").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4));

        // upcoming?limit=2 returns earliest 2
        mockMvc.perform(get("/api/important-days/upcoming").param("limit", "2").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].title").value("Guide Review Meeting"));

        // Update exam
        mockMvc.perform(put("/api/important-days/" + examId)
                        .with(csrf())
                        .cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "OOAD Final Exam (Updated)",
                                "description", "Auditorium",
                                "eventDate", in20Days.toString(),
                                "eventTime", "10:00:00",
                                "category", "EXAM",
                                "recurrenceType", "NONE",
                                "reminderOffsetDays", 3
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("OOAD Final Exam (Updated)"))
                .andExpect(jsonPath("$.reminderTargetDate").value(in20Days.minusDays(3).toString()));

        // Bob cannot see or modify Alice's events
        mockMvc.perform(get("/api/important-days").cookie(bob))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(get("/api/important-days/" + examId).cookie(bob))
                .andExpect(status().isNotFound());

        mockMvc.perform(put("/api/important-days/" + examId)
                        .with(csrf())
                        .cookie(bob)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Tampered",
                                "eventDate", in20Days.toString(),
                                "category", "EXAM"
                        ))))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/important-days/" + examId)
                        .with(csrf())
                        .cookie(bob))
                .andExpect(status().isNotFound());

        // Alice deletes her exam
        mockMvc.perform(delete("/api/important-days/" + examId)
                        .with(csrf())
                        .cookie(alice))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/important-days/" + examId).cookie(alice))
                .andExpect(status().isNotFound());
    }

    @Test
    void aiAssistantExtractsBirthdayAsksConfirmationThenPersistsAndAnswersQueries() throws Exception {
        Cookie alice = registerAndLogin("ev-ai-alice");
        Cookie bob = registerAndLogin("ev-ai-bob");

        MvcResult draftRes = mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "My best friend's birthday is December 25",
                                "preferredLanguage", "auto",
                                "source", "text"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.module").value("IMPORTANT_DAYS"))
                .andExpect(jsonPath("$.moduleReady").value(true))
                .andExpect(jsonPath("$.requiresConfirmation").value(true))
                .andExpect(jsonPath("$.pendingAction.actionType").value("CREATE_EVENT"))
                .andExpect(jsonPath("$.pendingAction.eventCategory").value("BIRTHDAY"))
                .andExpect(jsonPath("$.pendingAction.eventRecurrence").value("YEARLY"))
                .andReturn();

        // Must NOT be saved before confirmation
        mockMvc.perform(get("/api/important-days").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        JsonNode pending = objectMapper.readTree(draftRes.getResponse().getContentAsString()).path("pendingAction");

        // Confirm action
        mockMvc.perform(post("/api/assistant/confirm")
                        .with(csrf())
                        .cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "actionType", pending.path("actionType").asText(),
                                "title", pending.path("title").asText(),
                                "content", pending.path("content").asText(""),
                                "eventCategory", pending.path("eventCategory").asText(),
                                "eventDate", pending.path("eventDate").asText(),
                                "eventRecurrence", pending.path("eventRecurrence").asText(),
                                "reminderOffsetDays", pending.path("reminderOffsetDays").asInt(1)
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.executed").value(true));

        // Now persisted in DB for Alice
        mockMvc.perform(get("/api/important-days").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        // Upcoming events query returns it for Alice (in reply text; MemoryMatch list is reserved for notes)
        MvcResult aliceQuery = mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "What are my upcoming events?",
                                "preferredLanguage", "auto",
                                "source", "voice"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.module").value("IMPORTANT_DAYS"))
                .andExpect(jsonPath("$.intent").value("UPCOMING_EVENTS"))
                .andReturn();
        String aliceReply = objectMapper.readTree(aliceQuery.getResponse().getContentAsString()).path("reply").asText();
        assertThat(aliceReply).contains(pending.path("title").asText()).contains("12-25");

        // Bob must NOT see Alice's event through AI assistant
        MvcResult bobQuery = mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(bob)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "What are my upcoming events?",
                                "preferredLanguage", "auto",
                                "source", "text"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intent").value("UPCOMING_EVENTS"))
                .andReturn();
        String bobReply = objectMapper.readTree(bobQuery.getResponse().getContentAsString()).path("reply").asText();
        assertThat(bobReply).doesNotContain(pending.path("title").asText());
        assertThat(bobReply).contains("don't have any upcoming");
    }
}
