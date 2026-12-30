package com.lifeloop.ai;

import com.lifeloop.ai.AssistantDtos.AssistantConfirmRequest;
import com.lifeloop.ai.AssistantDtos.AssistantConfirmResponse;
import com.lifeloop.ai.AssistantDtos.PendingAction;
import com.lifeloop.audit.AuditDomainEvent;
import com.lifeloop.dto.NoteDtos.NoteRequest;
import com.lifeloop.dto.NoteDtos.NoteResponse;
import com.lifeloop.enums.AuditAction;
import com.lifeloop.enums.EventCategory;
import com.lifeloop.enums.EventRecurrence;
import com.lifeloop.enums.FinancialRecordType;
import com.lifeloop.enums.NoteCategory;
import com.lifeloop.enums.ReminderCategory;
import com.lifeloop.enums.ReminderRecurrence;
import com.lifeloop.events.ImportantDayDtos.ImportantDayRequest;
import com.lifeloop.events.ImportantDayDtos.ImportantDayResponse;
import com.lifeloop.events.ImportantDayService;
import com.lifeloop.exception.AppException;
import com.lifeloop.money.MoneyDtos.FinancialRecordDetailResponse;
import com.lifeloop.money.MoneyDtos.FinancialRecordRequest;
import com.lifeloop.money.MoneyDtos.FinancialRecordResponse;
import com.lifeloop.money.MoneyDtos.RepaymentRequest;
import com.lifeloop.money.MoneyService;
import com.lifeloop.reminder.ReminderDtos.ReminderRequest;
import com.lifeloop.reminder.ReminderDtos.ReminderResponse;
import com.lifeloop.reminder.ReminderService;
import com.lifeloop.service.NoteService;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Single authoritative executor for confirmed AI assistant actions.
 * Used by both POST /api/assistant/confirm and conversational confirmations
 * so every write passes strict backend validation, ownership checks, and audit logging.
 */
@Service
public class AssistantActionExecutor {

    private final NoteService noteService;
    private final MoneyService moneyService;
    private final ImportantDayService importantDayService;
    private final ReminderService reminderService;
    private final ApplicationEventPublisher eventPublisher;

    public AssistantActionExecutor(
            NoteService noteService,
            MoneyService moneyService,
            ImportantDayService importantDayService,
            ReminderService reminderService,
            ApplicationEventPublisher eventPublisher
    ) {
        this.noteService = noteService;
        this.moneyService = moneyService;
        this.importantDayService = importantDayService;
        this.reminderService = reminderService;
        this.eventPublisher = eventPublisher;
    }

    public AssistantConfirmResponse executeFromPending(Long userId, PendingAction p, String ip) {
        return executeFromPending(userId, p, "en-IN", ip);
    }

    public AssistantConfirmResponse executeFromPending(Long userId, PendingAction p, String lang, String ip) {
        AssistantConfirmRequest req = new AssistantConfirmRequest(
                p.actionType(),
                p.title(),
                p.content(),
                p.category(),
                p.recordType(),
                p.personName(),
                p.amount(),
                p.transactionDate(),
                p.expectedRepaymentDate(),
                p.financialRecordId(),
                p.eventCategory(),
                p.eventDate(),
                p.eventTime(),
                p.eventRecurrence(),
                p.reminderOffsetDays(),
                p.reminderCategory(),
                p.reminderRecurrence(),
                p.reminderInterval(),
                p.reminderStartDate(),
                p.reminderEndDate(),
                p.reminderDueTime(),
                p.reminderTimezone(),
                p.reminderFollowUpEnabled(),
                p.documentDisplayName(),
                p.documentCategory()
        );
        return execute(userId, req, lang, ip);
    }

    public AssistantConfirmResponse execute(Long userId, AssistantConfirmRequest request, String ip) {
        return execute(userId, request, "en-IN", ip);
    }

