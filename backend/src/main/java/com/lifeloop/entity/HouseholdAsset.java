package com.lifeloop.entity;

import com.lifeloop.enums.AssetCategory;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "household_assets")
public class HouseholdAsset extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "household_id")
    private Household household;

    @Column(name = "name", nullable = false, length = 180)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 30)
    private AssetCategory category = AssetCategory.APPLIANCE;

    @Column(name = "brand", length = 120)
    private String brand;

    @Column(name = "model", length = 120)
    private String model;

    @Column(name = "serial_number", length = 120)
    private String serialNumber;

    @Column(name = "purchase_date")
    private LocalDate purchaseDate;

    @Column(name = "purchase_price", precision = 19, scale = 2)
    private BigDecimal purchasePrice;

    @Column(name = "warranty_expiry_date")
    private LocalDate warrantyExpiryDate;

    @Column(name = "seller", length = 160)
    private String seller;

    @Column(name = "notes", length = 1000)
    private String notes;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "invoice_document_id")
    private Document invoiceDocument;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "warranty_document_id")
    private Document warrantyDocument;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "warranty_reminder_id")
    private Reminder warrantyReminder;

    @Column(name = "shared_with_household", nullable = false)
    private boolean sharedWithHousehold = false;

    @Column(name = "deleted", nullable = false)
    private boolean deleted = false;

    public Long getId() { return id; }
    public User getOwner() { return owner; }
    public void setOwner(User owner) { this.owner = owner; }
    public Household getHousehold() { return household; }
    public void setHousehold(Household household) { this.household = household; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public AssetCategory getCategory() { return category; }
    public void setCategory(AssetCategory category) { this.category = category; }
    public String getBrand() { return brand; }
    public void setBrand(String brand) { this.brand = brand; }
    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }
    public String getSerialNumber() { return serialNumber; }
    public void setSerialNumber(String serialNumber) { this.serialNumber = serialNumber; }
    public LocalDate getPurchaseDate() { return purchaseDate; }
    public void setPurchaseDate(LocalDate purchaseDate) { this.purchaseDate = purchaseDate; }
    public BigDecimal getPurchasePrice() { return purchasePrice; }
    public void setPurchasePrice(BigDecimal purchasePrice) { this.purchasePrice = purchasePrice; }
    public LocalDate getWarrantyExpiryDate() { return warrantyExpiryDate; }
    public void setWarrantyExpiryDate(LocalDate warrantyExpiryDate) { this.warrantyExpiryDate = warrantyExpiryDate; }
    public String getSeller() { return seller; }
    public void setSeller(String seller) { this.seller = seller; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public Document getInvoiceDocument() { return invoiceDocument; }
    public void setInvoiceDocument(Document invoiceDocument) { this.invoiceDocument = invoiceDocument; }
    public Document getWarrantyDocument() { return warrantyDocument; }
    public void setWarrantyDocument(Document warrantyDocument) { this.warrantyDocument = warrantyDocument; }
    public Reminder getWarrantyReminder() { return warrantyReminder; }
    public void setWarrantyReminder(Reminder warrantyReminder) { this.warrantyReminder = warrantyReminder; }
    public boolean isSharedWithHousehold() { return sharedWithHousehold; }
    public void setSharedWithHousehold(boolean sharedWithHousehold) { this.sharedWithHousehold = sharedWithHousehold; }
    public boolean isDeleted() { return deleted; }
    public void setDeleted(boolean deleted) { this.deleted = deleted; }
}
