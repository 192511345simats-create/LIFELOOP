package com.lifeloop.enums;

public enum ReminderRecurrence {
    ONCE("One-time"),
    DAILY("Daily"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly"),
    YEARLY("Yearly"),
    CUSTOM_DAYS("Custom interval (days)");

    private final String label;

    ReminderRecurrence(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
