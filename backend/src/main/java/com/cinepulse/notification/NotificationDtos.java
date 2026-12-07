package com.cinepulse.notification;

import com.cinepulse.common.WhatsAppMode;

import java.time.Instant;

/**
 * Customer-facing notification DTOs for {@code /api/v1/notifications/**}.
 */
public final class NotificationDtos {

    private NotificationDtos() {
    }

    public record NotificationDto(
            long id,
            Long bookingId,
            NotificationEventType eventType,
            NotificationChannel channel,
            WhatsAppMode deliveryMode,
            NotificationStatus status,
            String renderedMessage,
            boolean inAppRead,
            Instant createdAt,
            Instant sentAt,
            Instant deliveredAt,
            String failureReason
    ) {
    }

    public record MarkReadResponse(
            long id,
            boolean inAppRead
    ) {
    }
}
