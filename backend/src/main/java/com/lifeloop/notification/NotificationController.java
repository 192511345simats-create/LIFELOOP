package com.lifeloop.notification;

import com.lifeloop.notification.NotificationDtos.*;
import com.lifeloop.security.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> list() {
        Long userId = SecurityUtils.requireCurrentUserId();
        List<NotificationResponse> items = notificationService.listNotifications(userId);
        long unread = notificationService.unreadCount(userId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Map.of(
                        "items", items,
                        "unreadCount", unread
                ));
    }

    @GetMapping("/unread-count")
    public ResponseEntity<Map<String, Long>> unreadCount() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Map.of("unreadCount", notificationService.unreadCount(SecurityUtils.requireCurrentUserId())));
    }

    @PostMapping("/{notificationId}/read")
    public ResponseEntity<NotificationResponse> markRead(@PathVariable Long notificationId) {
        return ResponseEntity.ok(notificationService.markRead(SecurityUtils.requireCurrentUserId(), notificationId));
    }

    @PostMapping("/read-all")
    public ResponseEntity<Map<String, Integer>> markAllRead() {
        return ResponseEntity.ok(Map.of("updated", notificationService.markAllRead(SecurityUtils.requireCurrentUserId())));
    }

    @GetMapping("/preferences")
    public ResponseEntity<NotificationPreferencesResponse> getPreferences() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(notificationService.getPreferences(SecurityUtils.requireCurrentUserId()));
    }

    @PutMapping("/preferences")
    public ResponseEntity<NotificationPreferencesResponse> updatePreferences(
            @Valid @RequestBody NotificationPreferencesRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(notificationService.updatePreferences(
                        SecurityUtils.requireCurrentUserId(), request, httpRequest.getRemoteAddr()
                ));
    }

    @GetMapping("/push/status")
    public ResponseEntity<PushStatusResponse> pushStatus() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(notificationService.getPushStatus(SecurityUtils.requireCurrentUserId()));
    }

    @PostMapping("/push/subscriptions")
    public ResponseEntity<PushStatusResponse> subscribe(
            @Valid @RequestBody PushSubscriptionRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(notificationService.savePushSubscription(
                        SecurityUtils.requireCurrentUserId(), request, httpRequest.getRemoteAddr()
                ));
    }

    @DeleteMapping("/push/subscriptions")
    public ResponseEntity<Void> unsubscribe(
            @RequestParam String endpoint,
            HttpServletRequest httpRequest
    ) {
        notificationService.removePushSubscription(SecurityUtils.requireCurrentUserId(), endpoint, httpRequest.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/push/subscriptions/{subscriptionId}")
    public ResponseEntity<Void> unsubscribeById(
            @PathVariable Long subscriptionId,
            HttpServletRequest httpRequest
    ) {
        notificationService.removePushSubscriptionById(SecurityUtils.requireCurrentUserId(), subscriptionId, httpRequest.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/push/test")
    public ResponseEntity<PushTestResponse> sendTestPush(HttpServletRequest httpRequest) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(notificationService.sendTestPush(SecurityUtils.requireCurrentUserId(), httpRequest.getRemoteAddr()));
    }
}
