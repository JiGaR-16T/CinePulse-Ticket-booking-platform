package com.cinepulse.payment.stripe;

import com.cinepulse.booking.BookingStatus;
import com.cinepulse.common.PaymentMode;
import com.cinepulse.common.TicketDeliveryMode;
import com.cinepulse.payment.PaymentProviderCode;
import com.cinepulse.payment.PaymentStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Immutable DTOs for Stripe test-mode PaymentIntent checkout, status polling, and webhooks.
 */
public final class StripePaymentDtos {

    private StripePaymentDtos() {
    }

    public record StripeConfigResponse(
            boolean enabled,
            String publishableKey,
            boolean testMode
    ) {
    }

    public record CreateStripeIntentRequest(
            @NotNull(message = "bookingId is required")
            @Positive(message = "bookingId must be positive")
            Long bookingId,

            @Size(max = 32, message = "couponCode must not exceed 32 characters")
            String couponCode,

            TicketDeliveryMode deliveryMode
    ) {
        public CreateStripeIntentRequest {
            couponCode = couponCode == null ? null : couponCode.trim();
        }
    }

    public record CreateStripeIntentResponse(
            Long paymentId,
            Long bookingId,
            String bookingReference,
            String paymentIntentId,
            String clientSecret,
            BigDecimal amount,
            long amountPaise,
            String currency,
            PaymentStatus paymentStatus,
            PaymentMode paymentMode,
            PaymentProviderCode providerCode,
            BookingStatus bookingStatus,
            String transactionRef,
            Instant holdExpiresAt,
            Instant createdAt
    ) {
    }

    public record StripePaymentStatusResponse(
            Long paymentId,
            Long bookingId,
            String bookingReference,
            BookingStatus bookingStatus,
            PaymentStatus paymentStatus,
            PaymentMode paymentMode,
            PaymentProviderCode providerCode,
            String paymentIntentId,
            String settlementState,
            BigDecimal amount,
            String transactionRef,
            Instant createdAt,
            Instant paidAt,
            String ticketCode
    ) {
    }

    public record CreateStripeCheckoutSessionRequest(
            @NotNull(message = "bookingId is required")
            @Positive(message = "bookingId must be positive")
            Long bookingId,

            @Size(max = 32, message = "couponCode must not exceed 32 characters")
            String couponCode,

            TicketDeliveryMode deliveryMode,

            @Size(max = 512, message = "returnBaseUrl must not exceed 512 characters")
            String returnBaseUrl
    ) {
        public CreateStripeCheckoutSessionRequest {
            couponCode = couponCode == null ? null : couponCode.trim();
            returnBaseUrl = returnBaseUrl == null ? null : returnBaseUrl.trim();
        }
    }

    public record CreateStripeCheckoutSessionResponse(
            Long paymentId,
            Long bookingId,
            String bookingReference,
            String sessionId,
            String checkoutUrl,
            BigDecimal amount,
            long amountPaise,
            String currency,
            PaymentStatus paymentStatus,
            PaymentMode paymentMode,
            PaymentProviderCode providerCode,
            BookingStatus bookingStatus,
            String transactionRef,
            Instant holdExpiresAt,
            Instant createdAt
    ) {
    }

    public record StripeWebhookAckResponse(
            boolean received,
            boolean duplicate,
            String outcome,
            String eventId
    ) {
    }
}
