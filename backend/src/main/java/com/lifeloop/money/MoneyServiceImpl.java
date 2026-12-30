package com.lifeloop.money;

import com.lifeloop.audit.AuditDomainEvent;
import com.lifeloop.entity.FinancialCategory;
import com.lifeloop.entity.FinancialRecord;
import com.lifeloop.entity.Repayment;
import com.lifeloop.entity.User;
import com.lifeloop.enums.AuditAction;
import com.lifeloop.enums.FinancialCategoryType;
import com.lifeloop.enums.FinancialRecordType;
import com.lifeloop.enums.FinancialStatus;
import com.lifeloop.exception.AppException;
import com.lifeloop.exception.ConflictException;
import com.lifeloop.exception.ResourceNotFoundException;
import com.lifeloop.exception.UnauthorizedException;
import com.lifeloop.money.MoneyDtos.*;
import com.lifeloop.repository.FinancialCategoryRepository;
import com.lifeloop.repository.FinancialRecordRepository;
import com.lifeloop.repository.RepaymentRepository;
import com.lifeloop.repository.UserRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional Money Management service.
 * Strictly uses BigDecimal with scale 2 (HALF_UP) for all monetary calculations
 * and enforces per-user ownership on every query and mutation.
 */
@Service
public class MoneyServiceImpl implements MoneyService {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    private final FinancialRecordRepository recordRepository;
    private final RepaymentRepository repaymentRepository;
    private final FinancialCategoryRepository categoryRepository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;

    public MoneyServiceImpl(
            FinancialRecordRepository recordRepository,
            RepaymentRepository repaymentRepository,
            FinancialCategoryRepository categoryRepository,
            UserRepository userRepository,
            ApplicationEventPublisher eventPublisher
    ) {
        this.recordRepository = recordRepository;
        this.repaymentRepository = repaymentRepository;
        this.categoryRepository = categoryRepository;
        this.userRepository = userRepository;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public MoneySummaryResponse getSummary(Long userId) {
        List<FinancialRecord> all = recordRepository.findAllActiveByOwnerId(userId);

        BigDecimal totalLent = ZERO;
        BigDecimal totalBorrowed = ZERO;
        BigDecimal totalReceivedBack = ZERO;
        BigDecimal totalRepaid = ZERO;
        BigDecimal totalIncome = ZERO;
        BigDecimal totalExpense = ZERO;

        for (FinancialRecord r : all) {
            BigDecimal amt = money(r.getAmount());
            BigDecimal rep = money(r.getRepaidAmount());
            switch (r.getRecordType()) {
                case LENT -> {
                    totalLent = totalLent.add(amt);
                    totalReceivedBack = totalReceivedBack.add(rep);
                }
                case BORROWED -> {
                    totalBorrowed = totalBorrowed.add(amt);
                    totalRepaid = totalRepaid.add(rep);
                }
                case INCOME -> totalIncome = totalIncome.add(amt);
                case EXPENSE -> totalExpense = totalExpense.add(amt);
            }
        }

        BigDecimal outstandingToReceive = clampNonNegative(totalLent.subtract(totalReceivedBack));
        BigDecimal outstandingToPay = clampNonNegative(totalBorrowed.subtract(totalRepaid));
        BigDecimal netCashFlow = money(totalIncome.subtract(totalExpense));

        List<FinancialRecordResponse> recent = all.stream()
                .limit(6)
                .map(FinancialRecordResponse::from)
                .toList();

        List<FinancialRecordResponse> upcoming = all.stream()
                .filter(r -> (r.getRecordType() == FinancialRecordType.LENT || r.getRecordType() == FinancialRecordType.BORROWED)
                        && r.getStatus() != FinancialStatus.REPAID
                        && r.getExpectedRepaymentDate() != null)
                .sorted(Comparator.comparing(FinancialRecord::getExpectedRepaymentDate))
                .limit(8)
                .map(FinancialRecordResponse::from)
                .toList();

        return new MoneySummaryResponse(
                money(totalLent),
                money(totalBorrowed),
                money(totalReceivedBack),
                money(totalRepaid),
                outstandingToReceive,
                outstandingToPay,
                money(totalIncome),
                money(totalExpense),
                netCashFlow,
                recent,
                upcoming
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<CategoryResponse> listCategories(Long userId) {
        return categoryRepository.findAvailableForUser(userId)
                .stream()
                .map(CategoryResponse::from)
                .toList();
    }

    @Override
    @Transactional
    public CategoryResponse createCategory(Long userId, CategoryRequest request, String ipAddress) {
        String name = request.name().trim();
        if (name.isEmpty()) {
            throw new AppException("Category name is required.", HttpStatus.BAD_REQUEST);
        }
        if (categoryRepository.existsVisibleByNameAndType(userId, name, request.categoryType())) {
            throw new ConflictException("A category with that name already exists.");
        }

        User owner = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Authentication required."));

        FinancialCategory category = new FinancialCategory();
        category.setOwner(owner);
        category.setName(name);
        category.setCategoryType(request.categoryType());
        category.setBuiltIn(false);
        category = categoryRepository.save(category);

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.MONEY_CATEGORY_CREATED, "FinancialCategory",
                String.valueOf(category.getId()), ipAddress, "Custom category created"
        ));
        return CategoryResponse.from(category);
    }

    @Override
    @Transactional
    public void deleteCategory(Long userId, Long categoryId, String ipAddress) {
        FinancialCategory category = categoryRepository.findByIdAndOwnerIdAndBuiltInFalse(categoryId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Custom category not found."));
        categoryRepository.delete(category);
        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.MONEY_CATEGORY_DELETED, "FinancialCategory",
                String.valueOf(categoryId), ipAddress, "Custom category deleted"
        ));
    }

