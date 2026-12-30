package com.lifeloop.reminder;

import com.lifeloop.reminder.ReminderDtos.*;
import java.util.List;

public interface ReminderService {

    List<ReminderResponse> listReminders(Long userId);

    ReminderDashboardResponse getDashboard(Long userId);

    List<OccurrenceResponse> getHistory(Long userId, Long reminderId, String ipAddress);

    List<OccurrenceResponse> listAllHistory(Long userId);

    ReminderResponse getReminder(Long userId, Long reminderId, String ipAddress);

    ReminderResponse createReminder(Long userId, ReminderRequest request, String ipAddress);

    ReminderResponse createFromImportantDay(Long userId, Long importantDayId, String ipAddress);

    ReminderResponse updateReminder(Long userId, Long reminderId, ReminderRequest request, String ipAddress);

    ReminderResponse pauseReminder(Long userId, Long reminderId, String ipAddress);

    ReminderResponse resumeReminder(Long userId, Long reminderId, String ipAddress);

    void deleteReminder(Long userId, Long reminderId, String ipAddress);

    OccurrenceResponse completeOccurrence(Long userId, Long occurrenceId, CompleteRequest request, String ipAddress);

    OccurrenceResponse snoozeOccurrence(Long userId, Long occurrenceId, SnoozeRequest request, String ipAddress);

    OccurrenceResponse respondToFollowUp(Long userId, Long occurrenceId, FollowUpResponseRequest request, String ipAddress);
}
