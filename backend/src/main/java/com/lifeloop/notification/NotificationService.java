package com.lifeloop.notification;

import com.lifeloop.entity.Reminder;
import com.lifeloop.entity.ReminderOccurrence;
import com.lifeloop.entity.User;
import com.lifeloop.enums.NotificationType;
import com.lifeloop.notification.NotificationDtos.NotificationPreferencesRequest;
import com.lifeloop.notification.NotificationDtos.NotificationPreferencesResponse;
import com.lifeloop.notification.NotificationDtos.NotificationResponse;
import com.lifeloop.notification.NotificationDtos.PushStatusResponse;
import com.lifeloop.notification.NotificationDtos.PushSubscriptionRequest;
import com.lifeloop.notification.NotificationDtos.PushTestResponse;
import java.util.List;

public interface NotificationService {

    boolean dispatchReminderNotification(
            User recipient,
            Reminder reminder,
            ReminderOccurrence occurrence,
            NotificationType type,
            String title,
            String body,
            String dedupeKey
    );

    List<NotificationResponse> listNotifications(Long userId);

    long unreadCount(Long userId);

    NotificationResponse markRead(Long userId, Long notificationId);

    int markAllRead(Long userId);

    PushStatusResponse getPushStatus(Long userId);

    PushStatusResponse savePushSubscription(Long userId, PushSubscriptionRequest request, String ipAddress);

    void removePushSubscription(Long userId, String endpoint, String ipAddress);

    void removePushSubscriptionById(Long userId, Long subscriptionId, String ipAddress);

    NotificationPreferencesResponse getPreferences(Long userId);

    NotificationPreferencesResponse updatePreferences(Long userId, NotificationPreferencesRequest request, String ipAddress);

    PushTestResponse sendTestPush(Long userId, String ipAddress);
}
