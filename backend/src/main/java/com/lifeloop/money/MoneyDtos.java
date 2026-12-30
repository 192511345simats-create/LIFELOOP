package com.lifeloop.money;

import com.lifeloop.entity.FinancialCategory;
import com.lifeloop.entity.FinancialRecord;
import com.lifeloop.entity.Repayment;
import com.lifeloop.enums.FinancialCategoryType;
import com.lifeloop.enums.FinancialRecordType;
import com.lifeloop.enums.FinancialStatus;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * DTOs for Money Management. All monetary values strictly use BigDecimal.
 * Sensitive records override toString() so amounts/names are never logged inadvertently.
 */
public class MoneyDtos {

    public record CategoryRequest(
            @NotBlank(message = "Category name is required.")
            @Size(max = 80, message = "Category name must be at most 80 characters.")
            String name,

            @NotNull(message = "Category type (INCOME or EXPENSE) is required.")
            FinancialCategoryType categoryType
    ) {}

    public record CategoryResponse(
            Long id,
            String name,
            FinancialCategoryType categoryType,
            boolean builtIn
    ) {
        public static CategoryResponse from(FinancialCategory c) {
            return new CategoryResponse(c.getId(), c.getName(), c.getCategoryType(), c.isBuiltIn());
        }
    }

    public record FinancialRecordRequest(
            @NotNull(message = "Transaction type is required.")
            FinancialRecordType recordType,

            @Size(max = 120, message = "Person name must be at most 120 characters.")
            String personName,

            @NotNull(message = "Amount is required.")
            @DecimalMin(value = "0.01", message = "Amount must be greater than zero.")
            @Digits(integer = 17, fraction = 2, message = "Amount can have up to 2 decimal places.")
            BigDecimal amount,

            @NotNull(message = "Transaction date is required.")
            LocalDate transactionDate,

            LocalDate expectedRepaymentDate,

            Long categoryId,

            @Size(max = 255, message = "Description must be at most 255 characters.")
            String description,

            @Size(max = 4000, message = "Notes are too long.")
            String notes,

            @Size(max = 40, message = "Payment method is too long.")
            String paymentMethod
    ) {
        @Override
        public String toString() {
            return "FinancialRecordRequest[type=" + recordType + ", redacted=true]";
        }
    }

    public record RepaymentRequest(
            @NotNull(message = "Repayment amount is required.")
            @DecimalMin(value = "0.01", message = "Repayment amount must be greater than zero.")
            @Digits(integer = 17, fraction = 2, message = "Amount can have up to 2 decimal places.")
            BigDecimal amount,

            @NotNull(message = "Repayment date is required.")
            LocalDate repaymentDate,

            @Size(max = 40, message = "Payment method is too long.")
            String paymentMethod,

            @Size(max = 4000, message = "Notes are too long.")
            String notes,

            @Size(max = 64, message = "Idempotency key is too long.")
            String idempotencyKey
    ) {
        @Override
        public String toString() {
            return "RepaymentRequest[redacted=true]";
        }
    }

    public record RepaymentResponse(
            Long id,
            Long financialRecordId,
            BigDecimal amount,
            LocalDate repaymentDate,
            String paymentMethod,
            String notes,
            Instant createdAt
    ) {
        public static RepaymentResponse from(Repayment r) {
            return new RepaymentResponse(
                    r.getId(),
                    r.getFinancialRecord().getId(),
                    r.getAmount(),
                    r.getRepaymentDate(),
                    r.getPaymentMethod(),
                    r.getNotes(),
                    r.getCreatedAt()
            );
        }
    }

    public record FinancialRecordResponse(
            Long id,
            FinancialRecordType recordType,
            String personName,
            BigDecimal amount,
            BigDecimal repaidAmount,
            BigDecimal outstandingAmount,
            String currency,
            LocalDate transactionDate,
            LocalDate expectedRepaymentDate,
            Long categoryId,
            String categoryName,
            String description,
            String notes,
            String paymentMethod,
            FinancialStatus status,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static FinancialRecordResponse from(FinancialRecord r) {
            return new FinancialRecordResponse(
                    r.getId(),
                    r.getRecordType(),
                    r.getPersonName(),
                    r.getAmount(),
                    r.getRepaidAmount(),
                    r.getOutstandingAmount(),
                    r.getCurrency(),
                    r.getTransactionDate(),
                    r.getExpectedRepaymentDate(),
                    r.getCategory() != null ? r.getCategory().getId() : null,
                    r.getCategory() != null ? r.getCategory().getName() : null,
                    r.getDescription(),
                    r.getNotes(),
                    r.getPaymentMethod(),
                    r.getStatus(),
                    r.getCreatedAt(),
                    r.getUpdatedAt()
            );
        }
    }

    public record FinancialRecordDetailResponse(
            FinancialRecordResponse record,
            List<RepaymentResponse> repayments
    ) {}

    public record MoneySummaryResponse(
            BigDecimal totalLent,
            BigDecimal totalBorrowed,
            BigDecimal totalReceivedBack,
            BigDecimal totalRepaid,
            BigDecimal outstandingToReceive,
            BigDecimal outstandingToPay,
            BigDecimal totalIncome,
            BigDecimal totalExpense,
            BigDecimal netCashFlow,
            List<FinancialRecordResponse> recentTransactions,
            List<FinancialRecordResponse> upcomingRepayments
    ) {}

    public record MoneyFilter(
            FinancialRecordType type,
            String query,
            FinancialStatus status,
            LocalDate fromDate,
            LocalDate toDate,
            Long categoryId,
            String sortBy,
            String sortDir
    ) {}
}
