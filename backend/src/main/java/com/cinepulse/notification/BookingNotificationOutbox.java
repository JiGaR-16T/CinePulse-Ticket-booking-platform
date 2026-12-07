package com.cinepulse.notification;

import com.cinepulse.common.WhatsAppMode;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Transactional outbox port called inside {@code PaymentService}'s confirmation transaction
 * and cancellation transactions so notification rows commit atomically with booking transitions
 * while keeping {@code NotificationOutboxWriter} package-private inside {@code com.cinepulse.notification}.
 */
public interface BookingNotificationOutbox {

    record OutboxResult(
            WhatsAppMode whatsappMode,
            NotificationStatus whatsappStatus
    ) {
    }

    OutboxResult writeBookingConfirmedOutbox(long bookingId, Instant confirmedAt);

    void writeBookingCancelledInAppOutbox(
            long bookingId,
            BigDecimal refundAmount,
            String refundStatus,
            Instant cancelledAt
    );
}
