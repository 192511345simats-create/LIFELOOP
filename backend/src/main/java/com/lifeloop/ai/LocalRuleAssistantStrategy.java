package com.lifeloop.ai;

import com.lifeloop.ai.AssistantDtos.*;
import com.lifeloop.ai.ConversationContextStore.ClarificationOption;
import com.lifeloop.ai.ConversationContextStore.SlotDraft;
import com.lifeloop.ai.ConversationContextStore.UserConversationState;
import com.lifeloop.ai.PersonalMemorySearchService.SearchOutcome;
import com.lifeloop.audit.AuditDomainEvent;
import com.lifeloop.document.DocumentDtos.DocumentResponse;
import com.lifeloop.document.DocumentService;
import com.lifeloop.dto.NoteDtos.NoteResponse;
import com.lifeloop.enums.AuditAction;
import com.lifeloop.enums.DocumentCategory;
import com.lifeloop.enums.EventCategory;
import com.lifeloop.enums.EventRecurrence;
import com.lifeloop.enums.FinancialRecordType;
import com.lifeloop.enums.FinancialStatus;
import com.lifeloop.enums.NoteCategory;
import com.lifeloop.enums.ReminderCategory;
import com.lifeloop.enums.ReminderRecurrence;
import com.lifeloop.events.ImportantDayDtos.ImportantDayResponse;
import com.lifeloop.events.ImportantDayService;
import com.lifeloop.family.FamilyDtos.SharedReminderResponse;
import com.lifeloop.family.FamilyService;
import com.lifeloop.household.HouseholdDtos.AssetResponse;
import com.lifeloop.household.HouseholdDtos.HouseholdItemResponse;
import com.lifeloop.household.HouseholdDtos.RepairResponse;
import com.lifeloop.household.HouseholdService;
import com.lifeloop.money.MoneyDtos.FinancialRecordResponse;
import com.lifeloop.money.MoneyDtos.MoneyFilter;
import com.lifeloop.money.MoneyDtos.MoneySummaryResponse;
import com.lifeloop.money.MoneyService;
import com.lifeloop.reminder.ReminderDtos.OccurrenceResponse;
import com.lifeloop.reminder.ReminderDtos.ReminderDashboardResponse;
import com.lifeloop.reminder.ReminderService;
import com.lifeloop.service.NoteService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Month;
import java.time.Year;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * Local deterministic fallback implementation of AssistantStrategy.
 * Runs 100% locally with zero paid API keys. Reuses NoteService and MoneyService
 * for live MySQL operations (always requiring explicit confirmation before saving).
 */
@Service
public class LocalRuleAssistantStrategy implements AssistantStrategy {

