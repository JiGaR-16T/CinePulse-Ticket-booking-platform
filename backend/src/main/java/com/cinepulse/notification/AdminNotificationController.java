package com.cinepulse.notification;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.notification.AdminNotificationDtos.AdminNotificationsResponse;
import com.cinepulse.notification.AdminNotificationDtos.AdminRetryRequest;
import com.cinepulse.notification.AdminNotificationDtos.AdminRetryResponse;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administrator notification monitoring and manual retry endpoints ({@code /api/v1/admin/notifications/**}).
 */
@RestController
@RequestMapping("/api/v1/admin/notifications")
@PreAuthorize("hasRole('ADMIN')")
@Profile("!foundation-smoke")
public class AdminNotificationController {

    private final AdminNotificationService adminNotificationService;

    public AdminNotificationController(AdminNotificationService adminNotificationService) {
        this.adminNotificationService = adminNotificationService;
    }

    @GetMapping
    public ResponseEntity<AdminNotificationsResponse> listNotifications(
            @RequestParam(name = "deliveryMode", required = false) String deliveryMode,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "channel", required = false) String channel,
            @RequestParam(name = "bookingReference", required = false) String bookingReference,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(adminNotificationService.listAdminNotifications(
                deliveryMode,
                status,
                channel,
                bookingReference,
                page,
                size
        ));
    }

    @PostMapping("/{id}/retry")
    public ResponseEntity<AdminRetryResponse> manualRetry(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") long notificationId,
            @Valid @RequestBody AdminRetryRequest request
    ) {
        return ResponseEntity.ok(adminNotificationService.manualRetry(
                principal.uid(),
                notificationId,
                request
        ));
    }
}
