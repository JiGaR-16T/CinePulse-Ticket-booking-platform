package com.cinepulse.admin;

import com.cinepulse.booking.BookingStatus;
import com.cinepulse.common.PaymentMode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Immutable DTOs for administrative booking inspection endpoints.
 */
public final class AdminBookingDtos {

    private AdminBookingDtos() {
    }

    public record AdminBookingDto(
            Long bookingId,
            String bookingReference,
            BookingStatus status,
            Long customerId,
            String customerName,
            String customerEmail,
            Long showId,
            String movieTitle,
            String theaterName,
            String screenName,
            Instant showStartAtUtc,
            int seatCount,
            List<String> seatNumbers,
            BigDecimal ticketSubtotal,
            BigDecimal convenienceFee,
            BigDecimal discountAmount,
            BigDecimal totalPrice,
            String paymentStatus,
            PaymentMode paymentMode,
            String refundStatus,
            Instant createdAt,
            Instant confirmedAt,
            Instant cancelledAt
    ) {
    }
}
