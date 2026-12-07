package com.cinepulse.notification;

import com.cinepulse.common.WhatsAppMode;

/**
 * Domain event published inside the booking confirmation transaction when a {@code QUEUED}
 * WhatsApp notification row is inserted into the outbox. Consumed post-commit via
 * {@code @TransactionalEventListener(AFTER_COMMIT)}.
 */
public record NotificationQueuedEvent(
        long notificationId,
        long bookingId,
        WhatsAppMode deliveryMode
) {
}
