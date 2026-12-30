package com.lifeloop.entity;

import com.lifeloop.enums.EventCategory;
import com.lifeloop.enums.EventRecurrence;
import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalTime;

@Entity
@Table(name = "important_days")
public class ImportantDay extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(name = "title", nullable = false, length = 180)
    private String title;

    @Column(name = "description", length = 1000)
    private String description;

    @Column(name = "event_date", nullable = false)
    private LocalDate eventDate;

    @Column(name = "event_time")
    private LocalTime eventTime;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 40)
    private EventCategory category;

    @Enumerated(EnumType.STRING)
    @Column(name = "recurrence_type", nullable = false, length = 20)
    private EventRecurrence recurrenceType = EventRecurrence.NONE;

    @Column(name = "reminder_offset_days")
    private Integer reminderOffsetDays;

    @Column(name = "deleted", nullable = false)
    private boolean deleted = false;

    public Long getId() { return id; }
    public User getOwner() { return owner; }
    public void setOwner(User owner) { this.owner = owner; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public LocalDate getEventDate() { return eventDate; }
    public void setEventDate(LocalDate eventDate) { this.eventDate = eventDate; }
    public LocalTime getEventTime() { return eventTime; }
    public void setEventTime(LocalTime eventTime) { this.eventTime = eventTime; }
    public EventCategory getCategory() { return category; }
    public void setCategory(EventCategory category) { this.category = category; }
    public EventRecurrence getRecurrenceType() { return recurrenceType; }
    public void setRecurrenceType(EventRecurrence recurrenceType) { this.recurrenceType = recurrenceType; }
    public Integer getReminderOffsetDays() { return reminderOffsetDays; }
    public void setReminderOffsetDays(Integer reminderOffsetDays) { this.reminderOffsetDays = reminderOffsetDays; }
    public boolean isDeleted() { return deleted; }
    public void setDeleted(boolean deleted) { this.deleted = deleted; }
}
