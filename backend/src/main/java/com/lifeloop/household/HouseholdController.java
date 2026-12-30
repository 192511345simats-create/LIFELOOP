package com.lifeloop.household;

import com.lifeloop.enums.AssetCategory;
import com.lifeloop.enums.HouseholdItemStatus;
import com.lifeloop.enums.HouseholdItemType;
import com.lifeloop.household.HouseholdDtos.*;
import com.lifeloop.security.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/household")
public class HouseholdController {

    private final HouseholdService householdService;

    public HouseholdController(HouseholdService householdService) {
        this.householdService = householdService;
    }

    @GetMapping("/summary")
    public ResponseEntity<HouseholdSummaryResponse> summary() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(householdService.getSummary(SecurityUtils.requireCurrentUserId()));
    }

    @GetMapping("/assets")
    public ResponseEntity<List<AssetResponse>> listAssets(
            @RequestParam(value = "q", required = false) String query,
            @RequestParam(required = false) AssetCategory category,
            @RequestParam(required = false) Long householdId,
            @RequestParam(required = false) Boolean expiringSoon,
            @RequestParam(required = false) String sortBy
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(householdService.listAssets(
                        SecurityUtils.requireCurrentUserId(), query, category, householdId, expiringSoon, sortBy
                ));
    }

    @GetMapping("/assets/{assetId}")
    public ResponseEntity<AssetResponse> getAsset(@PathVariable Long assetId, HttpServletRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(householdService.getAsset(SecurityUtils.requireCurrentUserId(), assetId, request.getRemoteAddr()));
    }

    @PostMapping("/assets")
    public ResponseEntity<AssetResponse> createAsset(
            @Valid @RequestBody AssetRequest body,
            HttpServletRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(householdService.createAsset(SecurityUtils.requireCurrentUserId(), body, request.getRemoteAddr()));
    }

    @PutMapping("/assets/{assetId}")
    public ResponseEntity<AssetResponse> updateAsset(
            @PathVariable Long assetId,
            @Valid @RequestBody AssetRequest body,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(householdService.updateAsset(SecurityUtils.requireCurrentUserId(), assetId, body, request.getRemoteAddr()));
    }

    @DeleteMapping("/assets/{assetId}")
    public ResponseEntity<Void> deleteAsset(@PathVariable Long assetId, HttpServletRequest request) {
        householdService.deleteAsset(SecurityUtils.requireCurrentUserId(), assetId, request.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/assets/{assetId}/warranty-reminder")
    public ResponseEntity<AssetResponse> scheduleWarrantyReminder(
            @PathVariable Long assetId,
            @RequestParam(defaultValue = "30") int daysBefore,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(householdService.scheduleWarrantyReminder(
                        SecurityUtils.requireCurrentUserId(), assetId, daysBefore, request.getRemoteAddr()
                ));
    }

    @GetMapping("/assets/{assetId}/repairs")
    public ResponseEntity<List<RepairResponse>> listRepairs(@PathVariable Long assetId, HttpServletRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(householdService.listRepairsForAsset(SecurityUtils.requireCurrentUserId(), assetId, request.getRemoteAddr()));
    }

    @GetMapping("/repairs/pending")
    public ResponseEntity<List<RepairResponse>> listPendingRepairs() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(householdService.listAllPendingRepairs(SecurityUtils.requireCurrentUserId()));
    }

    @PostMapping("/assets/{assetId}/repairs")
    public ResponseEntity<RepairResponse> addRepair(
            @PathVariable Long assetId,
            @Valid @RequestBody RepairRequest body,
            HttpServletRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(householdService.addRepair(SecurityUtils.requireCurrentUserId(), assetId, body, request.getRemoteAddr()));
    }

    @PatchMapping("/repairs/{repairId}/status")
    public ResponseEntity<RepairResponse> updateRepairStatus(
            @PathVariable Long repairId,
            @RequestBody Map<String, String> body,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(householdService.updateRepairStatus(
                        SecurityUtils.requireCurrentUserId(), repairId, body.getOrDefault("status", ""), request.getRemoteAddr()
                ));
    }

    @DeleteMapping("/repairs/{repairId}")
    public ResponseEntity<Void> deleteRepair(@PathVariable Long repairId, HttpServletRequest request) {
        householdService.deleteRepair(SecurityUtils.requireCurrentUserId(), repairId, request.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/items")
    public ResponseEntity<List<HouseholdItemResponse>> listItems(
            @RequestParam(value = "q", required = false) String query,
            @RequestParam(required = false) HouseholdItemType type,
            @RequestParam(required = false) HouseholdItemStatus status,
            @RequestParam(required = false) Long householdId
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(householdService.listItems(SecurityUtils.requireCurrentUserId(), query, type, status, householdId));
    }

    @PostMapping("/items")
    public ResponseEntity<HouseholdItemResponse> createItem(
            @Valid @RequestBody HouseholdItemRequest body,
            HttpServletRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(householdService.createItem(SecurityUtils.requireCurrentUserId(), body, request.getRemoteAddr()));
    }

    @PutMapping("/items/{itemId}")
    public ResponseEntity<HouseholdItemResponse> updateItem(
            @PathVariable Long itemId,
            @Valid @RequestBody HouseholdItemRequest body,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(householdService.updateItem(SecurityUtils.requireCurrentUserId(), itemId, body, request.getRemoteAddr()));
    }

    @DeleteMapping("/items/{itemId}")
    public ResponseEntity<Void> deleteItem(@PathVariable Long itemId, HttpServletRequest request) {
        householdService.deleteItem(SecurityUtils.requireCurrentUserId(), itemId, request.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }
}
