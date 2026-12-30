package com.lifeloop.money;

import com.lifeloop.enums.FinancialRecordType;
import com.lifeloop.enums.FinancialStatus;
import com.lifeloop.money.MoneyDtos.*;
import com.lifeloop.security.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/money")
public class MoneyController {

    private final MoneyService moneyService;

    public MoneyController(MoneyService moneyService) {
        this.moneyService = moneyService;
    }

    @GetMapping("/summary")
    public ResponseEntity<MoneySummaryResponse> summary() {
        return ResponseEntity.ok(moneyService.getSummary(SecurityUtils.requireCurrentUserId()));
    }

    @GetMapping("/categories")
    public ResponseEntity<List<CategoryResponse>> listCategories() {
        return ResponseEntity.ok(moneyService.listCategories(SecurityUtils.requireCurrentUserId()));
    }

    @PostMapping("/categories")
    public ResponseEntity<CategoryResponse> createCategory(
            @Valid @RequestBody CategoryRequest body,
            HttpServletRequest request
    ) {
        CategoryResponse created = moneyService.createCategory(
                SecurityUtils.requireCurrentUserId(), body, request.getRemoteAddr()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @DeleteMapping("/categories/{categoryId}")
    public ResponseEntity<Void> deleteCategory(
            @PathVariable Long categoryId,
            HttpServletRequest request
    ) {
        moneyService.deleteCategory(SecurityUtils.requireCurrentUserId(), categoryId, request.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/records")
    public ResponseEntity<List<FinancialRecordResponse>> listRecords(
            @RequestParam(required = false) FinancialRecordType type,
            @RequestParam(value = "q", required = false) String query,
            @RequestParam(required = false) FinancialStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(defaultValue = "date") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir
    ) {
        MoneyFilter filter = new MoneyFilter(type, query, status, from, to, categoryId, sortBy, sortDir);
        return ResponseEntity.ok(moneyService.listRecords(SecurityUtils.requireCurrentUserId(), filter));
    }

    @GetMapping("/records/{recordId}")
    public ResponseEntity<FinancialRecordDetailResponse> getRecordDetail(
            @PathVariable Long recordId,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(moneyService.getRecordDetail(
                SecurityUtils.requireCurrentUserId(), recordId, request.getRemoteAddr()
        ));
    }

    @PostMapping("/records")
    public ResponseEntity<FinancialRecordResponse> createRecord(
            @Valid @RequestBody FinancialRecordRequest body,
            HttpServletRequest request
    ) {
        FinancialRecordResponse created = moneyService.createRecord(
                SecurityUtils.requireCurrentUserId(), body, request.getRemoteAddr()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/records/{recordId}")
    public ResponseEntity<FinancialRecordResponse> updateRecord(
            @PathVariable Long recordId,
            @Valid @RequestBody FinancialRecordRequest body,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(moneyService.updateRecord(
                SecurityUtils.requireCurrentUserId(), recordId, body, request.getRemoteAddr()
        ));
    }

    @DeleteMapping("/records/{recordId}")
    public ResponseEntity<Void> deleteRecord(
            @PathVariable Long recordId,
            HttpServletRequest request
    ) {
        moneyService.deleteRecord(SecurityUtils.requireCurrentUserId(), recordId, request.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/records/{recordId}/repayments")
    public ResponseEntity<List<RepaymentResponse>> listRepayments(
            @PathVariable Long recordId,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(moneyService.listRepayments(
                SecurityUtils.requireCurrentUserId(), recordId, request.getRemoteAddr()
        ));
    }

    @PostMapping("/records/{recordId}/repayments")
    public ResponseEntity<FinancialRecordDetailResponse> recordRepayment(
            @PathVariable Long recordId,
            @Valid @RequestBody RepaymentRequest body,
            HttpServletRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(moneyService.recordRepayment(
                SecurityUtils.requireCurrentUserId(), recordId, body, request.getRemoteAddr()
        ));
    }
}
