package com.lifeloop.family;

import com.lifeloop.enums.HouseholdRole;
import com.lifeloop.enums.InvitationStatus;
import com.lifeloop.enums.ReminderCategory;
import com.lifeloop.enums.ReminderRecurrence;
import com.lifeloop.enums.ReminderStatus;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public class FamilyDtos {

    public record HouseholdRequest(
            @NotBlank(message = "Household name is required.")
            @Size(max = 140, message = "Household name must be at most 140 characters.")
            String name,

            @Size(max = 500, message = "Description must be at most 500 characters.")
            String description,

            @Size(max = 8)
            String currency
    ) {}

    public record MemberResponse(
            Long memberId,
            Long userId,
            String fullName,
            String email,
            HouseholdRole role,
            Instant joinedAt
    ) {}

    public record InvitationCreateRequest(
            @NotBlank(message = "Email address is required.")
            @Email(message = "Please enter a valid email address.")
            @Size(max = 180)
            String email,

            HouseholdRole role
    ) {}

    public record InvitationResponse(
            Long id,
            Long householdId,
            String householdName,
            String invitedByName,
            String invitedEmail,
            HouseholdRole role,
            InvitationStatus status,
            Instant expiresAt,
            Instant respondedAt,
            Instant createdAt
    ) {}

    /**
     * Returned ONLY once immediately after invitation creation so the inviter can share
     * the secure token out-of-band. Only the SHA-256 hash is stored in MySQL.
     */
    public record InvitationCreatedResponse(
            InvitationResponse invitation,
            String inviteToken
    ) {
        @Override
        public String toString() {
            return "InvitationCreatedResponse[id=" + invitation.id() + ", token=REDACTED]";
        }
    }

    public record InvitationTokenActionRequest(
            @NotBlank(message = "Invitation token is required.")
            @Size(max = 200)
            String token
    ) {}

    public record RoleUpdateRequest(
            @NotNull(message = "Role is required.")
            HouseholdRole role
    ) {}

    public record ShareReminderRequest(
            @NotNull(message = "Reminder ID is required.")
            Long reminderId,

            Long assignedToUserId
    ) {}

    public record SharedReminderResponse(
            Long id,
            Long householdId,
            String householdName,
            Long reminderId,
            String title,
            String message,
            ReminderCategory category,
            ReminderRecurrence recurrenceType,
            LocalDate startDate,
            LocalTime dueTime,
            ReminderStatus status,
            Instant nextDueAt,
            Long sharedByUserId,
            String sharedByName,
            Long assignedToUserId,
            String assignedToName,
            boolean ownedByCaller
    ) {}

    public record AuditEventResponse(
            Long id,
            String action,
            String resourceType,
            String resourceId,
            String details,
            Instant createdAt
    ) {}

    public record HouseholdSummaryResponse(
            Long id,
            String name,
            String description,
            String currency,
            Long ownerId,
            String ownerName,
            HouseholdRole myRole,
            int memberCount,
            Instant createdAt
    ) {}

    public record HouseholdDetailResponse(
            HouseholdSummaryResponse household,
            List<MemberResponse> members,
            List<InvitationResponse> invitations,
            List<SharedReminderResponse> sharedReminders,
            List<AuditEventResponse> recentAudit
    ) {}
}
