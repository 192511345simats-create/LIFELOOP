package com.lifeloop.enums;

public enum DocumentCategory {
    IDENTITY_DOCUMENTS("Identity Documents"),
    EDUCATION_CERTIFICATES("Education Certificates"),
    MEDICAL_DOCUMENTS("Medical Documents"),
    INSURANCE("Insurance"),
    BILLS_AND_RECEIPTS("Bills and Receipts"),
    BANK_DOCUMENTS("Bank Documents"),
    PROPERTY_DOCUMENTS("Property Documents"),
    RENTAL_AGREEMENTS("Rental Agreements"),
    VEHICLE_DOCUMENTS("Vehicle Documents"),
    WARRANTIES("Warranties"),
    PERSONAL_DOCUMENTS("Personal Documents"),
    OTHER("Other");

    private final String label;

    DocumentCategory(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
