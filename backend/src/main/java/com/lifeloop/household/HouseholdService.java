package com.lifeloop.household;

import com.lifeloop.enums.AssetCategory;
import com.lifeloop.enums.HouseholdItemStatus;
import com.lifeloop.enums.HouseholdItemType;
import com.lifeloop.household.HouseholdDtos.*;
import java.util.List;

public interface HouseholdService {
    HouseholdSummaryResponse getSummary(Long userId);

    List<AssetResponse> listAssets(Long userId, String query, AssetCategory category, Long householdId, Boolean expiringSoon, String sortBy);
    AssetResponse getAsset(Long userId, Long assetId, String ipAddress);
    AssetResponse createAsset(Long userId, AssetRequest request, String ipAddress);
    AssetResponse updateAsset(Long userId, Long assetId, AssetRequest request, String ipAddress);
    void deleteAsset(Long userId, Long assetId, String ipAddress);
    AssetResponse scheduleWarrantyReminder(Long userId, Long assetId, int daysBefore, String ipAddress);

    List<RepairResponse> listRepairsForAsset(Long userId, Long assetId, String ipAddress);
    List<RepairResponse> listAllPendingRepairs(Long userId);
    RepairResponse addRepair(Long userId, Long assetId, RepairRequest request, String ipAddress);
    RepairResponse updateRepairStatus(Long userId, Long repairId, String status, String ipAddress);
    void deleteRepair(Long userId, Long repairId, String ipAddress);

    List<HouseholdItemResponse> listItems(Long userId, String query, HouseholdItemType type, HouseholdItemStatus status, Long householdId);
    HouseholdItemResponse createItem(Long userId, HouseholdItemRequest request, String ipAddress);
    HouseholdItemResponse updateItem(Long userId, Long itemId, HouseholdItemRequest request, String ipAddress);
    void deleteItem(Long userId, Long itemId, String ipAddress);
}
