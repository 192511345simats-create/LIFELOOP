package com.lifeloop.notification;

import com.lifeloop.entity.Notification;
import com.lifeloop.entity.NotificationPreference;
import com.lifeloop.enums.NotificationChannelType;
import com.lifeloop.enums.NotificationDeliveryStatus;
import com.lifeloop.repository.NotificationPreferenceRepository;
import com.lifeloop.repository.NotificationRepository;
import java.time.Instant;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/**
 * Primary reliable notification channel storing notifications in MySQL.
 * Uses a unique dedupe_key constraint to guarantee idempotent delivery across restarts and concurrent sweeps.
 */
@Component
public class InAppNotificationChannel implements NotificationChannel {

    private final NotificationRepository notificationRepository;
    private final NotificationPreferenceRepository preferenceRepository;

    public InAppNotificationChannel(
            NotificationRepository notificationRepository,
            NotificationPreferenceRepository preferenceRepository
    ) {
        this.notificationRepository = notificationRepository;
        this.preferenceRepository = preferenceRepository;
    }

    @Override
    public NotificationChannelType channelType() {
        return NotificationChannelType.IN_APP;
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public ChannelDeliveryResult deliver(NotificationPayload payload) {
        NotificationPreference prefs = preferenceRepository.findByUserId(payload.recipient().getId()).orElse(null);
        if (prefs != null && !prefs.isInAppEnabled()) {
            return new ChannelDeliveryResult(NotificationDeliveryStatus.SKIPPED, "In-app notifications disabled by user preference");
        }

        String key = payload.dedupeKey() + ":IN_APP";
        if (notificationRepository.existsByDedupeKey(key)) {
            return new ChannelDeliveryResult(NotificationDeliveryStatus.SKIPPED, "Duplicate suppressed");
        }

        Notification n = new Notification();
        n.setOwner(payload.recipient());
        n.setReminder(payload.reminder());
        n.setOccurrence(payload.occurrence());
        n.setTitle(truncate(payload.title(), 180));
        n.setBody(truncate(payload.body(), 1000));
        n.setType(payload.type());
        n.setChannel(NotificationChannelType.IN_APP);
        n.setDeliveryStatus(NotificationDeliveryStatus.DELIVERED);
        n.setDedupeKey(truncate(key, 160));
        n.setDeliveredAt(Instant.now());

        try {
            notificationRepository.saveAndFlush(n);
            return new ChannelDeliveryResult(NotificationDeliveryStatus.DELIVERED, null);
        } catch (DataIntegrityViolationException ex) {
            return new ChannelDeliveryResult(NotificationDeliveryStatus.SKIPPED, "Duplicate suppressed");
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }
}
