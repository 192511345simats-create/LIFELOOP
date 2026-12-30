package com.lifeloop.enums;

public enum EventCategory {
    BIRTHDAY("Birthday"),
    ANNIVERSARY("Anniversary"),
    EXAM("Exam"),
    MEETING("Meeting"),
    APPOINTMENT("Appointment"),
    FUNCTION("Function"),
    CUSTOM("Custom");

    private final String label;

    EventCategory(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
