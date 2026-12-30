package com.lifeloop.entity;

import com.lifeloop.enums.FinancialRecordType;
import com.lifeloop.enums.FinancialStatus;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

@Entity
@Table(name = "financial_records")
public class FinancialRecord extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Enumerated(EnumType.STRING)
    @Column(name = "record_type", nullable = false, length = 20)
    private FinancialRecordType recordType;

    @Column(name = "person_name", length = 120)
    private String personName;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "repaid_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal repaidAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    @Column(name = "currency", nullable = false, length = 10)
    private String currency = "INR";

    @Column(name = "transaction_date", nullable = false)
    private LocalDate transactionDate;

    @Column(name = "expected_repayment_date")
    private LocalDate expectedRepaymentDate;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id")
    private FinancialCategory category;

    @Column(name = "description", length = 255)
    private String description;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    @Column(name = "payment_method", length = 40)
    private String paymentMethod;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    private FinancialStatus status;

    @Column(name = "deleted", nullable = false)
    private boolean deleted = false;

    public BigDecimal getOutstandingAmount() {
        if (recordType == FinancialRecordType.INCOME || recordType == FinancialRecordType.EXPENSE) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal safeAmount = amount == null ? BigDecimal.ZERO : amount;
        BigDecimal safeRepaid = repaidAmount == null ? BigDecimal.ZERO : repaidAmount;
        BigDecimal diff = safeAmount.subtract(safeRepaid).setScale(2, RoundingMode.HALF_UP);
        return diff.compareTo(BigDecimal.ZERO) < 0 ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : diff;
    }

    public Long getId() { return id; }
    public User getOwner() { return owner; }
    public void setOwner(User owner) { this.owner = owner; }
    public FinancialRecordType getRecordType() { return recordType; }
    public void setRecordType(FinancialRecordType recordType) { this.recordType = recordType; }
    public String getPersonName() { return personName; }
    public void setPersonName(String personName) { this.personName = personName; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public BigDecimal getRepaidAmount() { return repaidAmount; }
    public void setRepaidAmount(BigDecimal repaidAmount) { this.repaidAmount = repaidAmount; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
    public LocalDate getTransactionDate() { return transactionDate; }
    public void setTransactionDate(LocalDate transactionDate) { this.transactionDate = transactionDate; }
    public LocalDate getExpectedRepaymentDate() { return expectedRepaymentDate; }
    public void setExpectedRepaymentDate(LocalDate expectedRepaymentDate) { this.expectedRepaymentDate = expectedRepaymentDate; }
    public FinancialCategory getCategory() { return category; }
    public void setCategory(FinancialCategory category) { this.category = category; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public String getPaymentMethod() { return paymentMethod; }
    public void setPaymentMethod(String paymentMethod) { this.paymentMethod = paymentMethod; }
    public FinancialStatus getStatus() { return status; }
    public void setStatus(FinancialStatus status) { this.status = status; }
    public boolean isDeleted() { return deleted; }
    public void setDeleted(boolean deleted) { this.deleted = deleted; }
}
