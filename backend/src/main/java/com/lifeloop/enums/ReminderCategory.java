package com.lifeloop.enums;

public enum ReminderCategory {
    GENERAL("General"),
    BILL("Bills"),
    HEALTH("Health"),
    PERSONAL("Personal"),
    HOUSEHOLD("Household"),
    FINANCE("Finance"),
    STUDY("Study"),
    WORK("Work"),
    IMPORTANT_DAY("Important Day");

    private final String label;

    ReminderCategory(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
