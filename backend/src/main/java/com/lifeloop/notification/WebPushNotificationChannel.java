package com.lifeloop.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lifeloop.entity.Notification;
import com.lifeloop.entity.NotificationPreference;
import com.lifeloop.entity.PushSubscription;
import com.lifeloop.enums.NotificationChannelType;
import com.lifeloop.enums.NotificationDeliveryStatus;
import com.lifeloop.enums.ReminderCategory;
import com.lifeloop.notification.WebPushTransportClient.PushSendResult;
import com.lifeloop.repository.NotificationPreferenceRepository;
import com.lifeloop.repository.NotificationRepository;
import com.lifeloop.repository.PushSubscriptionRepository;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/**
 * Standards-compliant Web Push notification channel (RFC 8291 aes128gcm + RFC 8292 VAPID ES256).
 *
 * Guarantees:
 * - Respects user preferences (pushEnabled, reminderPushEnabled, importantDayPushEnabled) and quiet hours.
 * - Prevents duplicate push deliveries using unique dedupe_key.
 * - Deactivates expired/unsubscribed endpoints immediately (HTTP 404/410) or after 5 consecutive failures.
 * - Never includes passwords, vault secrets, or document contents inside push payloads.
 * - Records honest DELIVERED / FAILED / SKIPPED audit status in MySQL.
 */
@Component
public class WebPushNotificationChannel implements NotificationChannel {

    private static final Logger log = LoggerFactory.getLogger(WebPushNotificationChannel.class);
    private static final int MAX_CONSECUTIVE_FAILURES = 5;
    private static final int DEFAULT_TTL_SECONDS = 86_400; // 24 hours

    private final PushSubscriptionRepository pushSubscriptionRepository;
    private final NotificationRepository notificationRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final VapidKeyService vapidKeyService;
    private final WebPushCryptoService cryptoService;
    private final WebPushTransportClient transportClient;
    private final ObjectMapper objectMapper;

    public record BatchPushResult(
            int attemptedCount,
            int deliveredCount,
            int deactivatedCount,
            String summaryMessage
    ) {}

