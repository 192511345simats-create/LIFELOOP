package com.lifeloop.family;

import com.lifeloop.family.FamilyDtos.*;
import java.util.List;

public interface FamilyService {
    List<HouseholdSummaryResponse> listMyHouseholds(Long userId);
    HouseholdDetailResponse getHouseholdDetail(Long userId, Long householdId, String ipAddress);
    HouseholdSummaryResponse createHousehold(Long userId, HouseholdRequest request, String ipAddress);
    HouseholdSummaryResponse updateHousehold(Long userId, Long householdId, HouseholdRequest request, String ipAddress);
    void deleteHousehold(Long userId, Long householdId, String ipAddress);

    InvitationCreatedResponse createInvitation(Long userId, Long householdId, InvitationCreateRequest request, String ipAddress);
    List<InvitationResponse> listMyPendingInvitations(Long userId);
    HouseholdSummaryResponse acceptInvitation(Long userId, String token, String ipAddress);
    void rejectInvitation(Long userId, String token, String ipAddress);
    HouseholdSummaryResponse acceptInvitationById(Long userId, Long invitationId, String ipAddress);
    void rejectInvitationById(Long userId, Long invitationId, String ipAddress);
    void revokeInvitation(Long userId, Long householdId, Long invitationId, String ipAddress);

    MemberResponse updateMemberRole(Long userId, Long householdId, Long targetUserId, RoleUpdateRequest request, String ipAddress);
    void removeMember(Long userId, Long householdId, Long targetUserId, String ipAddress);
    void leaveHousehold(Long userId, Long householdId, String ipAddress);

    SharedReminderResponse shareReminder(Long userId, Long householdId, ShareReminderRequest request, String ipAddress);
    void unshareReminder(Long userId, Long householdId, Long reminderId, String ipAddress);
    List<SharedReminderResponse> listAccessibleSharedReminders(Long userId);
}
