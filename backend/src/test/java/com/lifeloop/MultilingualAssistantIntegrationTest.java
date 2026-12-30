package com.lifeloop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
class MultilingualAssistantIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private Cookie registerAndLogin(String prefix) throws Exception {
        String email = prefix + "+" + UUID.randomUUID().toString().substring(0, 8) + "@lifeloop.local";
        String password = "MultiLang#2026";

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

    private JsonNode send(Cookie session, String message) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/assistant/message")
                        .with(csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", message,
                                "preferredLanguage", "auto",
                                "source", "text"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private void reset(Cookie session) throws Exception {
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(session))
                .andExpect(status().isOk());
    }

    @Test
    void verifiesAllSixMultilingualExamplesAndLocalizedConfirmations() throws Exception {
        Cookie session = registerAndLogin("ml-examples");

        // 1. "Enakku naalaiku meeting irukku." -> Tanglish reply + tomorrow + MEETING
        JsonNode r1 = send(session, "Enakku naalaiku meeting irukku.");
        assertThat(r1.path("detectedLanguage").asText()).isEqualTo("tanglish");
        assertThat(r1.path("intent").asText()).isEqualTo("CREATE_EVENT");
        assertThat(r1.path("requiresConfirmation").asBoolean()).isTrue();
        assertThat(r1.path("pendingAction").path("title").asText()).isEqualTo("Meeting");
        assertThat(r1.path("pendingAction").path("eventCategory").asText()).isEqualTo("MEETING");
        assertThat(r1.path("pendingAction").path("eventDate").asText()).isEqualTo(LocalDate.now().plusDays(1).toString());
        assertThat(r1.path("reply").asText()).contains("save pannava");
        reset(session);

        // 2. "Naan Rahul kitta 2000 rooba vaangunen." -> Tanglish CREATE_BORROWED
        JsonNode r2 = send(session, "Naan Rahul kitta 2000 rooba vaangunen.");
        assertThat(r2.path("detectedLanguage").asText()).isEqualTo("tanglish");
        assertThat(r2.path("intent").asText()).isEqualTo("CREATE_BORROWED");
        assertThat(r2.path("requiresConfirmation").asBoolean()).isTrue();
        assertThat(r2.path("pendingAction").path("personName").asText()).isEqualTo("Rahul");
        assertThat(r2.path("pendingAction").path("amount").decimalValue()).isEqualByComparingTo("2000.00");
        assertThat(r2.path("reply").asText()).contains("Rahul").contains("2000.00").contains("save pannava");
        reset(session);

        // 3. "EB bill monthly remind pannu." -> Tanglish CREATE_REMINDER (MONTHLY, BILL)
        JsonNode r3 = send(session, "EB bill monthly remind pannu.");
        assertThat(r3.path("detectedLanguage").asText()).isEqualTo("tanglish");
        assertThat(r3.path("intent").asText()).isEqualTo("CREATE_REMINDER");
        assertThat(r3.path("requiresConfirmation").asBoolean()).isTrue();
        assertThat(r3.path("pendingAction").path("title").asText()).isEqualTo("EB bill");
        assertThat(r3.path("pendingAction").path("reminderRecurrence").asText()).isEqualTo("MONTHLY");
        assertThat(r3.path("pendingAction").path("reminderCategory").asText()).isEqualTo("BILL");
        assertThat(r3.path("reply").asText()).contains("schedule pannava");
        reset(session);

        // 4. "En friend birthday December 25." -> Tanglish CREATE_EVENT (BIRTHDAY, YEARLY)
        JsonNode r4 = send(session, "En friend birthday December 25.");
        assertThat(r4.path("detectedLanguage").asText()).isEqualTo("tanglish");
        assertThat(r4.path("intent").asText()).isEqualTo("CREATE_EVENT");
        assertThat(r4.path("requiresConfirmation").asBoolean()).isTrue();
        assertThat(r4.path("pendingAction").path("eventCategory").asText()).isEqualTo("BIRTHDAY");
        assertThat(r4.path("pendingAction").path("eventRecurrence").asText()).isEqualTo("YEARLY");
        assertThat(r4.path("pendingAction").path("title").asText()).isEqualTo("Friend Birthday");
        assertThat(r4.path("pendingAction").path("eventDate").asText()).endsWith("-12-25");
        assertThat(r4.path("reply").asText()).contains("ovvoru varushamum").contains("save pannava");
        reset(session);

        // 5. "இந்த மாதம் மின்சார கட்டணம் செலுத்த வேண்டும்." -> Tamil script slot-fill + multi-turn language preserved!
        JsonNode r5 = send(session, "இந்த மாதம் மின்சார கட்டணம் செலுத்த வேண்டும்.");
        assertThat(r5.path("detectedLanguage").asText()).isEqualTo("ta-IN");
        assertThat(r5.path("module").asText()).isEqualTo("REMINDERS");
        assertThat(r5.path("missingSlot").asText()).isEqualTo("date_time");
        assertThat(r5.path("requiresConfirmation").asBoolean()).isFalse();
        assertThat(r5.path("reply").asText()).contains("மின்சார கட்டணம்").contains("நினைவூட்ட");

        // Follow-up with neutral ISO date MUST preserve Tamil script reply!
        JsonNode r5Follow = send(session, "2027-01-05");
        assertThat(r5Follow.path("detectedLanguage").asText()).isEqualTo("ta-IN");
        assertThat(r5Follow.path("requiresConfirmation").asBoolean()).isTrue();
        assertThat(r5Follow.path("pendingAction").path("reminderStartDate").asText()).isEqualTo("2027-01-05");
        assertThat(r5Follow.path("reply").asText()).contains("சேமிக்கலாமா");
        reset(session);

        // 6. "Remind me to pay rent next month." -> English, does NOT guess a day (asks specific date)
        JsonNode r6 = send(session, "Remind me to pay rent next month.");
        assertThat(r6.path("detectedLanguage").asText()).isEqualTo("en-IN");
        assertThat(r6.path("module").asText()).isEqualTo("REMINDERS");
        assertThat(r6.path("missingSlot").asText()).isEqualTo("date_time");
        assertThat(r6.path("requiresConfirmation").asBoolean()).isFalse();
        assertThat(r6.path("reply").asText()).containsIgnoringCase("specific date");
    }