    public WebPushNotificationChannel(
            PushSubscriptionRepository pushSubscriptionRepository,
            NotificationRepository notificationRepository,
            NotificationPreferenceRepository preferenceRepository,
            VapidKeyService vapidKeyService,
            WebPushCryptoService cryptoService,
            WebPushTransportClient transportClient,
            ObjectMapper objectMapper
    ) {
        this.pushSubscriptionRepository = pushSubscriptionRepository;
        this.notificationRepository = notificationRepository;
        this.preferenceRepository = preferenceRepository;
        this.vapidKeyService = vapidKeyService;
        this.cryptoService = cryptoService;
        this.transportClient = transportClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public NotificationChannelType channelType() {
        return NotificationChannelType.WEB_PUSH;
    }

    @Override
    public boolean isAvailable() {
        return vapidKeyService.isConfigured();
    }

    public String getVapidPublicKey() {
        return vapidKeyService.getPublicKeyBase64Url();
    }

    @Override
    public ChannelDeliveryResult deliver(NotificationPayload payload) {
        Long userId = payload.recipient().getId();
        List<PushSubscription> subscriptions = pushSubscriptionRepository.findByOwnerIdAndActiveTrue(userId);
        if (subscriptions.isEmpty()) {
            return new ChannelDeliveryResult(NotificationDeliveryStatus.SKIPPED, "No active browser push subscriptions");
        }

        String key = payload.dedupeKey() + ":WEB_PUSH";
        if (notificationRepository.existsByDedupeKey(key)) {
            return new ChannelDeliveryResult(NotificationDeliveryStatus.SKIPPED, "Duplicate suppressed");
        }

        NotificationDeliveryStatus status;
        String error = null;

        NotificationPreference prefs = preferenceRepository.findByUserId(userId).orElse(null);
        boolean isImportantDay = payload.reminder() != null
                && payload.reminder().getCategory() == ReminderCategory.IMPORTANT_DAY;

        if (!isAvailable()) {
            status = NotificationDeliveryStatus.SKIPPED;
            error = "VAPID keys not configured on server; in-app notification delivered instead.";
        } else if (prefs != null && !prefs.isPushEnabled()) {
            status = NotificationDeliveryStatus.SKIPPED;
            error = "Web Push notifications disabled by user preference.";
        } else if (prefs != null && isImportantDay && !prefs.isImportantDayPushEnabled()) {
            status = NotificationDeliveryStatus.SKIPPED;
            error = "Important Day push notifications disabled by user preference.";
        } else if (prefs != null && !isImportantDay && !prefs.isReminderPushEnabled()) {
            status = NotificationDeliveryStatus.SKIPPED;
            error = "Reminder push notifications disabled by user preference.";
        } else if (prefs != null && isInQuietHours(prefs, Instant.now())) {
            status = NotificationDeliveryStatus.SKIPPED;
            error = "Suppressed during user quiet hours.";
        } else {
            String route = resolveSafeRoute(payload);
            String jsonPayload = buildSafePayloadJson(payload.title(), payload.body(), route, key, payload.type().name(),
                    payload.reminder() != null ? payload.reminder().getId() : null);
            BatchPushResult batch = sendToSubscriptions(subscriptions, jsonPayload);
            if (batch.deliveredCount() > 0) {
                status = NotificationDeliveryStatus.DELIVERED;
                if (batch.deliveredCount() < batch.attemptedCount()) {
                    error = batch.summaryMessage();
                }
            } else {
                status = NotificationDeliveryStatus.FAILED;
                error = batch.summaryMessage();
            }
        }

        saveAuditRow(payload, key, status, error);
        return new ChannelDeliveryResult(status, error);
    }

    /**
     * Dispatches an owner-triggered test notification directly to active subscriptions
     * (bypasses quiet hours so the user can always verify their browser setup explicitly).
     */
    public BatchPushResult sendTestToUser(Long userId) {
        if (!isAvailable()) {
            return new BatchPushResult(0, 0, 0,
                    "VAPID keys are not configured on the server. Set LIFELOOP_VAPID_PUBLIC_KEY and LIFELOOP_VAPID_PRIVATE_KEY.");
        }
        List<PushSubscription> subscriptions = pushSubscriptionRepository.findByOwnerIdAndActiveTrue(userId);
        if (subscriptions.isEmpty()) {
            return new BatchPushResult(0, 0, 0,
                    "No active push subscription found for your account. Enable Push Notifications first.");
        }
        String jsonPayload = buildSafePayloadJson(
                "LIFELOOP Push Active",
                "Real Web Push delivery is working on this device. Reminders will arrive even when the tab is closed.",
                "/settings",
                "lifeloop-test-" + System.currentTimeMillis(),
                "TEST",
                null
        );
        return sendToSubscriptions(subscriptions, jsonPayload);
    }

    public static boolean isInQuietHours(NotificationPreference prefs, Instant now) {
        if (prefs == null || !prefs.isQuietHoursEnabled()) return false;
        LocalTime start = prefs.getQuietHoursStart();
        LocalTime end = prefs.getQuietHoursEnd();
        if (start == null || end == null || start.equals(end)) return false;

        ZoneId zone;
        try {
            zone = ZoneId.of(prefs.getTimezone() != null && !prefs.getTimezone().isBlank() ? prefs.getTimezone() : "Asia/Kolkata");
        } catch (Exception ex) {
            zone = ZoneId.of("Asia/Kolkata");
        }
        LocalTime current = now.atZone(zone).toLocalTime();
        if (start.isBefore(end)) {
            // Same-day window (e.g., 13:00 to 15:00)
            return !current.isBefore(start) && current.isBefore(end);
        }
        // Overnight window (e.g., 22:00 to 07:00)
        return !current.isBefore(start) || current.isBefore(end);
    }

    private BatchPushResult sendToSubscriptions(List<PushSubscription> subscriptions, String jsonPayload) {
        int attempted = 0;
        int delivered = 0;
        int deactivated = 0;
        String lastFailure = null;

        for (PushSubscription sub : subscriptions) {
            if (!sub.isActive()) continue;
            attempted++;
            try {
                byte[] encrypted = cryptoService.encrypt(jsonPayload, sub.getP256dhKey(), sub.getAuthKey());
                String authHeader = vapidKeyService.buildAuthorizationHeader(sub.getEndpoint());
                PushSendResult result = transportClient.send(sub.getEndpoint(), encrypted, authHeader, DEFAULT_TTL_SECONDS);

                if (result.success()) {
                    delivered++;
                    if (sub.getFailureCount() > 0 || sub.getLastError() != null) {
                        sub.setFailureCount(0);
                        sub.setLastError(null);
                        pushSubscriptionRepository.save(sub);
                    }
                } else {
                    lastFailure = result.errorMessage();
                    if (result.expiredOrInvalid()) {
                        sub.setActive(false);
                        sub.setFailureCount(sub.getFailureCount() + 1);
                        sub.setLastError(truncate(result.errorMessage(), 450));
                        deactivated++;
                        log.info("Deactivated expired/invalid push subscription id={} (HTTP {})", sub.getId(), result.statusCode());
                    } else {
                        int fails = sub.getFailureCount() + 1;
                        sub.setFailureCount(fails);
                        sub.setLastError(truncate(result.errorMessage(), 450));
                        if (fails >= MAX_CONSECUTIVE_FAILURES) {
                            sub.setActive(false);
                            deactivated++;
                            log.info("Deactivated push subscription id={} after {} consecutive failures", sub.getId(), fails);
                        }
                    }
                    pushSubscriptionRepository.save(sub);
                }
            } catch (Exception ex) {
                lastFailure = "Encryption/signing failed: " + ex.getClass().getSimpleName();
                int fails = sub.getFailureCount() + 1;
                sub.setFailureCount(fails);
                sub.setLastError(truncate(lastFailure, 450));
                if (fails >= MAX_CONSECUTIVE_FAILURES) {
                    sub.setActive(false);
                    deactivated++;
                }
                pushSubscriptionRepository.save(sub);
                log.warn("Web Push send failed for subscription id={}: {}", sub.getId(), ex.getClass().getSimpleName());
            }
        }

        String summary;
        if (delivered == attempted && attempted > 0) {
            summary = "Delivered to " + delivered + " device(s).";
        } else if (delivered > 0) {
            summary = "Delivered to " + delivered + " of " + attempted + " device(s)."
                    + (deactivated > 0 ? " Deactivated " + deactivated + " expired subscription(s)." : "");
        } else {
            summary = lastFailure != null ? lastFailure : "Push delivery failed.";
            if (deactivated > 0) {
                summary += " Deactivated " + deactivated + " expired subscription(s).";
            }
        }
        return new BatchPushResult(attempted, delivered, deactivated, summary);
    }

    private String buildSafePayloadJson(
            String title, String body, String route, String tag, String type, Long reminderId
    ) {
        try {
            Map<String, Object> msg = new LinkedHashMap<>();
            msg.put("title", truncate(title, 120));
            msg.put("body", truncate(sanitizeBody(body), 240));
            msg.put("route", route);
            msg.put("tag", truncate(tag, 120));
            msg.put("type", type);
            if (reminderId != null) msg.put("reminderId", reminderId);
            msg.put("timestamp", Instant.now().toEpochMilli());
            return objectMapper.writeValueAsString(msg);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize push payload", ex);
        }
    }

    /**
     * Defence-in-depth: never accidentally emit password/vault terms or secret-looking content in OS lock-screen pushes.
     */
    private static String sanitizeBody(String body) {
        if (body == null || body.isBlank()) {
            return "Open LIFELOOP to view details.";
        }
        String lower = body.toLowerCase();
        if (lower.contains("password:") || lower.contains("master password") || lower.contains("otp:") || lower.contains("secret key")) {
            return "You have a private reminder. Open LIFELOOP to view it securely.";
        }
        return body;
    }

    private static String resolveSafeRoute(NotificationPayload payload) {
        if (payload.reminder() != null && payload.reminder().getCategory() == ReminderCategory.IMPORTANT_DAY) {
            return "/important-days";
        }
        return "/reminders";
    }

    private void saveAuditRow(NotificationPayload payload, String key, NotificationDeliveryStatus status, String error) {
        Notification auditRow = new Notification();
        auditRow.setOwner(payload.recipient());
        auditRow.setReminder(payload.reminder());
        auditRow.setOccurrence(payload.occurrence());
        auditRow.setTitle(truncate(payload.title(), 180));
        auditRow.setBody(truncate(payload.body(), 1000));
        auditRow.setType(payload.type());
        auditRow.setChannel(NotificationChannelType.WEB_PUSH);
        auditRow.setDeliveryStatus(status);
        auditRow.setDeliveryError(truncate(error, 500));
        auditRow.setDedupeKey(truncate(key, 160));
        auditRow.setDeliveredAt(Instant.now());
        auditRow.setRead(true); // Does not inflate unread badge for push audit logs

        try {
            notificationRepository.saveAndFlush(auditRow);
        } catch (DataIntegrityViolationException ignored) {
            // Duplicate suppressed
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }
}
