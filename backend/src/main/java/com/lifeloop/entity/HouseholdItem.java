package com.lifeloop.entity;

import com.lifeloop.enums.HouseholdItemStatus;
import com.lifeloop.enums.HouseholdItemType;
import com.lifeloop.enums.HouseholdRecurrence;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "household_items")
public class HouseholdItem extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "household_id")
    private Household household;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_to_user_id")
    private User assignedTo;

    @Enumerated(EnumType.STRING)
    @Column(name = "item_type", nullable = false, length = 25)
    private HouseholdItemType itemType = HouseholdItemType.TASK;

    @Column(name = "title", nullable = false, length = 180)
    private String title;

    @Column(name = "description", length = 1000)
    private String description;

    @Column(name = "amount", precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "recurrence_type", nullable = false, length = 20)
    private HouseholdRecurrence recurrenceType = HouseholdRecurrence.ONCE;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private HouseholdItemStatus status = HouseholdItemStatus.PENDING;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "linked_reminder_id")
    private Reminder linkedReminder;

    @Column(name = "shared_with_household", nullable = false)
    private boolean sharedWithHousehold = false;

    @Column(name = "deleted", nullable = false)
    private boolean deleted = false;

    public Long getId() { return id; }
    public User getOwner() { return owner; }
    public void setOwner(User owner) { this.owner = owner; }
    public Household getHousehold() { return household; }
    public void setHousehold(Household household) { this.household = household; }
    public User getAssignedTo() { return assignedTo; }
    public void setAssignedTo(User assignedTo) { this.assignedTo = assignedTo; }
    public HouseholdItemType getItemType() { return itemType; }
    public void setItemType(HouseholdItemType itemType) { this.itemType = itemType; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public LocalDate getDueDate() { return dueDate; }
    public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }
    public HouseholdRecurrence getRecurrenceType() { return recurrenceType; }
    public void setRecurrenceType(HouseholdRecurrence recurrenceType) { this.recurrenceType = recurrenceType; }
    public HouseholdItemStatus getStatus() { return status; }
    public void setStatus(HouseholdItemStatus status) { this.status = status; }
    public Reminder getLinkedReminder() { return linkedReminder; }
    public void setLinkedReminder(Reminder linkedReminder) { this.linkedReminder = linkedReminder; }
    public boolean isSharedWithHousehold() { return sharedWithHousehold; }
    public void setSharedWithHousehold(boolean sharedWithHousehold) { this.sharedWithHousehold = sharedWithHousehold; }
    public boolean isDeleted() { return deleted; }
    public void setDeleted(boolean deleted) { this.deleted = deleted; }
}