    private static final Pattern SAVE_DOCUMENT_PATTERN = Pattern.compile(
            "^(?:please\\s+)?(?:save|store|upload|file|keep|tag|categorize|classify)\\s+(?:this\\s+|the\\s+|my\\s+)?(?:document|file|pdf|image|photo|scan|receipt|bill|invoice)\\s+(?:as|under|into|in)\\s+(?:an?\\s+|the\\s+|my\\s+)?(.+?)[.!?\\s]*$",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern REMEMBER_PREFIX = Pattern.compile(
            "^(?:please\\s+)?(?:remember(?:\\s+that|\\s+this)?|save(?:\\s+a)?\\s+note(?:\\s+that|\\s+saying)?|note(?:\\s+that)?|add\\s+(?:a\\s+)?note(?:\\s+that)?|nyabagam\\s+(?:vechuko|vechiko|vai)|save\\s+pannu)\\s*[:,-]?\\s*(.+)$",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern LENT_PATTERN = Pattern.compile(
            "(?:i\\s+)?(?:lent|gave|lend)\\s+([a-zA-Z][a-zA-Z\\s]{0,30}?)\\s+(?:rs\\.?|inr|₹)?\\s*([0-9]+(?:\\.[0-9]{1,2})?)\\s*(?:rupees|rs\\.?|inr)?",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern TANGLISH_LENT_PATTERN = Pattern.compile(
            "(?:naan\\s+|nan\\s+)?([a-zA-Z][a-zA-Z\\s]{0,25}?)[\\s-]?(?:ku|kku|kitta)\\s+(?:rs\\.?|inr|₹)?\\s*([0-9]+(?:\\.[0-9]{1,2})?)\\s*(?:rupees|rooba|roobai|ruba|ruva|rs\\.?|inr)?\\s+(?:kuduthen|kuduthan|kudutha|kodutha|kudthan|koduthen|koduthan|kuduthuten|koduthuten|lent|gave)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern TANGLISH_BORROWED_PATTERN = Pattern.compile(
            "(?:naan\\s+|nan\\s+)?([a-zA-Z][a-zA-Z\\s]{0,25}?)[\\s-]?(?:kitta|kittendhu|kitterundhu)\\s+(?:rs\\.?|inr|₹)?\\s*([0-9]+(?:\\.[0-9]{1,2})?)\\s*(?:rupees|rooba|roobai|ruba|ruva|rs\\.?|inr)?\\s+(?:vaangunen|vaanginen|vanginen|vangunen|vaangiten|vangiten|borrowed|took)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern TAMIL_LENT_PATTERN = Pattern.compile(
            "([\\u0B80-\\u0BFFa-zA-Z]+)\\s+(?:rs\\.?|inr|₹)?\\s*([0-9]+(?:\\.[0-9]{1,2})?|" + TamilNlpUtils.getTamilNumberRegex() + "(?:\\s+(?:" + TamilNlpUtils.getTamilNumberRegex() + "))?)\\s*(?:ரூபாய்|ரூ|rooba|rs\\.?|inr)?\\s+(?:கொடுத்தேன்|கடன்\\s*கொடுத்தேன்)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern TAMIL_BORROWED_PATTERN = Pattern.compile(
            "([\\u0B80-\\u0BFFa-zA-Z]+?)(?:டம்|இடம்|இடமிருந்து|கிட்ட)\\s+(?:rs\\.?|inr|₹)?\\s*([0-9]+(?:\\.[0-9]{1,2})?|" + TamilNlpUtils.getTamilNumberRegex() + "(?:\\s+(?:" + TamilNlpUtils.getTamilNumberRegex() + "))?)\\s*(?:ரூபாய்|ரூ|rooba|rs\\.?|inr)?\\s+(?:வாங்கினேன்|கடன்\\s*வாங்கினேன்)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern EXPENSE_EN_PATTERN = Pattern.compile(
            "(?:i\\s+)?(?:spent|paid)\\s+(?:rs\\.?|inr|₹)?\\s*([0-9]+(?:\\.[0-9]{1,2})?)\\s*(?:rupees|rs\\.?|inr)?\\s+(?:on|for)\\s+([a-zA-Z][a-zA-Z0-9\\s]{1,40}?)(?:[.!?]|\\s+(?:today|yesterday|nethu)|$)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern EXPENSE_TANGLISH_PATTERN = Pattern.compile(
            "(?:naan\\s+|nan\\s+)?(?:rs\\.?|inr|₹)?\\s*([0-9]+(?:\\.[0-9]{1,2})?)\\s*(?:rupees|rooba|roobai|ruba|ruva|rs\\.?|inr)?\\s+([a-zA-Z][a-zA-Z0-9\\s]{1,35}?)[\\s-]?(?:ku|kku)\\s+(?:selavu|spend)\\s+(?:pannen|panniten|aachu)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern TANGLISH_RETURNED_PATTERN = Pattern.compile(
            "([a-zA-Z][a-zA-Z\\s]{0,25}?)\\s+(?:rs\\.?|inr|₹)?\\s*([0-9]+(?:\\.[0-9]{1,2})?)\\s*(?:rupees|rooba|roobai|ruba|ruva|rs\\.?|inr)?\\s+(?:thiruppi\\s+(?:kuduthan|kuduthuta|kuduthanga|koduthan|thandan)|return\\s+pannitan)",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern BORROWED_PATTERN = Pattern.compile(
            "(?:i\\s+)?(?:borrowed|took)\\s+(?:rs\\.?|inr|₹)?\\s*([0-9]+(?:\\.[0-9]{1,2})?)\\s*(?:rupees|rs\\.?|inr)?\\s+(?:from)\\s+([a-zA-Z][a-zA-Z\\s]{0,30})",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern RETURNED_PATTERN = Pattern.compile(
            "([a-zA-Z][a-zA-Z\\s]{0,30}?)\\s+(?:returned|paid\\s+back|gave\\s+back|repaid)\\s+(?:me\\s+)?(?:rs\\.?|inr|₹)?\\s*([0-9]+(?:\\.[0-9]{1,2})?)\\s*(?:rupees|rs\\.?|inr)?",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern MONTH_DAY_PATTERN = Pattern.compile(
            "\\b(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\s+(\\d{1,2})(?:st|nd|rd|th)?(?:[,\\s]+(\\d{4}))?\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern DAY_MONTH_PATTERN = Pattern.compile(
            "\\b(\\d{1,2})(?:st|nd|rd|th)?\\s+(?:of\\s+)?(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)(?:[,\\s]+(\\d{4}))?\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern ISO_DATE_PATTERN = Pattern.compile("\\b(\\d{4}-\\d{2}-\\d{2})\\b");
    private static final Pattern TIME_PATTERN = Pattern.compile("\\bat\\s+(\\d{1,2}):(\\d{2})(?:\\s*(am|pm))?\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern SIMPLE_AMPM_TIME_PATTERN = Pattern.compile("\\b(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern TANGLISH_TIME_PATTERN = Pattern.compile(
            "(?:(morning|kaalaila|kalaila|kaalai|afternoon|madhiyam|evening|saayangalam|maalaikku|night|raathiri|காலை|மதியம்|மாலை|இரவு)\\s+)?(\\d{1,2})(?::(\\d{2}))?\\s*(?:manikku|maniku|mani|மணிக்கு|மணி)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern OFFSET_DAYS_PATTERN = Pattern.compile("(\\d{1,3})\\s+days?\\s+before", Pattern.CASE_INSENSITIVE);
    private static final Pattern OFFSET_WEEKS_PATTERN = Pattern.compile("(\\d{1,2})\\s+weeks?\\s+before", Pattern.CASE_INSENSITIVE);
    private static final Pattern DAY_OF_MONTH_PATTERN = Pattern.compile(
            "\\b(?:on\\s+the\\s+)?(\\d{1,2})(?:st|nd|rd|th)?\\s+(?:of\\s+)?(?:every|each)\\s+month\\b"
                    + "|\\bevery\\s+month\\s+(?:on\\s+(?:the\\s+)?)?(\\d{1,2})(?:st|nd|rd|th)?(?:\\s+date)?\\b"
                    + "|\\bmonthly\\s+(?:on\\s+(?:the\\s+)?)?(\\d{1,2})(?:st|nd|rd|th)?(?:\\s+date)?\\b"
                    + "|\\b(?:maasam|masam|ovvoru\\s+maasamum)\\s+(\\d{1,2})(?:aam|am|th|st|nd|rd)?\\s*(?:thethi|thedhi|date)?\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern STANDALONE_WEEKDAY_PATTERN = Pattern.compile(
            "\\b(?:on\\s+|next\\s+|this\\s+)?(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern EVERY_N_PATTERN = Pattern.compile("\\bevery\\s+(\\d{1,3})\\s+(day|days|week|weeks|month|months|year|years)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern LENT_NO_AMOUNT_PATTERN = Pattern.compile("(?:i\\s+)?(?:lent|gave)\\s+(?:money\\s+)?(?:to\\s+)?([a-zA-Z][a-zA-Z\\s]{1,25})", Pattern.CASE_INSENSITIVE);
    private static final Pattern AMOUNT_ONLY_PATTERN = Pattern.compile("(?:rs\\.?|inr|₹)?\\s*([0-9]+(?:\\.[0-9]{1,2})?)\\s*(?:rupees|rs\\.?|inr)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern NEXT_WEEKDAY_PATTERN = Pattern.compile("\\bnext\\s+(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern AFFIRM_PATTERN = Pattern.compile("^(?:yes|yeah|yep|yup|confirm|save\\s+it|go\\s+ahead|do\\s+it|ok(?:ay)?|sure|seri|sari|aama|aamam|kandippa|haan|haa|avunu|howdu|ஆம்|ஆமா|சரி|சேமி|ஓகே)[!.,\\s]*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern OPTION_SELECTION_PATTERN = Pattern.compile("^(?:option\\s+|number\\s+|#|no\\.?\\s*)?(-?\\d{1,4})[.)!\\s]*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern CANCEL_PATTERN = Pattern.compile("^(?:no|nope|cancel|stop|never\\s*mind|forget\\s+it|don'?t\\s+save|discard|illa|illai|vendam|vendaam|nahi|ledu|beda|இல்லை|வேண்டாம்|ரத்து|நிறுத்து)[!.,\\s]*$", Pattern.CASE_INSENSITIVE);

    private static final Map<String, Month> MONTH_MAP = Map.ofEntries(
            Map.entry("jan", Month.JANUARY), Map.entry("january", Month.JANUARY),
            Map.entry("feb", Month.FEBRUARY), Map.entry("february", Month.FEBRUARY),
            Map.entry("mar", Month.MARCH), Map.entry("march", Month.MARCH),
            Map.entry("apr", Month.APRIL), Map.entry("april", Month.APRIL),
            Map.entry("may", Month.MAY),
            Map.entry("jun", Month.JUNE), Map.entry("june", Month.JUNE),
            Map.entry("jul", Month.JULY), Map.entry("july", Month.JULY),
            Map.entry("aug", Month.AUGUST), Map.entry("august", Month.AUGUST),
            Map.entry("sep", Month.SEPTEMBER), Map.entry("sept", Month.SEPTEMBER), Map.entry("september", Month.SEPTEMBER),
            Map.entry("oct", Month.OCTOBER), Map.entry("october", Month.OCTOBER),
            Map.entry("nov", Month.NOVEMBER), Map.entry("november", Month.NOVEMBER),
            Map.entry("dec", Month.DECEMBER), Map.entry("december", Month.DECEMBER)
    );

    private final LanguageDetector languageDetector;
    private final NoteService noteService;
    private final MoneyService moneyService;
    private final DocumentService documentService;
    private final ImportantDayService importantDayService;
    private final ReminderService reminderService;
    private final HouseholdService householdService;
    private final FamilyService familyService;
    private final ConversationContextStore contextStore;
    private final AssistantActionExecutor actionExecutor;
    private final PersonalMemorySearchService personalSearchService;
    private final ApplicationEventPublisher eventPublisher;

    public LocalRuleAssistantStrategy(
            LanguageDetector languageDetector,
            NoteService noteService,
            MoneyService moneyService,
            DocumentService documentService,
            ImportantDayService importantDayService,
            ReminderService reminderService,
            HouseholdService householdService,
            FamilyService familyService,
            ConversationContextStore contextStore,
            AssistantActionExecutor actionExecutor,
            PersonalMemorySearchService personalSearchService,
            ApplicationEventPublisher eventPublisher
    ) {
        this.languageDetector = languageDetector;
        this.noteService = noteService;
        this.moneyService = moneyService;
        this.documentService = documentService;
        this.importantDayService = importantDayService;
        this.reminderService = reminderService;
        this.householdService = householdService;
        this.familyService = familyService;
        this.contextStore = contextStore;
        this.actionExecutor = actionExecutor;
        this.personalSearchService = personalSearchService;
        this.eventPublisher = eventPublisher;
    }

    @Override
    public AssistantMessageResponse processMessage(Long userId, AssistantMessageRequest request, String ipAddress) {
        String raw = request.message() == null ? "" : request.message().trim();
        UserConversationState activeState = contextStore.getActive(userId);
        String activeLang = activeState != null ? activeState.language() : null;
        String lang = languageDetector.detectWithContext(raw, request.preferredLanguage(), activeLang);
        String lower = raw.toLowerCase(Locale.ROOT);

        if (raw.isBlank()) {
            String reply = localized(lang,
                    "Hey! I'm listening. What can I do for you?",
                    "ஹே! நான் கேட்கிறேன். என்ன உதவி வேண்டும்?",
                    "Hey! Solunga, naan ketkuren. Enna help venum?",
                    "हे! मैं सुन रहा हूँ। मैं आपकी क्या मदद कर सकता हूँ?",
                    "హే! నేను వింటున్నాను. నేను మీకు ఏమి సహాయం చేయగలను?",
                    "ಹೇ! ನಾನು ಕೇಳುತ್ತಿದ್ದೇನೆ. ನಾನು ನಿಮಗೆ ಏನು ಸಹಾಯ ಮಾಡಬಹುದು?"
            );
            return new AssistantMessageResponse(reply, reply, lang, "GREETING", "ASSISTANT", "/assistant", true, false, false, null, List.of());
        }

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.ASSISTANT_QUERY, "Assistant", null, ipAddress,
                "source=" + sanitize(request.source()) + ", lang=" + lang
        ));

        // 0. Handle conversational confirmation / cancellation / multi-turn slot filling FIRST
        AssistantMessageResponse followUpReply = tryHandleActiveConversation(userId, raw, lower, lang, ipAddress);
        if (followUpReply != null) {
            return followUpReply;
        }

        // 0b. Natural greeting handling ("Hello LIFELOOP", "Hi", "Vanakkam", "Namaste", etc.)
        if (lower.matches("^(?:hi|hello|hey|hai|vanakkam|namaste|namaskaram|namaskara|good\\s+(?:morning|afternoon|evening))(?:\\s+lifeloop|\\s+life\\s*loop)?[!.,\\s]*$")) {
            String reply = localized(lang,
                    "Hello! I'm LIFELOOP, your personal companion. I can help you with My Memory, Money Management, Important Days, Recurring Reminders, and finding Documents (while keeping Password Vault strictly protected). What can I do for you?",
                    "வணக்கம்! நான் LIFELOOP. My Memory, பணக் கணக்கு, முக்கிய நாட்கள், நினைவூட்டல்கள் மற்றும் ஆவணங்களைத் தேட உதவ முடியும். என்ன உதவி வேண்டும்?",
                    "Vanakkam! Naan LIFELOOP. Notes, Money, Important Days, Reminders & Documents metadata ellam help panna mudiyum. Enna help venum?",
                    "नमस्ते! मैं LIFELOOP हूँ। मैं My Memory, Money, Important Days, Reminders और Documents खोजने में मदद कर सकता हूँ। बताइए क्या करूँ?",
                    "నమస్కారం! నేను LIFELOOP. నేను My Memory, Money, Important Days, Reminders మరియు Documents లో సహాయపడగలను.",
                    "ನಮಸ್ಕಾರ! ನಾನು LIFELOOP. ನಾನು My Memory, Money, Important Days, Reminders ಮತ್ತು Documents ನಲ್ಲಿ ಸಹಾಯ ಮಾಡಬಲ್ಲೆ."
            );
            return new AssistantMessageResponse(reply, reply, lang, "GREETING", "ASSISTANT", "/assistant", true, false, false, null, List.of());
        }

        // 0c. Cross-module Daily Briefing / summary ("What do I have coming up?", "Daily briefing", "Summary of my day")
        if (containsAny(lower, "daily briefing", "summary of my day", "what do i have today", "what's coming up", "what do i have coming up", "my day summary", "catch me up")) {
            return buildDailyBriefing(userId, lang);
        }

        // 1. Password Vault — strict security guardrail (never read/speak passwords via voice)
        if (containsAny(lower, "password", "vault", "credential", "login detail", "pin code", "otp", "passcode", "கடவுச்சொல்", "पासवर्ड", "పాస్‌వర్డ్", "ಪಾಸ್‌ವರ್ಡ್")) {
            String reply = localized(lang,
                    "For your security, I can never speak or reveal passwords aloud. Please open Password Vault and re-authenticate to view or save credentials securely.",
                    "பாதுகாப்பு காரணமாக கடவுச்சொற்களை நான் குரலாக வாசிக்க முடியாது. Password Vault-ஐ திறந்து பாதுகாப்பாகப் பாருங்கள்.",
                    "Security kaaga password-a naan sathamaga solla maaten. Password Vault open panni re-authenticate pannitu paathukonga.",
                    "आपकी सुरक्षा के लिए मैं पासवर्ड बोलकर नहीं बता सकता। कृपया Password Vault खोलकर सुरक्षित रूप से देखें।",
                    "మీ భద్రత కోసం నేను పాస్‌వర్డ్‌లను చదివి చెప్పలేను. దయచేసి Password Vault తెరిచి చూడండి.",
                    "ನಿಮ್ಮ ಭದ್ರತೆಗಾಗಿ ನಾನು ಪಾಸ್‌ವರ್ಡ್‌ಗಳನ್ನು ಓದಿ ಹೇಳಲು ಸಾಧ್ಯವಿಲ್ಲ. ದಯವಿಟ್ಟು Password Vault ತೆರೆದು ನೋಡಿ."
            );
            return new AssistantMessageResponse(reply, reply, lang, "VAULT_ACCESS", "PASSWORD_VAULT", "/vault", false, true, false, null, List.of());
        }

        // 2. Context-aware personal search across My Memory, Documents (metadata only), Money, Important Days & Reminders
        if (containsAny(lower, "where did i save", "find my note", "show my notes", "search memory", "what did i note", "my notes", "enna note", "notes kaattu", "enga irukku", "enga iruku", "yenga irukku", "yenga iruku", "enga vachiruken", "enga vecha", "எங்க இருக்கு", "எங்கே இருக்கு", "எங்கே இருக்கிறது")) {
            // Keep explicit note-only queries focused on MY_MEMORY; route broader "where did I save my X?" across ALL modules!
            boolean explicitlyNotesOnly = containsAny(lower, "note", "notes", "memory");
            if (!explicitlyNotesOnly) {
                return runPersonalSearch(userId, raw, lang);
            }
            List<NoteResponse> notes = noteService.listMyNotes(userId);
            String keyword = extractSearchKeyword(lower);
            List<MemoryMatch> matches = notes.stream()
                    .filter(n -> keyword.isBlank()
                            || n.title().toLowerCase(Locale.ROOT).contains(keyword)
                            || n.content().toLowerCase(Locale.ROOT).contains(keyword))
                    .limit(5)
                    .map(n -> new MemoryMatch(
                            n.id(),
                            n.title(),
                            n.category() == NoteCategory.PRIVATE
                                    ? "[Private note — open My Memory to view securely]"
                                    : (n.content().length() > 100 ? n.content().substring(0, 100) + "…" : n.content()),
                            n.category()
                    ))
                    .toList();

            if (matches.isEmpty()) {
                String reply = localized(lang,
                        "I couldn't find any saved notes matching that in My Memory yet.",
                        "அதற்குப் பொருந்திய குறிப்புகள் எதுவும் My Memory-இல் இல்லை.",
                        "Adhuku match aagura notes edhuvum My Memory-la illa.",
                        "My Memory में इससे जुड़ा कोई नोट नहीं मिला।",
                        "My Memoryలో దానికి సరిపోయే గమనికలు ఏవీ కనిపించలేదు.",
                        "My Memory ನಲ್ಲಿ ಅದಕ್ಕೆ ಹೊಂದಿಕೆಯಾಗುವ ಯಾವುದೇ ಟಿಪ್ಪಣಿಗಳು ಸಿಗಲಿಲ್ಲ."
                );
                return new AssistantMessageResponse(reply, reply, lang, "SEARCH_MEMORY", "MY_MEMORY", "/memory", true, false, false, null, List.of());
            }

            boolean anyPrivate = matches.stream().anyMatch(m -> m.category() == NoteCategory.PRIVATE);
            String reply = "I found " + matches.size() + (matches.size() == 1 ? " saved note" : " saved notes") + " in My Memory.";
            return new AssistantMessageResponse(reply, reply, lang, "SEARCH_MEMORY", "MY_MEMORY", "/memory", true, anyPrivate, false, null, matches);
        }

        // 2b. Broad cross-module personal search questions (amounts, dates, names, expiry, pending bills)
        if (isCrossModuleSearchQuery(lower)) {
            return runPersonalSearch(userId, raw, lang);
        }

        // 2c. Voice-to-Action: Save / categorize a document (route to Secure Documents upload with confirmation — never fake-save!)
        Matcher saveDocMatcher = SAVE_DOCUMENT_PATTERN.matcher(raw);
        if (saveDocMatcher.matches()) {
            return buildPrepareDocumentUploadResponse(userId, raw, saveDocMatcher.group(1).trim(), lang);
        }

        // 2d. Multi-action ambiguity guard: if 3+ distinct domains appear in one message, ask clarification instead of guessing!
        if (countActionDomains(raw, lower) >= 3) {
            String clarify = localized(lang,
                    "That message has several actions combined. Please tell me which one you'd like to save first (for example, the money record, event, note, or reminder).",
                    "இந்தச் செய்தியில் பல செயல்கள் ஒன்றாக உள்ளன. முதலில் எதைச் சேமிக்க வேண்டும் என்று சொல்லுங்கள் (பணக் கணக்கு, நிகழ்வு, குறிப்பு, அல்லது நினைவூட்டல்).",
                    "Indha message-la neraya actions onna irukku. First edha save pannanum-nu sollunga (money, event, note, illa reminder)?",
                    "इस संदेश में कई काम एक साथ हैं। कृपया बताएं कि पहले कौन सा सहेजना है।",
                    "ఈ సందేశంలో అనేక పనులు ఉన్నాయి. ముందుగా ఏది సేవ్ చేయాలో చెప్పండి.",
                    "ಈ ಸಂದೇಶದಲ್ಲಿ ಹಲವು ಕೆಲಸಗಳಿವೆ. ಮೊದಲು ಯಾವುದನ್ನು ಉಳಿಸಬೇಕು ಎಂದು ತಿಳಿಸಿ."
            );
            return new AssistantMessageResponse(
                    clarify, clarify, lang, "CLARIFICATION_MULTI_ACTION", "ASSISTANT", "/assistant",
                    true, false, false, null, List.of(), "local", false, null, "action", Map.of()
            );
        }

        // 3. Create / Save Note in My Memory (LIVE MySQL — requires explicit confirmation!)
        Matcher rememberMatcher = REMEMBER_PREFIX.matcher(raw);
        if (rememberMatcher.matches() || containsAny(lower, "remember this", "don't let me forget", "keep in mind", "save this", "add note", "make a note", "nyabagam", "save pannu")) {
            String noteContent = rememberMatcher.matches() ? rememberMatcher.group(1).trim() : raw;
            String strippedBare = lower.replaceAll("[^a-z\\s]", "").trim();
            if (strippedBare.matches("^(?:please\\s+)?(?:remember\\s+this|save\\s+this|add\\s+note|make\\s+a\\s+note|save\\s+a\\s+note|note\\s+this)$")) {
                contextStore.putSlotFilling(userId, new SlotDraft(
                        "CREATE_NOTE", "content", raw, null, null, null, null,
                        null, null, null, null, null, null, null, null
                ));
                String reply = "Sure! What would you like me to save to My Memory?";
                return slotFillResponse(reply, lang, "CREATE_NOTE", "MY_MEMORY", "/memory", "content", Map.of());
            }
            return buildNoteConfirmationResponse(userId, noteContent, lang);
        }

        // 4. Money Management (LIVE MySQL via MoneyService — confirmation required for writes!)
        AssistantMessageResponse moneyReply = tryHandleMoneyIntent(userId, raw, lower, lang);
        if (moneyReply != null) {
            return moneyReply;
        }

        // 5. Important Days & Events (LIVE MySQL via ImportantDayService — requires confirmation before saving!)
        AssistantMessageResponse eventReply = tryHandleImportantDayIntent(userId, raw, lower, lang);
        if (eventReply != null) {
            return eventReply;
        }

        // 6. Smart Recurring Reminders (LIVE MySQL via ReminderService — requires confirmation before saving!)
        AssistantMessageResponse reminderReply = tryHandleReminderIntent(userId, raw, lower, lang);
        if (reminderReply != null) {
            return reminderReply;
        }

        // 6b. Household & Family queries (strictly authorized owner + explicitly shared household data only!)
        AssistantMessageResponse householdReply = tryHandleHouseholdIntent(userId, raw, lower, lang);
        if (householdReply != null) {
            return householdReply;
        }

        // 7. Documents & Expiry Queries (LIVE MySQL via DocumentService — strictly owner-scoped)
        if (containsAny(lower, "bill", "invoice", "warranty", "receipt", "certificate", "insurance", "prescription", "document", "rental", "agreement", "property", "vehicle", "aadhaar", "pan card", "passport", "license", "licence", "education", "expire", "expiry", "electricity", "water bill", "internet")) {
            return handleDocumentIntent(userId, lower, lang);
        }

        // 8. General helpful companion reply (with honest guard for expired/stray numeric selection replies)
        if (OPTION_SELECTION_PATTERN.matcher(raw).matches()) {
            String expiredMsg = localized(lang,
                    "There isn't an active numbered list to select from right now (your previous search may have expired). Please ask your question again.",
                    "இப்போது தேர்ந்தெடுக்க செயலில் உள்ள பட்டியல் இல்லை (முந்தைய தேடல் காலாவதியாகி இருக்கலாம்). மீண்டும் கேளுங்கள்.",
                    "Ippo select panna active options list edhuvum illa (previous search expire aagirukalam). Thirumba search pannunga.",
                    "अभी चुनने के लिए कोई सक्रिय सूची नहीं है। कृपया अपना प्रश्न फिर से पूछें।",
                    "ప్రస్తుతం ఎంచుకోవడానికి జాబితా ఏదీ లేదు. దయచేసి మళ్లీ అడగండి.",
                    "ಈಗ ಆಯ್ಕೆ ಮಾಡಲು ಯಾವುದೇ ಸಕ್ರಿಯ ಪಟ್ಟಿ ಇಲ್ಲ. ದಯವಿಟ್ಟು ಮತ್ತೆ ಕೇಳಿ."
            );
            return new AssistantMessageResponse(
                    expiredMsg, expiredMsg, lang, "SEARCH_CLARIFICATION_EXPIRED", "ASSISTANT", "/assistant",
                    true, false, false, null, List.of(), "local", false, null, null, Map.of()
            );
        }

        String reply = localized(lang,
                "I heard you! Right now I can search and save notes in My Memory (with your confirmation) and route requests to Password Vault, Documents, Money, Important Days, and Reminders. Try saying: \"Remember this: buy milk today\" or \"Show my notes\".",
                "நான் கேட்டேன்! இப்போது My Memory-இல் குறிப்புகளைத் தேடவும் சேமிக்கவும் உதவ முடியும். உதாரணமாக \"Remember this: ...\" என்று சொல்லுங்கள்.",
                "Naan ketten! Ippo My Memory-la notes save panna & theda udhava mudiyum. Example: \"Remember this: milk vaanganum\" nu solunga.",
                "मैंने सुन लिया! अभी मैं My Memory में नोट्स खोजने और सहेजने में मदद कर सकता हूँ। जैसे: \"Remember this: ...\" कहें।",
                "నేను విన్నాను! ప్రస్తుతం నేను My Memoryలో గమనికలను వెతకడానికి మరియు సేవ్ చేయడానికి సహాయపడగలను.",
                "ನಾನು ಕೇಳಿದೆ! ಈಗ ನಾನು My Memory ನಲ್ಲಿ ಟಿಪ್ಪಣಿಗಳನ್ನು ಹುಡುಕಲು ಮತ್ತು ಉಳಿಸಲು ಸಹಾಯ ಮಾಡಬಲ್ಲೆ."
        );
        return new AssistantMessageResponse(reply, reply, lang, "GENERAL", "ASSISTANT", "/assistant", true, false, false, null, List.of());
    }

    private boolean isCrossModuleSearchQuery(String lower) {
        // Explicit security refusal queries still go to their dedicated handlers
        if (containsAny(lower, "password", "vault", "read out", "aadhaar number", "pan number", "passport number", "ocr text")) {
            return false;
        }
        return containsAny(lower,
                "how much money did i lend", "how much did i lend", "how much did i borrow", "did i lend", "did i borrow",
                "find everything about", "everything about ", "show everything about", "search my ", "search for ",
                "what records", "show my records", "records over ", "records above ", "records under ",
                "expenses over ", "expenses above ", "expenses under ", "money over ", "payments over ",
                "what is due on", "what is scheduled on", "what is scheduled for", "what happened on",
                "what bills are pending", "pending bills", "evlo kuduthen", "evlo vaangunen", "evalo kuduthen",
                "naan save panna", "enga irukku", "enga iruku", "yenga irukku", "yenga iruku", "yengae irukku",
                "என் பதிவுகள்", "எங்க இருக்கு", "எங்கே இருக்கு", "எங்கே இருக்கிறது");
    }

    private AssistantMessageResponse tryHandleMoneyIntent(Long userId, String raw, String lower, String lang) {
        // 4a. Balance query: money to collect
        if (containsAny(lower, "need to collect", "to receive", "people owe me", "who owes me", "total lent", "collect from")) {
            MoneySummaryResponse summary = moneyService.getSummary(userId);
            String reply = "You currently need to collect ₹" + summary.outstandingToReceive().toPlainString()
                    + " (Total lent: ₹" + summary.totalLent().toPlainString()
                    + ", received back: ₹" + summary.totalReceivedBack().toPlainString() + ").";
            return new AssistantMessageResponse(reply, reply, lang, "MONEY_SUMMARY_COLLECT", "MONEY", "/money", true, false, false, null, List.of());
        }

        // 4b. Balance query: money owed
        if (containsAny(lower, "do i owe", "i need to pay", "outstanding to pay", "total borrowed", "have to repay")) {
            MoneySummaryResponse summary = moneyService.getSummary(userId);
            String reply = "You currently owe ₹" + summary.outstandingToPay().toPlainString()
                    + " (Total borrowed: ₹" + summary.totalBorrowed().toPlainString()
                    + ", repaid: ₹" + summary.totalRepaid().toPlainString() + ").";
            return new AssistantMessageResponse(reply, reply, lang, "MONEY_SUMMARY_OWE", "MONEY", "/money", true, false, false, null, List.of());
        }

        // 4c. Pending repayments list
        if (containsAny(lower, "pending repayment", "unpaid", "pending money", "pending balance", "pending payment")
                || (lower.contains("pending") && containsAny(lower, "payment", "repayment", "repay", "money", "balance", "dues"))) {
            List<FinancialRecordResponse> pending = moneyService.listRecords(userId, new MoneyFilter(null, null, null, null, null, null, "date", "desc"))
                    .stream()
                    .filter(r -> (r.recordType() == FinancialRecordType.LENT || r.recordType() == FinancialRecordType.BORROWED)
                            && r.status() != FinancialStatus.REPAID)
                    .limit(5)
                    .toList();

            if (pending.isEmpty()) {
                String reply = "You have no pending repayments right now. Everything is settled!";
                return new AssistantMessageResponse(reply, reply, lang, "MONEY_PENDING", "MONEY", "/money", true, false, false, null, List.of());
            }

            StringBuilder sb = new StringBuilder("You have ").append(pending.size()).append(" pending repayment(s): ");
            for (int i = 0; i < pending.size(); i++) {
                FinancialRecordResponse r = pending.get(i);
                if (i > 0) sb.append("; ");
                sb.append(r.recordType() == FinancialRecordType.LENT ? "Collect ₹" : "Pay ₹")
                        .append(r.outstandingAmount().toPlainString())
                        .append(r.recordType() == FinancialRecordType.LENT ? " from " : " to ")
                        .append(r.personName());
            }
            sb.append(".");
            String reply = sb.toString();
            return new AssistantMessageResponse(reply, reply, lang, "MONEY_PENDING", "MONEY", "/money", true, false, false, null, List.of());
        }

        // 4d. Partial / full repayment draft ("Rahul returned 1000 rupees today" OR Tanglish "Rahul 1000 rooba thiruppi kuduthan")
        Matcher retMatcher = RETURNED_PATTERN.matcher(raw);
        Matcher tanglishRetMatcher = TANGLISH_RETURNED_PATTERN.matcher(raw);
        String retPersonRaw = null;
        String retAmountRaw = null;
        if (retMatcher.find()) {
            retPersonRaw = retMatcher.group(1);
            retAmountRaw = retMatcher.group(2);
        } else if (tanglishRetMatcher.find()) {
            retPersonRaw = tanglishRetMatcher.group(1);
            retAmountRaw = tanglishRetMatcher.group(2);
        }
        if (retPersonRaw != null && retAmountRaw != null) {
            String person = capitalizeWords(retPersonRaw.trim());
            BigDecimal amount = parseMoney(retAmountRaw);
            if (amount != null && amount.compareTo(BigDecimal.ZERO) > 0) {
                LocalDate repDate = inferDate(lower);
                List<FinancialRecordResponse> matches = moneyService
                        .listRecords(userId, new MoneyFilter(FinancialRecordType.LENT, person, null, null, null, null, "date", "asc"))
                        .stream()
                        .filter(r -> r.status() != FinancialStatus.REPAID
                                && r.personName() != null
                                && r.personName().equalsIgnoreCase(person))
                        .toList();

                if (matches.isEmpty()) {
                    String reply = "I couldn't find an open Lent record for " + person + ". Open Money Management to pick the transaction or record it manually.";
                    return new AssistantMessageResponse(reply, reply, lang, "MONEY_REPAYMENT_NOT_FOUND", "MONEY", "/money", true, false, false, null, List.of());
                }

                FinancialRecordResponse target = matches.get(0);
                if (amount.compareTo(target.outstandingAmount()) > 0) {
                    String reply = person + " only owes ₹" + target.outstandingAmount().toPlainString()
                            + ", which is less than ₹" + amount.toPlainString() + ". Please confirm the exact repayment amount in Money Management.";
                    return new AssistantMessageResponse(reply, reply, lang, "MONEY_REPAYMENT_INVALID", "MONEY", "/money", true, false, false, null, List.of());
                }

                PendingAction action = new PendingAction(
                        "RECORD_REPAYMENT",
                        "MONEY",
                        "Repayment from " + target.personName(),
                        "Recorded via assistant: " + raw,
                        null,
                        "/money",
                        "Record ₹" + amount.toPlainString() + " repayment from " + target.personName(),
                        FinancialRecordType.LENT,
                        target.personName(),
                        amount,
                        repDate,
                        null,
                        target.id()
                );
                String reply = "Got it! Shall I record that " + target.personName()
                        + " returned ₹" + amount.toPlainString() + " on " + repDate
                        + " (remaining balance will be ₹" + target.outstandingAmount().subtract(amount).toPlainString() + ")?";
                return new AssistantMessageResponse(reply, reply, lang, "RECORD_REPAYMENT", "MONEY", "/money", true, false, true, action, List.of());
            }
        }

        // 4e. Lent draft ("I gave Rahul 2000 rupees yesterday", "Naan Rahul ku 2000 rooba kuduthen. Friday remind pannu.", or Tamil "ராகுலுக்கு 2000 ரூபாய் கொடுத்தேன்")
        Matcher lentMatcher = LENT_PATTERN.matcher(raw);
        Matcher tanglishLentMatcher = TANGLISH_LENT_PATTERN.matcher(raw);
        Matcher tamilLentMatcher = TAMIL_LENT_PATTERN.matcher(raw);
        String lentPerson = null;
        BigDecimal lentAmount = null;
        if (lentMatcher.find()) {
            lentPerson = capitalizeWords(lentMatcher.group(1).trim());
            lentAmount = parseMoney(lentMatcher.group(2));
        } else if (tanglishLentMatcher.find()) {
            lentPerson = capitalizeWords(tanglishLentMatcher.group(1).replaceAll("(?i)^(?:naan|nan)\\s+", "").trim());
            lentAmount = parseMoney(tanglishLentMatcher.group(2));
        } else if (tamilLentMatcher.find()) {
            lentPerson = TamilNlpUtils.normalizeDativeName(tamilLentMatcher.group(1));
            lentAmount = parseMoneyOrTamil(tamilLentMatcher.group(2));
        }
        if (lentAmount != null && lentAmount.compareTo(BigDecimal.ZERO) > 0 && lentPerson != null && !lentPerson.isBlank()) {
            LocalDate txDate = inferDate(lower);
            boolean wantsReminder = containsAny(lower, "remind", "nyabaga", "நினைவூட்டு");
            LocalDate reminderDate = wantsReminder ? extractFollowUpDate(raw, lower, txDate) : null;
            LocalTime reminderTime = (wantsReminder && reminderDate != null)
                    ? (extractEventTime(raw) != null ? extractEventTime(raw) : LocalTime.of(9, 0))
                    : null;

            PendingAction action = new PendingAction(
                    "CREATE_LENT",
                    "MONEY",
                    "Lent to " + lentPerson,
                    raw,
                    null,
                    "/money",
                    "Record ₹" + lentAmount.toPlainString() + " lent to " + lentPerson
                            + (reminderDate != null ? " & remind on " + reminderDate : ""),
                    FinancialRecordType.LENT,
                    lentPerson,
                    lentAmount,
                    txDate,
                    reminderDate,
                    null,
                    null, null, null, null, null,
                    reminderDate != null ? ReminderCategory.FINANCE : null,
                    reminderDate != null ? ReminderRecurrence.ONCE : null,
                    reminderDate != null ? 1 : null,
                    reminderDate,
                    null,
                    reminderTime,
                    reminderDate != null ? "Asia/Kolkata" : null,
                    reminderDate != null
            );
            String remSuffixEn = reminderDate != null ? " and set a reminder for " + reminderDate + " at " + reminderTime : "";
            String remSuffixTa = reminderDate != null ? " மற்றும் " + reminderDate + " (" + reminderTime + ") அன்று நினைவூட்டல் அமைக்கவா" : "";
            String remSuffixTg = reminderDate != null ? " & " + reminderDate + " (" + reminderTime + ") remind pannava" : "";
            String reply = localized(lang,
                    "Okay! You lent " + lentPerson + " ₹" + lentAmount.toPlainString()
                            + " on " + txDate + ". Shall I save this in Money Management" + remSuffixEn + "?",
                    "சரி! நீங்கள் " + lentPerson + "-க்கு ₹" + lentAmount.toPlainString()
                            + " கொடுத்திருக்கிறீர்கள் (" + txDate + "). இதை Money Management-இல் சேமிக்கவா" + remSuffixTa + "?",
                    "Seri! Neenga " + lentPerson + "-ku ₹" + lentAmount.toPlainString()
                            + " kuduthirukkeenga (" + txDate + "). Idha Money Management-la save pannava" + remSuffixTg + "?",
                    "ठीक है! आपने " + lentPerson + " को ₹" + lentAmount.toPlainString()
                            + " दिए (" + txDate + ")। क्या मैं इसे Money Management में सहेज लूँ" + remSuffixEn + "?",
                    "సరే! మీరు " + lentPerson + "కి ₹" + lentAmount.toPlainString()
                            + " ఇచ్చారు (" + txDate + "). దీనిని Money Managementలో సేవ్ చేయనా" + remSuffixEn + "?",
                    "ಸರಿ! ನೀವು " + lentPerson + " ಅವರಿಗೆ ₹" + lentAmount.toPlainString()
                            + " ಕೊಟ್ಟಿದ್ದೀರಿ (" + txDate + "). ಇದನ್ನು Money Management ನಲ್ಲಿ ಉಳಿಸಲೇ" + remSuffixEn + "?"
            );
            Map<String, String> entities = new LinkedHashMap<>();
            entities.put("Type", "Lent");
            entities.put("Person", lentPerson);
            entities.put("Amount", "₹" + lentAmount.toPlainString());
            entities.put("Date", txDate.toString());
            if (reminderDate != null) {
                entities.put("Reminder Date", reminderDate.toString());
                entities.put("Reminder Time", reminderTime.toString());
            }
            return confirmDraftResponse(userId, reply, lang, "CREATE_LENT", "MONEY", "/money", action, entities);
        }

        // 4f. Borrowed draft ("I borrowed 5000 from Kumar", Tanglish, or Tamil "குமாரிடம் 5000 ரூபாய் வாங்கினேன்")
        Matcher borrowedMatcher = BORROWED_PATTERN.matcher(raw);
        Matcher tanglishBorrowedMatcher = TANGLISH_BORROWED_PATTERN.matcher(raw);
        Matcher tamilBorrowedMatcher = TAMIL_BORROWED_PATTERN.matcher(raw);
        String borPerson = null;
        BigDecimal borAmount = null;
        if (borrowedMatcher.find()) {
            borAmount = parseMoney(borrowedMatcher.group(1));
            borPerson = capitalizeWords(borrowedMatcher.group(2).replaceAll("\\b(today|yesterday|last\\s+week)\\b", "").trim());
        } else if (tanglishBorrowedMatcher.find()) {
            borPerson = capitalizeWords(tanglishBorrowedMatcher.group(1).replaceAll("(?i)^(?:naan|nan)\\s+", "").trim());
            borAmount = parseMoney(tanglishBorrowedMatcher.group(2));
        } else if (tamilBorrowedMatcher.find()) {
            borPerson = tamilBorrowedMatcher.group(1).trim();
            borAmount = parseMoneyOrTamil(tamilBorrowedMatcher.group(2));
        }
        if (borAmount != null && borAmount.compareTo(BigDecimal.ZERO) > 0 && borPerson != null && !borPerson.isBlank()) {
            LocalDate txDate = inferDate(lower);
            boolean wantsReminder = containsAny(lower, "remind", "nyabaga", "நினைவூட்டு");
            LocalDate reminderDate = wantsReminder ? extractFollowUpDate(raw, lower, txDate) : null;
            LocalTime reminderTime = (wantsReminder && reminderDate != null)
                    ? (extractEventTime(raw) != null ? extractEventTime(raw) : LocalTime.of(9, 0))
                    : null;

            PendingAction action = new PendingAction(
                    "CREATE_BORROWED",
                    "MONEY",
                    "Borrowed from " + borPerson,
                    raw,
                    null,
                    "/money",
                    "Record ₹" + borAmount.toPlainString() + " borrowed from " + borPerson
                            + (reminderDate != null ? " & remind on " + reminderDate : ""),
                    FinancialRecordType.BORROWED,
                    borPerson,
                    borAmount,
                    txDate,
                    reminderDate,
                    null,
                    null, null, null, null, null,
                    reminderDate != null ? ReminderCategory.FINANCE : null,
                    reminderDate != null ? ReminderRecurrence.ONCE : null,
                    reminderDate != null ? 1 : null,
                    reminderDate,
                    null,
                    reminderTime,
                    reminderDate != null ? "Asia/Kolkata" : null,
                    reminderDate != null
            );
            String remSuffixEn = reminderDate != null ? " and set a reminder for " + reminderDate + " at " + reminderTime : "";
            String remSuffixTg = reminderDate != null ? " & " + reminderDate + " (" + reminderTime + ") remind pannava" : "";
            String reply = localized(lang,
                    "Okay! You borrowed ₹" + borAmount.toPlainString() + " from " + borPerson
                            + " on " + txDate + ". Shall I save this in Money Management" + remSuffixEn + "?",
                    "சரி! நீங்கள் " + borPerson + " இடமிருந்து ₹" + borAmount.toPlainString()
                            + " வாங்கியிருக்கிறீர்கள் (" + txDate + "). இதை Money Management-இல் சேமிக்கவா?",
                    "Seri! Neenga " + borPerson + " kitta ₹" + borAmount.toPlainString()
                            + " vaangirukkeenga (" + txDate + "). Idha Money Management-la save pannava" + remSuffixTg + "?",
                    "ठीक है! आपने " + borPerson + " से ₹" + borAmount.toPlainString()
                            + " उधार लिए (" + txDate + ")। क्या मैं इसे Money Management में सहेज लूँ?",
                    "సరే! మీరు " + borPerson + " నుండి ₹" + borAmount.toPlainString()
                            + " తీసుకున్నారు (" + txDate + "). దీనిని Money Managementలో సేవ్ చేయనా?",
                    "ಸರಿ! ನೀವು " + borPerson + " ಅವರಿಂದ ₹" + borAmount.toPlainString()
                            + " ಪಡೆದಿದ್ದೀರಿ (" + txDate + "). ಇದನ್ನು Money Management ನಲ್ಲಿ ಉಳಿಸಲೇ?"
            );
            Map<String, String> entities = new LinkedHashMap<>();
            entities.put("Type", "Borrowed");
            entities.put("Person", borPerson);
            entities.put("Amount", "₹" + borAmount.toPlainString());
            entities.put("Date", txDate.toString());
            if (reminderDate != null) {
                entities.put("Reminder Date", reminderDate.toString());
                entities.put("Reminder Time", reminderTime.toString());
            }
            return confirmDraftResponse(userId, reply, lang, "CREATE_BORROWED", "MONEY", "/money", action, entities);
        }

        // 4f-1. Expense draft ("I spent 350 rupees on lunch" / "Naan 500 rooba food ku selavu pannen.")
        Matcher expEn = EXPENSE_EN_PATTERN.matcher(raw);
        Matcher expTg = EXPENSE_TANGLISH_PATTERN.matcher(raw);
        BigDecimal expAmount = null;
        String expDesc = null;
        if (expEn.find()) {
            expAmount = parseMoney(expEn.group(1));
            expDesc = capitalizeWords(expEn.group(2).trim());
        } else if (expTg.find()) {
            expAmount = parseMoney(expTg.group(1));
            expDesc = capitalizeWords(expTg.group(2).trim());
        }
        if (expAmount != null && expAmount.compareTo(BigDecimal.ZERO) > 0 && expDesc != null && !expDesc.isBlank()) {
            LocalDate txDate = inferDate(lower);
            PendingAction action = new PendingAction(
                    "CREATE_EXPENSE", "MONEY", expDesc, raw, null, "/money",
                    "Record ₹" + expAmount.toPlainString() + " expense for " + expDesc,
                    FinancialRecordType.EXPENSE, null, expAmount, txDate, null, null
            );
            String reply = localized(lang,
                    "Got it! Shall I record an expense of ₹" + expAmount.toPlainString() + " for \"" + expDesc + "\" on " + txDate + "?",
                    "புரிந்தது! \"" + expDesc + "\" செலவு ₹" + expAmount.toPlainString() + " (" + txDate + ") பதிவை Money Management-இல் சேமிக்கவா?",
                    "Seri! \"" + expDesc + "\" ku ₹" + expAmount.toPlainString() + " selavu (" + txDate + ") Money Management-la save pannava?",
                    "ठीक है! क्या मैं \"" + expDesc + "\" के लिए ₹" + expAmount.toPlainString() + " का खर्च सहेज लूँ?",
                    "సరే! \"" + expDesc + "\" కోసం ₹" + expAmount.toPlainString() + " ఖర్చును సేవ్ చేయనా?",
                    "ಸರಿ! \"" + expDesc + "\" ಗಾಗಿ ₹" + expAmount.toPlainString() + " ವೆಚ್ಚವನ್ನು ಉಳಿಸಲೇ?"
            );
            return confirmDraftResponse(userId, reply, lang, "CREATE_EXPENSE", "MONEY", "/money", action, Map.of(
                    "Type", "Expense",
                    "Description", expDesc,
                    "Amount", "₹" + expAmount.toPlainString(),
                    "Date", txDate.toString()
            ));
        }

        // 4f-2. Missing amount follow-up ("I lent Rahul money" / "I gave money to Priya")
        if (containsAny(lower, "lent ", "gave ") && !raw.matches(".*\\d+.*") && !containsAny(lower, "back", "returned", "repaid")) {
            Matcher noAmt = LENT_NO_AMOUNT_PATTERN.matcher(raw);
            if (noAmt.find()) {
                String person = capitalizeWords(noAmt.group(1)
                        .replaceAll("(?i)\\b(some|money|today|yesterday|cash|rs|rupees)\\b", "")
                        .trim());
                if (!person.isBlank() && person.length() >= 2 && !"Me".equalsIgnoreCase(person)) {
                    contextStore.putSlotFilling(userId, new SlotDraft(
                            "CREATE_LENT", "amount", raw, null, person, null, FinancialRecordType.LENT,
                            inferDate(lower), null, null, null, null, null, null, null
                    ));
                    String reply = "Sure! How much money did you lend " + person + "?";
                    return slotFillResponse(reply, lang, "CREATE_LENT", "MONEY", "/money", "amount", Map.of(
                            "Type", "Lent",
                            "Person", person
                    ));
                }
            }
        }

        // 4g. General money query fallback
        if (containsAny(lower, "lent", "borrowed", "rupee", "rs ", "₹", "money", "repay", "refund", "deposit", "expense", "kaasu", "panam", "kuduthen")) {
            String reply = "Money Management is live! You can ask \"How much money do I need to collect?\", \"How much do I owe?\", \"I gave Rahul 2000 rupees yesterday\", or open the Money section to manage all transactions.";
            return new AssistantMessageResponse(reply, reply, lang, "MONEY_INFO", "MONEY", "/money", true, false, false, null, List.of());
        }
        return null;
    }

    private LocalDate inferDate(String lower) {
        if (lower.contains("yesterday") || lower.contains("nethu")) {
            return LocalDate.now().minusDays(1);
        }
        return LocalDate.now();
    }

    private BigDecimal parseMoney(String digits) {
        try {
            return new BigDecimal(digits).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private BigDecimal parseMoneyOrTamil(String value) {
        BigDecimal numeric = parseMoney(value);
        if (numeric != null) return numeric;
        Integer tamilVal = TamilNlpUtils.parseTamilNumberWord(value);
        return tamilVal != null && tamilVal > 0 ? BigDecimal.valueOf(tamilVal).setScale(2, RoundingMode.HALF_UP) : null;
    }

    private int countActionDomains(String raw, String lower) {
        int count = 0;
        if (containsAny(lower, "kuduthen", "koduthen", "kudutha", "vaangunen", "vanginen", "selavu", "spent", "lent", "borrowed", "கொடுத்தேன்", "வாங்கினேன்")) count++;
        if (containsAny(lower, "birthday", "bday", "anniversary", "wedding", "exam", "meeting", "பிறந்தநாள்", "திருமண நாள்", "தேர்வு")) count++;
        if (containsAny(lower, "remember this", "nyabagam vechuko", "nyabagam vechiko", "save a note", "add note")) count++;
        if (containsAny(lower, "upload", "save this document", "warranty card", "invoice file")) count++;
        if (containsAny(lower, "remind", "marakkama sollu", "marakama sollu", "nyabaga paduthu", "நினைவூட்டு")) count++;
        // Lending/borrowing + reminder is an explicitly supported TWO-action pair; only 3+ triggers ambiguity clarification!
        return count;
    }

    private String capitalizeWords(String input) {
        String[] parts = input.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0)));
            if (p.length() > 1) sb.append(p.substring(1).toLowerCase(Locale.ROOT));
        }
        return sb.toString();
    }

    private AssistantMessageResponse tryHandleImportantDayIntent(Long userId, String raw, String lower, String lang) {
        // Upcoming events / birthdays query
        if (containsAny(lower, "upcoming event", "upcoming birthday", "next birthday", "next important day", "my important days", "show my events", "what events")) {
            List<ImportantDayResponse> upcoming = importantDayService.listUpcoming(userId, null, 5);
            if (upcoming.isEmpty()) {
                String reply = "You don't have any upcoming important days saved yet. Tell me something like \"My best friend's birthday is December 25\" to add one.";
                return new AssistantMessageResponse(reply, reply, lang, "UPCOMING_EVENTS", "IMPORTANT_DAYS", "/important-days", true, false, false, null, List.of());
            }
            StringBuilder sb = new StringBuilder("Your next upcoming event(s): ");
            for (int i = 0; i < upcoming.size(); i++) {
                ImportantDayResponse e = upcoming.get(i);
                if (i > 0) sb.append("; ");
                sb.append(e.title()).append(" on ").append(e.nextOccurrenceDate());
                if (e.today()) sb.append(" (today)");
                else if (e.daysUntil() == 1) sb.append(" (tomorrow)");
                else sb.append(" (in ").append(e.daysUntil()).append(" days)");
            }
            sb.append(".");
            String reply = sb.toString();
            return new AssistantMessageResponse(reply, reply, lang, "UPCOMING_EVENTS", "IMPORTANT_DAYS", "/important-days", true, false, false, null, List.of());
        }

        boolean mentionsEvent = containsAny(lower,
                "birthday", "bday", "b'day", "anniversary", "wedding", "exam", "meeting", "mtg",
                "appointment", "appt", "function", "milestone", "pirandhanaal", "important day",
                "பிறந்தநாள்", "திருமண நாள்", "சந்திப்பு", "தேர்வு", "நிகழ்ச்சி");
        if (!mentionsEvent) return null;

        EventCategory category = inferEventCategory(lower);
        EventRecurrence recurrence = (category == EventCategory.BIRTHDAY || category == EventCategory.ANNIVERSARY || lower.contains("every year") || lower.contains("yearly"))
                ? EventRecurrence.YEARLY
                : EventRecurrence.NONE;
        LocalDate eventDate = extractEventDate(raw, recurrence);
        if (eventDate == null) {
            String draftTitle = buildEventTitle(raw, category);
            Integer offsetDays = extractReminderOffsetDays(lower, category);
            contextStore.putSlotFilling(userId, new SlotDraft(
                    "CREATE_EVENT", "date", raw, draftTitle, null, null, null,
                    null, extractEventTime(raw), category, recurrence, offsetDays, null, null, null, lang
            ));
            String reply = localized(lang,
                    "I'd be happy to save \"" + draftTitle + "\" (" + category.getLabel()
                            + ")! What date is it on (for example, \"December 25\" or \"2027-01-15\")?",
                    "சரி! \"" + draftTitle + "\" (" + category.getLabel()
                            + ") பதிவைச் சேமிக்கலாம். எந்த தேதி என்று சொல்லுங்கள் (உதாரணம்: December 25 அல்லது 2027-01-15).",
                    "Seri! \"" + draftTitle + "\" (" + category.getLabel()
                            + ") save pannalam. Endha date-nu sollunga (e.g., December 25 or 2027-01-15)?",
                    "मैं \"" + draftTitle + "\" (" + category.getLabel()
                            + ") सहेजने के लिए तैयार हूँ। कृपया तारीख बताएं (जैसे December 25)।",
                    "\"" + draftTitle + "\" (" + category.getLabel() + ") సేవ్ చేయడానికి సిద్ధంగా ఉన్నాను. తేదీ చెప్పండి.",
                    "\"" + draftTitle + "\" (" + category.getLabel() + ") ಉಳಿಸಲು ಸಿದ್ಧ. ದಿನಾಂಕ ತಿಳಿಸಿ."
            );
            return slotFillResponse(reply, lang, "CREATE_EVENT", "IMPORTANT_DAYS", "/important-days", "date", Map.of(
                    "Title", draftTitle,
                    "Category", category.getLabel(),
                    "Recurrence", recurrence.name()
            ));
        }

        LocalTime eventTime = extractEventTime(raw);
        Integer offsetDays = extractReminderOffsetDays(lower, category);
        String title = buildEventTitle(raw, category);

        PendingAction action = new PendingAction(
                "CREATE_EVENT",
                "IMPORTANT_DAYS",
                title,
                raw,
                null,
                "/important-days",
                "Save " + category.getLabel() + " on " + eventDate + (recurrence == EventRecurrence.YEARLY ? " (yearly)" : ""),
                null, null, null, null, null, null,
                category,
                eventDate,
                eventTime,
                recurrence,
                offsetDays
        );

        String offsetDesc = offsetDays == null
                ? ""
                : (offsetDays == 0 ? " with a same-day reminder offset" : " with a reminder offset " + offsetDays + " day(s) before");
        String reply = localized(lang,
                "Nice! I found: \"" + title + "\" (" + category.getLabel() + ") on "
                        + eventDate + (eventTime != null ? " at " + eventTime : "")
                        + (recurrence == EventRecurrence.YEARLY ? ", repeating yearly" : "")
                        + offsetDesc + ". Shall I save this in Important Days?",
                "நல்லது! \"" + title + "\" (" + category.getLabel() + ") — தேதி "
                        + eventDate + (eventTime != null ? " " + eventTime : "")
                        + (recurrence == EventRecurrence.YEARLY ? " (ஒவ்வொரு வருடமும்)" : "")
                        + ". இதை Important Days-இல் சேமிக்கவா?",
                "Seri! \"" + title + "\" (" + category.getLabel() + ") "
                        + eventDate + (eventTime != null ? " at " + eventTime : "")
                        + (recurrence == EventRecurrence.YEARLY ? " (ovvoru varushamum)" : "")
                        + " annikku Important Days-la save pannava?",
                "अच्छा! \"" + title + "\" (" + category.getLabel() + ") तारीख "
                        + eventDate + (recurrence == EventRecurrence.YEARLY ? " (हर साल)" : "")
                        + "। क्या मैं इसे Important Days में सहेज लूँ?",
                "బాగుంది! \"" + title + "\" (" + category.getLabel() + ") తేదీ "
                        + eventDate + ". దీనిని Important Daysలో సేవ్ చేయనా?",
                "ಒಳ್ಳೆಯದು! \"" + title + "\" (" + category.getLabel() + ") ದಿನಾಂಕ "
                        + eventDate + ". ಇದನ್ನು Important Days ನಲ್ಲಿ ಉಳಿಸಲೇ?"
        );

        Map<String, String> entities = new LinkedHashMap<>();
        entities.put("Title", title);
        entities.put("Category", category.getLabel());
        entities.put("Date", eventDate.toString());
        if (eventTime != null) entities.put("Time", eventTime.toString());
        entities.put("Recurrence", recurrence.name());
        return confirmDraftResponse(userId, reply, lang, "CREATE_EVENT", "IMPORTANT_DAYS", "/important-days", action, entities);
    }

    private EventCategory inferEventCategory(String lower) {
        if (containsAny(lower, "birthday", "bday", "b'day", "pirandhanaal", "பிறந்தநாள்")) return EventCategory.BIRTHDAY;
        if (containsAny(lower, "anniversary", "wedding", "திருமண நாள்")) return EventCategory.ANNIVERSARY;
        if (containsAny(lower, "exam", "test", "தேர்வு")) return EventCategory.EXAM;
        if (containsAny(lower, "meeting", "mtg", "சந்திப்பு")) return EventCategory.MEETING;
        if (containsAny(lower, "appointment", "appt", "doctor", "மருத்துவர்")) return EventCategory.APPOINTMENT;
        if (containsAny(lower, "function", "ceremony", "party", "festival", "நிகழ்ச்சி")) return EventCategory.FUNCTION;
        return EventCategory.CUSTOM;
    }

    private LocalDate extractEventDate(String raw, EventRecurrence recurrence) {
        LocalDate today = LocalDate.now();
        Matcher iso = ISO_DATE_PATTERN.matcher(raw);
        if (iso.find()) {
            try { return LocalDate.parse(iso.group(1)); } catch (Exception ignored) {}
        }

        Matcher md = MONTH_DAY_PATTERN.matcher(raw);
        if (md.find()) {
            Month month = MONTH_MAP.get(md.group(1).toLowerCase(Locale.ROOT));
            int day = Integer.parseInt(md.group(2));
            Integer year = md.group(3) != null ? Integer.parseInt(md.group(3)) : null;
            return buildSafeEventDate(month, day, year, today, recurrence);
        }

        Matcher dm = DAY_MONTH_PATTERN.matcher(raw);
        if (dm.find()) {
            int day = Integer.parseInt(dm.group(1));
            Month month = MONTH_MAP.get(dm.group(2).toLowerCase(Locale.ROOT));
            Integer year = dm.group(3) != null ? Integer.parseInt(dm.group(3)) : null;
            return buildSafeEventDate(month, day, year, today, recurrence);
        }

        // Tamil-script dates & relative dates (all 12 months, number words, நாளை மறுநாள், N நாட்கள் கழித்து, அடுத்த வாரம், அடுத்த மாதம் N)
        LocalDate tamilDate = TamilNlpUtils.extractTamilDate(raw, today, recurrence == EventRecurrence.YEARLY);
        if (tamilDate != null) {
            return tamilDate;
        }

        String lower = raw.toLowerCase(Locale.ROOT);
        if (lower.contains("day after tomorrow") || raw.contains("நாளை மறுநாள்")) return today.plusDays(2);
        if (containsAny(lower, "tomorrow", "tmrw", "tmr", "naalaikku", "naalaiku", "nalaiku", "naalaiki", "nalaiki", "nalaki") || raw.contains("நாளை")) return today.plusDays(1);
        if (containsAny(lower, "today", "tdy", "innaikku", "innaiku", "inaiku", "iniki") || raw.contains("இன்று")) return today;
        if (containsAny(lower, "next week", "adutha vaaram", "adutha varam")) return today.plusDays(7);

        Matcher nextWd = NEXT_WEEKDAY_PATTERN.matcher(lower);
        if (nextWd.find()) {
            DayOfWeek dow = DayOfWeek.valueOf(nextWd.group(1).toUpperCase(Locale.ROOT));
            return today.with(TemporalAdjusters.next(dow));
        }
        return null;
    }

    private LocalDate extractFollowUpDate(String raw, String lower, LocalDate minDate) {
        LocalDate base = minDate != null ? minDate : LocalDate.now(ZoneId.of("Asia/Kolkata"));
        // 1. Explicit ISO or Month Day dates
        LocalDate explicit = extractEventDate(raw, EventRecurrence.NONE);
        if (explicit != null && !explicit.isBefore(base)) {
            return explicit;
        }
        // 2. Standalone weekday ("Friday remind pannu", "on Monday")
        Matcher wd = STANDALONE_WEEKDAY_PATTERN.matcher(lower);
        if (wd.find()) {
            DayOfWeek dow = DayOfWeek.valueOf(wd.group(1).toUpperCase(Locale.ROOT));
            return base.with(TemporalAdjusters.next(dow));
        }
        // 3. Tamil weekday words (வெள்ளி / திங்கள் / சனி etc.)
        if (raw.contains("வெள்ளி")) return base.with(TemporalAdjusters.next(DayOfWeek.FRIDAY));
        if (raw.contains("திங்கள்")) return base.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        if (raw.contains("செவ்வாய்")) return base.with(TemporalAdjusters.next(DayOfWeek.TUESDAY));
        if (raw.contains("புதன்")) return base.with(TemporalAdjusters.next(DayOfWeek.WEDNESDAY));
        if (raw.contains("வியாழன்")) return base.with(TemporalAdjusters.next(DayOfWeek.THURSDAY));
        if (raw.contains("சனி")) return base.with(TemporalAdjusters.next(DayOfWeek.SATURDAY));
        if (raw.contains("ஞாயிறு")) return base.with(TemporalAdjusters.next(DayOfWeek.SUNDAY));
        return null;
    }

    private LocalDate buildSafeEventDate(Month month, int day, Integer explicitYear, LocalDate today, EventRecurrence recurrence) {
        if (month == null || day < 1 || day > 31) return null;
        int year = explicitYear != null ? explicitYear : today.getYear();
        try {
            int safeDay = (month == Month.FEBRUARY && day == 29 && !Year.isLeap(year)) ? 28 : Math.min(day, month.length(Year.isLeap(year)));
            LocalDate date = LocalDate.of(year, month, safeDay);
            if (explicitYear == null && date.isBefore(today) && recurrence == EventRecurrence.YEARLY) {
                int nextYear = year + 1;
                int nextDay = (month == Month.FEBRUARY && day == 29 && !Year.isLeap(nextYear)) ? 28 : day;
                return LocalDate.of(nextYear, month, nextDay);
            }
            if (explicitYear == null && date.isBefore(today)) {
                return LocalDate.of(year + 1, month, safeDay);
            }
            return date;
        } catch (Exception e) {
            return null;
        }
    }

    private LocalTime extractEventTime(String raw) {
        // 1. "at HH:MM (am/pm)"
        Matcher m = TIME_PATTERN.matcher(raw);
        if (m.find()) {
            return safeTime(m.group(1), m.group(2), m.group(3), null);
        }
        // 2. Tanglish/Tamil natural time: "morning 9 manikku", "9:30 manikku", "காலை 9 மணி"
        Matcher tg = TANGLISH_TIME_PATTERN.matcher(raw);
        if (tg.find()) {
            return safeTime(tg.group(2), tg.group(3), null, tg.group(1));
        }
        // 3. Simple "9 am" / "9:30 pm" without requiring "at"
        Matcher ap = SIMPLE_AMPM_TIME_PATTERN.matcher(raw);
        if (ap.find()) {
            return safeTime(ap.group(1), ap.group(2), ap.group(3), null);
        }
        return null;
    }

    private LocalTime safeTime(String hourStr, String minStr, String ampm, String periodHint) {
        try {
            int hour = Integer.parseInt(hourStr);
            int minute = minStr != null ? Integer.parseInt(minStr) : 0;
            if (ampm != null) {
                if ("pm".equalsIgnoreCase(ampm) && hour < 12) hour += 12;
                if ("am".equalsIgnoreCase(ampm) && hour == 12) hour = 0;
            } else if (periodHint != null) {
                String p = periodHint.toLowerCase(Locale.ROOT);
                if (p.matches("afternoon|madhiyam|evening|saayangalam|maalaikku|night|raathiri|மதியம்|மாலை|இரவு") && hour < 12) {
                    hour += 12;
                } else if (p.matches("morning|kaalaila|kalaila|kaalai|காலை") && hour == 12) {
                    hour = 0;
                }
            }
            if (hour >= 0 && hour <= 23 && minute >= 0 && minute <= 59) {
                return LocalTime.of(hour, minute);
            }
        } catch (Exception ignored) {}
        return null;
    }

    private Integer extractReminderOffsetDays(String lower, EventCategory category) {
        if (lower.contains("same day") || lower.contains("on the day")) return 0;
        if (lower.contains("a week before") || lower.contains("one week before")) return 7;
        Matcher wm = OFFSET_WEEKS_PATTERN.matcher(lower);
        if (wm.find()) {
            return Math.min(365, Integer.parseInt(wm.group(1)) * 7);
        }
        if (lower.contains("a day before") || lower.contains("one day before")) return 1;
        Matcher dm = OFFSET_DAYS_PATTERN.matcher(lower);
        if (dm.find()) {
            return Math.min(365, Integer.parseInt(dm.group(1)));
        }
        // Helpful default reminder offset for birthdays & anniversaries (editable before/after saving)
        if (category == EventCategory.BIRTHDAY || category == EventCategory.ANNIVERSARY) {
            return 1;
        }
        return null;
    }

    private AssistantMessageResponse tryHandleReminderIntent(Long userId, String raw, String lower, String lang) {
        // 6a. Query active / overdue / today's reminders
        if (containsAny(lower, "my reminder", "reminders today", "today's reminder", "overdue reminder", "show reminder", "pending reminder", "what reminder", "list reminder")) {
            ReminderDashboardResponse dash = reminderService.getDashboard(userId);
            int totalOpen = dash.overdue().size() + dash.today().size();
            if (totalOpen == 0 && dash.upcoming().isEmpty()) {
                String reply = "You have no active reminders scheduled right now. Try saying: \"Remind me to pay my electricity bill on the 5th of every month.\"";
                return new AssistantMessageResponse(reply, reply, lang, "REMINDER_QUERY", "REMINDERS", "/reminders", true, false, false, null, List.of());
            }
            StringBuilder sb = new StringBuilder();
            if (!dash.overdue().isEmpty()) {
                sb.append("Overdue (").append(dash.overdue().size()).append("): ");
                sb.append(joinOccurrenceTitles(dash.overdue())).append(". ");
            }
            if (!dash.today().isEmpty()) {
                sb.append("Due today (").append(dash.today().size()).append("): ");
                sb.append(joinOccurrenceTitles(dash.today())).append(". ");
            }
            if (dash.overdue().isEmpty() && dash.today().isEmpty() && !dash.upcoming().isEmpty()) {
                sb.append("Nothing due today. Next upcoming (").append(Math.min(3, dash.upcoming().size())).append("): ");
                sb.append(joinOccurrenceTitles(dash.upcoming())).append(".");
            }
            String reply = sb.toString().trim();
            return new AssistantMessageResponse(reply, reply, lang, "REMINDER_QUERY", "REMINDERS", "/reminders", true, false, false, null, List.of());
        }

        boolean mentionsReminder = containsAny(lower,
                "remind me", "remind pannu", "remind panu", "remind ", "reminder", "every month", "monthly", "every day", "daily",
                "every week", "weekly", "every year", "yearly", "every 6 months", "tomorrow at", "alarm",
                "snooze", "schedule", "nyabaga paduthu", "marakkama sollu", "marakama sollu", "remember me to", "kattanum", "maasam",
                "நினைவூட்டு", "மின்சார கட்டணம்", "தண்ணீர் கட்டணம்", "வாடகை", "கட்டணம் செலுத்த", "செலுத்த வேண்டும்");
        if (!mentionsReminder) {
            return null;
        }

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        ReminderRecurrence recurrence = ReminderRecurrence.ONCE;
        int interval = 1;
        LocalDate startDate = null;

        // Parse "on the 5th of every month" / "every month on the 5th" / "monthly 10th date" / "maasam 10aam thethi"
        Matcher domMatcher = DAY_OF_MONTH_PATTERN.matcher(lower);
        if (domMatcher.find()) {
            String dStr = null;
            for (int g = 1; g <= domMatcher.groupCount(); g++) {
                if (domMatcher.group(g) != null) { dStr = domMatcher.group(g); break; }
            }
            int day = Math.max(1, Math.min(31, Integer.parseInt(dStr)));
            recurrence = ReminderRecurrence.MONTHLY;
            interval = 1;
            YearMonth ym = YearMonth.from(today);
            LocalDate candidate = ym.atDay(Math.min(day, ym.lengthOfMonth()));
            if (candidate.isBefore(today)) {
                ym = ym.plusMonths(1);
                candidate = ym.atDay(Math.min(day, ym.lengthOfMonth()));
            }
            startDate = candidate;
        }

        // Parse "every 6 months", "every 2 weeks", "every 10 days", etc.
        if (startDate == null) {
            Matcher nMatcher = EVERY_N_PATTERN.matcher(lower);
            if (nMatcher.find()) {
                interval = Math.max(1, Integer.parseInt(nMatcher.group(1)));
                String unit = nMatcher.group(2).toLowerCase(Locale.ROOT);
                if (unit.startsWith("day")) {
                    recurrence = interval == 1 ? ReminderRecurrence.DAILY : ReminderRecurrence.CUSTOM_DAYS;
                } else if (unit.startsWith("week")) {
                    recurrence = ReminderRecurrence.WEEKLY;
                } else if (unit.startsWith("month")) {
                    recurrence = ReminderRecurrence.MONTHLY;
                } else if (unit.startsWith("year")) {
                    recurrence = ReminderRecurrence.YEARLY;
                }
                startDate = today;
            }
        }

        if (startDate == null) {
            if (containsAny(lower, "every day", "daily")) {
                recurrence = ReminderRecurrence.DAILY;
                startDate = today;
            } else if (containsAny(lower, "every week", "weekly")) {
                recurrence = ReminderRecurrence.WEEKLY;
                startDate = today;
            } else if (containsAny(lower, "every month", "monthly")) {
                recurrence = ReminderRecurrence.MONTHLY;
                startDate = today;
            } else if (containsAny(lower, "every year", "yearly")) {
                recurrence = ReminderRecurrence.YEARLY;
                startDate = today;
            }
        }

        String strippedRem = lower.replaceAll("[^a-z\\s]", "").trim();
        if (strippedRem.matches("^(?:i\\s+need\\s+a\\s+reminder|set\\s+a\\s+reminder|add\\s+a?\\s*reminder|create\\s+a?\\s*reminder|remind\\s+me)$")) {
            contextStore.putSlotFilling(userId, new SlotDraft(
                    "CREATE_REMINDER", "title", raw, null, null, null, null,
                    null, null, null, null, null, ReminderCategory.GENERAL, ReminderRecurrence.ONCE, 1
            ));
            String reply = "Of course! What would you like me to remind you about?";
            return slotFillResponse(reply, lang, "CREATE_REMINDER", "REMINDERS", "/reminders", "title", Map.of());
        }

        // Never guess a specific day when the user only gives a vague window like "next month" or "இந்த மாதம்"
        boolean vagueMonthWindow = containsAny(lower, "next month", "this month", "adutha maasam", "adutha masam", "இந்த மாதம்", "அடுத்த மாதம்")
                && !DAY_OF_MONTH_PATTERN.matcher(lower).find()
                && extractEventDate(raw, EventRecurrence.NONE) == null;

        if (vagueMonthWindow) {
            String titleDraft = buildReminderTitle(raw);
            ReminderCategory cat = inferReminderCategory(lower);
            contextStore.putSlotFilling(userId, new SlotDraft(
                    "CREATE_REMINDER", "date_time", raw, titleDraft, null, null, null,
                    null, null, null, null, null, cat, ReminderRecurrence.ONCE, 1, lang
            ));
            String reply = localized(lang,
                    "Sure! Which specific date should I remind you to \"" + titleDraft + "\" (for example, \"2027-01-05\" or \"January 5\")?",
                    "சரி! \"" + titleDraft + "\" (" + cat.getLabel() + ") கட்டணத்திற்கு எந்த தேதியில் நினைவூட்ட வேண்டும்? (உதாரணம்: 2027-01-05 அல்லது January 5)",
                    "Seri! \"" + titleDraft + "\" reminder-ku endha date venum (e.g., 2027-01-05 or January 5)?",
                    "ठीक है! \"" + titleDraft + "\" के लिए किस तारीख पर याद दिलाऊँ (जैसे 2027-01-05)?",
                    "సరే! \"" + titleDraft + "\" కోసం ఏ తేదీన గుర్తు చేయాలి?",
                    "ಸರಿ! \"" + titleDraft + "\" ಗಾಗಿ ಯಾವ ದಿನಾಂಕದಂದು ಜ್ಞಾಪಿಸಬೇಕು?"
            );
            return slotFillResponse(reply, lang, "CREATE_REMINDER", "REMINDERS", "/reminders", "date_time", Map.of(
                    "Title", titleDraft,
                    "Category", cat.getLabel()
            ));
        }

        if (startDate == null) {
            startDate = extractEventDate(raw, EventRecurrence.NONE);
            if (startDate == null && containsAny(lower, "naalaikku", "naalaiku", "nalaiku", "nalaki", "tomorrow", "kal") || raw.contains("நாளை")) {
                startDate = today.plusDays(1);
            }
            if (startDate == null && extractEventTime(raw) == null && !containsAny(lower, "today", "innaikku", "innaiku", "tonight") && !raw.contains("இன்று")) {
                String titleDraft = buildReminderTitle(raw);
                ReminderCategory cat = inferReminderCategory(lower);
                contextStore.putSlotFilling(userId, new SlotDraft(
                        "CREATE_REMINDER", "date_time", raw, titleDraft, null, null, null,
                        null, null, null, null, null, cat, recurrence, interval, lang
                ));
                String reply = localized(lang,
                        "Sure! When should I remind you to \"" + titleDraft + "\" (for example, \"tomorrow at 8:30 AM\" or \"every month on the 5th\")?",
                        "சரி! \"" + titleDraft + "\" நினைவூட்டலுக்கு எப்போது நேரம் வைக்க வேண்டும்? (உதாரணம்: நாளை காலை 9:00 அல்லது ஒவ்வொரு மாதமும் 5ஆம் தேதி)",
                        "Seri! \"" + titleDraft + "\" reminder eppo vekkanum (e.g., tomorrow at 8:30 AM or every month on the 5th)?",
                        "ज़रूर! \"" + titleDraft + "\" की याद कब दिलाऊँ?",
                        "సరే! \"" + titleDraft + "\" ఎప్పుడు గుర్తు చేయాలి?",
                        "ಸರಿ! \"" + titleDraft + "\" ಯಾವಾಗ ಜ್ಞಾಪಿಸಬೇಕು?"
                );
                return slotFillResponse(reply, lang, "CREATE_REMINDER", "REMINDERS", "/reminders", "date_time", Map.of(
                        "Title", titleDraft,
                        "Category", cat.getLabel()
                ));
            }
            if (startDate == null) {
                startDate = today;
            }
        }

        LocalTime dueTime = extractEventTime(raw);
        if (dueTime == null) {
            dueTime = LocalTime.of(9, 0);
        }

        ReminderCategory category = inferReminderCategory(lower);
        String title = buildReminderTitle(raw);

        String recSummary = recurrence == ReminderRecurrence.ONCE
                ? "once on " + startDate
                : recurrence.getLabel() + (interval > 1 ? " (every " + interval + ")" : "") + " starting " + startDate;

        PendingAction action = new PendingAction(
                "CREATE_REMINDER",
                "REMINDERS",
                title,
                raw,
                null,
                "/reminders",
                "Schedule reminder \"" + title + "\" — " + recSummary + " at " + dueTime,
                null, null, null, null, null, null,
                null, null, null, null, null,
                category,
                recurrence,
                interval,
                startDate,
                null,
                dueTime,
                "Asia/Kolkata",
                true
        );

        String reply = localized(lang,
                "Got it! Shall I schedule \"" + title + "\" (" + category.getLabel() + ") " + recSummary + " at " + dueTime + "?",
                "புரிந்தது! \"" + title + "\" நினைவூட்டலை " + recSummary + " (" + dueTime + ") சேமிக்கலாமா?",
                "Seri! \"" + title + "\" reminder-a " + recSummary + " (" + dueTime + ") schedule pannava?",
                "समझ गया! क्या मैं \"" + title + "\" रिमाइंडर " + recSummary + " (" + dueTime + ") के लिए सेव कर दूँ?",
                "అర్థమైంది! \"" + title + "\" రిమైండర్‌ను " + recSummary + " (" + dueTime + ") షెడ్యూల్ చేయనా?",
                "ಅರ್ಥವಾಯಿತು! \"" + title + "\" ಜ್ಞಾಪನೆಯನ್ನು " + recSummary + " (" + dueTime + ") ಶೆಡ್ಯೂಲ್ ಮಾಡಲೇ?"
        );
        Map<String, String> entities = new LinkedHashMap<>();
        entities.put("Title", title);
        entities.put("Category", category.getLabel());
        entities.put("Date", startDate.toString());
        entities.put("Time", dueTime.toString());
        entities.put("Recurrence", recurrence.name());
        return confirmDraftResponse(userId, reply, lang, "CREATE_REMINDER", "REMINDERS", "/reminders", action, entities);
    }

    private String joinOccurrenceTitles(List<OccurrenceResponse> list) {
        StringBuilder sb = new StringBuilder();
        int lim = Math.min(3, list.size());
        for (int i = 0; i < lim; i++) {
            if (i > 0) sb.append(", ");
            sb.append(list.get(i).title()).append(" (").append(list.get(i).scheduledDate()).append(")");
        }
        return sb.toString();
    }

    private ReminderCategory inferReminderCategory(String lower) {
        if (containsAny(lower, "bill", "eb ", "electricity", "water", "internet", "rent", "recharge", "மின்சார", "தண்ணீர்", "வாடகை", "கட்டணம்")) return ReminderCategory.BILL;
        if (containsAny(lower, "medicine", "tablet", "doctor", "checkup", "health", "gym", "workout")) return ReminderCategory.HEALTH;
        if (containsAny(lower, "emi", "loan", "bank", "tax", "insurance", "credit card", "salary")) return ReminderCategory.FINANCE;
        if (containsAny(lower, "bike", "car", "service", "clean", "grocer", "milk", "gas")) return ReminderCategory.HOUSEHOLD;
        if (containsAny(lower, "exam", "study", "homework", "assignment", "class")) return ReminderCategory.STUDY;
        if (containsAny(lower, "meeting", "work", "office", "project", "report", "standup")) return ReminderCategory.WORK;
        return ReminderCategory.GENERAL;
    }

    private String buildReminderTitle(String raw) {
        String cleaned = raw.trim()
                .replaceFirst("(?i)^(?:please\\s+)?(?:remind\\s+me\\s+(?:to|about|on|at|every\\s+\\w+)\\s*)", "")
                .replaceFirst("(?i)^(?:please\\s+)?(?:remember\\s+me\\s+to\\s+)", "")
                .replaceFirst("(?i)^(?:naalaikku|naalaiku|nalaiku|naalaiki|nalaiki|today|tomorrow|tmrw|this\\s+month|next\\s+month|adutha\\s+maasam|every\\s+month|monthly|every\\s+day|every\\s+week|every\\s+year|every\\s+\\d+\\s+(?:days?|weeks?|months?|years?))\\s+", "")
                .replaceFirst("^(?:இந்த\\s+மாதம்|அடுத்த\\s+மாதம்)\\s+", "")
                .replaceAll("(?i)\\s+(?:on\\s+the\\s+)?\\d{1,2}(?:st|nd|rd|th)?\\s+(?:of\\s+)?(?:every|each)\\s+month.*$", "")
                .replaceAll("(?i)\\s+monthly(?:\\s+on(?:\\s+the)?)?\\s+\\d{1,2}(?:st|nd|rd|th)?(?:\\s+date)?.*$", "")
                .replaceAll("(?i)\\s+(?:maasam|masam)\\s+\\d{1,2}(?:aam|am|th)?\\s*(?:thethi|thedhi|date)?.*$", "")
                .replaceAll("(?i)\\s+(?:every\\s+month|monthly|every\\s+day|daily|every\\s+week|weekly|every\\s+year|yearly|this\\s+month|next\\s+month|adutha\\s+maasam).*$", "")
                .replaceAll("\\s+(?:செலுத்த\\s+வேண்டும்|கட்ட\\s+வேண்டும்|நினைவூட்டு).*$", "")
                .replaceAll("(?i)\\s+(?:remind\\s+pannu|remind\\s+panu|marakkama\\s+sollu|marakama\\s+sollu|nyabaga\\s+paduthu|kattanum).*$", "")
                .replaceAll("(?i)\\s+at\\s+\\d{1,2}:\\d{2}(?:\\s*(?:am|pm))?.*$", "")
                .replaceAll("(?i)^(?:to|about)\\s+", "")
                .replaceAll("[.!?]+$", "")
                .trim();
        if (cleaned.isBlank() || cleaned.length() < 2) {
            return "Reminder";
        }
        String title = Character.isLetter(cleaned.charAt(0)) && cleaned.charAt(0) < 128
                ? Character.toUpperCase(cleaned.charAt(0)) + cleaned.substring(1)
                : cleaned;
        return title.length() > 180 ? title.substring(0, 180) : title;
    }

    private String buildEventTitle(String raw, EventCategory category) {
        // Strip leading possessives/dates, natural Tanglish/Tamil times, and trailing filler phrases
        String cleaned = raw.trim()
                .replaceFirst("(?i)^(?:please\\s+)?(?:add|save|remember|mark)\\s+(?:that\\s+|an?\\s+)?", "")
                .replaceFirst("(?i)^(?:my|en|ennoda|enoda|enakku|enaku)\\s+", "")
                .replaceFirst("(?i)^(?:naalaikku|naalaiku|nalaiku|naalaiki|nalaiki|nalaki|innaikku|innaiku|inaiku|iniki|today|tomorrow|tmrw)\\s+", "")
                .replaceAll("(?i)\\b(?:morning|kaalaila|kalaila|kaalai|afternoon|madhiyam|evening|saayangalam|maalaikku|night|raathiri|காலை|மதியம்|மாலை|இரவு)\\s+\\d{1,2}(?::\\d{2})?\\s*(?:manikku|maniku|mani|am|pm|மணிக்கு|மணி)?\\b", " ")
                .replaceAll("(?i)\\b\\d{1,2}(?::\\d{2})?\\s*(?:manikku|maniku|mani|am|pm|மணிக்கு|மணி)\\b", " ")
                .replaceAll("(?i)\\s+(?:irukku|iruku)\\s*[.!?]*$", "")
                .replaceFirst("(?i)\\s+(?:is\\s+on|is|on|at)\\s+(?:(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*|\\d{1,4}|today|tomorrow).*$", "")
                .replaceFirst("(?i)\\s+(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\s+\\d{1,2}.*$", "")
                .replaceAll("\\s+", " ")
                .replaceAll("[.!?]+$", "")
                .trim();

        cleaned = TamilNlpUtils.stripTamilDateExpression(cleaned);
        if (cleaned.isBlank() || cleaned.length() < 3) {
            return category.getLabel();
        }
        String title = capitalizeWords(cleaned);
        return title.length() > 180 ? title.substring(0, 180) : title;
    }

    private AssistantMessageResponse tryHandleHouseholdIntent(Long userId, String raw, String lower, String lang) {
        // Pending household repairs
        if (containsAny(lower, "pending repair", "pending household repair", "household repair", "appliance repair", "repairs pending")) {
            List<RepairResponse> pending = householdService.listAllPendingRepairs(userId);
            if (pending.isEmpty()) {
                String reply = "There are no pending household repairs right now.";
                return new AssistantMessageResponse(reply, reply, lang, "HOUSEHOLD_REPAIRS", "HOUSEHOLD", "/household", true, false, false, null, List.of());
            }
            StringBuilder sb = new StringBuilder("Pending household repair(s) (").append(pending.size()).append("): ");
            for (int i = 0; i < Math.min(5, pending.size()); i++) {
                RepairResponse r = pending.get(i);
                if (i > 0) sb.append("; ");
                sb.append(r.assetName()).append(" — ").append(r.title()).append(" (").append(r.status().name()).append(", ").append(r.serviceDate()).append(")");
            }
            sb.append(".");
            String reply = sb.toString();
            return new AssistantMessageResponse(reply, reply, lang, "HOUSEHOLD_REPAIRS", "HOUSEHOLD", "/household", true, false, false, null, List.of());
        }

        // Responsibility / assigned member query ("Who is responsible for paying the electricity bill?")
        if (containsAny(lower, "who is responsible", "who pays", "who is assigned", "assigned to", "whose responsibility")) {
            String keyword = lower
                    .replaceAll("(who is responsible for|who is responsible|who pays for|who pays|who is assigned to|who is assigned|paying|the|for|our|my|a|an|\\?|\\.)", " ")
                    .replaceAll("\\s+", " ").trim();
            List<HouseholdItemResponse> items = householdService.listItems(userId, null, null, null, null).stream()
                    .filter(i -> keyword.isBlank()
                            || i.title().toLowerCase(Locale.ROOT).contains(keyword)
                            || (i.description() != null && i.description().toLowerCase(Locale.ROOT).contains(keyword))
                            || (keyword.contains("electricity") && i.title().toLowerCase(Locale.ROOT).contains("eb")))
                    .toList();
            List<SharedReminderResponse> shared = familyService.listAccessibleSharedReminders(userId).stream()
                    .filter(s -> keyword.isBlank()
                            || s.title().toLowerCase(Locale.ROOT).contains(keyword)
                            || (keyword.contains("electricity") && s.title().toLowerCase(Locale.ROOT).contains("eb")))
                    .toList();

            if (!items.isEmpty()) {
                HouseholdItemResponse top = items.get(0);
                String who = top.assignedToName() != null ? top.assignedToName() : "nobody yet (unassigned)";
                String reply = "For \"" + top.title() + "\""
                        + (top.dueDate() != null ? " (due " + top.dueDate() + ")" : "")
                        + ", the responsible person is " + who + ".";
                Map<String, String> entities = new LinkedHashMap<>();
                entities.put("Item", top.title());
                entities.put("Assigned To", who);
                if (top.dueDate() != null) entities.put("Due Date", top.dueDate().toString());
                return new AssistantMessageResponse(reply, reply, lang, "HOUSEHOLD_RESPONSIBILITY", "HOUSEHOLD", "/household", true, false, false, null, List.of(), "local", false, null, null, entities);
            }
            if (!shared.isEmpty()) {
                SharedReminderResponse sr = shared.get(0);
                String who = sr.assignedToName() != null ? sr.assignedToName() : "nobody yet (unassigned)";
                String reply = "For the shared reminder \"" + sr.title() + "\", the responsible person is " + who + ".";
                return new AssistantMessageResponse(reply, reply, lang, "HOUSEHOLD_RESPONSIBILITY", "FAMILY", "/family", true, false, false, null, List.of());
            }
            String reply = "I couldn't find a matching household bill or task assigned to anyone yet. You can create or assign one on the Household page.";
            return new AssistantMessageResponse(reply, reply, lang, "HOUSEHOLD_RESPONSIBILITY", "HOUSEHOLD", "/household", true, false, false, null, List.of());
        }

        // Appliance / asset warranty expiry query ("When does our refrigerator warranty expire?")
        if (lower.contains("warranty") && containsAny(lower, "expire", "expiry", "when", "valid")) {
            String keyword = lower
                    .replaceAll("(when does|when is|does|our|my|the|warranty|expire|expires|expiry|date|valid|until|end|\\?|\\.)", " ")
                    .replaceAll("\\s+", " ").trim();
            List<AssetResponse> assets = householdService.listAssets(userId, null, null, null, false, "warranty").stream()
                    .filter(a -> !keyword.isBlank()
                            && (a.name().toLowerCase(Locale.ROOT).contains(keyword)
                                    || (a.brand() != null && a.brand().toLowerCase(Locale.ROOT).contains(keyword))
                                    || (a.model() != null && a.model().toLowerCase(Locale.ROOT).contains(keyword))
                                    || (keyword.contains("fridge") && a.name().toLowerCase(Locale.ROOT).contains("refrigerator"))
                                    || (keyword.contains("refrigerator") && a.name().toLowerCase(Locale.ROOT).contains("fridge"))))
                    .toList();
            if (!assets.isEmpty()) {
                AssetResponse a = assets.get(0);
                if (a.warrantyExpiryDate() == null) {
                    String reply = "I found \"" + a.name() + "\" in Household Assets, but no warranty expiry date is saved yet.";
                    return new AssistantMessageResponse(reply, reply, lang, "HOUSEHOLD_WARRANTY", "HOUSEHOLD", "/household", true, false, false, null, List.of());
                }
                String reply = a.name() + (a.warrantyExpired() ? " warranty expired on " : " warranty expires on ")
                        + a.warrantyExpiryDate()
                        + (a.brand() != null ? " (" + a.brand() + ")" : "") + ".";
                Map<String, String> entities = new LinkedHashMap<>();
                entities.put("Asset", a.name());
                entities.put("Warranty Expiry", a.warrantyExpiryDate().toString());
                return new AssistantMessageResponse(reply, reply, lang, "HOUSEHOLD_WARRANTY", "HOUSEHOLD", "/household", true, false, false, null, List.of(), "local", false, null, null, entities);
            }
            // Fall through to DocumentService if no matching household asset exists
        }

        return null;
    }

    private AssistantMessageResponse buildPrepareDocumentUploadResponse(
            Long userId, String raw, String rawLabel, String lang
    ) {
        String cleanLabel = rawLabel.replaceAll("(?i)\\b(?:category|folder|section)\\b", "").replaceAll("\\s+", " ").trim();
        String displayName = cleanLabel.isBlank() ? "Document" : capitalizeWords(cleanLabel);
        if (displayName.length() > 180) displayName = displayName.substring(0, 180);

        DocumentCategory category = inferDocumentCategory((raw + " " + cleanLabel).toLowerCase(Locale.ROOT));
        if (category == null) category = DocumentCategory.OTHER;

        String route = "/documents?action=upload&category=" + category.name()
                + "&name=" + java.net.URLEncoder.encode(displayName, java.nio.charset.StandardCharsets.UTF_8);

        PendingAction action = new PendingAction(
                "PREPARE_DOCUMENT_UPLOAD",
                "DOCUMENTS",
                displayName,
                raw,
                null,
                route,
                "Prepare upload for \"" + displayName + "\" under " + category.getLabel(),
                null, null, null, null, null, null,
                null, null, null, null, null,
                null, null, null, null, null, null, null, null,
                displayName,
                category
        );

        String reply = localized(lang,
                "Got it! Shall I prepare Secure Documents to save \"" + displayName + "\" under " + category.getLabel()
                        + "? (You'll choose the PDF or image file on the Documents page so it can be encrypted securely.)",
                "சரி! \"" + displayName + "\" ஆவணத்தை " + category.getLabel()
                        + " பிரிவில் சேமிக்க Secure Documents-ஐ தயார் செய்யவா?",
                "Seri! \"" + displayName + "\" document-a " + category.getLabel()
                        + " category-la upload panna ready pannava? (Documents page-la file choose pannikonga.)",
                "ठीक है! क्या मैं \"" + displayName + "\" को " + category.getLabel()
                        + " श्रेणी में अपलोड करने के लिए Secure Documents तैयार करूँ?",
                "సరే! \"" + displayName + "\" పత్రాన్ని " + category.getLabel()
                        + " విభాగంలో అప్‌లోడ్ చేయడానికి Secure Documents సిద్ధం చేయనా?",
                "ಸರಿ! \"" + displayName + "\" ದಾಖಲೆಯನ್ನು " + category.getLabel()
                        + " ವಿಭಾಗದಲ್ಲಿ ಅಪ್‌ಲೋಡ್ ಮಾಡಲು Secure Documents ಸಿದ್ಧಪಡಿಸಲೇ?"
        );

        Map<String, String> entities = new LinkedHashMap<>();
        entities.put("Document Name", displayName);
        entities.put("Category", category.getLabel());
        entities.put("Action", "Upload & Encrypt");
        return confirmDraftResponse(userId, reply, lang, "PREPARE_DOCUMENT_UPLOAD", "DOCUMENTS", route, action, entities);
    }

    private DocumentCategory inferDocumentCategory(String lower) {
        if (containsAny(lower, "insurance")) return DocumentCategory.INSURANCE;
        if (containsAny(lower, "education", "certificate", "degree", "marksheet")) return DocumentCategory.EDUCATION_CERTIFICATES;
        if (containsAny(lower, "rental", "lease", "rent agreement")) return DocumentCategory.RENTAL_AGREEMENTS;
        if (containsAny(lower, "electricity", "eb bill", "water bill", "internet", "bill", "receipt", "invoice")) return DocumentCategory.BILLS_AND_RECEIPTS;
        if (containsAny(lower, "warranty")) return DocumentCategory.WARRANTIES;
        if (containsAny(lower, "medical", "prescription", "hospital")) return DocumentCategory.MEDICAL_DOCUMENTS;
        if (containsAny(lower, "vehicle", "bike", "car", "rc book", "license", "licence")) return DocumentCategory.VEHICLE_DOCUMENTS;
        if (containsAny(lower, "property", "deed")) return DocumentCategory.PROPERTY_DOCUMENTS;
        if (containsAny(lower, "bank", "statement", "passbook")) return DocumentCategory.BANK_DOCUMENTS;
        if (containsAny(lower, "identity", "aadhaar", "pan", "passport")) return DocumentCategory.IDENTITY_DOCUMENTS;
        return null;
    }

    private AssistantMessageResponse handleDocumentIntent(Long userId, String lower, String lang) {
        // Security guardrail: never reveal raw contents, ID numbers, or OCR text from private documents in ordinary chat
        if (containsAny(lower, "read out", "read my", "number", "contents", "ocr text", "show text", "aadhaar number", "pan number", "passport number")) {
            String reply = "For your privacy, I never read out document numbers or private file contents in chat. Please open Secure Documents to view or download your encrypted files safely.";
            return new AssistantMessageResponse(reply, reply, lang, "DOCUMENT_PRIVATE_GUARD", "DOCUMENTS", "/documents", true, true, false, null, List.of());
        }

        DocumentCategory inferredCategory = inferDocumentCategory(lower);

        boolean askingExpiry = containsAny(lower, "expire", "expiry", "valid until", "due date");
        String keyword = extractDocKeyword(lower);

        List<DocumentResponse> all = documentService.listDocuments(userId, null, inferredCategory, false, false);
        List<DocumentResponse> matched = keyword.isBlank()
                ? all
                : all.stream()
                        .filter(d -> d.displayName().toLowerCase(Locale.ROOT).contains(keyword)
                                || d.originalFilename().toLowerCase(Locale.ROOT).contains(keyword)
                                || (d.description() != null && d.description().toLowerCase(Locale.ROOT).contains(keyword)))
                        .toList();
        if (matched.isEmpty() && !keyword.isBlank()) {
            // Fall back to category-level matches if exact keyword didn't hit
            matched = all;
        }

        if (matched.isEmpty()) {
            String catLabel = inferredCategory != null ? inferredCategory.getLabel() : "matching";
            String reply = "I couldn't find any " + catLabel.toLowerCase(Locale.ROOT)
                    + " documents uploaded in your Secure Documents yet. You can upload PDF or image files on the Documents page.";
            return new AssistantMessageResponse(reply, reply, lang, "DOCUMENT_SEARCH", "DOCUMENTS", "/documents", true, false, false, null, List.of());
        }

        if (askingExpiry) {
            List<DocumentResponse> withExpiry = matched.stream().filter(d -> d.expiryDate() != null).limit(5).toList();
            if (withExpiry.isEmpty()) {
                String reply = "I found " + matched.size() + " matching document(s), but none have an expiry date saved yet. You can add an expiry date from the Documents page.";
                return new AssistantMessageResponse(reply, reply, lang, "DOCUMENT_EXPIRY", "DOCUMENTS", "/documents", true, false, false, null, List.of());
            }
            StringBuilder sb = new StringBuilder("Here are the expiry dates for your matching document(s): ");
            for (int i = 0; i < withExpiry.size(); i++) {
                DocumentResponse d = withExpiry.get(i);
                if (i > 0) sb.append("; ");
                sb.append(d.displayName())
                        .append(d.expired() ? " expired on " : " expires on ")
                        .append(d.expiryDate());
            }
            sb.append(".");
            String reply = sb.toString();
            return new AssistantMessageResponse(reply, reply, lang, "DOCUMENT_EXPIRY", "DOCUMENTS", "/documents", true, false, false, null, List.of());
        }

        List<DocumentResponse> top = matched.stream().limit(5).toList();
        StringBuilder sb = new StringBuilder("I found ").append(matched.size())
                .append(matched.size() == 1 ? " document" : " documents")
                .append(" in your Secure Documents: ");
        for (int i = 0; i < top.size(); i++) {
            DocumentResponse d = top.get(i);
            if (i > 0) sb.append(", ");
            sb.append(d.displayName()).append(" (").append(d.categoryLabel());
            if (d.expiryDate() != null) sb.append(", exp ").append(d.expiryDate());
            sb.append(")");
        }
        sb.append(".");
        String reply = sb.toString();
        return new AssistantMessageResponse(reply, reply, lang, "DOCUMENT_SEARCH", "DOCUMENTS", "/documents", true, false, false, null, List.of());
    }

    private String extractDocKeyword(String lower) {
        return lower
                .replaceAll("(find my|show my|where is my|when does my|expire|expiry|documents?|files?|please|the|my|me|list|all|certificates?|agreements?)", " ")
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private NoteCategory suggestNoteCategory(String lower) {
        if (containsAny(lower, "address", "street", "road", "pincode", "home")) return NoteCategory.ADDRESS;
        if (containsAny(lower, "instruction", "step", "how to")) return NoteCategory.INSTRUCTION;
        if (containsAny(lower, "promise", "commit", "agreed")) return NoteCategory.COMMITMENT;
        if (containsAny(lower, "private", "personal")) return NoteCategory.PRIVATE;
        return NoteCategory.GENERAL;
    }

    private String buildNoteTitle(String content) {
        String clean = content.replaceAll("\\s+", " ").trim();
        if (clean.length() <= 48) return clean;
        int cut = clean.lastIndexOf(' ', 48);
        return (cut > 16 ? clean.substring(0, cut) : clean.substring(0, 48)) + "…";
    }

    private String extractSearchKeyword(String lower) {
        return lower
                .replaceAll("(where did i save|find my note|show my notes|search memory|what did i note|my notes|enna note|notes kaattu|about|for|the|my|please)", " ")
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private boolean containsAny(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n)) return true;
        }
        return false;
    }

    private AssistantMessageResponse tryHandleActiveConversation(
            Long userId, String raw, String lower, String lang, String ipAddress
    ) {
        UserConversationState state = contextStore.getActive(userId);
        if (state == null) return null;

        // Allow user to cancel any active follow-up or pending draft naturally
        if (CANCEL_PATTERN.matcher(raw).matches()) {
            contextStore.clear(userId);
            String reply = localized(lang,
                    "Okay, I cancelled that. Nothing was saved.",
                    "சரி, அதை ரத்து செய்துவிட்டேன். எதுவும் சேமிக்கப்படவில்லை.",
                    "Seri, adha cancel panniten. Edhuvum save pannala.",
                    "ठीक है, मैंने इसे रद्द कर दिया। कुछ भी सहेजा नहीं गया।",
                    "సరే, రద్దు చేసాను. ఏదీ సేవ్ చేయలేదు.",
                    "ಸರಿ, ರದ್ದು ಮಾಡಿದ್ದೇನೆ. ಏನನ್ನೂ ಉಳಿಸಲಾಗಿಲ್ಲ."
            );
            return new AssistantMessageResponse(reply, reply, lang, "CANCELLED", "ASSISTANT", "/assistant", true, false, false, null, List.of());
        }

        // Clarification option selection ("1", "2", "option 1", etc.)
        if (state.hasClarificationOptions()) {
            Matcher optMatcher = OPTION_SELECTION_PATTERN.matcher(raw);
            if (optMatcher.matches()) {
                List<ClarificationOption> options = state.clarificationOptions();
                int chosen;
                try {
                    chosen = Integer.parseInt(optMatcher.group(1));
                } catch (NumberFormatException ex) {
                    chosen = -1;
                }
                if (chosen < 1 || chosen > options.size()) {
                    // Keep clarification context active so the user can retry with a valid number
                    String invalidMsg = localized(lang,
                            "Please reply with a valid number between 1 and " + options.size() + " (or type \"cancel\").",
                            "தயவுசெய்து 1 முதல் " + options.size() + " வரை சரியான எண்ணைத் தேர்ந்தெடுக்கவும் (அல்லது \"ரத்து\" எனத் தட்டச்சு செய்யவும்).",
                            "1-la irundhu " + options.size() + " kulla valid number reply pannunga (illa \"cancel\" nu sollunga).",
                            "कृपया 1 से " + options.size() + " के बीच सही नंबर चुनें (या \"cancel\" लिखें)।",
                            "దయచేసి 1 నుండి " + options.size() + " మధ్య సరైన సంఖ్యను ఎంచుకోండి.",
                            "ದಯವಿಟ್ಟು 1 ರಿಂದ " + options.size() + " ಒಳಗಿನ ಸಂಖ್ಯೆಯನ್ನು ಆಯ್ಕೆ ಮಾಡಿ."
                    );
                    Map<String, String> entities = new LinkedHashMap<>();
                    entities.put("Options", "1–" + options.size());
                    return new AssistantMessageResponse(
                            invalidMsg, invalidMsg, lang, "SEARCH_CLARIFICATION_INVALID",
                            options.get(0).module(), options.get(0).route(),
                            true, false, false, null, List.of(),
                            "local", false, null, "clarification", entities
                    );
                }

                ClarificationOption selected = options.get(chosen - 1);
                contextStore.clear(userId);
                return personalSearchService.resolveSelection(userId, selected, lang, ipAddress);
            }
            // User typed text instead of a number (e.g., refined search or new request) — clear stale clarification list
            contextStore.clear(userId);
            return null;
        }

        // Natural affirmative confirmation ("yes", "confirm", "seri") when a PendingAction is waiting
        if (state.hasPendingConfirmation() && AFFIRM_PATTERN.matcher(raw).matches()) {
            PendingAction pending = state.pendingConfirmation();
            contextStore.clear(userId);
            try {
                AssistantConfirmResponse executed = actionExecutor.executeFromPending(userId, pending, lang, ipAddress);
                return new AssistantMessageResponse(
                        executed.message(), executed.spokenMessage(), lang,
                        "CONFIRMED_" + pending.actionType(), pending.module(), executed.route(),
                        true, false, false, null, List.of()
                );
            } catch (Exception ex) {
                String msg = "I couldn't save that right now: " + ex.getMessage();
                return new AssistantMessageResponse(msg, msg, lang, "CONFIRM_FAILED", pending.module(), pending.route(), true, false, false, null, List.of());
            }
        }

        // Multi-turn slot filling for missing details
        if (state.hasSlotDraft()) {
            // If user clearly switches to a brand-new intent, drop stale draft so it never hijacks the new request
            if (containsAny(lower,
                    "password", "vault", "daily briefing", "show my notes", "upcoming event", "my reminder",
                    "need to collect", "do i owe", "i lent ", "i gave ", "i borrowed ", "returned ", "paid back",
                    "remember this", "remember that", "save a note", "add note", "find my", "where did i save",
                    "birthday", "anniversary", "remind me", "remind pannu", "நினைவூட்டு")) {
                contextStore.clear(userId);
                return null;
            }
            SlotDraft draft = state.slotDraft();
            if ("CREATE_NOTE".equals(draft.intent()) && "content".equals(draft.missingSlot())) {
                contextStore.clear(userId);
                return buildNoteConfirmationResponse(userId, raw, lang);
            }
            if ("CREATE_LENT".equals(draft.intent()) && "amount".equals(draft.missingSlot())) {
                Matcher m = AMOUNT_ONLY_PATTERN.matcher(raw);
                if (m.find()) {
                    BigDecimal amount = parseMoney(m.group(1));
                    if (amount != null && amount.compareTo(BigDecimal.ZERO) > 0) {
                        LocalDate txDate = draft.date() != null ? draft.date() : LocalDate.now(ZoneId.of("Asia/Kolkata"));
                        PendingAction action = new PendingAction(
                                "CREATE_LENT", "MONEY",
                                "Lent to " + draft.personName(), draft.originalMessage(),
                                null, "/money",
                                "Record ₹" + amount.toPlainString() + " lent to " + draft.personName(),
                                FinancialRecordType.LENT, draft.personName(), amount, txDate, null, null
                        );
                        String reply = "Got it! You lent " + draft.personName() + " ₹" + amount.toPlainString()
                                + " on " + txDate + ". Shall I save this in Money Management?";
                        return confirmDraftResponse(userId, reply, lang, "CREATE_LENT", "MONEY", "/money", action, Map.of(
                                "Type", "Lent",
                                "Person", draft.personName(),
                                "Amount", "₹" + amount.toPlainString(),
                                "Date", txDate.toString()
                        ));
                    }
                }
                String retry = "Please tell me the amount in rupees you lent " + draft.personName() + " (or say \"cancel\").";
                return slotFillResponse(retry, lang, "CREATE_LENT", "MONEY", "/money", "amount", Map.of("Person", draft.personName()));
            }
            if ("CREATE_EVENT".equals(draft.intent()) && "date".equals(draft.missingSlot())) {
                LocalDate parsedDate = extractEventDate(raw, draft.eventRecurrence());
                if (parsedDate != null) {
                    LocalTime t = extractEventTime(raw) != null ? extractEventTime(raw) : draft.time();
                    PendingAction action = new PendingAction(
                            "CREATE_EVENT", "IMPORTANT_DAYS",
                            draft.title(), draft.originalMessage(),
                            null, "/important-days",
                            "Save " + draft.eventCategory().getLabel() + " on " + parsedDate,
                            null, null, null, null, null, null,
                            draft.eventCategory(), parsedDate, t, draft.eventRecurrence(), draft.reminderOffsetDays()
                    );
                    String reply = localized(lang,
                            "Perfect! Shall I save \"" + draft.title() + "\" (" + draft.eventCategory().getLabel()
                                    + ") on " + parsedDate + (draft.eventRecurrence() == EventRecurrence.YEARLY ? ", repeating yearly" : "")
                                    + " in Important Days?",
                            "சிறப்பு! \"" + draft.title() + "\" (" + draft.eventCategory().getLabel()
                                    + ") பதிவை " + parsedDate + (draft.eventRecurrence() == EventRecurrence.YEARLY ? " (ஒவ்வொரு வருடமும்)" : "")
                                    + " அன்று Important Days-இல் சேமிக்கவா?",
                            "Super! \"" + draft.title() + "\" (" + draft.eventCategory().getLabel()
                                    + ") " + parsedDate + (draft.eventRecurrence() == EventRecurrence.YEARLY ? " (ovvoru varushamum)" : "")
                                    + " annikku Important Days-la save pannava?",
                            "बढ़िया! क्या मैं \"" + draft.title() + "\" (" + draft.eventCategory().getLabel()
                                    + ") को " + parsedDate + " के लिए Important Days में सहेज लूँ?",
                            "అద్భుతం! \"" + draft.title() + "\" (" + draft.eventCategory().getLabel()
                                    + ") ను " + parsedDate + "న Important Daysలో సేవ్ చేయనా?",
                            "ಸೂಪರ್! \"" + draft.title() + "\" (" + draft.eventCategory().getLabel()
                                    + ") ಅನ್ನು " + parsedDate + " ರಂದು Important Days ನಲ್ಲಿ ಉಳಿಸಲೇ?"
                    );
                    Map<String, String> entities = new LinkedHashMap<>();
                    entities.put("Title", draft.title());
                    entities.put("Category", draft.eventCategory().getLabel());
                    entities.put("Date", parsedDate.toString());
                    if (t != null) entities.put("Time", t.toString());
                    entities.put("Recurrence", draft.eventRecurrence().name());
                    return confirmDraftResponse(userId, reply, lang, "CREATE_EVENT", "IMPORTANT_DAYS", "/important-days", action, entities);
                }
                String retry = "I didn't catch a date. Try something like \"December 25\" or \"2027-03-12\" (or say \"cancel\").";
                return slotFillResponse(retry, lang, "CREATE_EVENT", "IMPORTANT_DAYS", "/important-days", "date", Map.of("Title", draft.title()));
            }
            if ("CREATE_REMINDER".equals(draft.intent())) {
                if ("title".equals(draft.missingSlot())) {
                    String title = buildReminderTitle(raw);
                    LocalDate d = extractEventDate(raw, EventRecurrence.NONE);
                    LocalTime t = extractEventTime(raw);
                    if (d != null || t != null) {
                        LocalDate finalDate = d != null ? d : LocalDate.now(ZoneId.of("Asia/Kolkata"));
                        LocalTime finalTime = t != null ? t : LocalTime.of(9, 0);
                        PendingAction action = new PendingAction(
                                "CREATE_REMINDER", "REMINDERS",
                                title, raw, null, "/reminders",
                                "Schedule reminder \"" + title + "\" on " + finalDate + " at " + finalTime,
                                null, null, null, null, null, null,
                                null, null, null, null, null,
                                inferReminderCategory(lower), ReminderRecurrence.ONCE, 1,
                                finalDate, null, finalTime, "Asia/Kolkata", true
                        );
                        String reply = "Got it! Shall I schedule \"" + title + "\" on " + finalDate + " at " + finalTime + "?";
                        return confirmDraftResponse(userId, reply, lang, "CREATE_REMINDER", "REMINDERS", "/reminders", action, Map.of(
                                "Title", title,
                                "Date", finalDate.toString(),
                                "Time", finalTime.toString()
                        ));
                    }
                    contextStore.putSlotFilling(userId, new SlotDraft(
                            "CREATE_REMINDER", "date_time", raw, title, null, null, null,
                            null, null, null, null, null, inferReminderCategory(lower), ReminderRecurrence.ONCE, 1, lang
                    ));
                    String reply = localized(lang,
                            "Got it! When should I remind you about \"" + title + "\"?",
                            "சரி! \"" + title + "\" நினைவூட்டலுக்கு எப்போது நேரம் வைக்க வேண்டும்?",
                            "Seri! \"" + title + "\" reminder eppo vekkanum?",
                            "ठीक है! \"" + title + "\" की याद कब दिलाऊँ?",
                            "సరే! \"" + title + "\" ఎప్పుడు గుర్తు చేయాలి?",
                            "ಸರಿ! \"" + title + "\" ಯಾವಾಗ ಜ್ಞಾಪಿಸಬೇಕು?"
                    );
                    return slotFillResponse(reply, lang, "CREATE_REMINDER", "REMINDERS", "/reminders", "date_time", Map.of("Title", title));
                }
                if ("date_time".equals(draft.missingSlot())) {
                    LocalDate d = extractEventDate(raw, EventRecurrence.NONE);
                    LocalTime t = extractEventTime(raw);
                    if (d != null || t != null) {
                        LocalDate finalDate = d != null ? d : LocalDate.now(ZoneId.of("Asia/Kolkata"));
                        LocalTime finalTime = t != null ? t : LocalTime.of(9, 0);
                        PendingAction action = new PendingAction(
                                "CREATE_REMINDER", "REMINDERS",
                                draft.title(), draft.originalMessage(), null, "/reminders",
                                "Schedule reminder \"" + draft.title() + "\" on " + finalDate + " at " + finalTime,
                                null, null, null, null, null, null,
                                null, null, null, null, null,
                                draft.reminderCategory(), draft.reminderRecurrence(), draft.reminderInterval(),
                                finalDate, null, finalTime, "Asia/Kolkata", true
                        );
                        String reply = localized(lang,
                                "Got it! Shall I schedule \"" + draft.title() + "\" on " + finalDate + " at " + finalTime + "?",
                                "புரிந்தது! \"" + draft.title() + "\" நினைவூட்டலை " + finalDate + " (" + finalTime + ") சேமிக்கலாமா?",
                                "Seri! \"" + draft.title() + "\" reminder-a " + finalDate + " (" + finalTime + ") schedule pannava?",
                                "समझ गया! क्या मैं \"" + draft.title() + "\" रिमाइंडर " + finalDate + " (" + finalTime + ") के लिए सेव कर दूँ?",
                                "అర్థమైంది! \"" + draft.title() + "\" రిమైండర్‌ను " + finalDate + " (" + finalTime + ") షెడ్యూల్ చేయనా?",
                                "ಅರ್ಥವಾಯಿತು! \"" + draft.title() + "\" ಜ್ಞಾಪನೆಯನ್ನು " + finalDate + " (" + finalTime + ") ಶೆಡ್ಯೂಲ್ ಮಾಡಲೇ?"
                        );
                        return confirmDraftResponse(userId, reply, lang, "CREATE_REMINDER", "REMINDERS", "/reminders", action, Map.of(
                                "Title", draft.title(),
                                "Category", draft.reminderCategory().getLabel(),
                                "Date", finalDate.toString(),
                                "Time", finalTime.toString()
                        ));
                    }
                    if (looksLikeNewQuery(lower)) {
                        contextStore.clear(userId);
                        return null;
                    }
                    String retry = localized(lang,
                            "Please share a date or time like \"tomorrow at 8:30 AM\" (or say \"cancel\").",
                            "தயவுசெய்து தேதி அல்லது நேரம் சொல்லுங்கள் (உதாரணம்: \"2027-01-05\" அல்லது \"ரத்து\").",
                            "Date illa time sollunga (e.g., \"tomorrow at 8:30 AM\" or \"cancel\").",
                            "कृपया तारीख या समय बताएं (या \"cancel\" कहें)।",
                            "దయచేసి తేదీ లేదా సమయం చెప్పండి.",
                            "ದಯವಿಟ್ಟು ದಿನಾಂಕ ಅಥವಾ ಸಮಯ ತಿಳಿಸಿ."
                    );
                    return slotFillResponse(retry, lang, "CREATE_REMINDER", "REMINDERS", "/reminders", "date_time", Map.of("Title", draft.title()));
                }
            }
        }
        return null;
    }

    private AssistantMessageResponse runPersonalSearch(Long userId, String raw, String lang) {
        SearchOutcome outcome = personalSearchService.search(userId, raw, lang);
        if (outcome.needsClarification() && !outcome.hits().isEmpty()) {
            List<ClarificationOption> options = outcome.hits().stream()
                    .map(h -> new ClarificationOption(
                            h.module(), h.route(), h.recordId(), h.title(),
                            h.summaryLine(), h.date(), h.amount(), h.category(), h.sensitive()
                    ))
                    .toList();
            contextStore.putClarification(userId, options, lang);
        }
        return outcome.response();
    }

    private AssistantMessageResponse buildNoteConfirmationResponse(Long userId, String noteContent, String lang) {
        String title = buildNoteTitle(noteContent);
        NoteCategory category = suggestNoteCategory(noteContent.toLowerCase(Locale.ROOT));
        PendingAction action = new PendingAction(
                "CREATE_NOTE", "MY_MEMORY", title, noteContent, category, "/memory",
                "Save note to My Memory (" + category.name() + ")"
        );
        String reply = localized(lang,
                "Got it! Shall I save this note in My Memory: \"" + noteContent + "\"?",
                "புரிந்தது! இந்தக் குறிப்பை My Memory-இல் சேமிக்கவா: \"" + noteContent + "\"?",
                "Seri! Indha note-a My Memory-la save pannava: \"" + noteContent + "\"?",
                "ठीक है! क्या मैं इसे My Memory में सहेज लूँ: \"" + noteContent + "\"?",
                "సరే! దీనిని My Memoryలో సేవ్ చేయాలా: \"" + noteContent + "\"?",
                "ಸರಿ! ಇದನ್ನು My Memory ನಲ್ಲಿ ಉಳಿಸಲೇ: \"" + noteContent + "\"?"
        );
        return confirmDraftResponse(userId, reply, lang, "CREATE_NOTE", "MY_MEMORY", "/memory", action, Map.of(
                "Title", title,
                "Category", category.name()
        ));
    }

    private AssistantMessageResponse buildDailyBriefing(Long userId, String lang) {
        ReminderDashboardResponse rem = reminderService.getDashboard(userId);
        List<ImportantDayResponse> events = importantDayService.listUpcoming(userId, 7, 5);
        MoneySummaryResponse money = moneyService.getSummary(userId);

        String reply = "Here's your live summary: "
                + rem.overdue().size() + " overdue reminder(s), "
                + rem.today().size() + " reminder(s) due today, "
                + events.size() + " important day(s) in the next 7 days, "
                + "₹" + money.outstandingToReceive().toPlainString() + " to collect, and "
                + "₹" + money.outstandingToPay().toPlainString() + " to repay.";
        Map<String, String> entities = new LinkedHashMap<>();
        entities.put("Overdue", String.valueOf(rem.overdue().size()));
        entities.put("Due Today", String.valueOf(rem.today().size()));
        entities.put("Events (7d)", String.valueOf(events.size()));
        entities.put("To Collect", "₹" + money.outstandingToReceive().toPlainString());
        entities.put("To Repay", "₹" + money.outstandingToPay().toPlainString());
        return new AssistantMessageResponse(
                reply, reply, lang, "DAILY_BRIEFING", "ASSISTANT", "/",
                true, false, false, null, List.of(),
                "local", false, null, null, entities
        );
    }

    private AssistantMessageResponse confirmDraftResponse(
            Long userId, String reply, String lang, String intent, String module,
            String route, PendingAction action, Map<String, String> entities
    ) {
        contextStore.putPendingConfirmation(userId, action, lang);
        return new AssistantMessageResponse(
                reply, reply, lang, intent, module, route,
                true, false, true, action, List.of(),
                "local", false, null, null, entities
        );
    }

    private AssistantMessageResponse slotFillResponse(
            String reply, String lang, String intent, String module,
            String route, String missingSlot, Map<String, String> entities
    ) {
        return new AssistantMessageResponse(
                reply, reply, lang, intent + "_MISSING_" + missingSlot.toUpperCase(Locale.ROOT),
                module, route, true, false, false, null, List.of(),
                "local", false, null, missingSlot, entities
        );
    }

    private static boolean looksLikeNewQuery(String lower) {
        if (lower == null || lower.isBlank()) return false;
        String s = lower.trim();
        return s.endsWith("?")
                || s.startsWith("who ")
                || s.startsWith("what ")
                || s.startsWith("when ")
                || s.startsWith("where ")
                || s.startsWith("how ")
                || s.startsWith("show ")
                || s.startsWith("find ")
                || s.startsWith("list ")
                || s.startsWith("remind me ");
    }

    private String sanitize(String value) {
        if (value == null || value.isBlank()) return "text";
        return value.replaceAll("[^a-zA-Z0-9_-]", "").toLowerCase(Locale.ROOT);
    }

    private String localized(String lang, String en, String ta, String tanglish, String hi, String te, String kn) {
        return switch (lang) {
            case "ta-IN" -> ta;
            case "tanglish" -> tanglish;
            case "hi-IN" -> hi;
            case "te-IN" -> te;
            case "kn-IN" -> kn;
            default -> en;
        };
    }
}