    @Test
    void handlesSpellingVariationsAndPreservesTanglishAcrossMultiTurn() throws Exception {
        Cookie session = registerAndLogin("ml-variants");

        // Alternate spelling: "koduthen" + "ruba" + "nalaiku"
        JsonNode lentVar = send(session, "Nan Kumar-ku 500 ruba koduthen");
        assertThat(lentVar.path("detectedLanguage").asText()).isEqualTo("tanglish");
        assertThat(lentVar.path("intent").asText()).isEqualTo("CREATE_LENT");
        assertThat(lentVar.path("pendingAction").path("personName").asText()).isEqualTo("Kumar");
        assertThat(lentVar.path("pendingAction").path("amount").decimalValue()).isEqualByComparingTo("500.00");
        assertThat(lentVar.path("reply").asText()).contains("save pannava");
        reset(session);

        // Alternate spelling: "vanginen" (borrowed)
        JsonNode borVar = send(session, "Karthik kitta 1200 rs vanginen");
        assertThat(borVar.path("detectedLanguage").asText()).isEqualTo("tanglish");
        assertThat(borVar.path("intent").asText()).isEqualTo("CREATE_BORROWED");
        assertThat(borVar.path("pendingAction").path("personName").asText()).isEqualTo("Karthik");
        assertThat(borVar.path("pendingAction").path("amount").decimalValue()).isEqualByComparingTo("1200.00");
        reset(session);

        // Alternate spelling: "nalaki" event without date? No, "nalaki" maps to tomorrow!
        JsonNode evVar = send(session, "Enaku nalaki exam iruku");
        assertThat(evVar.path("detectedLanguage").asText()).isEqualTo("tanglish");
        assertThat(evVar.path("pendingAction").path("eventCategory").asText()).isEqualTo("EXAM");
        assertThat(evVar.path("pendingAction").path("eventDate").asText()).isEqualTo(LocalDate.now().plusDays(1).toString());
        reset(session);

        // Multi-turn Tanglish event missing date -> neutral date reply keeps Tanglish!
        JsonNode evAsk = send(session, "Ennoda akka birthday save pannu");
        assertThat(evAsk.path("detectedLanguage").asText()).isEqualTo("tanglish");
        // Cancel reply must also stay Tanglish
        JsonNode evCancel = send(session, "cancel");
        assertThat(evCancel.path("detectedLanguage").asText()).isEqualTo("tanglish");
        assertThat(evCancel.path("intent").asText()).isEqualTo("CANCELLED");
    }
}
