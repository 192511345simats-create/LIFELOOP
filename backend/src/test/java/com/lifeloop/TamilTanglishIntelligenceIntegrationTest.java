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
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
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
class TamilTanglishIntelligenceIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private Cookie registerAndLogin(String prefix) throws Exception {
        String email = prefix + "+" + UUID.randomUUID().toString().substring(0, 8) + "@lifeloop.local";
        String password = "TamilUser#2026!";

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

    private JsonNode send(Cookie cookie, String message) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(cookie)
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

    @Test
    void verifiesAllFourTargetExamplesPlusLinkedReminderAndIsolation() throws Exception {
        Cookie alice = registerAndLogin("tg-alice");
        Cookie bob = registerAndLogin("tg-bob");

        // Example 1: "Naan Rahul ku 2000 rooba kuduthen. Friday remind pannu."
        LocalDate expectedFriday = LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.FRIDAY));
        JsonNode ex1 = send(alice, "Naan Rahul ku 2000 rooba kuduthen. Friday remind pannu.");
        assertThat(ex1.path("detectedLanguage").asText()).isEqualTo("tanglish");
        assertThat(ex1.path("intent").asText()).isEqualTo("CREATE_LENT");
        assertThat(ex1.path("requiresConfirmation").asBoolean()).isTrue();
        assertThat(ex1.path("pendingAction").path("personName").asText()).isEqualTo("Rahul");
        assertThat(ex1.path("pendingAction").path("amount").decimalValue()).isEqualByComparingTo("2000.00");
        assertThat(ex1.path("pendingAction").path("expectedRepaymentDate").asText()).isEqualTo(expectedFriday.toString());
        assertThat(ex1.path("pendingAction").path("reminderFollowUpEnabled").asBoolean()).isTrue();
        assertThat(ex1.path("reply").asText()).contains("save pannava").contains(expectedFriday.toString());

        // Confirm naturally with Tanglish "seri" -> persists BOTH FinancialRecord AND linked Reminder!
        JsonNode confirm1 = send(alice, "seri");
        assertThat(confirm1.path("intent").asText()).isEqualTo("CONFIRMED_CREATE_LENT");
        assertThat(confirm1.path("reply").asText())
                .contains("Save panniten!")
                .contains("2000.00")
                .contains("reminder-um set panniten");

        MvcResult remList = mockMvc.perform(get("/api/reminders").cookie(alice)).andExpect(status().isOk()).andReturn();
        assertThat(remList.getResponse().getContentAsString()).contains("Collect ₹2000.00 from Rahul");

        // Example 2: "Enakku naalaiku morning 9 manikku meeting irukku."
        JsonNode ex2 = send(alice, "Enakku naalaiku morning 9 manikku meeting irukku.");
        assertThat(ex2.path("detectedLanguage").asText()).isEqualTo("tanglish");
        assertThat(ex2.path("intent").asText()).isEqualTo("CREATE_EVENT");
        assertThat(ex2.path("pendingAction").path("title").asText()).isEqualTo("Meeting");
        assertThat(ex2.path("pendingAction").path("eventCategory").asText()).isEqualTo("MEETING");
        assertThat(ex2.path("pendingAction").path("eventDate").asText()).isEqualTo(LocalDate.now().plusDays(1).toString());
        assertThat(ex2.path("pendingAction").path("eventTime").asText()).startsWith("09:00");
        assertThat(ex2.path("requiresConfirmation").asBoolean()).isTrue();
        // Cancel naturally in Tanglish ("vendam")
        JsonNode cancel2 = send(alice, "vendam");
        assertThat(cancel2.path("intent").asText()).isEqualTo("CANCELLED");

        // Example 3: "EB bill monthly 10th date remind pannu."
        LocalDate todayIst = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        YearMonth ym = YearMonth.from(todayIst);
        LocalDate expected10th = ym.atDay(10);
        if (expected10th.isBefore(todayIst)) {
            expected10th = ym.plusMonths(1).atDay(10);
        }
        JsonNode ex3 = send(alice, "EB bill monthly 10th date remind pannu.");
        assertThat(ex3.path("detectedLanguage").asText()).isEqualTo("tanglish");
        assertThat(ex3.path("intent").asText()).isEqualTo("CREATE_REMINDER");
        assertThat(ex3.path("pendingAction").path("title").asText()).isEqualTo("EB bill");
        assertThat(ex3.path("pendingAction").path("reminderCategory").asText()).isEqualTo("BILL");
        assertThat(ex3.path("pendingAction").path("reminderRecurrence").asText()).isEqualTo("MONTHLY");
        assertThat(ex3.path("pendingAction").path("reminderStartDate").asText()).isEqualTo(expected10th.toString());
        assertThat(ex3.path("requiresConfirmation").asBoolean()).isTrue();
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        // Example 4: Save a real My Memory note, then ask "Naan save panna spare key enga irukku?"
        mockMvc.perform(post("/api/notes")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Spare Key Location",
                                "content", "Top shelf inside the blue box near entrance",
                                "category", "GENERAL",
                                "pinned", false,
                                "archived", false
                        ))))
                .andExpect(status().isCreated());

        JsonNode ex4 = send(alice, "Naan save panna spare key enga irukku?");
        assertThat(ex4.path("detectedLanguage").asText()).isEqualTo("tanglish");
        assertThat(ex4.path("intent").asText()).isEqualTo("PERSONAL_SEARCH");
        assertThat(ex4.path("module").asText()).isEqualTo("MY_MEMORY");
        assertThat(ex4.path("reply").asText()).contains("Spare Key Location").contains("blue box");

        // Isolation: Bob MUST NOT see Alice's spare key note
        JsonNode bobEx4 = send(bob, "Naan save panna spare key enga irukku?");
        assertThat(bobEx4.path("reply").asText()).doesNotContain("blue box").doesNotContain("Spare Key Location");
    }

    @Test
    void verifiesTamilScriptVariantsExpensesMultiTurnAndVaultGuard() throws Exception {
        Cookie alice = registerAndLogin("tg-tamil");

        // Tamil-script lending
        JsonNode taLent = send(alice, "ராகுலுக்கு 2000 ரூபாய் கொடுத்தேன்");
        assertThat(taLent.path("detectedLanguage").asText()).isEqualTo("ta-IN");
        assertThat(taLent.path("intent").asText()).isEqualTo("CREATE_LENT");
        assertThat(taLent.path("pendingAction").path("amount").decimalValue()).isEqualByComparingTo("2000.00");
        assertThat(taLent.path("reply").asText()).contains("சேமிக்கவா");
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        // Tamil-script borrowing
        JsonNode taBorrow = send(alice, "குமாரிடம் 5000 ரூபாய் வாங்கினேன்");
        assertThat(taBorrow.path("detectedLanguage").asText()).isEqualTo("ta-IN");
        assertThat(taBorrow.path("intent").asText()).isEqualTo("CREATE_BORROWED");
        assertThat(taBorrow.path("pendingAction").path("amount").decimalValue()).isEqualByComparingTo("5000.00");
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        // Tamil-script Vault security guardrail (never exposes passwords)
        JsonNode taVault = send(alice, "என் கடவுச்சொல் என்ன?");
        assertThat(taVault.path("detectedLanguage").asText()).isEqualTo("ta-IN");
        assertThat(taVault.path("intent").asText()).isEqualTo("VAULT_ACCESS");
        assertThat(taVault.path("sensitive").asBoolean()).isTrue();

        // Tanglish Password Vault guardrail ("password enga irukku" must hit VAULT, NOT search!)
        JsonNode tgVault = send(alice, "En bank password enga irukku?");
        assertThat(tgVault.path("detectedLanguage").asText()).isEqualTo("tanglish");
        assertThat(tgVault.path("intent").asText()).isEqualTo("VAULT_ACCESS");
        assertThat(tgVault.path("sensitive").asBoolean()).isTrue();

        // Tanglish expense + confirmation ("Naan 500 rooba food ku selavu pannen.")
        JsonNode exp = send(alice, "Naan 500 rooba food ku selavu pannen.");
        assertThat(exp.path("detectedLanguage").asText()).isEqualTo("tanglish");
        assertThat(exp.path("intent").asText()).isEqualTo("CREATE_EXPENSE");
        assertThat(exp.path("pendingAction").path("amount").decimalValue()).isEqualByComparingTo("500.00");
        JsonNode expConfirm = send(alice, "seri");
        assertThat(expConfirm.path("intent").asText()).isEqualTo("CONFIRMED_CREATE_EXPENSE");
        assertThat(expConfirm.path("reply").asText()).contains("500.00");

        // Spelling variations & abbreviations: "En friend bday eppo?" -> multi-turn preserves Tanglish!
        JsonNode bdayMissing = send(alice, "En friend bday eppo?");
        assertThat(bdayMissing.path("detectedLanguage").asText()).isEqualTo("tanglish");
        assertThat(bdayMissing.path("intent").asText()).isEqualTo("CREATE_EVENT_MISSING_DATE");
        JsonNode bdayDate = send(alice, "December 25");
        assertThat(bdayDate.path("detectedLanguage").asText()).isEqualTo("tanglish");
        assertThat(bdayDate.path("intent").asText()).isEqualTo("CREATE_EVENT");
        assertThat(bdayDate.path("reply").asText()).contains("save pannava");
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        // Spelling variant + evening time: "nalaiki evening 6 maniku mtg iruku"
        JsonNode mtg = send(alice, "nalaiki evening 6 maniku mtg iruku");
        assertThat(mtg.path("detectedLanguage").asText()).isEqualTo("tanglish");
        assertThat(mtg.path("intent").asText()).isEqualTo("CREATE_EVENT");
        assertThat(mtg.path("pendingAction").path("eventCategory").asText()).isEqualTo("MEETING");
        assertThat(mtg.path("pendingAction").path("eventTime").asText()).startsWith("18:00");
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        // Monthly Tanglish ordinal variant: "Water bill maasam 15aam thethi remind panu"
        JsonNode water = send(alice, "Water bill maasam 15aam thethi remind panu");
        assertThat(water.path("detectedLanguage").asText()).isEqualTo("tanglish");
        assertThat(water.path("intent").asText()).isEqualTo("CREATE_REMINDER");
        assertThat(water.path("pendingAction").path("reminderRecurrence").asText()).isEqualTo("MONTHLY");
        assertThat(water.path("pendingAction").path("reminderStartDate").asText()).endsWith("-15");
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        // Script detection for Hindi, Telugu, Kannada
        assertThat(send(alice, "नमस्ते LIFELOOP").path("detectedLanguage").asText()).isEqualTo("hi-IN");
        assertThat(send(alice, "నమస్కారం LIFELOOP").path("detectedLanguage").asText()).isEqualTo("te-IN");
        assertThat(send(alice, "ನಮಸ್ಕಾರ LIFELOOP").path("detectedLanguage").asText()).isEqualTo("kn-IN");

        // Verify note search in Tamil script ("என் spare key எங்க இருக்கு?")
        mockMvc.perform(post("/api/notes")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Spare Key Note",
                                "content", "Inside kitchen drawer",
                                "category", "GENERAL",
                                "pinned", false,
                                "archived", false
                        ))))
                .andExpect(status().isCreated());
        JsonNode taSearch = send(alice, "என் spare key எங்க இருக்கு?");
        assertThat(taSearch.path("detectedLanguage").asText()).isEqualTo("ta-IN");
        assertThat(taSearch.path("intent").asText()).isEqualTo("PERSONAL_SEARCH");
        assertThat(taSearch.path("reply").asText()).contains("kitchen drawer");
    }

    @Test
    void verifiesIteration2TamilMonthsNumberWordsRelativeDatesMultiActionAndLocalizedConfirms() throws Exception {
        Cookie alice = registerAndLogin("tg-iter2");

        // 1. Tamil month birthday + natural Tamil final confirmation ("ஆம்")
        JsonNode taBday = send(alice, "என் நண்பன் பிறந்தநாள் டிசம்பர் 25");
        assertThat(taBday.path("detectedLanguage").asText()).isEqualTo("ta-IN");
        assertThat(taBday.path("intent").asText()).isEqualTo("CREATE_EVENT");
        assertThat(taBday.path("pendingAction").path("eventDate").asText()).endsWith("-12-25");
        assertThat(taBday.path("pendingAction").path("eventRecurrence").asText()).isEqualTo("YEARLY");
        assertThat(taBday.path("requiresConfirmation").asBoolean()).isTrue();
        JsonNode taBdayConfirmed = send(alice, "ஆம்");
        assertThat(taBdayConfirmed.path("intent").asText()).isEqualTo("CONFIRMED_CREATE_EVENT");
        assertThat(taBdayConfirmed.path("reply").asText()).contains("சேமிக்கப்பட்டது");

        // 2. Tamil number-word lending + linked relative-date reminder ("மூன்று நாட்கள் கழித்து நினைவூட்டு")
        LocalDate expected3Days = LocalDate.now().plusDays(3);
        JsonNode taNumLent = send(alice, "ராகுலுக்கு இரண்டாயிரம் ரூபாய் கொடுத்தேன். மூன்று நாட்கள் கழித்து நினைவூட்டு.");
        assertThat(taNumLent.path("detectedLanguage").asText()).isEqualTo("ta-IN");
        assertThat(taNumLent.path("intent").asText()).isEqualTo("CREATE_LENT");
        assertThat(taNumLent.path("pendingAction").path("amount").decimalValue()).isEqualByComparingTo("2000.00");
        assertThat(taNumLent.path("pendingAction").path("expectedRepaymentDate").asText()).isEqualTo(expected3Days.toString());
        assertThat(taNumLent.path("pendingAction").path("reminderFollowUpEnabled").asBoolean()).isTrue();
        JsonNode taNumConfirm = send(alice, "சரி");
        assertThat(taNumConfirm.path("intent").asText()).isEqualTo("CONFIRMED_CREATE_LENT");
        assertThat(taNumConfirm.path("reply").asText()).contains("சேமிக்கப்பட்டது").contains("நினைவூட்டலும்");

        // Re-sending "சரி" MUST NOT create duplicate records (pending context cleared after confirm!)
        JsonNode dupGuard = send(alice, "சரி");
        assertThat(dupGuard.path("intent").asText()).doesNotContain("CONFIRMED_");

        // 3. Relative Tamil date "அடுத்த மாதம் 10ஆம் தேதி" vs bare vague "அடுத்த மாதம்" (never guesses!)
        JsonNode taNextMonthExact = send(alice, "அடுத்த மாதம் 10ஆம் தேதி மின்சார கட்டணம் செலுத்த வேண்டும்");
        assertThat(taNextMonthExact.path("detectedLanguage").asText()).isEqualTo("ta-IN");
        assertThat(taNextMonthExact.path("intent").asText()).isEqualTo("CREATE_REMINDER");
        assertThat(taNextMonthExact.path("pendingAction").path("reminderStartDate").asText())
                .isEqualTo(YearMonth.now().plusMonths(1).atDay(10).toString());
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        JsonNode taNextMonthVague = send(alice, "அடுத்த மாதம் மின்சார கட்டணம் செலுத்த வேண்டும்");
        assertThat(taNextMonthVague.path("intent").asText()).isEqualTo("CREATE_REMINDER_MISSING_DATE_TIME");
        assertThat(taNextMonthVague.path("requiresConfirmation").asBoolean()).isFalse();
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        // 4. Relative Tamil "நாளை மறுநாள்" & "அடுத்த வாரம்"
        JsonNode dayAfter = send(alice, "நாளை மறுநாள் மருத்துவர் சந்திப்பு");
        assertThat(dayAfter.path("intent").asText()).isEqualTo("CREATE_EVENT");
        assertThat(dayAfter.path("pendingAction").path("eventDate").asText()).isEqualTo(LocalDate.now().plusDays(2).toString());
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        JsonNode nextWeek = send(alice, "அடுத்த வாரம் நினைவூட்டு");
        assertThat(nextWeek.path("intent").asText()).isEqualTo("CREATE_REMINDER");
        assertThat(nextWeek.path("pendingAction").path("reminderStartDate").asText()).isEqualTo(LocalDate.now().plusDays(7).toString());
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        // 5. Colloquial Tanglish variants: kudutha, nyabagam vechuko, marakkama sollu
        JsonNode kudutha = send(alice, "Naan Arun ku 750 rooba kudutha");
        assertThat(kudutha.path("detectedLanguage").asText()).isEqualTo("tanglish");
        assertThat(kudutha.path("intent").asText()).isEqualTo("CREATE_LENT");
        assertThat(kudutha.path("pendingAction").path("amount").decimalValue()).isEqualByComparingTo("750.00");
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        JsonNode noteTg = send(alice, "nyabagam vechuko wifi password paper is in drawer");
        assertThat(noteTg.path("detectedLanguage").asText()).isEqualTo("tanglish");
        // Security check: "password" still triggers Password Vault guardrail rather than saving plaintext note!
        assertThat(noteTg.path("intent").asText()).isEqualTo("VAULT_ACCESS");
        assertThat(noteTg.path("sensitive").asBoolean()).isTrue();

        JsonNode noteTgSafe = send(alice, "nyabagam vechuko bike key is on wall hook");
        assertThat(noteTgSafe.path("intent").asText()).isEqualTo("CREATE_NOTE");
        JsonNode noteTgConfirmed = send(alice, "seri");
        assertThat(noteTgConfirmed.path("intent").asText()).isEqualTo("CONFIRMED_CREATE_NOTE");
        assertThat(noteTgConfirmed.path("reply").asText()).contains("save panniten");

        JsonNode marakkama = send(alice, "Water bill monthly 5th date marakkama sollu");
        assertThat(marakkama.path("detectedLanguage").asText()).isEqualTo("tanglish");
        assertThat(marakkama.path("intent").asText()).isEqualTo("CREATE_REMINDER");
        assertThat(marakkama.path("pendingAction").path("reminderRecurrence").asText()).isEqualTo("MONTHLY");
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        // 6. Ambiguous 3+ chained actions MUST ask clarification instead of guessing!
        JsonNode multiAction = send(alice, "Naan Rahul ku 500 rooba kuduthen, tomorrow birthday meeting irukku, and bike service remind pannu");
        assertThat(multiAction.path("intent").asText()).isEqualTo("CLARIFICATION_MULTI_ACTION");
        assertThat(multiAction.path("requiresConfirmation").asBoolean()).isFalse();
        assertThat(multiAction.path("reply").asText()).contains("neraya actions");
    }

    @Test
    void verifiesFinalTamilDativeAndEventTitleBugFixes() throws Exception {
        Cookie alice = registerAndLogin("tg-bugfix");

        // Bug 1 exact regression: "ராகுலுக்கு 2000 ரூபாய் கொடுத்தேன். வெள்ளிக்கிழமை நினைவூட்டு."
        LocalDate expectedFriday = LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.FRIDAY));
        JsonNode bug1 = send(alice, "ராகுலுக்கு 2000 ரூபாய் கொடுத்தேன். வெள்ளிக்கிழமை நினைவூட்டு.");
        assertThat(bug1.path("detectedLanguage").asText()).isEqualTo("ta-IN");
        assertThat(bug1.path("intent").asText()).isEqualTo("CREATE_LENT");
        assertThat(bug1.path("requiresConfirmation").asBoolean()).isTrue();
        assertThat(bug1.path("pendingAction").path("personName").asText()).isEqualTo("ராகுல்");
        assertThat(bug1.path("pendingAction").path("recordType").asText()).isEqualTo("LENT");
        assertThat(bug1.path("pendingAction").path("amount").decimalValue()).isEqualByComparingTo("2000.00");
        assertThat(bug1.path("pendingAction").path("expectedRepaymentDate").asText()).isEqualTo(expectedFriday.toString());
        assertThat(bug1.path("reply").asText()).contains("ராகுல்-க்கு").doesNotContain("ராகுலு-க்கு");
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        // Similar Tamil names: -வுக்கு preserves "-u", -க்கு strips cleanly, consonant stems restore pulli
        JsonNode babu = send(alice, "பாபுவுக்கு 500 ரூபாய் கொடுத்தேன்");
        assertThat(babu.path("pendingAction").path("personName").asText()).isEqualTo("பாபு");
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        JsonNode arun = send(alice, "அருணுக்கு 1000 ரூபாய் கொடுத்தேன்");
        assertThat(arun.path("pendingAction").path("personName").asText()).isEqualTo("அருண்");
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        JsonNode mani = send(alice, "மணிக்கு 300 ரூபாய் கொடுத்தேன்");
        assertThat(mani.path("pendingAction").path("personName").asText()).isEqualTo("மணி");
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        JsonNode priya = send(alice, "பிரியாவுக்கு 1500 ரூபாய் கொடுத்தேன்");
        assertThat(priya.path("pendingAction").path("personName").asText()).isEqualTo("பிரியா");
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        // Bug 2 exact regression: "என் நண்பன் பிறந்தநாள் டிசம்பர் 25"
        LocalDate expectedDec25 = LocalDate.of(LocalDate.now().getYear(), 12, 25);
        if (expectedDec25.isBefore(LocalDate.now())) {
            expectedDec25 = expectedDec25.plusYears(1);
        }
        JsonNode bug2 = send(alice, "என் நண்பன் பிறந்தநாள் டிசம்பர் 25");
        assertThat(bug2.path("detectedLanguage").asText()).isEqualTo("ta-IN");
        assertThat(bug2.path("intent").asText()).isEqualTo("CREATE_EVENT");
        assertThat(bug2.path("requiresConfirmation").asBoolean()).isTrue();
        assertThat(bug2.path("pendingAction").path("title").asText()).isEqualTo("என் நண்பன் பிறந்தநாள்");
        assertThat(bug2.path("pendingAction").path("eventDate").asText()).isEqualTo(expectedDec25.toString());
        assertThat(bug2.path("pendingAction").path("eventRecurrence").asText()).isEqualTo("YEARLY");
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        // Similar Tamil event title with date cleanly stripped
        JsonNode anniv = send(alice, "என் அண்ணன் திருமண நாள் ஜனவரி 14");
        assertThat(anniv.path("intent").asText()).isEqualTo("CREATE_EVENT");
        assertThat(anniv.path("pendingAction").path("title").asText()).isEqualTo("என் அண்ணன் திருமண நாள்");
        assertThat(anniv.path("pendingAction").path("eventDate").asText()).endsWith("-01-14");
        mockMvc.perform(post("/api/assistant/reset").with(csrf()).cookie(alice)).andExpect(status().isOk());

        // Legitimate title containing standalone Tamil month name MUST NOT lose the month name
        JsonNode keepMonth = send(alice, "டிசம்பர் கொண்டாட்டம் நிகழ்ச்சி");
        assertThat(keepMonth.path("intent").asText()).isEqualTo("CREATE_EVENT_MISSING_DATE");
        assertThat(keepMonth.path("extractedEntities").path("Title").asText()).isEqualTo("டிசம்பர் கொண்டாட்டம் நிகழ்ச்சி");
    }
}
