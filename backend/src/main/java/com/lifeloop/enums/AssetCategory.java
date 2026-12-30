package com.lifeloop.enums;

public enum AssetCategory {
    APPLIANCE("Appliance"),
    ELECTRONICS("Electronics"),
    VEHICLE("Vehicle"),
    FURNITURE("Furniture"),
    PROPERTY("Property"),
    OTHER("Other");

    private final String label;

    AssetCategory(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
