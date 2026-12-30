package com.lifeloop.events;

import com.lifeloop.enums.EventCategory;
import com.lifeloop.enums.EventRecurrence;
import com.lifeloop.events.ImportantDayDtos.ImportantDayRequest;
import com.lifeloop.events.ImportantDayDtos.ImportantDayResponse;
import java.util.List;

public interface ImportantDayService {
    List<ImportantDayResponse> listEvents(
            Long userId, String query, EventCategory category, EventRecurrence recurrence, boolean includePast
    );
    List<ImportantDayResponse> listUpcoming(Long userId, Integer withinDays, Integer limit);
    ImportantDayResponse getEvent(Long userId, Long eventId, String ipAddress);
    ImportantDayResponse createEvent(Long userId, ImportantDayRequest request, String ipAddress);
    ImportantDayResponse updateEvent(Long userId, Long eventId, ImportantDayRequest request, String ipAddress);
    void deleteEvent(Long userId, Long eventId, String ipAddress);
}
