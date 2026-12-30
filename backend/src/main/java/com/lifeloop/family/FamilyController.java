package com.lifeloop.family;

import com.lifeloop.family.FamilyDtos.*;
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
@RequestMapping("/api/family")
public class FamilyController {

    private final FamilyService familyService;

    public FamilyController(FamilyService familyService) {
        this.familyService = familyService;
    }

    @GetMapping("/households")
    public ResponseEntity<List<HouseholdSummaryResponse>> listHouseholds() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(familyService.listMyHouseholds(SecurityUtils.requireCurrentUserId()));
    }

    @PostMapping("/households")
    public ResponseEntity<HouseholdSummaryResponse> createHousehold(
            @Valid @RequestBody HouseholdRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(familyService.createHousehold(
                        SecurityUtils.requireCurrentUserId(), request, httpRequest.getRemoteAddr()
                ));
    }

    @GetMapping("/households/{householdId}")
    public ResponseEntity<HouseholdDetailResponse> getHousehold(
            @PathVariable Long householdId,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(familyService.getHouseholdDetail(
                        SecurityUtils.requireCurrentUserId(), householdId, httpRequest.getRemoteAddr()
                ));
    }

    @PutMapping("/households/{householdId}")
    public ResponseEntity<HouseholdSummaryResponse> updateHousehold(
            @PathVariable Long householdId,
            @Valid @RequestBody HouseholdRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(familyService.updateHousehold(
                        SecurityUtils.requireCurrentUserId(), householdId, request, httpRequest.getRemoteAddr()
                ));
    }

    @DeleteMapping("/households/{householdId}")
    public ResponseEntity<Void> deleteHousehold(
            @PathVariable Long householdId,
            HttpServletRequest httpRequest
    ) {
        familyService.deleteHousehold(SecurityUtils.requireCurrentUserId(), householdId, httpRequest.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/households/{householdId}/invitations")
    public ResponseEntity<InvitationCreatedResponse> createInvitation(
            @PathVariable Long householdId,
            @Valid @RequestBody InvitationCreateRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(familyService.createInvitation(
                        SecurityUtils.requireCurrentUserId(), householdId, request, httpRequest.getRemoteAddr()
                ));
    }

    @DeleteMapping("/households/{householdId}/invitations/{invitationId}")
    public ResponseEntity<Void> revokeInvitation(
            @PathVariable Long householdId,
            @PathVariable Long invitationId,
            HttpServletRequest httpRequest
    ) {
        familyService.revokeInvitation(
                SecurityUtils.requireCurrentUserId(), householdId, invitationId, httpRequest.getRemoteAddr()
        );
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/invitations/pending")
    public ResponseEntity<List<InvitationResponse>> listMyPendingInvitations() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(familyService.listMyPendingInvitations(SecurityUtils.requireCurrentUserId()));
    }

    @PostMapping("/invitations/accept")
    public ResponseEntity<HouseholdSummaryResponse> acceptByToken(
            @Valid @RequestBody InvitationTokenActionRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(familyService.acceptInvitation(
                        SecurityUtils.requireCurrentUserId(), request.token(), httpRequest.getRemoteAddr()
                ));
    }

    @PostMapping("/invitations/reject")
    public ResponseEntity<Map<String, Boolean>> rejectByToken(
            @Valid @RequestBody InvitationTokenActionRequest request,
            HttpServletRequest httpRequest
    ) {
        familyService.rejectInvitation(
                SecurityUtils.requireCurrentUserId(), request.token(), httpRequest.getRemoteAddr()
        );
        return ResponseEntity.ok(Map.of("rejected", true));
    }

    @PostMapping("/invitations/{invitationId}/accept")
    public ResponseEntity<HouseholdSummaryResponse> acceptById(
            @PathVariable Long invitationId,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(familyService.acceptInvitationById(
                        SecurityUtils.requireCurrentUserId(), invitationId, httpRequest.getRemoteAddr()
                ));
    }

    @PostMapping("/invitations/{invitationId}/reject")
    public ResponseEntity<Map<String, Boolean>> rejectById(
            @PathVariable Long invitationId,
            HttpServletRequest httpRequest
    ) {
        familyService.rejectInvitationById(
                SecurityUtils.requireCurrentUserId(), invitationId, httpRequest.getRemoteAddr()
        );
        return ResponseEntity.ok(Map.of("rejected", true));
    }

    @PutMapping("/households/{householdId}/members/{memberUserId}/role")
    public ResponseEntity<MemberResponse> updateMemberRole(
            @PathVariable Long householdId,
            @PathVariable Long memberUserId,
            @Valid @RequestBody RoleUpdateRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(familyService.updateMemberRole(
                        SecurityUtils.requireCurrentUserId(), householdId, memberUserId, request, httpRequest.getRemoteAddr()
                ));
    }

    @DeleteMapping("/households/{householdId}/members/{memberUserId}")
    public ResponseEntity<Void> removeMember(
            @PathVariable Long householdId,
            @PathVariable Long memberUserId,
            HttpServletRequest httpRequest
    ) {
        familyService.removeMember(
                SecurityUtils.requireCurrentUserId(), householdId, memberUserId, httpRequest.getRemoteAddr()
        );
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/households/{householdId}/leave")
    public ResponseEntity<Map<String, Boolean>> leaveHousehold(
            @PathVariable Long householdId,
            HttpServletRequest httpRequest
    ) {
        familyService.leaveHousehold(
                SecurityUtils.requireCurrentUserId(), householdId, httpRequest.getRemoteAddr()
        );
        return ResponseEntity.ok(Map.of("left", true));
    }

    @GetMapping("/shared-reminders")
    public ResponseEntity<List<SharedReminderResponse>> listSharedReminders() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(familyService.listAccessibleSharedReminders(SecurityUtils.requireCurrentUserId()));
    }

    @PostMapping("/households/{householdId}/reminders/share")
    public ResponseEntity<SharedReminderResponse> shareReminder(
            @PathVariable Long householdId,
            @Valid @RequestBody ShareReminderRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(familyService.shareReminder(
                        SecurityUtils.requireCurrentUserId(), householdId, request, httpRequest.getRemoteAddr()
                ));
    }

    @DeleteMapping("/households/{householdId}/reminders/{reminderId}")
    public ResponseEntity<Void> unshareReminder(
            @PathVariable Long householdId,
            @PathVariable Long reminderId,
            HttpServletRequest httpRequest
    ) {
        familyService.unshareReminder(
                SecurityUtils.requireCurrentUserId(), householdId, reminderId, httpRequest.getRemoteAddr()
        );
        return ResponseEntity.noContent().build();
    }
}
