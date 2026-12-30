package com.lifeloop.events;

import com.lifeloop.enums.EventCategory;
import com.lifeloop.enums.EventRecurrence;
import com.lifeloop.events.ImportantDayDtos.ImportantDayRequest;
import com.lifeloop.events.ImportantDayDtos.ImportantDayResponse;
import com.lifeloop.security.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/important-days")
public class ImportantDayController {

    private final ImportantDayService importantDayService;

    public ImportantDayController(ImportantDayService importantDayService) {
        this.importantDayService = importantDayService;
    }

    @GetMapping
    public ResponseEntity<List<ImportantDayResponse>> list(
            @RequestParam(value = "q", required = false) String query,
            @RequestParam(required = false) EventCategory category,
            @RequestParam(required = false) EventRecurrence recurrence,
            @RequestParam(defaultValue = "false") boolean includePast
    ) {
        return ResponseEntity.ok(importantDayService.listEvents(
                SecurityUtils.requireCurrentUserId(), query, category, recurrence, includePast
        ));
    }

    @GetMapping("/upcoming")
    public ResponseEntity<List<ImportantDayResponse>> upcoming(
            @RequestParam(required = false) Integer days,
            @RequestParam(required = false) Integer limit
    ) {
        return ResponseEntity.ok(importantDayService.listUpcoming(
                SecurityUtils.requireCurrentUserId(), days, limit
        ));
    }

    @GetMapping("/{eventId}")
    public ResponseEntity<ImportantDayResponse> get(
            @PathVariable Long eventId,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(importantDayService.getEvent(
                SecurityUtils.requireCurrentUserId(), eventId, request.getRemoteAddr()
        ));
    }

    @PostMapping
    public ResponseEntity<ImportantDayResponse> create(
            @Valid @RequestBody ImportantDayRequest body,
            HttpServletRequest request
    ) {
        ImportantDayResponse created = importantDayService.createEvent(
                SecurityUtils.requireCurrentUserId(), body, request.getRemoteAddr()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/{eventId}")
    public ResponseEntity<ImportantDayResponse> update(
            @PathVariable Long eventId,
            @Valid @RequestBody ImportantDayRequest body,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(importantDayService.updateEvent(
                SecurityUtils.requireCurrentUserId(), eventId, body, request.getRemoteAddr()
        ));
    }

    @DeleteMapping("/{eventId}")
    public ResponseEntity<Void> delete(
            @PathVariable Long eventId,
            HttpServletRequest request
    ) {
        importantDayService.deleteEvent(
                SecurityUtils.requireCurrentUserId(), eventId, request.getRemoteAddr()
        );
        return ResponseEntity.noContent().build();
    }
}
