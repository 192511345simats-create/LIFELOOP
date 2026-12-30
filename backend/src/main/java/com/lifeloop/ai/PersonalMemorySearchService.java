package com.lifeloop.ai;

import com.lifeloop.ai.AssistantDtos.AssistantMessageResponse;
import com.lifeloop.ai.AssistantDtos.MemoryMatch;
import com.lifeloop.ai.ConversationContextStore.ClarificationOption;
import com.lifeloop.document.DocumentDtos.DocumentResponse;
import com.lifeloop.document.DocumentService;
import com.lifeloop.dto.NoteDtos.NoteResponse;
import com.lifeloop.enums.NoteCategory;
import com.lifeloop.events.ImportantDayDtos.ImportantDayResponse;
import com.lifeloop.events.ImportantDayService;
import com.lifeloop.exception.ResourceNotFoundException;
import com.lifeloop.money.MoneyDtos.FinancialRecordDetailResponse;
import com.lifeloop.money.MoneyDtos.FinancialRecordResponse;
import com.lifeloop.money.MoneyDtos.MoneyFilter;
import com.lifeloop.money.MoneyService;
import com.lifeloop.reminder.ReminderDtos.OccurrenceResponse;
import com.lifeloop.reminder.ReminderDtos.ReminderDashboardResponse;
import com.lifeloop.reminder.ReminderDtos.ReminderResponse;
import com.lifeloop.reminder.ReminderService;
import com.lifeloop.service.NoteService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Month;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Context-aware personal search across all implemented LIFELOOP modules:
 * - My Memory (notes)
 * - Secure Documents (metadata ONLY — never decrypted file contents or OCR text)
 * - Money Management (lent, borrowed, income, expense, outstanding balances)
 * - Important Days (upcoming & historical events)
 * - Reminders (overdue, today, upcoming occurrences)
 *
 * Security guarantees:
 * - Strictly scoped by authenticated userId via each module's owner-scoped service.
 * - NEVER queries Password Vault credentials, master passwords, or encryption keys.
 * - Marks NoteCategory.PRIVATE hits as sensitive so their contents are NEVER sent to the LLM.
 * - Never invents missing records; asks clarification when multiple records match ambiguously.
 */
@Service
public class PersonalMemorySearchService {

    private static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Kolkata");

    private static final Set<String> STOP_WORDS = Set.of(
            "what", "where", "when", "who", "which", "how", "much", "did", "do", "does", "is", "are",
            "was", "were", "the", "a", "an", "my", "me", "i", "to", "for", "of", "in", "on", "at",
            "by", "with", "about", "from", "save", "saved", "find", "show", "tell", "give", "get",
            "list", "search", "lookup", "look", "up", "have", "has", "any", "all", "everything",
            "records", "record", "data", "info", "information", "details", "detail", "please",
            "still", "there", "that", "this", "it", "can", "you", "expire", "expires", "expiry",
            "due", "scheduled", "over", "above", "under", "below", "less", "more", "than", "rupees",
            "rs", "inr", "rooba", "money", "lent", "lend", "borrowed", "spent", "paid", "owed",
            "owe", "pending", "evlo", "evalo", "yenga", "enga", "yengae", "enna", "eppo", "eppa", "irukku", "iruku", "kuduthen",
            "vaangunen", "kaattu", "sollu", "en", "ennoda", "enoda", "naan", "nan", "and", "or",
            "panna", "vecha", "vachiruken", "vachirukken", "vaichen", "vechiken", "vechiruken", "kitta",
            "naalaiku", "naalaikku", "nalaiku", "nalaiki", "innaiku", "innaikku", "nethu",
            "எங்க", "எங்கே", "இருக்கு", "இருக்கிறது", "வைத்த", "சேமித்த", "நான்", "என்", "என்ன",
            "note", "notes", "memory", "document", "documents", "doc", "docs", "file", "files",
            "event", "events", "reminder", "reminders", "bill", "bills"
    );

