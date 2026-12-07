package com.cinepulse.payment;

import com.cinepulse.booking.BookingStatus;
import com.cinepulse.common.PaymentMode;
import com.cinepulse.common.TicketDeliveryMode;
import com.cinepulse.common.WhatsAppMode;
import com.cinepulse.notification.NotificationStatus;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Immutable DTO contracts for simulated checkout payment execution and status lookup.
 * Accepts strictly MOCK gateway methods/outcomes and never stores card PANs, CVVs, or PINs.
 */
public final class PaymentDtos {

    private PaymentDtos() {
    }

    public enum SimulatedPaymentOutcome {
        SUCCESS,
        FAILED,
        CANCELLED,
        TIMED_OUT;

        public PaymentStatus toPaymentStatus() {
            return switch (this) {
                case SUCCESS -> PaymentStatus.SUCCESS;
                case FAILED -> PaymentStatus.FAILED;
                case CANCELLED -> PaymentStatus.CANCELLED;
                case TIMED_OUT -> PaymentStatus.TIMED_OUT;
            };
        }
    }

    public record SimulatePaymentRequest(
            @NotNull(message = "bookingId is required")
            @Positive(message = "bookingId must be positive")
            Long bookingId,

            @NotNull(message = "paymentMethod is required")
            PaymentMethod paymentMethod,

            @Size(max = 32, message = "couponCode must not exceed 32 characters")
            String couponCode,

            TicketDeliveryMode deliveryMode,

            @NotNull(message = "simulateOutcome is required")
            SimulatedPaymentOutcome simulateOutcome
    ) {
        public SimulatePaymentRequest {
            couponCode = couponCode == null ? null : couponCode.trim();
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SimulatePaymentResponse(
            Long paymentId,
            Long bookingId,
            String bookingReference,
            BookingStatus bookingStatus,
            PaymentStatus paymentStatus,
            PaymentMode paymentMode,
            PaymentProviderCode providerCode,
            BigDecimal amountPaid,
            String transactionRef,
            Instant createdAt,
            Instant paidAt,
            String ticketCode,
            WhatsAppMode whatsappMode,
            NotificationStatus notificationStatus,
            boolean simulated
    ) {
    }

    public record PaymentStatusDto(
            PaymentStatus paymentStatus,
            PaymentMode paymentMode,
            PaymentProviderCode providerCode,
            Instant createdAt,
            Instant paidAt,
            String transactionRef
    ) {
    }
}
