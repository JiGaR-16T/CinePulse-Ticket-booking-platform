package com.cinepulse.booking;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Request and response contracts for booking hold lifecycle endpoints.
 */
public final class BookingDtos {

    private BookingDtos() {
    }

    public record HoldRequest(
            @NotNull(message = "showId is required")
            Long showId,
            @NotEmpty(message = "At least one seatId is required")
            List<@NotNull(message = "seatIds must not contain null entries") Long> seatIds
    ) {
    }

    public record HoldSeatDto(
            Long seatId,
            String seatNumber,
            String seatCategory,
            BigDecimal seatPrice
    ) {
    }

    public record HoldResponse(
            Long bookingId,
            String bookingReference,
            Long showId,
            BookingStatus status,
            Instant createdAt,
            Instant holdExpiresAt,
            BigDecimal ticketSubtotal,
            BigDecimal convenienceFee,
            BigDecimal totalPrice,
            List<HoldSeatDto> seats
    ) {
    }

    public record CancelHoldResponse(
            Long bookingId,
            BookingStatus status
    ) {
    }
}
