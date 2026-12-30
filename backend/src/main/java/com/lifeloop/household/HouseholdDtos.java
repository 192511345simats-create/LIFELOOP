package com.lifeloop.household;

import com.lifeloop.enums.AssetCategory;
import com.lifeloop.enums.HouseholdItemStatus;
import com.lifeloop.enums.HouseholdItemType;
import com.lifeloop.enums.HouseholdRecurrence;
import com.lifeloop.enums.RepairStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public class HouseholdDtos {

    public record AssetRequest(
            @NotBlank(message = "Asset name is required.")
            @Size(max = 180)
            String name,

            @NotNull(message = "Category is required.")
            AssetCategory category,

            @Size(max = 120) String brand,
            @Size(max = 120) String model,
            @Size(max = 120) String serialNumber,
            LocalDate purchaseDate,

            @DecimalMin(value = "0.00", message = "Purchase price cannot be negative.")
            @Digits(integer = 17, fraction = 2)
            BigDecimal purchasePrice,

            LocalDate warrantyExpiryDate,
            @Size(max = 160) String seller,
            @Size(max = 1000) String notes,

            Long invoiceDocumentId,
            Long warrantyDocumentId,
            Long householdId,
            Boolean sharedWithHousehold,
            Boolean createWarrantyReminder,
            Integer warrantyReminderDaysBefore
    ) {}

    public record AssetResponse(
            Long id,
            Long ownerId,
            String ownerName,
            boolean ownedByCaller,
            Long householdId,
            String householdName,
            boolean sharedWithHousehold,
            String name,
            AssetCategory category,
            String categoryLabel,
            String brand,
            String model,
            String serialNumber,
            LocalDate purchaseDate,
            BigDecimal purchasePrice,
            LocalDate warrantyExpiryDate,
            boolean warrantyExpired,
            boolean warrantyExpiringSoon,
            String seller,
            String notes,
            Long invoiceDocumentId,
            String invoiceDocumentName,
            boolean canOpenInvoiceDocument,
            Long warrantyDocumentId,
            String warrantyDocumentName,
            boolean canOpenWarrantyDocument,
            Long warrantyReminderId,
            BigDecimal totalRepairCost,
            int pendingRepairCount,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record RepairRequest(
            @NotBlank(message = "Repair title is required.")
            @Size(max = 180)
            String title,

            @Size(max = 1000) String description,

            @NotNull(message = "Service date is required.")
            LocalDate serviceDate,

            @DecimalMin(value = "0.00", message = "Cost cannot be negative.")
            @Digits(integer = 17, fraction = 2)
            BigDecimal cost,

            @Size(max = 160) String serviceProvider,
            RepairStatus status,
            LocalDate nextServiceDate,
            Boolean createNextServiceReminder
    ) {}

    public record RepairResponse(
            Long id,
            Long assetId,
            String assetName,
            Long ownerId,
            String title,
            String description,
            LocalDate serviceDate,
            BigDecimal cost,
            String serviceProvider,
            RepairStatus status,
            LocalDate nextServiceDate,
            Instant createdAt
    ) {}

    public record HouseholdItemRequest(
            @NotNull(message = "Item type is required.")
            HouseholdItemType itemType,

            @NotBlank(message = "Title is required.")
            @Size(max = 180)
            String title,

            @Size(max = 1000) String description,

            @DecimalMin(value = "0.00", message = "Amount cannot be negative.")
            @Digits(integer = 17, fraction = 2)
            BigDecimal amount,

            LocalDate dueDate,
            HouseholdRecurrence recurrenceType,
            HouseholdItemStatus status,
            Long householdId,
            Long assignedToUserId,
            Boolean sharedWithHousehold,
            Boolean createReminder
    ) {}

    public record HouseholdItemResponse(
            Long id,
            Long ownerId,
            String ownerName,
            boolean ownedByCaller,
            Long householdId,
            String householdName,
            Long assignedToUserId,
            String assignedToName,
            boolean sharedWithHousehold,
            HouseholdItemType itemType,
            String itemTypeLabel,
            String title,
            String description,
            BigDecimal amount,
            LocalDate dueDate,
            HouseholdRecurrence recurrenceType,
            HouseholdItemStatus status,
            Long linkedReminderId,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record HouseholdSummaryResponse(
            int totalAssets,
            int warrantyExpiringSoonCount,
            int pendingRepairCount,
            int pendingTaskCount,
            int pendingBillCount,
            BigDecimal totalAssetValue,
            BigDecimal totalRepairSpend,
            BigDecimal recurringBillsMonthlyEstimate,
            BigDecimal recurringSubscriptionsMonthlyEstimate,
            List<AssetResponse> expiringWarranties
    ) {}
}
