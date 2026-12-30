package com.lifeloop.enums;

public enum HouseholdItemType {
    BILL("Bill"),
    SUBSCRIPTION("Subscription"),
    MAINTENANCE("Maintenance"),
    TASK("Task");

    private final String label;

    HouseholdItemType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
