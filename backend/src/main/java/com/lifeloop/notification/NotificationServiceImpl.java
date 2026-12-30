package com.lifeloop.notification;

import com.lifeloop.audit.AuditDomainEvent;
import com.lifeloop.entity.Notification;
import com.lifeloop.entity.NotificationPreference;
import com.lifeloop.entity.PushSubscription;
import com.lifeloop.entity.Reminder;
import com.lifeloop.entity.ReminderOccurrence;
import com.lifeloop.entity.User;
import com.lifeloop.enums.AuditAction;
import com.lifeloop.enums.NotificationChannelType;
import com.lifeloop.enums.NotificationDeliveryStatus;
import com.lifeloop.enums.NotificationType;
import com.lifeloop.exception.AppException;
import com.lifeloop.exception.ResourceNotFoundException;
import com.lifeloop.exception.UnauthorizedException;
import com.lifeloop.notification.NotificationChannel.ChannelDeliveryResult;
import com.lifeloop.notification.NotificationChannel.NotificationPayload;
import com.lifeloop.notification.NotificationDtos.*;
import com.lifeloop.notification.WebPushNotificationChannel.BatchPushResult;
import com.lifeloop.repository.NotificationPreferenceRepository;
import com.lifeloop.repository.NotificationRepository;
import com.lifeloop.repository.PushSubscriptionRepository;
import com.lifeloop.repository.UserRepository;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationServiceImpl implements NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationServiceImpl.class);

    private final List<NotificationChannel> channels;
    private final WebPushNotificationChannel webPushChannel;
    private final NotificationRepository notificationRepository;
    private final PushSubscriptionRepository pushSubscriptionRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;

    public NotificationServiceImpl(
            List<NotificationChannel> channels,
            WebPushNotificationChannel webPushChannel,
            NotificationRepository notificationRepository,
            PushSubscriptionRepository pushSubscriptionRepository,
            NotificationPreferenceRepository preferenceRepository,
            UserRepository userRepository,
            ApplicationEventPublisher eventPublisher
    ) {
        this.channels = channels;
        this.webPushChannel = webPushChannel;
        this.notificationRepository = notificationRepository;
        this.pushSubscriptionRepository = pushSubscriptionRepository;
        this.preferenceRepository = preferenceRepository;
        this.userRepository = userRepository;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional
    public boolean dispatchReminderNotification(
            User recipient,
            Reminder reminder,
            ReminderOccurrence occurrence,
            NotificationType type,
            String title,
            String body,
            String dedupeKey
    ) {
        NotificationPayload payload = new NotificationPayload(recipient, reminder, occurrence, type, title, body, dedupeKey);
        boolean anyDelivered = false;
        for (NotificationChannel channel : channels) {
            try {
                ChannelDeliveryResult result = channel.deliver(payload);
                if (result.status() == NotificationDeliveryStatus.DELIVERED && channel.channelType() == NotificationChannelType.IN_APP) {
                    anyDelivered = true;
                }
            } catch (Exception ex) {
                log.warn("Notification channel {} failed for userId={}: {}", channel.channelType(), recipient.getId(), ex.getClass().getSimpleName());
            }
        }
        return anyDelivered;
    }

    @Override
    @Transactional(readOnly = true)
    public List<NotificationResponse> listNotifications(Long userId) {
        return notificationRepository.findTop50ByOwnerIdOrderByCreatedAtDesc(userId).stream()
                .filter(n -> n.getChannel() == NotificationChannelType.IN_APP)
                .map(this::toResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public long unreadCount(Long userId) {
        return notificationRepository.countByOwnerIdAndReadFalse(userId);
    }

    @Override
    @Transactional
    public NotificationResponse markRead(Long userId, Long notificationId) {
        Notification n = notificationRepository.findByIdAndOwnerId(notificationId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Notification not found."));
        if (!n.isRead()) {
            n.setRead(true);
            n.setReadAt(Instant.now());
            n.setDeliveryStatus(NotificationDeliveryStatus.READ);
            n = notificationRepository.save(n);
        }
        return toResponse(n);
    }

    @Override
    @Transactional
    public int markAllRead(Long userId) {
        return notificationRepository.markAllReadForOwner(userId, Instant.now());
    }

    @Override
    @Transactional(readOnly = true)
    public PushStatusResponse getPushStatus(Long userId) {
        List<PushSubscription> activeSubs = pushSubscriptionRepository.findByOwnerIdAndActiveTrue(userId);
        boolean configured = webPushChannel.isAvailable();
        String msg = configured
                ? (activeSubs.isEmpty()
                        ? "Web Push (VAPID + RFC 8291) is configured and ready. Enable notifications on this device to receive reminders even when the tab is closed."
                        : "Web Push is active on " + activeSubs.size() + " device(s). Reminders will be delivered via your browser push service even when LIFELOOP is closed.")
                : "In-app notifications are active. Browser Web Push requires LIFELOOP_VAPID_PUBLIC_KEY and LIFELOOP_VAPID_PRIVATE_KEY on the server.";

        List<PushSubscriptionSummary> summaries = activeSubs.stream()
                .map(s -> new PushSubscriptionSummary(
                        s.getId(),
                        extractHostOnly(s.getEndpoint()),
                        s.getUserAgent(),
                        s.isActive(),
                        s.getFailureCount(),
                        s.getLastError(),
                        s.getCreatedAt(),
                        s.getUpdatedAt()
                ))
                .toList();

        return new PushStatusResponse(
                configured,
                configured ? webPushChannel.getVapidPublicKey() : "",
                activeSubs.size(),
                msg,
                summaries
        );
    }

    @Override
    @Transactional
    public PushStatusResponse savePushSubscription(Long userId, PushSubscriptionRequest request, String ipAddress) {
        if (request.keys() == null) {
            throw new AppException("Push subscription keys are required.", HttpStatus.BAD_REQUEST);
        }
        User owner = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Authentication required."));
        String endpoint = request.endpoint().trim();
        if (!HttpWebPushTransportClient.isSafeEndpoint(endpoint)) {
            throw new AppException("Push endpoint must be a valid external HTTPS URL.", HttpStatus.BAD_REQUEST);
        }

        // Validate p256dh & auth key encodings up front so invalid subscriptions fail immediately
        try {
            byte[] pubBytes = VapidKeyService.decodeBase64Url(request.keys().p256dh());
            byte[] authBytes = VapidKeyService.decodeBase64Url(request.keys().auth());
            if (pubBytes.length != 65 || pubBytes[0] != 0x04) {
                throw new AppException("Invalid push p256dh key format.", HttpStatus.BAD_REQUEST);
            }
            if (authBytes.length < 16) {
                throw new AppException("Invalid push auth key format.", HttpStatus.BAD_REQUEST);
            }
        } catch (IllegalArgumentException ex) {
            throw new AppException("Push subscription keys must be valid Base64URL.", HttpStatus.BAD_REQUEST);
        }

        String hash = sha256Hex(endpoint);

        PushSubscription sub = pushSubscriptionRepository.findByOwnerIdAndEndpointHash(userId, hash)
                .orElseGet(PushSubscription::new);
        sub.setOwner(owner);
        sub.setEndpoint(endpoint);
        sub.setEndpointHash(hash);
        sub.setP256dhKey(request.keys().p256dh().trim());
        sub.setAuthKey(request.keys().auth().trim());
        sub.setUserAgent(request.userAgent() != null ? request.userAgent().trim() : null);
        sub.setActive(true);
        sub.setFailureCount(0);
        sub.setLastError(null);
        pushSubscriptionRepository.save(sub);

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.PUSH_SUBSCRIPTION_SAVED, "PushSubscription",
                String.valueOf(sub.getId()), ipAddress, "Saved/renewed browser push subscription"
        ));
        return getPushStatus(userId);
    }

    @Override
    @Transactional
    public void removePushSubscription(Long userId, String endpoint, String ipAddress) {
        if (endpoint == null || endpoint.isBlank()) return;
        String hash = sha256Hex(endpoint.trim());
        pushSubscriptionRepository.findByOwnerIdAndEndpointHash(userId, hash).ifPresent(sub -> {
            sub.setActive(false);
            pushSubscriptionRepository.save(sub);
            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.PUSH_SUBSCRIPTION_REMOVED, "PushSubscription",
                    String.valueOf(sub.getId()), ipAddress, "Deactivated browser push subscription"
            ));
        });
    }

    @Override
    @Transactional
    public void removePushSubscriptionById(Long userId, Long subscriptionId, String ipAddress) {
        PushSubscription sub = pushSubscriptionRepository.findById(subscriptionId)
                .filter(s -> s.getOwner().getId().equals(userId))
                .orElseThrow(() -> new ResourceNotFoundException("Push subscription not found."));
        sub.setActive(false);
        pushSubscriptionRepository.save(sub);
        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.PUSH_SUBSCRIPTION_REMOVED, "PushSubscription",
                String.valueOf(sub.getId()), ipAddress, "Removed push subscription by ID"
        ));
    }

    @Override
    @Transactional(readOnly = true)
    public NotificationPreferencesResponse getPreferences(Long userId) {
        User owner = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Authentication required."));
        NotificationPreference prefs = preferenceRepository.findByUserId(userId).orElse(null);
        if (prefs == null) {
            return new NotificationPreferencesResponse(
                    true, true, true, true,
                    false, LocalTime.of(22, 0), LocalTime.of(7, 0),
                    normalizeZone(owner.getTimezone()),
                    false
            );
        }
        return toPrefResponse(prefs);
    }

    @Override
    @Transactional
    public NotificationPreferencesResponse updatePreferences(
            Long userId, NotificationPreferencesRequest request, String ipAddress
    ) {
        User owner = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Authentication required."));
        NotificationPreference prefs = preferenceRepository.findByUserId(userId)
                .orElseGet(() -> {
                    NotificationPreference np = new NotificationPreference();
                    np.setUser(owner);
                    return np;
                });

        prefs.setInAppEnabled(Boolean.TRUE.equals(request.inAppEnabled()));
        prefs.setPushEnabled(Boolean.TRUE.equals(request.pushEnabled()));
        prefs.setReminderPushEnabled(Boolean.TRUE.equals(request.reminderPushEnabled()));
        prefs.setImportantDayPushEnabled(Boolean.TRUE.equals(request.importantDayPushEnabled()));
        prefs.setQuietHoursEnabled(Boolean.TRUE.equals(request.quietHoursEnabled()));
        prefs.setQuietHoursStart(request.quietHoursStart());
        prefs.setQuietHoursEnd(request.quietHoursEnd());
        prefs.setTimezone(normalizeZone(request.timezone() != null ? request.timezone() : owner.getTimezone()));
        prefs = preferenceRepository.save(prefs);

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.NOTIFICATION_PREFERENCES_UPDATED, "NotificationPreference",
                String.valueOf(prefs.getId()), ipAddress,
                "Updated preferences (push=" + prefs.isPushEnabled() + ", quiet=" + prefs.isQuietHoursEnabled() + ")"
        ));
        return toPrefResponse(prefs);
    }

    @Override
    @Transactional
    public PushTestResponse sendTestPush(Long userId, String ipAddress) {
        BatchPushResult res = webPushChannel.sendTestToUser(userId);
        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.PUSH_TEST_SENT, "PushSubscription",
                null, ipAddress,
                "Test push attempted=" + res.attemptedCount() + ", delivered=" + res.deliveredCount()
        ));
        return new PushTestResponse(
                res.deliveredCount() > 0,
                res.attemptedCount(),
                res.deliveredCount(),
                res.deactivatedCount(),
                res.summaryMessage()
        );
    }

    private NotificationPreferencesResponse toPrefResponse(NotificationPreference p) {
        return new NotificationPreferencesResponse(
                p.isInAppEnabled(),
                p.isPushEnabled(),
                p.isReminderPushEnabled(),
                p.isImportantDayPushEnabled(),
                p.isQuietHoursEnabled(),
                p.getQuietHoursStart(),
                p.getQuietHoursEnd(),
                p.getTimezone(),
                WebPushNotificationChannel.isInQuietHours(p, Instant.now())
        );
    }

    private NotificationResponse toResponse(Notification n) {
        return new NotificationResponse(
                n.getId(),
                n.getReminder() != null ? n.getReminder().getId() : null,
                n.getOccurrence() != null ? n.getOccurrence().getId() : null,
                n.getTitle(),
                n.getBody(),
                n.getType(),
                n.getChannel(),
                n.getDeliveryStatus(),
                n.getDeliveryError(),
                n.isRead(),
                n.getDeliveredAt(),
                n.getReadAt(),
                n.getCreatedAt()
        );
    }

    private static String extractHostOnly(String endpoint) {
        try {
            URI uri = URI.create(endpoint);
            return uri.getHost() != null ? uri.getHost() : "push-endpoint";
        } catch (Exception ex) {
            return "push-endpoint";
        }
    }

    private static String normalizeZone(String tz) {
        if (tz == null || tz.isBlank()) return "Asia/Kolkata";
        try {
            return ZoneId.of(tz.trim()).getId();
        } catch (Exception ex) {
            return "Asia/Kolkata";
        }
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