    private static final Pattern AMOUNT_GT_PATTERN = Pattern.compile(
            "(?:over|above|greater\\s+than|more\\s+than|>=?|at\\s+least)\\s*(?:rs\\.?|inr|₹)?\\s*([0-9]+(?:\\.[0-9]{1,2})?)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern AMOUNT_LT_PATTERN = Pattern.compile(
            "(?:under|below|less\\s+than|<=?|at\\s+most)\\s*(?:rs\\.?|inr|₹)?\\s*([0-9]+(?:\\.[0-9]{1,2})?)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern EXACT_AMOUNT_PATTERN = Pattern.compile(
            "(?:₹|rs\\.?|inr)\\s*([0-9]+(?:\\.[0-9]{1,2})?)|([0-9]+(?:\\.[0-9]{1,2})?)\\s*(?:rupees|rooba|rs\\.?|inr)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern ISO_DATE_PATTERN = Pattern.compile("\\b(\\d{4}-\\d{2}-\\d{2})\\b");
    private static final Pattern MONTH_DAY_PATTERN = Pattern.compile(
            "\\b(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\s+(\\d{1,2})(?:st|nd|rd|th)?(?:[,\\s]+(\\d{4}))?\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Map<String, Month> MONTHS = Map.ofEntries(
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

    private final NoteService noteService;
    private final DocumentService documentService;
    private final MoneyService moneyService;
    private final ImportantDayService importantDayService;
    private final ReminderService reminderService;

    public PersonalMemorySearchService(
            NoteService noteService,
            DocumentService documentService,
            MoneyService moneyService,
            ImportantDayService importantDayService,
            ReminderService reminderService
    ) {
        this.noteService = noteService;
        this.documentService = documentService;
        this.moneyService = moneyService;
        this.importantDayService = importantDayService;
        this.reminderService = reminderService;
    }

    public SearchOutcome search(Long userId, String rawQuery, String lang) {
        String lower = rawQuery == null ? "" : rawQuery.toLowerCase(Locale.ROOT);
        ParsedQuery pq = parseQuery(rawQuery == null ? "" : rawQuery, lower);

        List<SearchHit> hits = new ArrayList<>();
        List<MemoryMatch> noteMatches = new ArrayList<>();

        // 1. My Memory (Notes) — NEVER send NoteCategory.PRIVATE body to LLM
        if (pq.amountFilterActive() == false) {
            for (NoteResponse n : noteService.listMyNotes(userId)) {
                if (n.archived()) continue;
                boolean dateOk = pq.dateFilter == null || (n.createdAt() != null && n.createdAt().atZone(DEFAULT_ZONE).toLocalDate().equals(pq.dateFilter));
                int score = scoreText(pq.keywords, n.title(), n.content(), n.category().name());
                if (pq.includeNotes && dateOk && (pq.keywords.isEmpty() && pq.onlyNotesRequested || score > 0 || (pq.dateFilter != null && dateOk && pq.keywords.isEmpty()))) {
                    boolean isPrivate = n.category() == NoteCategory.PRIVATE;
                    String snippet = isPrivate
                            ? "[Private note — open My Memory to view securely]"
                            : truncate(n.content(), 110);
                    hits.add(new SearchHit(
                            "MY_MEMORY", "/memory", n.id(), n.title(),
                            "Note \"" + n.title() + "\" (" + n.category().name() + "): " + snippet,
                            n.createdAt() != null ? n.createdAt().atZone(DEFAULT_ZONE).toLocalDate() : null,
                            null, n.category().name(), score + (pq.onlyNotesRequested ? 2 : 0), isPrivate
                    ));
                    if (noteMatches.size() < 5) {
                        noteMatches.add(new MemoryMatch(n.id(), n.title(), snippet, n.category()));
                    }
                }
            }
        }

        // 2. Secure Documents (METADATA ONLY — zero decrypted bytes, zero OCR text!)
        if (!pq.amountFilterActive() && pq.includeDocuments) {
            for (DocumentResponse d : documentService.listDocuments(userId, null, null, false, false)) {
                boolean expiryMatch = pq.expiryOnly && d.expiryDate() != null;
                boolean dateOk = pq.dateFilter == null || (d.expiryDate() != null && d.expiryDate().equals(pq.dateFilter));
                int score = scoreText(pq.keywords, d.displayName(), d.originalFilename(), d.categoryLabel(), d.description());
                boolean matched = (pq.keywords.isEmpty() && expiryMatch && dateOk)
                        || (score > 0 && dateOk)
                        || (pq.dateFilter != null && d.expiryDate() != null && d.expiryDate().equals(pq.dateFilter) && pq.keywords.isEmpty());
                if (matched) {
                    String expText = d.expiryDate() != null
                            ? (d.expired() ? ", expired on " + d.expiryDate() : ", expires on " + d.expiryDate())
                            : ", no expiry date set";
                    hits.add(new SearchHit(
                            "DOCUMENTS", "/documents", d.id(), d.displayName(),
                            "Document \"" + d.displayName() + "\" (" + d.categoryLabel() + expText + ")",
                            d.expiryDate(), null, d.categoryLabel(), score + (expiryMatch ? 2 : 0), false
                    ));
                }
            }
        }

        // 3. Money Management (exact BigDecimal amounts & dates)
        if (pq.includeMoney) {
            for (FinancialRecordResponse r : moneyService.listRecords(userId, new MoneyFilter(null, null, null, null, null, null, "date", "desc"))) {
                boolean amtOk = matchesAmount(pq, r.amount(), r.outstandingAmount());
                boolean dateOk = pq.dateFilter == null
                        || (r.transactionDate() != null && r.transactionDate().equals(pq.dateFilter))
                        || (r.expectedRepaymentDate() != null && r.expectedRepaymentDate().equals(pq.dateFilter));
                int score = scoreText(pq.keywords, r.personName(), r.description(), r.notes(), r.categoryName(), r.recordType().name());
                boolean typeHintOk = true;
                if (pq.moneyLentHint && r.recordType().name().equals("BORROWED")) typeHintOk = false;
                if (pq.moneyBorrowedHint && r.recordType().name().equals("LENT")) typeHintOk = false;

                boolean matched = typeHintOk && amtOk && dateOk && (
                        (!pq.keywords.isEmpty() && score > 0)
                                || (pq.keywords.isEmpty() && (pq.amountFilterActive() || pq.dateFilter != null || pq.moneyPendingOnly && r.outstandingAmount().compareTo(BigDecimal.ZERO) > 0))
                );
                if (pq.moneyPendingOnly && r.outstandingAmount().compareTo(BigDecimal.ZERO) <= 0) {
                    matched = false;
                }
                if (matched) {
                    String who = r.personName() != null && !r.personName().isBlank() ? r.personName() : r.categoryName();
                    String detail = r.recordType().name() + " ₹" + r.amount().toPlainString()
                            + (who != null ? " (" + who + ")" : "")
                            + (r.transactionDate() != null ? " on " + r.transactionDate() : "")
                            + (r.outstandingAmount().compareTo(BigDecimal.ZERO) > 0
                                    ? ", remaining ₹" + r.outstandingAmount().toPlainString()
                                    : "")
                            + (r.expectedRepaymentDate() != null ? ", due " + r.expectedRepaymentDate() : "");
                    hits.add(new SearchHit(
                            "MONEY", "/money", r.id(), who != null ? who : r.recordType().name(),
                            "Money: " + detail,
                            r.transactionDate(), r.amount(), r.recordType().name(),
                            score + (pq.amountFilterActive() ? 2 : 0), false
                    ));
                }
            }
        }

        // 4. Important Days (events, birthdays, exams, meetings)
        if (!pq.amountFilterActive() && pq.includeEvents) {
            for (ImportantDayResponse e : importantDayService.listEvents(userId, null, null, null, true)) {
                boolean dateOk = pq.dateFilter == null
                        || (e.nextOccurrenceDate() != null && e.nextOccurrenceDate().equals(pq.dateFilter))
                        || (e.eventDate() != null && e.eventDate().equals(pq.dateFilter));
                int score = scoreText(pq.keywords, e.title(), e.description(), e.categoryLabel());
                boolean matched = dateOk && (score > 0 || (pq.dateFilter != null && pq.keywords.isEmpty()));
                if (matched) {
                    String desc = "Event \"" + e.title() + "\" (" + e.categoryLabel() + ") on " + e.nextOccurrenceDate()
                            + (e.eventTime() != null ? " at " + e.eventTime() : "")
                            + (e.recurrenceType().name().equals("YEARLY") ? ", yearly" : "");
                    hits.add(new SearchHit(
                            "IMPORTANT_DAYS", "/important-days", e.id(), e.title(),
                            desc, e.nextOccurrenceDate(), null, e.categoryLabel(), score + (pq.dateFilter != null ? 1 : 0), false
                    ));
                }
            }
        }

        // 5. Reminders (overdue, today, upcoming)
        if (!pq.amountFilterActive() && pq.includeReminders) {
            ReminderDashboardResponse dash = reminderService.getDashboard(userId);
            List<OccurrenceResponse> open = new ArrayList<>();
            open.addAll(dash.overdue());
            open.addAll(dash.today());
            open.addAll(dash.upcoming());
            for (OccurrenceResponse o : open) {
                boolean dateOk = pq.dateFilter == null || (o.scheduledDate() != null && o.scheduledDate().equals(pq.dateFilter));
                int score = scoreText(pq.keywords, o.title(), o.message(), o.categoryLabel());
                boolean matched = dateOk && (score > 0 || (pq.dateFilter != null && pq.keywords.isEmpty()) || (pq.pendingBillsOnly && "BILL".equals(o.category().name())));
                if (matched) {
                    String stateLabel = o.overdue() ? "overdue" : (o.dueToday() ? "due today" : "upcoming");
                    String desc = "Reminder \"" + o.title() + "\" (" + o.categoryLabel() + ", " + stateLabel + ") on " + o.scheduledDate();
                    hits.add(new SearchHit(
                            "REMINDERS", "/reminders", o.reminderId(), o.title(),
                            desc, o.scheduledDate(), null, o.categoryLabel(), score + (pq.pendingBillsOnly ? 2 : 0), false
                    ));
                }
            }
        }

        hits.sort(Comparator.comparingInt(SearchHit::score).reversed()
                .thenComparing(h -> h.date() != null ? h.date() : LocalDate.MAX));

        boolean anySensitive = hits.stream().anyMatch(SearchHit::sensitive);
        List<SearchHit> topHits = hits.stream().limit(6).toList();

        if (topHits.isEmpty()) {
            String notFound = localized(lang,
                    "I checked your saved records across My Memory, Documents, Money, Important Days, and Reminders, and couldn't find anything matching that.",
                    "My Memory, Documents, Money, Important Days, மற்றும் Reminders-இல் தேடினேன்; அதற்குப் பொருந்திய பதிவுகள் எதுவும் இல்லை.",
                    "My Memory, Documents, Money, Important Days & Reminders-la thedi paathen; adhuku match aagura record edhuvum kidaikala."
            );
            AssistantMessageResponse res = new AssistantMessageResponse(
                    notFound, notFound, lang, "PERSONAL_SEARCH_EMPTY", "ASSISTANT", "/assistant",
                    true, false, false, null, List.of(),
                    "local", false, null, null, Map.of("Matches", "0")
            );
            return new SearchOutcome(res, List.of(), false, false);
        }

        // Clarification when the top matches tie on score (true ambiguity)
        boolean needsClarification = topHits.size() > 1
                && !pq.listIntent
                && !pq.amountFilterActive()
                && !pq.expiryOnly
                && !pq.pendingBillsOnly
                && !pq.onlyNotesRequested
                && topHits.get(0).score() == topHits.get(1).score();

        if (needsClarification) {
            List<SearchHit> displayedHits = topHits.subList(0, Math.min(5, topHits.size()));
            StringBuilder sb = new StringBuilder(localized(lang,
                    "I found " + hits.size() + " matching records. Reply with a number (1–" + displayedHits.size() + ") to view details:\n",
                    "இதற்குப் பொருந்திய " + hits.size() + " பதிவுகள் உள்ளன. விவரங்களைப் பார்க்க எண்ணைத் தேர்ந்தெடுக்கவும் (1–" + displayedHits.size() + "):\n",
                    hits.size() + " matching records irukku. Details paakka number reply pannunga (1–" + displayedHits.size() + "):\n"
            ));
            for (int i = 0; i < displayedHits.size(); i++) {
                sb.append(i + 1).append(". ").append(displayedHits.get(i).summaryLine()).append("\n");
            }
            String reply = sb.toString().trim();
            Map<String, String> entities = new LinkedHashMap<>();
            entities.put("Matches", String.valueOf(hits.size()));
            entities.put("Options", "1–" + displayedHits.size());
            entities.put("Modules", displayedHits.stream().map(SearchHit::module).distinct().reduce((a, b) -> a + ", " + b).orElse(""));
            AssistantMessageResponse res = new AssistantMessageResponse(
                    reply, reply, lang, "SEARCH_CLARIFICATION", displayedHits.get(0).module(), displayedHits.get(0).route(),
                    true, anySensitive, false, null, noteMatches,
                    "local", false, null, "clarification", entities
            );
            return new SearchOutcome(res, displayedHits, anySensitive, true);
        }

        // Clear single match or focused list answer (localized for Tamil & Tanglish)
        String reply;
        if (topHits.size() == 1) {
            reply = localized(lang,
                    "I found this in your saved records: " + topHits.get(0).summaryLine() + ".",
                    "உங்கள் சேமித்த பதிவுகளில் இது கிடைத்தது: " + topHits.get(0).summaryLine() + ".",
                    "Neenga save panna records-la idhu kidaichadhu: " + topHits.get(0).summaryLine() + "."
            );
        } else {
            StringBuilder sb = new StringBuilder(localized(lang,
                    "I found " + hits.size() + " matching record(s):\n",
                    "இதற்குப் பொருந்திய " + hits.size() + " பதிவுகள் கிடைத்தன:\n",
                    hits.size() + " matching records kidaichirukku:\n"
            ));
            for (int i = 0; i < topHits.size(); i++) {
                sb.append(i + 1).append(". ").append(topHits.get(i).summaryLine()).append("\n");
            }
            reply = sb.toString().trim();
        }

        SearchHit primary = topHits.get(0);
        Map<String, String> entities = new LinkedHashMap<>();
        entities.put("Matches", String.valueOf(hits.size()));
        if (primary.amount() != null) entities.put("Amount", "₹" + primary.amount().toPlainString());
        if (primary.date() != null) entities.put("Date", primary.date().toString());
        if (primary.module() != null) entities.put("Module", primary.module());

        AssistantMessageResponse res = new AssistantMessageResponse(
                reply, reply, lang, "PERSONAL_SEARCH", primary.module(), primary.route(),
                true, anySensitive, false, null, noteMatches,
                "local", false, null, null, entities
        );
        return new SearchOutcome(res, topHits, anySensitive, false);
    }

    /**
     * Re-fetches and verifies ownership of a user-selected clarification option directly
     * from its authoritative module service. Never exposes Password Vault credentials,
     * encrypted document contents/OCR, or another user's records.
     */
    public AssistantMessageResponse resolveSelection(Long userId, ClarificationOption option, String lang, String ipAddress) {
        if (option == null || option.recordId() == null || option.module() == null) {
            String msg = "That selection is no longer valid. Please search again.";
            return new AssistantMessageResponse(msg, msg, lang, "SEARCH_SELECTION_MISSING", "ASSISTANT", "/assistant",
                    true, false, false, null, List.of(), "local", false, null, null, Map.of());
        }

        String module = option.module().toUpperCase(Locale.ROOT);
        if ("PASSWORD_VAULT".equals(module)) {
            String msg = "For your security, I can never display Password Vault credentials in chat. Please open Password Vault and re-authenticate.";
            return new AssistantMessageResponse(msg, msg, lang, "VAULT_ACCESS", "PASSWORD_VAULT", "/vault",
                    false, true, false, null, List.of(), "local", false, null, null, Map.of());
        }

        try {
            Map<String, String> entities = new LinkedHashMap<>();
            entities.put("Module", module);
            String reply;
            boolean sensitive = option.sensitive();
            List<MemoryMatch> matches = List.of();

            switch (module) {
                case "MY_MEMORY" -> {
                    NoteResponse note = noteService.getMyNote(userId, option.recordId(), ipAddress);
                    boolean isPrivate = note.category() == NoteCategory.PRIVATE;
                    sensitive = isPrivate;
                    String content = isPrivate
                            ? "[Private note — open My Memory to view securely]"
                            : truncate(note.content(), 400);
                    entities.put("Title", note.title());
                    entities.put("Category", note.category().name());
                    reply = localized(lang,
                            "Selected note \"" + note.title() + "\" (" + note.category().name() + "): " + content,
                            "தேர்ந்தெடுத்த குறிப்பு \"" + note.title() + "\" (" + note.category().name() + "): " + content,
                            "Neenga select panna note \"" + note.title() + "\" (" + note.category().name() + "): " + content
                    );
                    matches = List.of(new MemoryMatch(note.id(), note.title(), truncate(content, 110), note.category()));
                }
                case "DOCUMENTS" -> {
                    // Metadata only — NEVER load decrypted file bytes or OCR text
                    DocumentResponse doc = documentService.getDocument(userId, option.recordId(), ipAddress);
                    String exp = doc.expiryDate() != null
                            ? (doc.expired() ? "expired on " + doc.expiryDate() : "expires on " + doc.expiryDate())
                            : "no expiry date set";
                    entities.put("Title", doc.displayName());
                    entities.put("Category", doc.categoryLabel());
                    if (doc.expiryDate() != null) entities.put("Date", doc.expiryDate().toString());
                    reply = "Selected document \"" + doc.displayName() + "\" (" + doc.categoryLabel() + ", " + exp
                            + "). Open Secure Documents to view or download the encrypted file safely.";
                }
                case "MONEY" -> {
                    FinancialRecordDetailResponse detail = moneyService.getRecordDetail(userId, option.recordId(), ipAddress);
                    FinancialRecordResponse r = detail.record();
                    String who = r.personName() != null && !r.personName().isBlank() ? r.personName() : r.categoryName();
                    entities.put("Type", r.recordType().name());
                    if (who != null) entities.put("Person", who);
                    entities.put("Amount", "₹" + r.amount().toPlainString());
                    if (r.transactionDate() != null) entities.put("Date", r.transactionDate().toString());
                    StringBuilder sb = new StringBuilder();
                    sb.append(r.recordType().name()).append(" ₹").append(r.amount().toPlainString());
                    if (who != null) sb.append(" (").append(who).append(")");
                    if (r.transactionDate() != null) sb.append(" on ").append(r.transactionDate());
                    if (r.outstandingAmount().compareTo(BigDecimal.ZERO) > 0) {
                        sb.append(", remaining ₹").append(r.outstandingAmount().toPlainString());
                    }
                    if (r.expectedRepaymentDate() != null) {
                        sb.append(", expected repayment ").append(r.expectedRepaymentDate());
                    }
                    if (r.description() != null && !r.description().isBlank()) {
                        sb.append(" — ").append(truncate(r.description(), 140));
                    }
                    String summary = sb.toString();
                    reply = localized(lang,
                            "Selected money record: " + summary + ".",
                            "தேர்ந்தெடுத்த பணக் கணக்கு: " + summary + ".",
                            "Neenga select panna money record: " + summary + "."
                    );
                }
                case "IMPORTANT_DAYS" -> {
                    ImportantDayResponse ev = importantDayService.getEvent(userId, option.recordId(), ipAddress);
                    entities.put("Title", ev.title());
                    entities.put("Category", ev.categoryLabel());
                    if (ev.nextOccurrenceDate() != null) entities.put("Date", ev.nextOccurrenceDate().toString());
                    reply = "Selected event \"" + ev.title() + "\" (" + ev.categoryLabel() + ") on "
                            + ev.nextOccurrenceDate()
                            + (ev.eventTime() != null ? " at " + ev.eventTime() : "")
                            + (ev.recurrenceType().name().equals("YEARLY") ? ", repeating yearly" : "")
                            + (ev.reminderOffsetDays() != null ? " (reminder offset: " + ev.reminderOffsetDays() + " day(s) before)" : "")
                            + ".";
                }
                case "REMINDERS" -> {
                    ReminderResponse rem = reminderService.getReminder(userId, option.recordId(), ipAddress);
                    entities.put("Title", rem.title());
                    entities.put("Category", rem.categoryLabel());
                    entities.put("Date", rem.startDate().toString());
                    entities.put("Recurrence", rem.recurrenceType().name());
                    reply = "Selected reminder \"" + rem.title() + "\" (" + rem.categoryLabel() + ", "
                            + rem.status().name() + ") — " + rem.recurrenceLabel()
                            + " starting " + rem.startDate() + " at " + rem.dueTime() + ".";
                }
                default -> {
                    reply = "Selected record: " + option.summaryLine() + ".";
                }
            }

            return new AssistantMessageResponse(
                    reply, reply, lang, "PERSONAL_SEARCH_SELECTED", module, option.route(),
                    true, sensitive, false, null, matches,
                    "local", false, null, null, entities
            );
        } catch (ResourceNotFoundException ex) {
            String msg = localized(lang,
                    "I couldn't access that record anymore — it may have been deleted. Please search again.",
                    "அந்தப் பதிவை இப்போது காண முடியவில்லை. மீண்டும் தேடுங்கள்.",
                    "Andha record ippo kidaikala — delete aagirukalam. Thirumba search pannunga."
            );
            return new AssistantMessageResponse(msg, msg, lang, "SEARCH_SELECTION_MISSING", module, option.route(),
                    true, false, false, null, List.of(), "local", false, null, null, Map.of());
        }
    }

    /**
     * Builds a sanitized, non-sensitive facts block suitable for grounded Ollama answer phrasing.
     * Returns null when any hit is sensitive (PRIVATE note) so private content NEVER leaves local rules.
     */
    public String buildSafeGroundingContext(List<SearchHit> hits) {
        if (hits == null || hits.isEmpty()) return null;
        if (hits.stream().anyMatch(SearchHit::sensitive)) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < hits.size(); i++) {
            sb.append("- ").append(hits.get(i).summaryLine()).append("\n");
        }
        return sb.toString().trim();
    }

    private ParsedQuery parseQuery(String raw, String lower) {
        boolean onlyNotes = containsAny(lower, "my notes", "find my note", "show my notes", "search memory", "what did i note", "enna note", "notes kaattu");
        boolean expiryOnly = containsAny(lower, "expire", "expires", "expiry", "valid until");
        boolean pendingBillsOnly = lower.contains("pending") && containsAny(lower, "bill", "bills", "electricity", "eb", "water", "internet", "rent");
        boolean moneyLentHint = containsAny(lower, "did i lend", "money did i lend", "lent ", "i gave", "kuduthen");
        boolean moneyBorrowedHint = containsAny(lower, "did i borrow", "borrowed ", "vaangunen");
        boolean moneyPendingOnly = lower.contains("pending") && containsAny(lower, "money", "payment", "repayment", "loan");
        boolean listIntent = containsAny(lower, "show all", "list ", "all my", "my notes", "notes kaattu", "what bills", "show my");

        BigDecimal minAmount = null;
        BigDecimal maxAmount = null;
        BigDecimal exactAmount = null;
        Matcher gt = AMOUNT_GT_PATTERN.matcher(raw);
        if (gt.find()) minAmount = new BigDecimal(gt.group(1));
        Matcher lt = AMOUNT_LT_PATTERN.matcher(raw);
        if (lt.find()) maxAmount = new BigDecimal(lt.group(1));
        if (minAmount == null && maxAmount == null) {
            Matcher ex = EXACT_AMOUNT_PATTERN.matcher(raw);
            if (ex.find()) {
                String num = ex.group(1) != null ? ex.group(1) : ex.group(2);
                exactAmount = new BigDecimal(num);
            }
        }

        LocalDate dateFilter = extractDateFilter(raw, lower);
        List<String> keywords = extractKeywords(lower);

        boolean includeNotes = !expiryOnly && !pendingBillsOnly && !moneyLentHint && !moneyBorrowedHint;
        boolean includeDocs = !onlyNotes && !moneyLentHint && !moneyBorrowedHint;
        boolean includeMoney = !onlyNotes && !expiryOnly;
        boolean includeEvents = !onlyNotes && !expiryOnly && !moneyLentHint && !moneyBorrowedHint;
        boolean includeReminders = !onlyNotes && !expiryOnly && !moneyLentHint && !moneyBorrowedHint;

        return new ParsedQuery(
                keywords, minAmount, maxAmount, exactAmount, dateFilter,
                onlyNotes, expiryOnly, pendingBillsOnly, moneyLentHint, moneyBorrowedHint, moneyPendingOnly,
                listIntent, includeNotes, includeDocs, includeMoney, includeEvents, includeReminders
        );
    }

    private LocalDate extractDateFilter(String raw, String lower) {
        LocalDate today = LocalDate.now(DEFAULT_ZONE);
        Matcher iso = ISO_DATE_PATTERN.matcher(raw);
        if (iso.find()) {
            try { return LocalDate.parse(iso.group(1)); } catch (Exception ignored) {}
        }
        Matcher md = MONTH_DAY_PATTERN.matcher(raw);
        if (md.find()) {
            Month m = MONTHS.get(md.group(1).toLowerCase(Locale.ROOT));
            int day = Integer.parseInt(md.group(2));
            int year = md.group(3) != null ? Integer.parseInt(md.group(3)) : today.getYear();
            try { return LocalDate.of(year, m, day); } catch (Exception ignored) {}
        }
        if (containsAny(lower, "tomorrow", "naalaiku", "naalaikku", "nalaiku")) return today.plusDays(1);
        if (containsAny(lower, "today", "innaiku", "innaikku")) return today;
        if (containsAny(lower, "yesterday", "nethu")) return today.minusDays(1);
        return null;
    }

    private List<String> extractKeywords(String lower) {
        String cleaned = lower
                .replaceAll("\\b\\d{4}-\\d{2}-\\d{2}\\b", " ")
                .replaceAll("\\b(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\s+\\d{1,2}(?:st|nd|rd|th)?(?:[,\\s]+\\d{4})?\\b", " ")
                .replaceAll("\\b\\d+(?:\\.\\d{1,2})?\\b", " ")
                .replaceAll("['’]s\\b", "")
                .replaceAll("(?<=[a-z])-(?:ku|kku|kitta|la)\\b", "")
                .replaceAll("[^a-z0-9\\s\\u0B80-\\u0BFF]", " ");
        List<String> out = new ArrayList<>();
        for (String tok : cleaned.split("\\s+")) {
            if (tok.length() >= 2 && !STOP_WORDS.contains(tok)) {
                out.add(tok);
            }
        }
        return out;
    }

    private int scoreText(List<String> keywords, String... fields) {
        if (keywords.isEmpty()) return 0;
        StringBuilder hayBuilder = new StringBuilder();
        for (String f : fields) {
            if (f != null && !f.isBlank()) hayBuilder.append(f.toLowerCase(Locale.ROOT)).append(' ');
        }
        String hay = hayBuilder.toString();
        int score = 0;
        for (String kw : keywords) {
            if (hay.contains(kw)) score += 2;
        }
        return score;
    }

    private boolean matchesAmount(ParsedQuery pq, BigDecimal amount, BigDecimal outstanding) {
        if (!pq.amountFilterActive()) return true;
        if (amount == null) return false;
        if (pq.minAmount != null && amount.compareTo(pq.minAmount) < 0 && (outstanding == null || outstanding.compareTo(pq.minAmount) < 0)) {
            return false;
        }
        if (pq.maxAmount != null && amount.compareTo(pq.maxAmount) > 0) {
            return false;
        }
        if (pq.exactAmount != null && amount.compareTo(pq.exactAmount) != 0 && (outstanding == null || outstanding.compareTo(pq.exactAmount) != 0)) {
            return false;
        }
        return true;
    }

    private static boolean containsAny(String hay, String... needles) {
        for (String n : needles) {
            if (hay.contains(n)) return true;
        }
        return false;
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        String clean = s.replaceAll("\\s+", " ").trim();
        return clean.length() <= max ? clean : clean.substring(0, max) + "…";
    }

    private static String localized(String lang, String en, String ta, String tanglish) {
        return switch (lang) {
            case "ta-IN" -> ta;
            case "tanglish" -> tanglish;
            default -> en;
        };
    }

    public record SearchHit(
            String module,
            String route,
            Long recordId,
            String title,
            String summaryLine,
            LocalDate date,
            BigDecimal amount,
            String category,
            int score,
            boolean sensitive
    ) {}

    public record SearchOutcome(
            AssistantMessageResponse response,
            List<SearchHit> hits,
            boolean containsSensitive,
            boolean needsClarification
    ) {}

    private record ParsedQuery(
            List<String> keywords,
            BigDecimal minAmount,
            BigDecimal maxAmount,
            BigDecimal exactAmount,
            LocalDate dateFilter,
            boolean onlyNotesRequested,
            boolean expiryOnly,
            boolean pendingBillsOnly,
            boolean moneyLentHint,
            boolean moneyBorrowedHint,
            boolean moneyPendingOnly,
            boolean listIntent,
            boolean includeNotes,
            boolean includeDocuments,
            boolean includeMoney,
            boolean includeEvents,
            boolean includeReminders
    ) {
        boolean amountFilterActive() {
            return minAmount != null || maxAmount != null || exactAmount != null;
        }
    }
}
