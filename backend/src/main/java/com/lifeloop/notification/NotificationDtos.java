package com.lifeloop.notification;

import com.lifeloop.enums.NotificationChannelType;
import com.lifeloop.enums.NotificationDeliveryStatus;
import com.lifeloop.enums.NotificationType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;

public class NotificationDtos {

    public record NotificationResponse(
            Long id,
            Long reminderId,
            Long occurrenceId,
            String title,
            String body,
            NotificationType type,
            NotificationChannelType channel,
            NotificationDeliveryStatus deliveryStatus,
            String deliveryError,
            boolean read,
            Instant deliveredAt,
            Instant readAt,
            Instant createdAt
    ) {}

    public record PushKeys(
            @NotBlank(message = "Push p256dh key is required.")
            @Size(max = 255)
            String p256dh,

            @NotBlank(message = "Push auth key is required.")
            @Size(max = 255)
            String auth
    ) {}

    public record PushSubscriptionRequest(
            @NotBlank(message = "Push endpoint is required.")
            @Size(max = 600, message = "Push endpoint is too long.")
            String endpoint,

            PushKeys keys,

            @Size(max = 300)
            String userAgent
    ) {
        @Override
        public String toString() {
            return "PushSubscriptionRequest[endpoint=REDACTED]";
        }
    }

    public record PushSubscriptionSummary(
            Long id,
            String endpointHost,
            String userAgent,
            boolean active,
            int failureCount,
            String lastError,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record PushStatusResponse(
            boolean vapidConfigured,
            String vapidPublicKey,
            long activeSubscriptionCount,
            String statusMessage,
            List<PushSubscriptionSummary> subscriptions
    ) {
        public PushStatusResponse(
                boolean vapidConfigured,
                String vapidPublicKey,
                long activeSubscriptionCount,
                String statusMessage
        ) {
            this(vapidConfigured, vapidPublicKey, activeSubscriptionCount, statusMessage, List.of());
        }
    }

    public record NotificationPreferencesRequest(
            @NotNull Boolean inAppEnabled,
            @NotNull Boolean pushEnabled,
            @NotNull Boolean reminderPushEnabled,
            @NotNull Boolean importantDayPushEnabled,
            @NotNull Boolean quietHoursEnabled,
            @NotNull LocalTime quietHoursStart,
            @NotNull LocalTime quietHoursEnd,
            @Size(max = 64) String timezone
    ) {}

    public record NotificationPreferencesResponse(
            boolean inAppEnabled,
            boolean pushEnabled,
            boolean reminderPushEnabled,
            boolean importantDayPushEnabled,
            boolean quietHoursEnabled,
            LocalTime quietHoursStart,
            LocalTime quietHoursEnd,
            String timezone,
            boolean currentlyInQuietHours
    ) {}

    public record PushTestResponse(
            boolean delivered,
            int attemptedCount,
            int deliveredCount,
            int deactivatedCount,
            String statusMessage
    ) {}
}
