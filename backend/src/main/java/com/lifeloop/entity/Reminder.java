package com.lifeloop.entity;

import com.lifeloop.enums.ReminderCategory;
import com.lifeloop.enums.ReminderRecurrence;
import com.lifeloop.enums.ReminderStatus;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

@Entity
@Table(name = "reminders")
public class Reminder extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(name = "title", nullable = false, length = 180)
    private String title;

    @Column(name = "message", length = 1000)
    private String message;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 40)
    private ReminderCategory category = ReminderCategory.GENERAL;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "linked_important_day_id")
    private ImportantDay linkedImportantDay;

    @Enumerated(EnumType.STRING)
    @Column(name = "recurrence_type", nullable = false, length = 20)
    private ReminderRecurrence recurrenceType = ReminderRecurrence.ONCE;

    @Column(name = "recurrence_interval", nullable = false)
    private int recurrenceInterval = 1;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "due_time", nullable = false)
    private LocalTime dueTime = LocalTime.of(9, 0);

    @Column(name = "timezone", nullable = false, length = 64)
    private String timezone = "Asia/Kolkata";

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ReminderStatus status = ReminderStatus.ACTIVE;

    @Column(name = "follow_up_enabled", nullable = false)
    private boolean followUpEnabled = true;

    @Column(name = "follow_up_interval_minutes", nullable = false)
    private int followUpIntervalMinutes = 60;

    @Column(name = "max_follow_up_attempts", nullable = false)
    private int maxFollowUpAttempts = 3;

    @Column(name = "last_scheduled_date")
    private LocalDate lastScheduledDate;

    @Column(name = "next_due_at")
    private Instant nextDueAt;

    @Column(name = "deleted", nullable = false)
    private boolean deleted = false;

    public Long getId() { return id; }
    public User getOwner() { return owner; }
    public void setOwner(User owner) { this.owner = owner; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public ReminderCategory getCategory() { return category; }
    public void setCategory(ReminderCategory category) { this.category = category; }
    public ImportantDay getLinkedImportantDay() { return linkedImportantDay; }
    public void setLinkedImportantDay(ImportantDay linkedImportantDay) { this.linkedImportantDay = linkedImportantDay; }
    public ReminderRecurrence getRecurrenceType() { return recurrenceType; }
    public void setRecurrenceType(ReminderRecurrence recurrenceType) { this.recurrenceType = recurrenceType; }
    public int getRecurrenceInterval() { return recurrenceInterval; }
    public void setRecurrenceInterval(int recurrenceInterval) { this.recurrenceInterval = recurrenceInterval; }
    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate startDate) { this.startDate = startDate; }
    public LocalDate getEndDate() { return endDate; }
    public void setEndDate(LocalDate endDate) { this.endDate = endDate; }
    public LocalTime getDueTime() { return dueTime; }
    public void setDueTime(LocalTime dueTime) { this.dueTime = dueTime; }
    public String getTimezone() { return timezone; }
    public void setTimezone(String timezone) { this.timezone = timezone; }
    public ReminderStatus getStatus() { return status; }
    public void setStatus(ReminderStatus status) { this.status = status; }
    public boolean isFollowUpEnabled() { return followUpEnabled; }
    public void setFollowUpEnabled(boolean followUpEnabled) { this.followUpEnabled = followUpEnabled; }
    public int getFollowUpIntervalMinutes() { return followUpIntervalMinutes; }
    public void setFollowUpIntervalMinutes(int followUpIntervalMinutes) { this.followUpIntervalMinutes = followUpIntervalMinutes; }
    public int getMaxFollowUpAttempts() { return maxFollowUpAttempts; }
    public void setMaxFollowUpAttempts(int maxFollowUpAttempts) { this.maxFollowUpAttempts = maxFollowUpAttempts; }
    public LocalDate getLastScheduledDate() { return lastScheduledDate; }
    public void setLastScheduledDate(LocalDate lastScheduledDate) { this.lastScheduledDate = lastScheduledDate; }
    public Instant getNextDueAt() { return nextDueAt; }
    public void setNextDueAt(Instant nextDueAt) { this.nextDueAt = nextDueAt; }
    public boolean isDeleted() { return deleted; }
    public void setDeleted(boolean deleted) { this.deleted = deleted; }
}
