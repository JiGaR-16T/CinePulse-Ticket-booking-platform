package com.cinepulse.payment.youpi;

import com.cinepulse.booking.BookingStatus;
import com.cinepulse.common.PaymentMode;
import com.cinepulse.common.TicketDeliveryMode;
import com.cinepulse.payment.PaymentProviderCode;
import com.cinepulse.payment.PaymentStatus;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Immutable DTOs for YouPI PG order creation, status polling, and webhook acknowledgement.
 */
public final class YoupiPaymentDtos {

    private YoupiPaymentDtos() {
    }

    public record YoupiConfigResponse(
            boolean enabled,
            String portalUrl
    ) {
    }

    public record CreateYoupiOrderRequest(
            @NotNull(message = "bookingId is required")
            @Positive(message = "bookingId must be positive")
            Long bookingId,

            @Size(max = 32, message = "couponCode must not exceed 32 characters")
            String couponCode,

            TicketDeliveryMode deliveryMode,

            @Size(max = 512, message = "returnUrl must not exceed 512 characters")
            String returnUrl
    ) {
        public CreateYoupiOrderRequest {
            couponCode = couponCode == null ? null : couponCode.trim();
            returnUrl = returnUrl == null ? null : returnUrl.trim();
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CreateYoupiOrderResponse(
            Long paymentId,
            Long bookingId,
            String bookingReference,
            String youpiPaymentId,
            String youpiOrderId,
            String checkoutUrl,
            String portalUrl,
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

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record YoupiPaymentStatusResponse(
            Long paymentId,
            Long bookingId,
            String bookingReference,
            BookingStatus bookingStatus,
            PaymentStatus paymentStatus,
            PaymentMode paymentMode,
            PaymentProviderCode providerCode,
            String externalPaymentId,
            String utr,
            String settlementState,
            BigDecimal amount,
            String transactionRef,
            Instant createdAt,
            Instant paidAt,
            String ticketCode
    ) {
    }

    public record YoupiWebhookAckResponse(
            boolean received,
            boolean duplicate,
            String status,
            String deliveryId
    ) {
    }
}
