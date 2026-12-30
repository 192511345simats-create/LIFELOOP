package com.lifeloop.family;

import com.lifeloop.audit.AuditDomainEvent;
import com.lifeloop.entity.AuditLog;
import com.lifeloop.entity.Household;
import com.lifeloop.entity.HouseholdAsset;
import com.lifeloop.entity.HouseholdInvitation;
import com.lifeloop.entity.HouseholdItem;
import com.lifeloop.entity.HouseholdMember;
import com.lifeloop.entity.HouseholdSharedReminder;
import com.lifeloop.entity.Reminder;
import com.lifeloop.entity.User;
import com.lifeloop.enums.AuditAction;
import com.lifeloop.enums.HouseholdRole;
import com.lifeloop.enums.InvitationStatus;
import com.lifeloop.exception.AppException;
import com.lifeloop.exception.ConflictException;
import com.lifeloop.exception.ResourceNotFoundException;
import com.lifeloop.exception.UnauthorizedException;
import com.lifeloop.family.FamilyDtos.*;
import com.lifeloop.repository.AuditLogRepository;
import com.lifeloop.repository.HouseholdAssetRepository;
import com.lifeloop.repository.HouseholdInvitationRepository;
import com.lifeloop.repository.HouseholdItemRepository;
import com.lifeloop.repository.HouseholdMemberRepository;
import com.lifeloop.repository.HouseholdRepository;
import com.lifeloop.repository.HouseholdSharedReminderRepository;
import com.lifeloop.repository.ReminderRepository;
import com.lifeloop.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FamilyServiceImpl implements FamilyService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Base64.Encoder B64_URL = Base64.getUrlEncoder().withoutPadding();
    private static final int INVITE_EXPIRY_DAYS = 7;

    private final HouseholdRepository householdRepository;
    private final HouseholdMemberRepository memberRepository;
    private final HouseholdInvitationRepository invitationRepository;
    private final HouseholdAssetRepository assetRepository;
    private final HouseholdItemRepository itemRepository;
    private final HouseholdSharedReminderRepository sharedReminderRepository;
    private final ReminderRepository reminderRepository;
    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;
    private final ApplicationEventPublisher eventPublisher;

    public FamilyServiceImpl(
            HouseholdRepository householdRepository,
            HouseholdMemberRepository memberRepository,
            HouseholdInvitationRepository invitationRepository,
            HouseholdAssetRepository assetRepository,
            HouseholdItemRepository itemRepository,
            HouseholdSharedReminderRepository sharedReminderRepository,
            ReminderRepository reminderRepository,
            UserRepository userRepository,
            AuditLogRepository auditLogRepository,
            ApplicationEventPublisher eventPublisher
    ) {
        this.householdRepository = householdRepository;
        this.memberRepository = memberRepository;
        this.invitationRepository = invitationRepository;
        this.assetRepository = assetRepository;
        this.itemRepository = itemRepository;
        this.sharedReminderRepository = sharedReminderRepository;
        this.reminderRepository = reminderRepository;
        this.userRepository = userRepository;
        this.auditLogRepository = auditLogRepository;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public List<HouseholdSummaryResponse> listMyHouseholds(Long userId) {
        return householdRepository.findAllForMember(userId).stream()
                .map(h -> toSummary(h, userId))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public HouseholdDetailResponse getHouseholdDetail(Long userId, Long householdId, String ipAddress) {
        Household h = findHouseholdOrThrow(householdId);
        HouseholdMember me = requireMember(householdId, userId, ipAddress);

        List<MemberResponse> members = memberRepository.findByHouseholdIdWithUser(householdId).stream()
                .map(this::toMemberResponse)
                .toList();

        List<InvitationResponse> invitations = (me.getRole() == HouseholdRole.OWNER || me.getRole() == HouseholdRole.ADMIN)
                ? invitationRepository.findByHouseholdId(householdId).stream()
                        .map(this::toInvitationResponse)
                        .toList()
                : List.of();

        List<SharedReminderResponse> sharedReminders = sharedReminderRepository.findAllAccessibleByUser(userId).stream()
                .filter(s -> s.getHousehold().getId().equals(householdId))
                .map(s -> toSharedReminderResponse(s, userId))
                .toList();

        List<AuditEventResponse> audit = (me.getRole() == HouseholdRole.OWNER || me.getRole() == HouseholdRole.ADMIN)
                ? auditLogRepository.findTop30ByResourceTypeAndResourceIdOrderByCreatedAtDesc("Household", String.valueOf(householdId)).stream()
                        .map(this::toAuditResponse)
                        .toList()
                : List.of();

        return new HouseholdDetailResponse(toSummary(h, userId), members, invitations, sharedReminders, audit);
    }

    @Override
    @Transactional
    public HouseholdSummaryResponse createHousehold(Long userId, HouseholdRequest request, String ipAddress) {
        User owner = findUserOrThrow(userId);
        Household h = new Household();
        h.setName(request.name().trim());
        h.setDescription(trimOrNull(request.description()));
        h.setCurrency(request.currency() != null && !request.currency().isBlank()
                ? request.currency().trim().toUpperCase(Locale.ROOT) : "INR");
        h.setOwner(owner);
        h = householdRepository.save(h);

        HouseholdMember ownerMember = new HouseholdMember();
        ownerMember.setHousehold(h);
        ownerMember.setUser(owner);
        ownerMember.setRole(HouseholdRole.OWNER);
        ownerMember.setJoinedAt(Instant.now());
        memberRepository.save(ownerMember);

        publishAudit(userId, AuditAction.HOUSEHOLD_CREATED, h.getId(), ipAddress,
                "Created household \"" + h.getName() + "\"");
        return toSummary(h, userId);
    }

    @Override
    @Transactional
    public HouseholdSummaryResponse updateHousehold(Long userId, Long householdId, HouseholdRequest request, String ipAddress) {
        Household h = findHouseholdOrThrow(householdId);
        requireOwner(householdId, userId, ipAddress);

        h.setName(request.name().trim());
        h.setDescription(trimOrNull(request.description()));
        if (request.currency() != null && !request.currency().isBlank()) {
            h.setCurrency(request.currency().trim().toUpperCase(Locale.ROOT));
        }
        h = householdRepository.save(h);
        publishAudit(userId, AuditAction.HOUSEHOLD_UPDATED, h.getId(), ipAddress,
                "Updated household settings");
        return toSummary(h, userId);
    }

    @Override
    @Transactional
    public void deleteHousehold(Long userId, Long householdId, String ipAddress) {
        Household h = findHouseholdOrThrow(householdId);
        requireOwner(householdId, userId, ipAddress);

        h.setDeleted(true);
        householdRepository.save(h);

        // Revoke pending invitations cleanly
        for (HouseholdInvitation inv : invitationRepository.findByHouseholdId(householdId)) {
            if (inv.getStatus() == InvitationStatus.PENDING) {
                inv.setStatus(InvitationStatus.REVOKED);
                inv.setRespondedAt(Instant.now());
                invitationRepository.save(inv);
            }
        }
        publishAudit(userId, AuditAction.HOUSEHOLD_DELETED, householdId, ipAddress, "Household soft-deleted");
    }

    @Override
    @Transactional
    public InvitationCreatedResponse createInvitation(
            Long userId, Long householdId, InvitationCreateRequest request, String ipAddress
    ) {
        Household h = findHouseholdOrThrow(householdId);
        HouseholdMember inviterMember = requireAdminOrOwner(householdId, userId, ipAddress);

        HouseholdRole targetRole = request.role() != null ? request.role() : HouseholdRole.MEMBER;
        if (targetRole == HouseholdRole.OWNER) {
            throw new AppException("Cannot invite someone directly as OWNER.", HttpStatus.BAD_REQUEST);
        }
        if (targetRole == HouseholdRole.ADMIN && inviterMember.getRole() != HouseholdRole.OWNER) {
            throw new AppException("Only the household owner can invite administrators.", HttpStatus.FORBIDDEN);
        }

        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        User existingUser = userRepository.findByEmailIgnoreCase(normalizedEmail).orElse(null);
        if (existingUser != null && memberRepository.existsByHouseholdIdAndUserId(householdId, existingUser.getId())) {
            throw new ConflictException("This user is already a member of the household.");
        }
        if (invitationRepository.existsByHouseholdIdAndInvitedEmailIgnoreCaseAndStatus(
                householdId, normalizedEmail, InvitationStatus.PENDING)) {
            throw new ConflictException("A pending invitation already exists for this email.");
        }

        byte[] tokenBytes = new byte[32];
        SECURE_RANDOM.nextBytes(tokenBytes);
        String rawToken = B64_URL.encodeToString(tokenBytes);

        HouseholdInvitation inv = new HouseholdInvitation();
        inv.setHousehold(h);
        inv.setInvitedBy(inviterMember.getUser());
        inv.setInvitedEmail(normalizedEmail);
        inv.setRole(targetRole);
        inv.setTokenHash(sha256Hex(rawToken));
        inv.setStatus(InvitationStatus.PENDING);
        inv.setExpiresAt(Instant.now().plus(INVITE_EXPIRY_DAYS, ChronoUnit.DAYS));
        inv = invitationRepository.save(inv);

        publishAudit(userId, AuditAction.HOUSEHOLD_INVITE_SENT, householdId, ipAddress,
                "Invited " + normalizedEmail + " as " + targetRole.name());
        return new InvitationCreatedResponse(toInvitationResponse(inv), rawToken);
    }

    @Override
    @Transactional(readOnly = true)
    public List<InvitationResponse> listMyPendingInvitations(Long userId) {
        User user = findUserOrThrow(userId);
        Instant now = Instant.now();
        return invitationRepository.findByEmailAndStatus(user.getEmail(), InvitationStatus.PENDING).stream()
                .filter(i -> !i.getHousehold().isDeleted() && i.getExpiresAt().isAfter(now))
                .map(this::toInvitationResponse)
                .toList();
    }

    @Override
    @Transactional
    public HouseholdSummaryResponse acceptInvitation(Long userId, String token, String ipAddress) {
        User user = findUserOrThrow(userId);
        HouseholdInvitation inv = invitationRepository.findByTokenHash(sha256Hex(token.trim()))
                .orElseThrow(() -> new ResourceNotFoundException("Invalid or expired invitation token."));
        return processAccept(user, inv, ipAddress);
    }

    @Override
    @Transactional
    public void rejectInvitation(Long userId, String token, String ipAddress) {
        User user = findUserOrThrow(userId);
        HouseholdInvitation inv = invitationRepository.findByTokenHash(sha256Hex(token.trim()))
                .orElseThrow(() -> new ResourceNotFoundException("Invalid or expired invitation token."));
        processReject(user, inv, ipAddress);
    }

    @Override
    @Transactional
    public HouseholdSummaryResponse acceptInvitationById(Long userId, Long invitationId, String ipAddress) {
        User user = findUserOrThrow(userId);
        HouseholdInvitation inv = invitationRepository.findById(invitationId)
                .orElseThrow(() -> new ResourceNotFoundException("Invitation not found."));
        return processAccept(user, inv, ipAddress);
    }

    @Override
    @Transactional
    public void rejectInvitationById(Long userId, Long invitationId, String ipAddress) {
        User user = findUserOrThrow(userId);
        HouseholdInvitation inv = invitationRepository.findById(invitationId)
                .orElseThrow(() -> new ResourceNotFoundException("Invitation not found."));
        processReject(user, inv, ipAddress);
    }

    private HouseholdSummaryResponse processAccept(User user, HouseholdInvitation inv, String ipAddress) {
        validateInvitationForUser(user, inv, ipAddress);
        Household h = inv.getHousehold();
        if (h.isDeleted()) {
            throw new ResourceNotFoundException("This household no longer exists.");
        }

        if (!memberRepository.existsByHouseholdIdAndUserId(h.getId(), user.getId())) {
            HouseholdMember m = new HouseholdMember();
            m.setHousehold(h);
            m.setUser(user);
            m.setRole(inv.getRole());
            m.setJoinedAt(Instant.now());
            memberRepository.save(m);
        }

        inv.setStatus(InvitationStatus.ACCEPTED);
        inv.setRespondedAt(Instant.now());
        invitationRepository.save(inv);

        publishAudit(user.getId(), AuditAction.HOUSEHOLD_INVITE_ACCEPTED, h.getId(), ipAddress,
                user.getEmail() + " joined as " + inv.getRole().name());
        return toSummary(h, user.getId());
    }

    private void processReject(User user, HouseholdInvitation inv, String ipAddress) {
        validateInvitationForUser(user, inv, ipAddress);
        inv.setStatus(InvitationStatus.REJECTED);
        inv.setRespondedAt(Instant.now());
        invitationRepository.save(inv);
        publishAudit(user.getId(), AuditAction.HOUSEHOLD_INVITE_REJECTED, inv.getHousehold().getId(), ipAddress,
                user.getEmail() + " rejected invitation");
    }

    private void validateInvitationForUser(User user, HouseholdInvitation inv, String ipAddress) {
        if (!inv.getInvitedEmail().equalsIgnoreCase(user.getEmail())) {
            eventPublisher.publishEvent(new AuditDomainEvent(
                    user.getId(), AuditAction.UNAUTHORIZED_ACCESS_ATTEMPT, "HouseholdInvitation",
                    String.valueOf(inv.getId()), ipAddress, "Attempted to respond to another user's invitation"
            ));
            throw new AppException("This invitation belongs to a different email address.", HttpStatus.FORBIDDEN);
        }
        if (inv.getStatus() != InvitationStatus.PENDING) {
            throw new AppException("This invitation is no longer pending (" + inv.getStatus().name() + ").", HttpStatus.BAD_REQUEST);
        }
        if (inv.getExpiresAt().isBefore(Instant.now())) {
            inv.setStatus(InvitationStatus.EXPIRED);
            invitationRepository.save(inv);
            throw new AppException("This invitation has expired.", HttpStatus.BAD_REQUEST);
        }
    }

    @Override
    @Transactional
    public void revokeInvitation(Long userId, Long householdId, Long invitationId, String ipAddress) {
        findHouseholdOrThrow(householdId);
        requireAdminOrOwner(householdId, userId, ipAddress);
        HouseholdInvitation inv = invitationRepository.findByIdAndHouseholdId(invitationId, householdId)
                .orElseThrow(() -> new ResourceNotFoundException("Invitation not found."));
        if (inv.getStatus() != InvitationStatus.PENDING) {
            throw new AppException("Only pending invitations can be revoked.", HttpStatus.BAD_REQUEST);
        }
        inv.setStatus(InvitationStatus.REVOKED);
        inv.setRespondedAt(Instant.now());
        invitationRepository.save(inv);
        publishAudit(userId, AuditAction.HOUSEHOLD_INVITE_REVOKED, householdId, ipAddress,
                "Revoked invitation for " + inv.getInvitedEmail());
    }

    @Override
    @Transactional
    public MemberResponse updateMemberRole(
            Long userId, Long householdId, Long targetUserId, RoleUpdateRequest request, String ipAddress
    ) {
        findHouseholdOrThrow(householdId);
        requireOwner(householdId, userId, ipAddress);

        if (userId.equals(targetUserId)) {
            throw new AppException("The household owner cannot change their own role.", HttpStatus.BAD_REQUEST);
        }
        if (request.role() == HouseholdRole.OWNER) {
            throw new AppException("Role cannot be set to OWNER directly.", HttpStatus.BAD_REQUEST);
        }
        HouseholdMember target = memberRepository.findByHouseholdIdAndUserId(householdId, targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Member not found in this household."));

        HouseholdRole oldRole = target.getRole();
        target.setRole(request.role());
        target = memberRepository.save(target);

        publishAudit(userId, AuditAction.HOUSEHOLD_MEMBER_ROLE_CHANGED, householdId, ipAddress,
                "Changed " + target.getUser().getEmail() + " role " + oldRole + " -> " + request.role());
        return toMemberResponse(target);
    }

    @Override
    @Transactional
    public void removeMember(Long userId, Long householdId, Long targetUserId, String ipAddress) {
        findHouseholdOrThrow(householdId);
        HouseholdMember actor = requireAdminOrOwner(householdId, userId, ipAddress);
        HouseholdMember target = memberRepository.findByHouseholdIdAndUserId(householdId, targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Member not found in this household."));

        if (target.getRole() == HouseholdRole.OWNER) {
            throw new AppException("The household owner cannot be removed.", HttpStatus.BAD_REQUEST);
        }
        if (target.getRole() == HouseholdRole.ADMIN && actor.getRole() != HouseholdRole.OWNER) {
            throw new AppException("Only the household owner can remove administrators.", HttpStatus.FORBIDDEN);
        }

        cleanupMemberResources(householdId, targetUserId);
        memberRepository.delete(target);

        publishAudit(userId, AuditAction.HOUSEHOLD_MEMBER_REMOVED, householdId, ipAddress,
                "Removed member " + target.getUser().getEmail());
    }

    @Override
    @Transactional
    public void leaveHousehold(Long userId, Long householdId, String ipAddress) {
        findHouseholdOrThrow(householdId);
        HouseholdMember me = requireMember(householdId, userId, ipAddress);
        if (me.getRole() == HouseholdRole.OWNER) {
            throw new AppException("The household owner cannot leave. Delete the household instead.", HttpStatus.BAD_REQUEST);
        }
        cleanupMemberResources(householdId, userId);
        memberRepository.delete(me);
        publishAudit(userId, AuditAction.HOUSEHOLD_MEMBER_LEFT, householdId, ipAddress,
                me.getUser().getEmail() + " left the household");
    }

    private void cleanupMemberResources(Long householdId, Long userId) {
        // Immediately revoke sharing of departed member's assets & unassign them from household items/reminders
        for (HouseholdAsset a : assetRepository.findByOwnerAndHousehold(userId, householdId)) {
            a.setSharedWithHousehold(false);
            a.setHousehold(null);
            assetRepository.save(a);
        }
        for (HouseholdItem item : itemRepository.findByHouseholdId(householdId)) {
            if (item.getOwner().getId().equals(userId)) {
                item.setSharedWithHousehold(false);
                item.setHousehold(null);
            }
            if (item.getAssignedTo() != null && item.getAssignedTo().getId().equals(userId)) {
                item.setAssignedTo(null);
            }
            itemRepository.save(item);
        }
        for (HouseholdSharedReminder sr : sharedReminderRepository.findByHouseholdIdAndSharedById(householdId, userId)) {
            sharedReminderRepository.delete(sr);
        }
    }

    @Override
    @Transactional
    public SharedReminderResponse shareReminder(
            Long userId, Long householdId, ShareReminderRequest request, String ipAddress
    ) {
        Household h = findHouseholdOrThrow(householdId);
        HouseholdMember me = requireMember(householdId, userId, ipAddress);

        Reminder reminder = reminderRepository.findByIdAndOwnerIdAndDeletedFalse(request.reminderId(), userId)
                .orElseThrow(() -> new ResourceNotFoundException("Reminder not found or not owned by you."));

        User assignee = null;
        if (request.assignedToUserId() != null) {
            assignee = memberRepository.findByHouseholdIdAndUserId(householdId, request.assignedToUserId())
                    .map(HouseholdMember::getUser)
                    .orElseThrow(() -> new AppException("Assigned user must be a member of this household.", HttpStatus.BAD_REQUEST));
        }

        HouseholdSharedReminder sr = sharedReminderRepository.findByHouseholdIdAndReminderId(householdId, reminder.getId())
                .orElseGet(HouseholdSharedReminder::new);
        sr.setHousehold(h);
        sr.setReminder(reminder);
        sr.setSharedBy(me.getUser());
        sr.setAssignedTo(assignee);
        sr = sharedReminderRepository.save(sr);

        publishAudit(userId, AuditAction.HOUSEHOLD_RESOURCE_SHARED, householdId, ipAddress,
                "Shared reminder #" + reminder.getId() + " (\"" + reminder.getTitle() + "\")");
        return toSharedReminderResponse(sr, userId);
    }

    @Override
    @Transactional
    public void unshareReminder(Long userId, Long householdId, Long reminderId, String ipAddress) {
        findHouseholdOrThrow(householdId);
        HouseholdMember me = requireMember(householdId, userId, ipAddress);
        HouseholdSharedReminder sr = sharedReminderRepository.findByHouseholdIdAndReminderId(householdId, reminderId)
                .orElseThrow(() -> new ResourceNotFoundException("Shared reminder not found."));

        boolean canUnshare = sr.getSharedBy().getId().equals(userId)
                || me.getRole() == HouseholdRole.OWNER
                || me.getRole() == HouseholdRole.ADMIN;
        if (!canUnshare) {
            throw new AppException("Only the owner, an admin, or the user who shared this reminder can unshare it.", HttpStatus.FORBIDDEN);
        }
        sharedReminderRepository.delete(sr);
        publishAudit(userId, AuditAction.HOUSEHOLD_RESOURCE_UNSHARED, householdId, ipAddress,
                "Unshared reminder #" + reminderId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<SharedReminderResponse> listAccessibleSharedReminders(Long userId) {
        return sharedReminderRepository.findAllAccessibleByUser(userId).stream()
                .map(s -> toSharedReminderResponse(s, userId))
                .toList();
    }

    // ---- Authorization helpers (reused by HouseholdServiceImpl too) ----

    public Household findHouseholdOrThrow(Long householdId) {
        return householdRepository.findByIdAndDeletedFalse(householdId)
                .orElseThrow(() -> new ResourceNotFoundException("Household not found."));
    }

    public HouseholdMember requireMember(Long householdId, Long userId, String ipAddress) {
        return memberRepository.findByHouseholdIdAndUserId(householdId, userId)
                .orElseThrow(() -> {
                    eventPublisher.publishEvent(new AuditDomainEvent(
                            userId, AuditAction.UNAUTHORIZED_ACCESS_ATTEMPT, "Household",
                            String.valueOf(householdId), ipAddress, "Non-member attempted household access"
                    ));
                    return new ResourceNotFoundException("Household not found.");
                });
    }

    private HouseholdMember requireAdminOrOwner(Long householdId, Long userId, String ipAddress) {
        HouseholdMember m = requireMember(householdId, userId, ipAddress);
        if (m.getRole() != HouseholdRole.OWNER && m.getRole() != HouseholdRole.ADMIN) {
            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.UNAUTHORIZED_ACCESS_ATTEMPT, "Household",
                    String.valueOf(householdId), ipAddress, "Insufficient role (" + m.getRole() + ")"
            ));
            throw new AppException("Only household owners and administrators can perform this action.", HttpStatus.FORBIDDEN);
        }
        return m;
    }

    private HouseholdMember requireOwner(Long householdId, Long userId, String ipAddress) {
        HouseholdMember m = requireMember(householdId, userId, ipAddress);
        if (m.getRole() != HouseholdRole.OWNER) {
            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.UNAUTHORIZED_ACCESS_ATTEMPT, "Household",
                    String.valueOf(householdId), ipAddress, "Owner-only action attempted by " + m.getRole()
            ));
            throw new AppException("Only the household owner can perform this action.", HttpStatus.FORBIDDEN);
        }
        return m;
    }

    private User findUserOrThrow(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Authentication required."));
    }

    private void publishAudit(Long userId, AuditAction action, Long householdId, String ip, String details) {
        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, action, "Household", String.valueOf(householdId), ip, details
        ));
    }

    private HouseholdSummaryResponse toSummary(Household h, Long viewerUserId) {
        HouseholdRole role = memberRepository.findByHouseholdIdAndUserId(h.getId(), viewerUserId)
                .map(HouseholdMember::getRole)
                .orElse(HouseholdRole.MEMBER);
        int count = (int) memberRepository.countByHouseholdId(h.getId());
        return new HouseholdSummaryResponse(
                h.getId(), h.getName(), h.getDescription(), h.getCurrency(),
                h.getOwner().getId(), h.getOwner().getFullName(),
                role, count, h.getCreatedAt()
        );
    }

    private MemberResponse toMemberResponse(HouseholdMember m) {
        return new MemberResponse(
                m.getId(), m.getUser().getId(), m.getUser().getFullName(), m.getUser().getEmail(),
                m.getRole(), m.getJoinedAt()
        );
    }

    private InvitationResponse toInvitationResponse(HouseholdInvitation i) {
        return new InvitationResponse(
                i.getId(), i.getHousehold().getId(), i.getHousehold().getName(),
                i.getInvitedBy().getFullName(), i.getInvitedEmail(),
                i.getRole(), i.getStatus(), i.getExpiresAt(), i.getRespondedAt(), i.getCreatedAt()
        );
    }

    private SharedReminderResponse toSharedReminderResponse(HouseholdSharedReminder s, Long viewerId) {
        Reminder r = s.getReminder();
        return new SharedReminderResponse(
                s.getId(), s.getHousehold().getId(), s.getHousehold().getName(),
                r.getId(), r.getTitle(), r.getMessage(), r.getCategory(),
                r.getRecurrenceType(), r.getStartDate(), r.getDueTime(),
                r.getStatus(), r.getNextDueAt(),
                s.getSharedBy().getId(), s.getSharedBy().getFullName(),
                s.getAssignedTo() != null ? s.getAssignedTo().getId() : null,
                s.getAssignedTo() != null ? s.getAssignedTo().getFullName() : null,
                r.getOwner().getId().equals(viewerId)
        );
    }

    private AuditEventResponse toAuditResponse(AuditLog l) {
        return new AuditEventResponse(
                l.getId(), l.getAction().name(), l.getResourceType(), l.getResourceId(), l.getDetails(), l.getCreatedAt()
        );
    }

    private static String trimOrNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
