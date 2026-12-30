package com.lifeloop.notification;

import com.lifeloop.entity.Reminder;
import com.lifeloop.entity.ReminderOccurrence;
import com.lifeloop.entity.User;
import com.lifeloop.enums.NotificationChannelType;
import com.lifeloop.enums.NotificationDeliveryStatus;
import com.lifeloop.enums.NotificationType;

/**
 * Strategy abstraction for delivering reminder and system notifications across channels.
 */
public interface NotificationChannel {

    NotificationChannelType channelType();

    boolean isAvailable();

    ChannelDeliveryResult deliver(NotificationPayload payload);

    record NotificationPayload(
            User recipient,
            Reminder reminder,
            ReminderOccurrence occurrence,
            NotificationType type,
            String title,
            String body,
            String dedupeKey
    ) {}

    record ChannelDeliveryResult(
            NotificationDeliveryStatus status,
            String errorMessage
    ) {}
}
