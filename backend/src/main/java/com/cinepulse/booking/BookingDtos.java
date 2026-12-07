package com.cinepulse.booking;

import com.cinepulse.common.PaymentMode;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Request and response contracts for booking hold and post-payment booking lifecycle endpoints.
 */
public final class BookingDtos {

    private BookingDtos() {
    }

    public enum BookingTab {
        UPCOMING,
        PAST,
        CANCELLED_AND_FAILED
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
            Instant serverTime,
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

    public record BookingShowSummaryDto(
            Long showId,
            Long movieId,
            String movieTitle,
            String posterUrl,
            String certification,
            String formatCode,
            String languageName,
            Long theaterId,
            String theaterName,
            String area,
            String cityName,
            String timezone,
            @JsonProperty("allowsCancellation") boolean allowsCancellation,
            Long screenId,
            String screenName,
            Instant startAtUtc,
            Instant endAtUtc,
            String startAtLocal,
            String localDate,
            String localTime,
            String showStatus
    ) {
    }

    public record BookingPricingDto(
            BigDecimal ticketSubtotal,
            BigDecimal convenienceFee,
            BigDecimal discountAmount,
            BigDecimal totalPrice,
            String couponCode
    ) {
    }

    public record BookingPaymentSummaryDto(
            Long paymentId,
            PaymentMode paymentMode,
            String providerCode,
            String paymentMethod,
            String paymentStatus,
            BigDecimal amount,
            Instant createdAt,
            Instant paidAt,
            String transactionRef
    ) {
    }

    public record BookingRefundSummaryDto(
            Long refundId,
            String refundRef,
            PaymentMode refundMode,
            String refundStatus,
            BigDecimal amount,
            String reason,
            Instant createdAt,
            Instant completedAt
    ) {
    }

    public record BookingStatusHistoryDto(
            String oldStatus,
            String newStatus,
            String reason,
            Instant changedAt
    ) {
    }

    public record BookingTicketSummaryDto(
            String ticketCode,
            String status,
            String deliveryMode
    ) {
    }

    public record BookingDetailDto(
            Long bookingId,
            String bookingReference,
            BookingStatus status,
            Instant createdAt,
            Instant holdExpiresAt,
            Instant serverTime,
            Instant confirmedAt,
            Instant cancelledAt,
            BookingShowSummaryDto show,
            List<HoldSeatDto> seats,
            BookingPricingDto pricing,
            BookingPaymentSummaryDto payment,
            List<BookingRefundSummaryDto> refunds,
            List<BookingStatusHistoryDto> statusHistory,
            boolean canCancel,
            String cancelDisabledReason,
            BookingTicketSummaryDto ticketSummary
    ) {
    }

    public record BookingSummaryDto(
            Long bookingId,
            String bookingReference,
            BookingStatus status,
            Instant createdAt,
            Long showId,
            Instant showStartAtUtc,
            Instant showEndAtUtc,
            String timezone,
            String localDate,
            String localTime,
            Long movieId,
            String movieTitle,
            String posterUrl,
            String formatCode,
            String languageName,
            String theaterName,
            String screenName,
            int seatCount,
            List<String> seatNumbers,
            BigDecimal totalPrice,
            boolean hasIssuedTicket,
            String ticketStatus,
            String refundStatus
    ) {
    }

    public record CancelBookingRequest(
            @Size(max = 255, message = "reason must not exceed 255 characters")
            String reason
    ) {
        public CancelBookingRequest {
            reason = reason == null ? null : reason.trim();
        }
    }

    public record CancelBookingResponse(
            Long bookingId,
            BookingStatus status,
            Instant cancelledAt,
            Long refundId,
            String refundRef,
            PaymentMode refundMode,
            String refundStatus,
            BigDecimal refundAmount
    ) {
    }
}