    public AssistantConfirmResponse execute(Long userId, AssistantConfirmRequest request, String lang, String ip) {
        String action = request.actionType().trim().toUpperCase();
        String effectiveLang = (lang == null || lang.isBlank()) ? "en-IN" : lang;

        if ("CREATE_NOTE".equals(action)) {
            if (request.content() == null || request.content().isBlank()) {
                throw new AppException("Note content cannot be empty.", HttpStatus.BAD_REQUEST);
            }
            String title = (request.title() == null || request.title().isBlank())
                    ? "Saved note"
                    : request.title().trim();
            NoteCategory category = request.category() != null ? request.category() : NoteCategory.GENERAL;

            NoteResponse created = noteService.createNote(
                    userId,
                    new NoteRequest(title, request.content().trim(), category, false, false),
                    ip
            );

            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.ASSISTANT_ACTION_CONFIRMED, "MemoryNote",
                    String.valueOf(created.id()), ip, "Confirmed CREATE_NOTE via assistant"
            ));

            String msg = loc(effectiveLang,
                    "Saved to My Memory successfully!",
                    "My Memory-இல் குறிப்பு சேமிக்கப்பட்டது!",
                    "Super! My Memory-la note save panniten."
            );
            return new AssistantConfirmResponse(true, msg, msg, created.id(), "/memory");
        }

        if ("CREATE_LENT".equals(action) || "CREATE_BORROWED".equals(action)) {
            FinancialRecordType type = "CREATE_LENT".equals(action)
                    ? FinancialRecordType.LENT
                    : FinancialRecordType.BORROWED;
            if (request.personName() == null || request.personName().isBlank() || request.amount() == null) {
                throw new AppException("Person name and amount are required.", HttpStatus.BAD_REQUEST);
            }
            LocalDate txDate = request.transactionDate() != null ? request.transactionDate() : LocalDate.now();
            FinancialRecordResponse created = moneyService.createRecord(
                    userId,
                    new FinancialRecordRequest(
                            type,
                            request.personName().trim(),
                            request.amount(),
                            txDate,
                            request.expectedRepaymentDate(),
                            null,
                            request.content(),
                            null,
                            null
                    ),
                    ip
            );

            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.ASSISTANT_ACTION_CONFIRMED, "FinancialRecord",
                    String.valueOf(created.id()), ip, "Confirmed " + action + " via assistant"
            ));

            String amtStr = "₹" + created.amount().toPlainString();
            String labelEn = type == FinancialRecordType.LENT ? "lent to" : "borrowed from";
            String labelTa = type == FinancialRecordType.LENT ? "கொடுத்த" : "வாங்கிய";
            String labelTg = type == FinancialRecordType.LENT ? "kudutha" : "vaangina";

            StringBuilder msgEn = new StringBuilder("Saved! Recorded ").append(amtStr).append(" ").append(labelEn).append(" ").append(created.personName()).append(".");
            StringBuilder msgTa = new StringBuilder("சேமிக்கப்பட்டது! ").append(created.personName()).append("-").append(type == FinancialRecordType.LENT ? "க்கு " : " இடமிருந்து ").append(amtStr).append(" ").append(labelTa).append(" பதிவு சேர்க்கப்பட்டது.");
            StringBuilder msgTg = new StringBuilder("Save panniten! ").append(created.personName()).append(type == FinancialRecordType.LENT ? "-ku " : " kitta ").append(amtStr).append(" ").append(labelTg).append(" record add aachu.");

            // Schedule a linked one-time reminder ONLY when the user explicitly requested it
            if (Boolean.TRUE.equals(request.reminderFollowUpEnabled()) && request.expectedRepaymentDate() != null) {
                LocalTime remTime = request.reminderDueTime() != null ? request.reminderDueTime() : LocalTime.of(9, 0);
                String remTitle = (type == FinancialRecordType.LENT ? "Collect " : "Repay ")
                        + amtStr + (type == FinancialRecordType.LENT ? " from " : " to ") + created.personName();
                reminderService.createReminder(
                        userId,
                        new ReminderRequest(
                                remTitle,
                                request.content(),
                                ReminderCategory.FINANCE,
                                ReminderRecurrence.ONCE,
                                1,
                                request.expectedRepaymentDate(),
                                null,
                                remTime,
                                request.reminderTimezone() != null ? request.reminderTimezone() : "Asia/Kolkata",
                                true,
                                60,
                                3
                        ),
                        ip
                );
                msgEn.append(" Reminder scheduled for ").append(request.expectedRepaymentDate()).append(" at ").append(remTime).append(".");
                msgTa.append(" ").append(request.expectedRepaymentDate()).append(" (").append(remTime).append(") அன்று நினைவூட்டலும் அமைக்கப்பட்டது.");
                msgTg.append(" ").append(request.expectedRepaymentDate()).append(" (").append(remTime).append(") ku reminder-um set panniten.");
            }

            String finalMsg = loc(effectiveLang, msgEn.toString(), msgTa.toString(), msgTg.toString());
            return new AssistantConfirmResponse(true, finalMsg, finalMsg, created.id(), "/money");
        }

        if ("CREATE_EXPENSE".equals(action)) {
            if (request.amount() == null) {
                throw new AppException("Expense amount is required.", HttpStatus.BAD_REQUEST);
            }
            LocalDate txDate = request.transactionDate() != null ? request.transactionDate() : LocalDate.now();
            String desc = (request.title() != null && !request.title().isBlank()) ? request.title().trim() : "Expense";
            Long categoryId = findExpenseCategoryId(userId, desc);
            FinancialRecordResponse created = moneyService.createRecord(
                    userId,
                    new FinancialRecordRequest(
                            FinancialRecordType.EXPENSE,
                            null,
                            request.amount(),
                            txDate,
                            null,
                            categoryId,
                            desc,
                            request.content(),
                            null
                    ),
                    ip
            );
            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.ASSISTANT_ACTION_CONFIRMED, "FinancialRecord",
                    String.valueOf(created.id()), ip, "Confirmed CREATE_EXPENSE via assistant"
            ));
            String amt = "₹" + created.amount().toPlainString();
            String msg = loc(effectiveLang,
                    "Saved expense! Recorded " + amt + " for " + desc + " on " + created.transactionDate() + ".",
                    "சேமிக்கப்பட்டது! \"" + desc + "\" செலவு " + amt + " (" + created.transactionDate() + ") பதிவு செய்யப்பட்டது.",
                    "Save panniten! \"" + desc + "\" ku " + amt + " selavu (" + created.transactionDate() + ") add aachu."
            );
            return new AssistantConfirmResponse(true, msg, msg, created.id(), "/money");
        }

        if ("RECORD_REPAYMENT".equals(action)) {
            if (request.financialRecordId() == null || request.amount() == null) {
                throw new AppException("Matching transaction and repayment amount are required.", HttpStatus.BAD_REQUEST);
            }
            LocalDate repDate = request.transactionDate() != null ? request.transactionDate() : LocalDate.now();
            FinancialRecordDetailResponse updated = moneyService.recordRepayment(
                    userId,
                    request.financialRecordId(),
                    new RepaymentRequest(
                            request.amount(),
                            repDate,
                            null,
                            request.content(),
                            "ai-" + UUID.randomUUID().toString().substring(0, 16)
                    ),
                    ip
            );

            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.ASSISTANT_ACTION_CONFIRMED, "Repayment",
                    String.valueOf(request.financialRecordId()), ip, "Confirmed RECORD_REPAYMENT via assistant"
            ));

            String msg = loc(effectiveLang,
                    "Repayment of ₹" + request.amount().toPlainString() + " recorded for " + updated.record().personName()
                            + ". Remaining balance: ₹" + updated.record().outstandingAmount().toPlainString() + ".",
                    updated.record().personName() + " திரும்பச் செலுத்திய ₹" + request.amount().toPlainString()
                            + " பதிவு செய்யப்பட்டது. மீதித் தொகை: ₹" + updated.record().outstandingAmount().toPlainString() + ".",
                    updated.record().personName() + " return panna ₹" + request.amount().toPlainString()
                            + " save panniten. Balance: ₹" + updated.record().outstandingAmount().toPlainString() + "."
            );
            return new AssistantConfirmResponse(true, msg, msg, updated.record().id(), "/money");
        }

        if ("CREATE_EVENT".equals(action)) {
            if (request.title() == null || request.title().isBlank() || request.eventDate() == null) {
                throw new AppException("Event title and date are required.", HttpStatus.BAD_REQUEST);
            }
            EventCategory category = request.eventCategory() != null ? request.eventCategory() : EventCategory.CUSTOM;
            EventRecurrence recurrence = request.eventRecurrence() != null
                    ? request.eventRecurrence()
                    : (category == EventCategory.BIRTHDAY || category == EventCategory.ANNIVERSARY
                            ? EventRecurrence.YEARLY
                            : EventRecurrence.NONE);

            ImportantDayResponse created = importantDayService.createEvent(
                    userId,
                    new ImportantDayRequest(
                            request.title().trim(),
                            request.content(),
                            request.eventDate(),
                            request.eventTime(),
                            category,
                            recurrence,
                            request.reminderOffsetDays()
                    ),
                    ip
            );

            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.ASSISTANT_ACTION_CONFIRMED, "ImportantDay",
                    String.valueOf(created.id()), ip, "Confirmed CREATE_EVENT via assistant"
            ));

            String offsetText = created.reminderOffsetDays() != null
                    ? (created.reminderOffsetDays() == 0
                            ? " (reminder offset: same day)"
                            : " (reminder offset: " + created.reminderOffsetDays() + " day(s) before)")
                    : "";
            String msg = loc(effectiveLang,
                    "Saved \"" + created.title() + "\" on " + created.nextOccurrenceDate()
                            + (created.recurrenceType() == EventRecurrence.YEARLY ? " (yearly)" : "")
                            + offsetText + " in Important Days.",
                    "சேமிக்கப்பட்டது! \"" + created.title() + "\" (" + created.nextOccurrenceDate()
                            + (created.recurrenceType() == EventRecurrence.YEARLY ? ", ஒவ்வொரு வருடமும்" : "")
                            + ") Important Days-இல் சேர்க்கப்பட்டது.",
                    "Save panniten! \"" + created.title() + "\" (" + created.nextOccurrenceDate()
                            + (created.recurrenceType() == EventRecurrence.YEARLY ? ", ovvoru varushamum" : "")
                            + ") Important Days-la add aachu."
            );
            return new AssistantConfirmResponse(true, msg, msg, created.id(), "/important-days");
        }

        if ("CREATE_REMINDER".equals(action)) {
            if (request.title() == null || request.title().isBlank() || request.reminderStartDate() == null) {
                throw new AppException("Reminder title and start date are required.", HttpStatus.BAD_REQUEST);
            }
            ReminderRecurrence recurrence = request.reminderRecurrence() != null
                    ? request.reminderRecurrence()
                    : ReminderRecurrence.ONCE;
            ReminderCategory category = request.reminderCategory() != null
                    ? request.reminderCategory()
                    : ReminderCategory.GENERAL;
            int interval = request.reminderInterval() != null ? request.reminderInterval() : 1;

            ReminderResponse created = reminderService.createReminder(
                    userId,
                    new ReminderRequest(
                            request.title().trim(),
                            request.content(),
                            category,
                            recurrence,
                            interval,
                            request.reminderStartDate(),
                            request.reminderEndDate(),
                            request.reminderDueTime(),
                            request.reminderTimezone(),
                            request.reminderFollowUpEnabled() == null || request.reminderFollowUpEnabled(),
                            60,
                            3
                    ),
                    ip
            );

            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.ASSISTANT_ACTION_CONFIRMED, "Reminder",
                    String.valueOf(created.id()), ip, "Confirmed CREATE_REMINDER via assistant"
            ));

            String recLabel = created.recurrenceType() == ReminderRecurrence.ONCE
                    ? "on " + created.startDate()
                    : "starting " + created.startDate() + " (" + created.recurrenceLabel()
                            + (created.recurrenceInterval() > 1 ? ", every " + created.recurrenceInterval() : "") + ")";
            String msg = loc(effectiveLang,
                    "Saved reminder \"" + created.title() + "\" " + recLabel + " at " + created.dueTime() + ".",
                    "நினைவூட்டல் சேமிக்கப்பட்டது! \"" + created.title() + "\" — " + created.startDate() + " (" + created.dueTime() + ").",
                    "Reminder set panniten! \"" + created.title() + "\" — " + created.startDate() + " (" + created.dueTime() + ")."
            );
            return new AssistantConfirmResponse(true, msg, msg, created.id(), "/reminders");
        }

        if ("PREPARE_DOCUMENT_UPLOAD".equals(action)) {
            String docName = (request.documentDisplayName() != null && !request.documentDisplayName().isBlank())
                    ? request.documentDisplayName().trim()
                    : (request.title() != null && !request.title().isBlank() ? request.title().trim() : "Document");
            com.lifeloop.enums.DocumentCategory docCat = request.documentCategory() != null
                    ? request.documentCategory()
                    : com.lifeloop.enums.DocumentCategory.OTHER;
            String route = "/documents?action=upload&category=" + docCat.name()
                    + "&name=" + URLEncoder.encode(docName, StandardCharsets.UTF_8);

            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.ASSISTANT_ACTION_CONFIRMED, "Document",
                    null, ip, "Confirmed PREPARE_DOCUMENT_UPLOAD via assistant (cat=" + docCat.name() + ")"
            ));

            String msg = loc(effectiveLang,
                    "Ready to upload \"" + docName + "\" under " + docCat.getLabel()
                            + ". No file is attached yet, so open Secure Documents to select and encrypt your file.",
                    "\"" + docName + "\" ஆவணத்தை " + docCat.getLabel()
                            + " பிரிவில் பதிவேற்றத் தயார். Secure Documents பக்கத்தில் கோப்பைத் தேர்ந்தெடுத்து சேமிக்கவும்.",
                    "\"" + docName + "\" file-a " + docCat.getLabel()
                            + " category-la upload panna ready! Documents page-la file select panni encrypt pannikonga."
            );
            return new AssistantConfirmResponse(true, msg, msg, null, route);
        }

        throw new AppException("This action requires its dedicated module and cannot be executed by confirmation yet.", HttpStatus.BAD_REQUEST);
    }

    private String loc(String lang, String en, String ta, String tanglish) {
        return switch (lang) {
            case "ta-IN" -> ta;
            case "tanglish" -> tanglish;
            default -> en;
        };
    }

    private Long findExpenseCategoryId(Long userId, String description) {
        if (description == null || description.isBlank()) return null;
        String lower = description.toLowerCase(java.util.Locale.ROOT);
        try {
            var cats = moneyService.listCategories(userId);
            for (var c : cats) {
                if (c.categoryType() != com.lifeloop.enums.FinancialCategoryType.EXPENSE) continue;
                String cn = c.name().toLowerCase(java.util.Locale.ROOT);
                if (lower.contains(cn)
                        || (cn.contains("food") && (lower.contains("lunch") || lower.contains("dinner") || lower.contains("breakfast") || lower.contains("tea") || lower.contains("coffee") || lower.contains("snack") || lower.contains("saapadu")))
                        || (cn.contains("travel") && (lower.contains("petrol") || lower.contains("fuel") || lower.contains("bus") || lower.contains("auto") || lower.contains("cab") || lower.contains("train")))
                        || (cn.contains("bill") && (lower.contains("eb") || lower.contains("electricity") || lower.contains("water") || lower.contains("wifi") || lower.contains("recharge")))
                        || (cn.contains("medical") && (lower.contains("medicine") || lower.contains("doctor") || lower.contains("tablet") || lower.contains("hospital")))) {
                    return c.id();
                }
            }
        } catch (Exception ignored) {}
        return null;
    }
}
