package com.cinepulse.notification;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.common.PageResponse;
import com.cinepulse.notification.NotificationDtos.MarkReadResponse;
import com.cinepulse.notification.NotificationDtos.NotificationDto;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authenticated customer notification endpoints ({@code /api/v1/notifications/**}).
 */
@RestController
@RequestMapping("/api/v1/notifications")
@Profile("!foundation-smoke")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping("/me")
    public ResponseEntity<PageResponse<NotificationDto>> listMyNotifications(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestParam(name = "bookingId", required = false) Long bookingId,
            @RequestParam(name = "channel", required = false) String channel,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(notificationService.listMyNotifications(
                principal.uid(),
                bookingId,
                channel,
                page,
                size
        ));
    }

    @PatchMapping("/{id}/read")
    public ResponseEntity<MarkReadResponse> markInAppRead(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") long notificationId
    ) {
        return ResponseEntity.ok(notificationService.markInAppRead(principal.uid(), notificationId));
    }
}