    @Override
    @Transactional(readOnly = true)
    public List<FinancialRecordResponse> listRecords(Long userId, MoneyFilter filter) {
        Stream<FinancialRecord> stream = recordRepository.findAllActiveByOwnerId(userId).stream();

        if (filter != null) {
            if (filter.type() != null) {
                stream = stream.filter(r -> r.getRecordType() == filter.type());
            }
            if (filter.status() != null) {
                stream = stream.filter(r -> r.getStatus() == filter.status());
            }
            if (filter.categoryId() != null) {
                stream = stream.filter(r -> r.getCategory() != null && r.getCategory().getId().equals(filter.categoryId()));
            }
            if (filter.fromDate() != null) {
                stream = stream.filter(r -> !r.getTransactionDate().isBefore(filter.fromDate()));
            }
            if (filter.toDate() != null) {
                stream = stream.filter(r -> !r.getTransactionDate().isAfter(filter.toDate()));
            }
            if (filter.query() != null && !filter.query().isBlank()) {
                String q = filter.query().trim().toLowerCase(Locale.ROOT);
                stream = stream.filter(r ->
                        (r.getPersonName() != null && r.getPersonName().toLowerCase(Locale.ROOT).contains(q))
                                || (r.getDescription() != null && r.getDescription().toLowerCase(Locale.ROOT).contains(q))
                                || (r.getCategory() != null && r.getCategory().getName().toLowerCase(Locale.ROOT).contains(q))
                );
            }
        }

        boolean asc = filter != null && "asc".equalsIgnoreCase(filter.sortDir());
        String sortBy = filter != null && filter.sortBy() != null ? filter.sortBy().toLowerCase(Locale.ROOT) : "date";

        Comparator<FinancialRecord> comparator = "amount".equals(sortBy)
                ? Comparator.comparing(FinancialRecord::getAmount).thenComparing(FinancialRecord::getId)
                : Comparator.comparing(FinancialRecord::getTransactionDate).thenComparing(FinancialRecord::getId);

        if (!asc) comparator = comparator.reversed();

        return stream.sorted(comparator).map(FinancialRecordResponse::from).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public FinancialRecordDetailResponse getRecordDetail(Long userId, Long recordId, String ipAddress) {
        FinancialRecord record = findOwnedRecordOrAudit(userId, recordId, ipAddress);
        List<RepaymentResponse> repayments = repaymentRepository
                .findByFinancialRecordIdAndOwnerIdOrderByRepaymentDateAscIdAsc(recordId, userId)
                .stream()
                .map(RepaymentResponse::from)
                .toList();
        return new FinancialRecordDetailResponse(FinancialRecordResponse.from(record), repayments);
    }

    @Override
    @Transactional
    public FinancialRecordResponse createRecord(Long userId, FinancialRecordRequest request, String ipAddress) {
        validateRecordRequest(request);

        User owner = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Authentication required."));

        FinancialCategory category = resolveAndValidateCategory(userId, request.recordType(), request.categoryId());
        BigDecimal amount = money(request.amount());

        FinancialRecord record = new FinancialRecord();
        record.setOwner(owner);
        record.setRecordType(request.recordType());
        record.setAmount(amount);
        record.setRepaidAmount(ZERO);
        record.setCurrency("INR");
        record.setTransactionDate(request.transactionDate());
        record.setExpectedRepaymentDate(isLoanType(request.recordType()) ? request.expectedRepaymentDate() : null);
        record.setPersonName(isLoanType(request.recordType()) ? normalizeOptional(request.personName()) : null);
        record.setCategory(category);
        record.setDescription(normalizeOptional(request.description()));
        record.setNotes(normalizeOptional(request.notes()));
        record.setPaymentMethod(normalizeOptional(request.paymentMethod()));
        record.setStatus(isLoanType(request.recordType()) ? FinancialStatus.PENDING : FinancialStatus.COMPLETED);
        record = recordRepository.save(record);

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.MONEY_RECORD_CREATED, "FinancialRecord",
                String.valueOf(record.getId()), ipAddress, "Financial record created (" + record.getRecordType() + ")"
        ));
        return FinancialRecordResponse.from(record);
    }

    @Override
    @Transactional
    public FinancialRecordResponse updateRecord(Long userId, Long recordId, FinancialRecordRequest request, String ipAddress) {
        validateRecordRequest(request);
        FinancialRecord record = findOwnedRecordForUpdateOrAudit(userId, recordId, ipAddress);

        if (record.getRecordType() != request.recordType()) {
            throw new AppException("Transaction type cannot be changed after creation.", HttpStatus.BAD_REQUEST);
        }

        BigDecimal newAmount = money(request.amount());
        if (isLoanType(record.getRecordType()) && newAmount.compareTo(money(record.getRepaidAmount())) < 0) {
            throw new AppException("Amount cannot be less than the amount already repaid.", HttpStatus.BAD_REQUEST);
        }

        FinancialCategory category = resolveAndValidateCategory(userId, record.getRecordType(), request.categoryId());
        record.setAmount(newAmount);
        record.setTransactionDate(request.transactionDate());
        record.setExpectedRepaymentDate(isLoanType(record.getRecordType()) ? request.expectedRepaymentDate() : null);
        record.setPersonName(isLoanType(record.getRecordType()) ? normalizeOptional(request.personName()) : null);
        record.setCategory(category);
        record.setDescription(normalizeOptional(request.description()));
        record.setNotes(normalizeOptional(request.notes()));
        record.setPaymentMethod(normalizeOptional(request.paymentMethod()));
        record.setStatus(computeStatus(record.getRecordType(), newAmount, money(record.getRepaidAmount())));
        record = recordRepository.save(record);

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.MONEY_RECORD_UPDATED, "FinancialRecord",
                String.valueOf(record.getId()), ipAddress, "Financial record updated"
        ));
        return FinancialRecordResponse.from(record);
    }

    @Override
    @Transactional
    public void deleteRecord(Long userId, Long recordId, String ipAddress) {
        FinancialRecord record = findOwnedRecordOrAudit(userId, recordId, ipAddress);
        record.setDeleted(true);
        recordRepository.save(record);

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.MONEY_RECORD_DELETED, "FinancialRecord",
                String.valueOf(record.getId()), ipAddress, "Financial record soft-deleted"
        ));
    }

    @Override
    @Transactional(readOnly = true)
    public List<RepaymentResponse> listRepayments(Long userId, Long recordId, String ipAddress) {
        findOwnedRecordOrAudit(userId, recordId, ipAddress);
        return repaymentRepository
                .findByFinancialRecordIdAndOwnerIdOrderByRepaymentDateAscIdAsc(recordId, userId)
                .stream()
                .map(RepaymentResponse::from)
                .toList();
    }

    @Override
    @Transactional
    public FinancialRecordDetailResponse recordRepayment(
            Long userId, Long recordId, RepaymentRequest request, String ipAddress
    ) {
        FinancialRecord record = findOwnedRecordForUpdateOrAudit(userId, recordId, ipAddress);
        if (!isLoanType(record.getRecordType())) {
            throw new AppException("Repayments can only be recorded for Lent or Borrowed transactions.", HttpStatus.BAD_REQUEST);
        }

        String idempKey = normalizeOptional(request.idempotencyKey());
        if (idempKey != null && repaymentRepository.existsByFinancialRecordIdAndIdempotencyKey(recordId, idempKey)) {
            throw new ConflictException("Duplicate repayment submission detected.");
        }

        LocalDate repDate = request.repaymentDate();
        if (repDate.isBefore(record.getTransactionDate())) {
            throw new AppException("Repayment date cannot be earlier than the original transaction date.", HttpStatus.BAD_REQUEST);
        }
        if (repDate.isAfter(LocalDate.now().plusYears(1))) {
            throw new AppException("Repayment date looks invalid.", HttpStatus.BAD_REQUEST);
        }

        BigDecimal paymentAmount = money(request.amount());
        if (paymentAmount.compareTo(ZERO) <= 0) {
            throw new AppException("Repayment amount must be greater than zero.", HttpStatus.BAD_REQUEST);
        }

        BigDecimal outstanding = record.getOutstandingAmount();
        if (outstanding.compareTo(ZERO) <= 0) {
            throw new AppException("This transaction is already fully repaid.", HttpStatus.BAD_REQUEST);
        }
        if (paymentAmount.compareTo(outstanding) > 0) {
            throw new AppException(
                    "Repayment amount cannot exceed the outstanding balance of ₹" + outstanding.toPlainString() + ".",
                    HttpStatus.BAD_REQUEST
            );
        }

        // Immutable repayment history: always INSERT a new Repayment row, never overwrite
        Repayment repayment = new Repayment();
        repayment.setOwner(record.getOwner());
        repayment.setFinancialRecord(record);
        repayment.setAmount(paymentAmount);
        repayment.setRepaymentDate(repDate);
        repayment.setPaymentMethod(normalizeOptional(request.paymentMethod()));
        repayment.setNotes(normalizeOptional(request.notes()));
        repayment.setIdempotencyKey(idempKey);
        repaymentRepository.save(repayment);

        BigDecimal newRepaid = money(record.getRepaidAmount()).add(paymentAmount);
        record.setRepaidAmount(newRepaid);
        record.setStatus(computeStatus(record.getRecordType(), money(record.getAmount()), newRepaid));
        recordRepository.save(record);

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.MONEY_REPAYMENT_RECORDED, "Repayment",
                String.valueOf(repayment.getId()), ipAddress, "Repayment recorded on record " + recordId
        ));

        List<RepaymentResponse> history = repaymentRepository
                .findByFinancialRecordIdAndOwnerIdOrderByRepaymentDateAscIdAsc(recordId, userId)
                .stream()
                .map(RepaymentResponse::from)
                .toList();
        return new FinancialRecordDetailResponse(FinancialRecordResponse.from(record), history);
    }

    private void validateRecordRequest(FinancialRecordRequest request) {
        if (request.amount() == null || request.amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new AppException("Amount must be greater than zero.", HttpStatus.BAD_REQUEST);
        }
        if (isLoanType(request.recordType())) {
            if (request.personName() == null || request.personName().isBlank()) {
                throw new AppException("Person name is required for Lent and Borrowed records.", HttpStatus.BAD_REQUEST);
            }
            if (request.expectedRepaymentDate() != null
                    && request.expectedRepaymentDate().isBefore(request.transactionDate())) {
                throw new AppException("Expected repayment date cannot be earlier than the transaction date.", HttpStatus.BAD_REQUEST);
            }
        }
    }

    private FinancialCategory resolveAndValidateCategory(Long userId, FinancialRecordType recordType, Long categoryId) {
        if (categoryId == null) return null;
        if (isLoanType(recordType)) return null;

        FinancialCategory category = categoryRepository.findAvailableByIdForUser(categoryId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Selected category was not found."));

        FinancialCategoryType expected = recordType == FinancialRecordType.INCOME
                ? FinancialCategoryType.INCOME
                : FinancialCategoryType.EXPENSE;
        if (category.getCategoryType() != expected) {
            throw new AppException("Selected category does not match transaction type " + recordType + ".", HttpStatus.BAD_REQUEST);
        }
        return category;
    }

    private FinancialRecord findOwnedRecordOrAudit(Long userId, Long recordId, String ipAddress) {
        return recordRepository.findActiveByIdAndOwnerId(recordId, userId)
                .orElseThrow(() -> {
                    eventPublisher.publishEvent(new AuditDomainEvent(
                            userId, AuditAction.UNAUTHORIZED_ACCESS_ATTEMPT, "FinancialRecord",
                            String.valueOf(recordId), ipAddress, "Financial record not found or not owned by caller"
                    ));
                    return new ResourceNotFoundException("Financial record not found.");
                });
    }

    private FinancialRecord findOwnedRecordForUpdateOrAudit(Long userId, Long recordId, String ipAddress) {
        return recordRepository.findActiveByIdAndOwnerIdForUpdate(recordId, userId)
                .orElseThrow(() -> {
                    eventPublisher.publishEvent(new AuditDomainEvent(
                            userId, AuditAction.UNAUTHORIZED_ACCESS_ATTEMPT, "FinancialRecord",
                            String.valueOf(recordId), ipAddress, "Financial record not found or not owned by caller"
                    ));
                    return new ResourceNotFoundException("Financial record not found.");
                });
    }

    private static boolean isLoanType(FinancialRecordType type) {
        return type == FinancialRecordType.LENT || type == FinancialRecordType.BORROWED;
    }

    private static FinancialStatus computeStatus(FinancialRecordType type, BigDecimal amount, BigDecimal repaid) {
        if (!isLoanType(type)) return FinancialStatus.COMPLETED;
        if (repaid.compareTo(ZERO) <= 0) return FinancialStatus.PENDING;
        if (repaid.compareTo(amount) >= 0) return FinancialStatus.REPAID;
        return FinancialStatus.PARTIALLY_REPAID;
    }

    private static BigDecimal money(BigDecimal value) {
        if (value == null) return ZERO;
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal clampNonNegative(BigDecimal value) {
        BigDecimal scaled = money(value);
        return scaled.compareTo(ZERO) < 0 ? ZERO : scaled;
    }

    private static String normalizeOptional(String v) {
        if (v == null || v.isBlank()) return null;
        return v.trim();
    }
}
