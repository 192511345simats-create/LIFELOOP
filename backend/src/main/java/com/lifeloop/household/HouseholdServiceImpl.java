package com.lifeloop.household;

import com.lifeloop.audit.AuditDomainEvent;
import com.lifeloop.entity.Document;
import com.lifeloop.entity.Household;
import com.lifeloop.entity.HouseholdAsset;
import com.lifeloop.entity.HouseholdItem;
import com.lifeloop.entity.HouseholdMember;
import com.lifeloop.entity.HouseholdRepair;
import com.lifeloop.entity.Reminder;
import com.lifeloop.entity.User;
import com.lifeloop.enums.AssetCategory;
import com.lifeloop.enums.AuditAction;
import com.lifeloop.enums.HouseholdItemStatus;
import com.lifeloop.enums.HouseholdItemType;
import com.lifeloop.enums.HouseholdRecurrence;
import com.lifeloop.enums.HouseholdRole;
import com.lifeloop.enums.ReminderCategory;
import com.lifeloop.enums.ReminderRecurrence;
import com.lifeloop.enums.RepairStatus;
import com.lifeloop.exception.AppException;
import com.lifeloop.exception.ResourceNotFoundException;
import com.lifeloop.exception.UnauthorizedException;
import com.lifeloop.household.HouseholdDtos.*;
import com.lifeloop.reminder.ReminderDtos.ReminderRequest;
import com.lifeloop.reminder.ReminderDtos.ReminderResponse;
import com.lifeloop.reminder.ReminderService;
import com.lifeloop.repository.DocumentRepository;
import com.lifeloop.repository.HouseholdAssetRepository;
import com.lifeloop.repository.HouseholdItemRepository;
import com.lifeloop.repository.HouseholdMemberRepository;
import com.lifeloop.repository.HouseholdRepairRepository;
import com.lifeloop.repository.HouseholdRepository;
import com.lifeloop.repository.ReminderRepository;
import com.lifeloop.repository.UserRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class HouseholdServiceImpl implements HouseholdService {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    private static final BigDecimal TWELVE = BigDecimal.valueOf(12);
    private static final BigDecimal THREE = BigDecimal.valueOf(3);
    private static final BigDecimal FOUR = BigDecimal.valueOf(4);

    private final HouseholdAssetRepository assetRepository;
    private final HouseholdRepairRepository repairRepository;
    private final HouseholdItemRepository itemRepository;
    private final HouseholdRepository householdRepository;
    private final HouseholdMemberRepository memberRepository;
    private final DocumentRepository documentRepository;
    private final ReminderRepository reminderRepository;
    private final ReminderService reminderService;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;

    public HouseholdServiceImpl(
            HouseholdAssetRepository assetRepository,
            HouseholdRepairRepository repairRepository,
            HouseholdItemRepository itemRepository,
            HouseholdRepository householdRepository,
            HouseholdMemberRepository memberRepository,
            DocumentRepository documentRepository,
            ReminderRepository reminderRepository,
            ReminderService reminderService,
            UserRepository userRepository,
            ApplicationEventPublisher eventPublisher
    ) {
        this.assetRepository = assetRepository;
        this.repairRepository = repairRepository;
        this.itemRepository = itemRepository;
        this.householdRepository = householdRepository;
        this.memberRepository = memberRepository;
        this.documentRepository = documentRepository;
        this.reminderRepository = reminderRepository;
        this.reminderService = reminderService;
        this.userRepository = userRepository;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public HouseholdSummaryResponse getSummary(Long userId) {
        List<HouseholdAsset> assets = assetRepository.findAllAccessibleByUser(userId);
        List<HouseholdRepair> repairs = repairRepository.findAllAccessibleByUser(userId);
        List<HouseholdItem> items = itemRepository.findAllAccessibleByUser(userId);

        Map<Long, List<HouseholdRepair>> repairsByAsset = repairs.stream()
                .collect(Collectors.groupingBy(r -> r.getAsset().getId()));

        LocalDate today = LocalDate.now();
        LocalDate soon = today.plusDays(45);

        BigDecimal totalAssetValue = ZERO;
        List<AssetResponse> expiring = new java.util.ArrayList<>();
        for (HouseholdAsset a : assets) {
            if (a.getPurchasePrice() != null) {
                totalAssetValue = totalAssetValue.add(a.getPurchasePrice());
            }
            if (a.getWarrantyExpiryDate() != null
                    && !a.getWarrantyExpiryDate().isBefore(today)
                    && !a.getWarrantyExpiryDate().isAfter(soon)) {
                expiring.add(toAssetResponse(a, userId, repairsByAsset.getOrDefault(a.getId(), List.of())));
            }
        }
        expiring.sort(Comparator.comparing(AssetResponse::warrantyExpiryDate));

        BigDecimal totalRepairSpend = repairs.stream()
                .map(HouseholdRepair::getCost)
                .filter(c -> c != null)
                .reduce(ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        int pendingRepairs = (int) repairs.stream()
                .filter(r -> r.getStatus() == RepairStatus.PENDING || r.getStatus() == RepairStatus.SCHEDULED)
                .count();

        int pendingTasks = 0;
        int pendingBills = 0;
        BigDecimal monthlyBills = ZERO;
        BigDecimal monthlySubs = ZERO;
        for (HouseholdItem i : items) {
            if (i.getStatus() == HouseholdItemStatus.PENDING) {
                if (i.getItemType() == HouseholdItemType.TASK || i.getItemType() == HouseholdItemType.MAINTENANCE) pendingTasks++;
                if (i.getItemType() == HouseholdItemType.BILL || i.getItemType() == HouseholdItemType.SUBSCRIPTION) pendingBills++;
            }
            if (i.getStatus() != HouseholdItemStatus.CANCELLED && i.getAmount() != null) {
                BigDecimal monthly = toMonthlyEstimate(i.getAmount(), i.getRecurrenceType());
                if (i.getItemType() == HouseholdItemType.BILL) monthlyBills = monthlyBills.add(monthly);
                if (i.getItemType() == HouseholdItemType.SUBSCRIPTION) monthlySubs = monthlySubs.add(monthly);
            }
        }

        return new HouseholdSummaryResponse(
                assets.size(),
                expiring.size(),
                pendingRepairs,
                pendingTasks,
                pendingBills,
                money(totalAssetValue),
                money(totalRepairSpend),
                money(monthlyBills),
                money(monthlySubs),
                expiring
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<AssetResponse> listAssets(
            Long userId, String query, AssetCategory category, Long householdId, Boolean expiringSoon, String sortBy
    ) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        LocalDate today = LocalDate.now();
        LocalDate soon = today.plusDays(45);

        List<HouseholdAsset> all = assetRepository.findAllAccessibleByUser(userId);
        Map<Long, List<HouseholdRepair>> repairsByAsset = repairRepository.findAllAccessibleByUser(userId).stream()
                .collect(Collectors.groupingBy(r -> r.getAsset().getId()));

        Comparator<HouseholdAsset> comparator = switch (sortBy == null ? "recent" : sortBy.toLowerCase(Locale.ROOT)) {
            case "warranty" -> Comparator.comparing(
                    a -> a.getWarrantyExpiryDate() != null ? a.getWarrantyExpiryDate() : LocalDate.MAX);
            case "price" -> Comparator.comparing(
                    (HouseholdAsset a) -> a.getPurchasePrice() != null ? a.getPurchasePrice() : BigDecimal.ZERO).reversed();
            case "name" -> Comparator.comparing(a -> a.getName().toLowerCase(Locale.ROOT));
            default -> Comparator.comparing(HouseholdAsset::getCreatedAt).reversed();
        };

        return all.stream()
                .filter(a -> category == null || a.getCategory() == category)
                .filter(a -> householdId == null || (a.getHousehold() != null && a.getHousehold().getId().equals(householdId)))
                .filter(a -> !Boolean.TRUE.equals(expiringSoon)
                        || (a.getWarrantyExpiryDate() != null && !a.getWarrantyExpiryDate().isAfter(soon)))
                .filter(a -> q.isEmpty()
                        || a.getName().toLowerCase(Locale.ROOT).contains(q)
                        || (a.getBrand() != null && a.getBrand().toLowerCase(Locale.ROOT).contains(q))
                        || (a.getModel() != null && a.getModel().toLowerCase(Locale.ROOT).contains(q))
                        || (a.getSeller() != null && a.getSeller().toLowerCase(Locale.ROOT).contains(q))
                        || a.getCategory().getLabel().toLowerCase(Locale.ROOT).contains(q))
                .sorted(comparator)
                .map(a -> toAssetResponse(a, userId, repairsByAsset.getOrDefault(a.getId(), List.of())))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public AssetResponse getAsset(Long userId, Long assetId, String ipAddress) {
        HouseholdAsset asset = requireAccessibleAsset(userId, assetId, ipAddress);
        List<HouseholdRepair> repairs = repairRepository.findByAssetIdOrderByServiceDateDesc(assetId);
        return toAssetResponse(asset, userId, repairs);
    }

    @Override
    @Transactional
    public AssetResponse createAsset(Long userId, AssetRequest request, String ipAddress) {
        User owner = findUserOrThrow(userId);
        HouseholdAsset asset = new HouseholdAsset();
        asset.setOwner(owner);
        boolean wasShared = false;
        applyAssetFields(userId, asset, request, ipAddress);
        asset = assetRepository.save(asset);

        if (Boolean.TRUE.equals(request.createWarrantyReminder()) && asset.getWarrantyExpiryDate() != null) {
            int daysBefore = request.warrantyReminderDaysBefore() != null ? request.warrantyReminderDaysBefore() : 30;
            attachWarrantyReminder(userId, asset, daysBefore, ipAddress);
            asset = assetRepository.save(asset);
        }

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.HOUSEHOLD_ASSET_CREATED, "HouseholdAsset",
                String.valueOf(asset.getId()), ipAddress,
                "Created asset \"" + asset.getName() + "\" (shared=" + asset.isSharedWithHousehold() + ")"
        ));
        if (!wasShared && asset.isSharedWithHousehold() && asset.getHousehold() != null) {
            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.HOUSEHOLD_RESOURCE_SHARED, "Household",
                    String.valueOf(asset.getHousehold().getId()), ipAddress,
                    "Shared asset \"" + asset.getName() + "\""
            ));
        }
        return toAssetResponse(asset, userId, List.of());
    }

    @Override
    @Transactional
    public AssetResponse updateAsset(Long userId, Long assetId, AssetRequest request, String ipAddress) {
        HouseholdAsset asset = requireAssetOwner(userId, assetId, ipAddress);
        boolean prevShared = asset.isSharedWithHousehold();
        Household prevHousehold = asset.getHousehold();

        applyAssetFields(userId, asset, request, ipAddress);
        asset = assetRepository.save(asset);

        if (Boolean.TRUE.equals(request.createWarrantyReminder()) && asset.getWarrantyExpiryDate() != null && asset.getWarrantyReminder() == null) {
            int daysBefore = request.warrantyReminderDaysBefore() != null ? request.warrantyReminderDaysBefore() : 30;
            attachWarrantyReminder(userId, asset, daysBefore, ipAddress);
            asset = assetRepository.save(asset);
        }

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.HOUSEHOLD_ASSET_UPDATED, "HouseholdAsset",
                String.valueOf(asset.getId()), ipAddress, "Updated asset \"" + asset.getName() + "\""
        ));
        if (prevShared != asset.isSharedWithHousehold()) {
            Household hh = asset.getHousehold() != null ? asset.getHousehold() : prevHousehold;
            if (hh != null) {
                eventPublisher.publishEvent(new AuditDomainEvent(
                        userId,
                        asset.isSharedWithHousehold() ? AuditAction.HOUSEHOLD_RESOURCE_SHARED : AuditAction.HOUSEHOLD_RESOURCE_UNSHARED,
                        "Household",
                        String.valueOf(hh.getId()),
                        ipAddress,
                        (asset.isSharedWithHousehold() ? "Shared" : "Unshared") + " asset \"" + asset.getName() + "\""
                ));
            }
        }
        return toAssetResponse(asset, userId, repairRepository.findByAssetIdOrderByServiceDateDesc(assetId));
    }

    @Override
    @Transactional
    public void deleteAsset(Long userId, Long assetId, String ipAddress) {
        HouseholdAsset asset = requireAssetOwner(userId, assetId, ipAddress);
        asset.setDeleted(true);
        asset.setSharedWithHousehold(false);
        assetRepository.save(asset);
        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.HOUSEHOLD_ASSET_DELETED, "HouseholdAsset",
                String.valueOf(assetId), ipAddress, "Deleted asset \"" + asset.getName() + "\""
        ));
    }

    @Override
    @Transactional
    public AssetResponse scheduleWarrantyReminder(Long userId, Long assetId, int daysBefore, String ipAddress) {
        HouseholdAsset asset = requireAssetOwner(userId, assetId, ipAddress);
        if (asset.getWarrantyExpiryDate() == null) {
            throw new AppException("Add a warranty expiry date before scheduling a reminder.", HttpStatus.BAD_REQUEST);
        }
        attachWarrantyReminder(userId, asset, Math.max(0, Math.min(180, daysBefore)), ipAddress);
        asset = assetRepository.save(asset);
        return toAssetResponse(asset, userId, repairRepository.findByAssetIdOrderByServiceDateDesc(assetId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<RepairResponse> listRepairsForAsset(Long userId, Long assetId, String ipAddress) {
        requireAccessibleAsset(userId, assetId, ipAddress);
        return repairRepository.findByAssetIdOrderByServiceDateDesc(assetId).stream()
                .map(this::toRepairResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<RepairResponse> listAllPendingRepairs(Long userId) {
        return repairRepository.findAllAccessibleByUser(userId).stream()
                .filter(r -> r.getStatus() == RepairStatus.PENDING || r.getStatus() == RepairStatus.SCHEDULED)
                .map(this::toRepairResponse)
                .toList();
    }

    @Override
    @Transactional
    public RepairResponse addRepair(Long userId, Long assetId, RepairRequest request, String ipAddress) {
        HouseholdAsset asset = requireAccessibleAsset(userId, assetId, ipAddress);
        if (!asset.getOwner().getId().equals(userId)) {
            throw new AppException("Only the asset owner can add repair records.", HttpStatus.FORBIDDEN);
        }
        User owner = findUserOrThrow(userId);
        HouseholdRepair repair = new HouseholdRepair();
        repair.setAsset(asset);
        repair.setOwner(owner);
        repair.setTitle(request.title().trim());
        repair.setDescription(trimOrNull(request.description()));
        repair.setServiceDate(request.serviceDate());
        repair.setCost(request.cost() != null ? money(request.cost()) : null);
        repair.setServiceProvider(trimOrNull(request.serviceProvider()));
        repair.setStatus(request.status() != null ? request.status() : RepairStatus.PENDING);
        repair.setNextServiceDate(request.nextServiceDate());
        repair = repairRepository.save(repair);

        if (Boolean.TRUE.equals(request.createNextServiceReminder()) && request.nextServiceDate() != null) {
            reminderService.createReminder(
                    userId,
                    new ReminderRequest(
                            "Service due: " + asset.getName(),
                            repair.getTitle() + (repair.getServiceProvider() != null ? " — " + repair.getServiceProvider() : ""),
                            ReminderCategory.HOUSEHOLD,
                            ReminderRecurrence.ONCE,
                            1,
                            request.nextServiceDate(),
                            null,
                            LocalTime.of(9, 0),
                            owner.getTimezone(),
                            true, 60, 2
                    ),
                    ipAddress
            );
        }

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.HOUSEHOLD_REPAIR_RECORDED, "HouseholdAsset",
                String.valueOf(assetId), ipAddress, "Recorded repair \"" + repair.getTitle() + "\""
        ));
        return toRepairResponse(repair);
    }

    @Override
    @Transactional
    public RepairResponse updateRepairStatus(Long userId, Long repairId, String statusStr, String ipAddress) {
        HouseholdRepair repair = repairRepository.findByIdWithAsset(repairId)
                .orElseThrow(() -> new ResourceNotFoundException("Repair record not found."));
        if (!repair.getAsset().getOwner().getId().equals(userId)) {
            throw new ResourceNotFoundException("Repair record not found.");
        }
        RepairStatus next;
        try {
            next = RepairStatus.valueOf(statusStr.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new AppException("Invalid repair status.", HttpStatus.BAD_REQUEST);
        }
        repair.setStatus(next);
        return toRepairResponse(repairRepository.save(repair));
    }

    @Override
    @Transactional
    public void deleteRepair(Long userId, Long repairId, String ipAddress) {
        HouseholdRepair repair = repairRepository.findByIdWithAsset(repairId)
                .orElseThrow(() -> new ResourceNotFoundException("Repair record not found."));
        if (!repair.getAsset().getOwner().getId().equals(userId)) {
            throw new ResourceNotFoundException("Repair record not found.");
        }
        repairRepository.delete(repair);
    }

    @Override
    @Transactional(readOnly = true)
    public List<HouseholdItemResponse> listItems(
            Long userId, String query, HouseholdItemType type, HouseholdItemStatus status, Long householdId
    ) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        return itemRepository.findAllAccessibleByUser(userId).stream()
                .filter(i -> type == null || i.getItemType() == type)
                .filter(i -> status == null || i.getStatus() == status)
                .filter(i -> householdId == null || (i.getHousehold() != null && i.getHousehold().getId().equals(householdId)))
                .filter(i -> q.isEmpty()
                        || i.getTitle().toLowerCase(Locale.ROOT).contains(q)
                        || (i.getDescription() != null && i.getDescription().toLowerCase(Locale.ROOT).contains(q))
                        || (i.getAssignedTo() != null && i.getAssignedTo().getFullName().toLowerCase(Locale.ROOT).contains(q)))
                .map(i -> toItemResponse(i, userId))
                .toList();
    }

    @Override
    @Transactional
    public HouseholdItemResponse createItem(Long userId, HouseholdItemRequest request, String ipAddress) {
        User owner = findUserOrThrow(userId);
        HouseholdItem item = new HouseholdItem();
        item.setOwner(owner);
        applyItemFields(userId, item, request, ipAddress);
        item = itemRepository.save(item);

        if (Boolean.TRUE.equals(request.createReminder()) && item.getDueDate() != null) {
            ReminderRecurrence rec = mapRecurrence(item.getRecurrenceType());
            int interval = item.getRecurrenceType() == HouseholdRecurrence.QUARTERLY ? 3 : 1;
            ReminderResponse rem = reminderService.createReminder(
                    userId,
                    new ReminderRequest(
                            item.getTitle(),
                            item.getDescription(),
                            item.getItemType() == HouseholdItemType.BILL || item.getItemType() == HouseholdItemType.SUBSCRIPTION
                                    ? ReminderCategory.BILL : ReminderCategory.HOUSEHOLD,
                            rec, interval, item.getDueDate(), null, LocalTime.of(9, 0),
                            owner.getTimezone(), true, 60, 3
                    ),
                    ipAddress
            );
            reminderRepository.findById(rem.id()).ifPresent(item::setLinkedReminder);
            item = itemRepository.save(item);
        }

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.HOUSEHOLD_ITEM_CREATED, "HouseholdItem",
                String.valueOf(item.getId()), ipAddress,
                "Created " + item.getItemType() + " \"" + item.getTitle() + "\" (shared=" + item.isSharedWithHousehold() + ")"
        ));
        return toItemResponse(item, userId);
    }

    @Override
    @Transactional
    public HouseholdItemResponse updateItem(Long userId, Long itemId, HouseholdItemRequest request, String ipAddress) {
        HouseholdItem item = itemRepository.findByIdAndDeletedFalse(itemId)
                .orElseThrow(() -> new ResourceNotFoundException("Household item not found."));
        boolean isOwner = item.getOwner().getId().equals(userId);
        boolean isAssignee = item.getAssignedTo() != null && item.getAssignedTo().getId().equals(userId);

        if (!isOwner && !isAssignee) {
            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.UNAUTHORIZED_ACCESS_ATTEMPT, "HouseholdItem",
                    String.valueOf(itemId), ipAddress, "Unauthorized item update attempt"
            ));
            throw new ResourceNotFoundException("Household item not found.");
        }

        if (isOwner) {
            boolean prevShared = item.isSharedWithHousehold();
            applyItemFields(userId, item, request, ipAddress);
            item = itemRepository.save(item);
            if (prevShared != item.isSharedWithHousehold() && item.getHousehold() != null) {
                eventPublisher.publishEvent(new AuditDomainEvent(
                        userId,
                        item.isSharedWithHousehold() ? AuditAction.HOUSEHOLD_RESOURCE_SHARED : AuditAction.HOUSEHOLD_RESOURCE_UNSHARED,
                        "Household",
                        String.valueOf(item.getHousehold().getId()),
                        ipAddress,
                        (item.isSharedWithHousehold() ? "Shared" : "Unshared") + " item \"" + item.getTitle() + "\""
                ));
            }
        } else {
            // Assigned member may update ONLY status (e.g., mark assigned task COMPLETED)
            if (request.status() != null) {
                item.setStatus(request.status());
                item = itemRepository.save(item);
            }
        }

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.HOUSEHOLD_ITEM_UPDATED, "HouseholdItem",
                String.valueOf(itemId), ipAddress, "Updated household item status=" + item.getStatus()
        ));
        return toItemResponse(item, userId);
    }

    @Override
    @Transactional
    public void deleteItem(Long userId, Long itemId, String ipAddress) {
        HouseholdItem item = itemRepository.findByIdAndDeletedFalse(itemId)
                .filter(i -> i.getOwner().getId().equals(userId))
                .orElseThrow(() -> new ResourceNotFoundException("Household item not found."));
        item.setDeleted(true);
        item.setSharedWithHousehold(false);
        itemRepository.save(item);
        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.HOUSEHOLD_ITEM_DELETED, "HouseholdItem",
                String.valueOf(itemId), ipAddress, "Deleted household item"
        ));
    }

    private void applyAssetFields(Long userId, HouseholdAsset asset, AssetRequest req, String ipAddress) {
        asset.setName(req.name().trim());
        asset.setCategory(req.category());
        asset.setBrand(trimOrNull(req.brand()));
        asset.setModel(trimOrNull(req.model()));
        asset.setSerialNumber(trimOrNull(req.serialNumber()));
        asset.setPurchaseDate(req.purchaseDate());
        asset.setPurchasePrice(req.purchasePrice() != null ? money(req.purchasePrice()) : null);
        asset.setWarrantyExpiryDate(req.warrantyExpiryDate());
        asset.setSeller(trimOrNull(req.seller()));
        asset.setNotes(trimOrNull(req.notes()));

        // Strictly verify owner owns any linked Secure Document (prevents IDOR document linking!)
        if (req.invoiceDocumentId() != null) {
            Document doc = documentRepository.findByIdAndOwnerIdAndDeletedFalse(req.invoiceDocumentId(), userId)
                    .orElseThrow(() -> new ResourceNotFoundException("Selected invoice document was not found in your Documents."));
            asset.setInvoiceDocument(doc);
        } else {
            asset.setInvoiceDocument(null);
        }
        if (req.warrantyDocumentId() != null) {
            Document doc = documentRepository.findByIdAndOwnerIdAndDeletedFalse(req.warrantyDocumentId(), userId)
                    .orElseThrow(() -> new ResourceNotFoundException("Selected warranty document was not found in your Documents."));
            asset.setWarrantyDocument(doc);
        } else {
            asset.setWarrantyDocument(null);
        }

        if (req.householdId() != null) {
            Household hh = requireHouseholdMember(req.householdId(), userId, ipAddress);
            asset.setHousehold(hh);
            asset.setSharedWithHousehold(Boolean.TRUE.equals(req.sharedWithHousehold()));
        } else {
            asset.setHousehold(null);
            asset.setSharedWithHousehold(false);
        }
    }

    private void applyItemFields(Long userId, HouseholdItem item, HouseholdItemRequest req, String ipAddress) {
        item.setItemType(req.itemType());
        item.setTitle(req.title().trim());
        item.setDescription(trimOrNull(req.description()));
        item.setAmount(req.amount() != null ? money(req.amount()) : null);
        item.setDueDate(req.dueDate());
        item.setRecurrenceType(req.recurrenceType() != null ? req.recurrenceType() : HouseholdRecurrence.ONCE);
        if (req.status() != null) {
            item.setStatus(req.status());
        }

        if (req.householdId() != null) {
            Household hh = requireHouseholdMember(req.householdId(), userId, ipAddress);
            item.setHousehold(hh);
            item.setSharedWithHousehold(Boolean.TRUE.equals(req.sharedWithHousehold()));

            if (req.assignedToUserId() != null) {
                User assignee = memberRepository.findByHouseholdIdAndUserId(hh.getId(), req.assignedToUserId())
                        .map(HouseholdMember::getUser)
                        .orElseThrow(() -> new AppException("Assigned person must be a member of the selected household.", HttpStatus.BAD_REQUEST));
                item.setAssignedTo(assignee);
                // Assigned household task is automatically visible to the assignee (via JPQL) and household if shared
            } else {
                item.setAssignedTo(null);
            }
        } else {
            item.setHousehold(null);
            item.setSharedWithHousehold(false);
            item.setAssignedTo(null);
        }
    }

    private void attachWarrantyReminder(Long userId, HouseholdAsset asset, int daysBefore, String ipAddress) {
        User owner = findUserOrThrow(userId);
        LocalDate targetDate = asset.getWarrantyExpiryDate().minusDays(daysBefore);
        if (targetDate.isBefore(LocalDate.now())) {
            targetDate = asset.getWarrantyExpiryDate().isBefore(LocalDate.now())
                    ? LocalDate.now()
                    : LocalDate.now();
        }
        ReminderResponse rem = reminderService.createReminder(
                userId,
                new ReminderRequest(
                        asset.getName() + " warranty expires",
                        "Warranty expiry date: " + asset.getWarrantyExpiryDate()
                                + (asset.getBrand() != null ? " (" + asset.getBrand() + ")" : ""),
                        ReminderCategory.HOUSEHOLD,
                        ReminderRecurrence.ONCE,
                        1,
                        targetDate,
                        null,
                        LocalTime.of(9, 0),
                        owner.getTimezone(),
                        true, 120, 2
                ),
                ipAddress
        );
        reminderRepository.findById(rem.id()).ifPresent(asset::setWarrantyReminder);
    }

    private HouseholdAsset requireAccessibleAsset(Long userId, Long assetId, String ipAddress) {
        HouseholdAsset asset = assetRepository.findByIdAndDeletedFalse(assetId)
                .orElseThrow(() -> new ResourceNotFoundException("Household asset not found."));
        if (asset.getOwner().getId().equals(userId)) {
            return asset;
        }
        if (asset.isSharedWithHousehold() && asset.getHousehold() != null && !asset.getHousehold().isDeleted()
                && memberRepository.existsByHouseholdIdAndUserId(asset.getHousehold().getId(), userId)) {
            return asset;
        }
        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.UNAUTHORIZED_ACCESS_ATTEMPT, "HouseholdAsset",
                String.valueOf(assetId), ipAddress, "Unauthorized asset access attempt"
        ));
        throw new ResourceNotFoundException("Household asset not found.");
    }

    private HouseholdAsset requireAssetOwner(Long userId, Long assetId, String ipAddress) {
        HouseholdAsset asset = assetRepository.findByIdAndDeletedFalse(assetId)
                .orElseThrow(() -> new ResourceNotFoundException("Household asset not found."));
        if (!asset.getOwner().getId().equals(userId)) {
            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.UNAUTHORIZED_ACCESS_ATTEMPT, "HouseholdAsset",
                    String.valueOf(assetId), ipAddress, "Non-owner attempted asset modification"
            ));
            throw new ResourceNotFoundException("Household asset not found.");
        }
        return asset;
    }

    private Household requireHouseholdMember(Long householdId, Long userId, String ipAddress) {
        Household hh = householdRepository.findByIdAndDeletedFalse(householdId)
                .orElseThrow(() -> new ResourceNotFoundException("Household not found."));
        if (!memberRepository.existsByHouseholdIdAndUserId(householdId, userId)) {
            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.UNAUTHORIZED_ACCESS_ATTEMPT, "Household",
                    String.valueOf(householdId), ipAddress, "Non-member attempted to attach resource to household"
            ));
            throw new ResourceNotFoundException("Household not found.");
        }
        return hh;
    }

    private User findUserOrThrow(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Authentication required."));
    }

    private AssetResponse toAssetResponse(HouseholdAsset a, Long viewerId, List<HouseholdRepair> repairs) {
        boolean isOwner = a.getOwner().getId().equals(viewerId);
        LocalDate today = LocalDate.now();
        LocalDate exp = a.getWarrantyExpiryDate();
        boolean expired = exp != null && exp.isBefore(today);
        boolean expiringSoon = exp != null && !expired && !exp.isAfter(today.plusDays(45));

        BigDecimal totalRepairs = repairs.stream()
                .map(HouseholdRepair::getCost)
                .filter(c -> c != null)
                .reduce(ZERO, BigDecimal::add);
        int pendingCount = (int) repairs.stream()
                .filter(r -> r.getStatus() == RepairStatus.PENDING || r.getStatus() == RepairStatus.SCHEDULED)
                .count();

        // Secure Document Privacy Guarantee: never expose document IDs/names of another user's private document!
        boolean canOpenInvoice = a.getInvoiceDocument() != null && a.getInvoiceDocument().getOwner().getId().equals(viewerId);
        boolean canOpenWarranty = a.getWarrantyDocument() != null && a.getWarrantyDocument().getOwner().getId().equals(viewerId);

        return new AssetResponse(
                a.getId(),
                a.getOwner().getId(),
                a.getOwner().getFullName(),
                isOwner,
                a.getHousehold() != null ? a.getHousehold().getId() : null,
                a.getHousehold() != null ? a.getHousehold().getName() : null,
                a.isSharedWithHousehold(),
                a.getName(),
                a.getCategory(),
                a.getCategory().getLabel(),
                a.getBrand(),
                a.getModel(),
                isOwner ? a.getSerialNumber() : null,
                a.getPurchaseDate(),
                a.getPurchasePrice(),
                exp,
                expired,
                expiringSoon,
                a.getSeller(),
                a.getNotes(),
                canOpenInvoice ? a.getInvoiceDocument().getId() : null,
                canOpenInvoice ? a.getInvoiceDocument().getDisplayName() : null,
                canOpenInvoice,
                canOpenWarranty ? a.getWarrantyDocument().getId() : null,
                canOpenWarranty ? a.getWarrantyDocument().getDisplayName() : null,
                canOpenWarranty,
                isOwner && a.getWarrantyReminder() != null ? a.getWarrantyReminder().getId() : null,
                money(totalRepairs),
                pendingCount,
                a.getCreatedAt(),
                a.getUpdatedAt()
        );
    }

    private RepairResponse toRepairResponse(HouseholdRepair r) {
        return new RepairResponse(
                r.getId(), r.getAsset().getId(), r.getAsset().getName(), r.getOwner().getId(),
                r.getTitle(), r.getDescription(), r.getServiceDate(), r.getCost(),
                r.getServiceProvider(), r.getStatus(), r.getNextServiceDate(), r.getCreatedAt()
        );
    }

    private HouseholdItemResponse toItemResponse(HouseholdItem i, Long viewerId) {
        return new HouseholdItemResponse(
                i.getId(),
                i.getOwner().getId(),
                i.getOwner().getFullName(),
                i.getOwner().getId().equals(viewerId),
                i.getHousehold() != null ? i.getHousehold().getId() : null,
                i.getHousehold() != null ? i.getHousehold().getName() : null,
                i.getAssignedTo() != null ? i.getAssignedTo().getId() : null,
                i.getAssignedTo() != null ? i.getAssignedTo().getFullName() : null,
                i.isSharedWithHousehold(),
                i.getItemType(),
                i.getItemType().getLabel(),
                i.getTitle(),
                i.getDescription(),
                i.getAmount(),
                i.getDueDate(),
                i.getRecurrenceType(),
                i.getStatus(),
                i.getOwner().getId().equals(viewerId) && i.getLinkedReminder() != null ? i.getLinkedReminder().getId() : null,
                i.getCreatedAt(),
                i.getUpdatedAt()
        );
    }

    private static ReminderRecurrence mapRecurrence(HouseholdRecurrence r) {
        if (r == null) return ReminderRecurrence.ONCE;
        return switch (r) {
            case WEEKLY -> ReminderRecurrence.WEEKLY;
            case MONTHLY, QUARTERLY -> ReminderRecurrence.MONTHLY;
            case YEARLY -> ReminderRecurrence.YEARLY;
            default -> ReminderRecurrence.ONCE;
        };
    }

    private static BigDecimal toMonthlyEstimate(BigDecimal amount, HouseholdRecurrence rec) {
        if (amount == null) return ZERO;
        if (rec == null || rec == HouseholdRecurrence.ONCE) return ZERO;
        return switch (rec) {
            case WEEKLY -> amount.multiply(FOUR);
            case MONTHLY -> amount;
            case QUARTERLY -> amount.divide(THREE, 2, RoundingMode.HALF_UP);
            case YEARLY -> amount.divide(TWELVE, 2, RoundingMode.HALF_UP);
            default -> ZERO;
        };
    }

    private static BigDecimal money(BigDecimal v) {
        return (v == null ? BigDecimal.ZERO : v).setScale(2, RoundingMode.HALF_UP);
    }

    private static String trimOrNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }
}
