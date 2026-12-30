package com.lifeloop.reminder;

import com.lifeloop.reminder.ReminderDtos.*;
import com.lifeloop.security.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reminders")
public class ReminderController {

    private final ReminderService reminderService;

    public ReminderController(ReminderService reminderService) {
        this.reminderService = reminderService;
    }

    @GetMapping
    public ResponseEntity<List<ReminderResponse>> list() {
        return ResponseEntity.ok(reminderService.listReminders(SecurityUtils.requireCurrentUserId()));
    }

    @GetMapping("/dashboard")
    public ResponseEntity<ReminderDashboardResponse> dashboard() {
        return ResponseEntity.ok(reminderService.getDashboard(SecurityUtils.requireCurrentUserId()));
    }

    @GetMapping("/history")
    public ResponseEntity<List<OccurrenceResponse>> allHistory() {
        return ResponseEntity.ok(reminderService.listAllHistory(SecurityUtils.requireCurrentUserId()));
    }

    @GetMapping("/{reminderId}")
    public ResponseEntity<ReminderResponse> get(@PathVariable Long reminderId, HttpServletRequest request) {
        return ResponseEntity.ok(reminderService.getReminder(
                SecurityUtils.requireCurrentUserId(), reminderId, request.getRemoteAddr()
        ));
    }

    @GetMapping("/{reminderId}/history")
    public ResponseEntity<List<OccurrenceResponse>> history(@PathVariable Long reminderId, HttpServletRequest request) {
        return ResponseEntity.ok(reminderService.getHistory(
                SecurityUtils.requireCurrentUserId(), reminderId, request.getRemoteAddr()
        ));
    }

    @PostMapping
    public ResponseEntity<ReminderResponse> create(
            @Valid @RequestBody ReminderRequest body,
            HttpServletRequest request
    ) {
        ReminderResponse created = reminderService.createReminder(
                SecurityUtils.requireCurrentUserId(), body, request.getRemoteAddr()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PostMapping("/from-important-day/{importantDayId}")
    public ResponseEntity<ReminderResponse> createFromImportantDay(
            @PathVariable Long importantDayId,
            HttpServletRequest request
    ) {
        ReminderResponse created = reminderService.createFromImportantDay(
                SecurityUtils.requireCurrentUserId(), importantDayId, request.getRemoteAddr()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/{reminderId}")
    public ResponseEntity<ReminderResponse> update(
            @PathVariable Long reminderId,
            @Valid @RequestBody ReminderRequest body,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(reminderService.updateReminder(
                SecurityUtils.requireCurrentUserId(), reminderId, body, request.getRemoteAddr()
        ));
    }

    @PostMapping("/{reminderId}/pause")
    public ResponseEntity<ReminderResponse> pause(@PathVariable Long reminderId, HttpServletRequest request) {
        return ResponseEntity.ok(reminderService.pauseReminder(
                SecurityUtils.requireCurrentUserId(), reminderId, request.getRemoteAddr()
        ));
    }

    @PostMapping("/{reminderId}/resume")
    public ResponseEntity<ReminderResponse> resume(@PathVariable Long reminderId, HttpServletRequest request) {
        return ResponseEntity.ok(reminderService.resumeReminder(
                SecurityUtils.requireCurrentUserId(), reminderId, request.getRemoteAddr()
        ));
    }

    @DeleteMapping("/{reminderId}")
    public ResponseEntity<Void> delete(@PathVariable Long reminderId, HttpServletRequest request) {
        reminderService.deleteReminder(
                SecurityUtils.requireCurrentUserId(), reminderId, request.getRemoteAddr()
        );
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/occurrences/{occurrenceId}/complete")
    public ResponseEntity<OccurrenceResponse> complete(
            @PathVariable Long occurrenceId,
            @Valid @RequestBody(required = false) CompleteRequest body,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(reminderService.completeOccurrence(
                SecurityUtils.requireCurrentUserId(), occurrenceId, body, request.getRemoteAddr()
        ));
    }

    @PostMapping("/occurrences/{occurrenceId}/snooze")
    public ResponseEntity<OccurrenceResponse> snooze(
            @PathVariable Long occurrenceId,
            @Valid @RequestBody SnoozeRequest body,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(reminderService.snoozeOccurrence(
                SecurityUtils.requireCurrentUserId(), occurrenceId, body, request.getRemoteAddr()
        ));
    }

    @PostMapping("/occurrences/{occurrenceId}/follow-up")
    public ResponseEntity<OccurrenceResponse> followUp(
            @PathVariable Long occurrenceId,
            @Valid @RequestBody FollowUpResponseRequest body,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(reminderService.respondToFollowUp(
                SecurityUtils.requireCurrentUserId(), occurrenceId, body, request.getRemoteAddr()
        ));
    }
}
