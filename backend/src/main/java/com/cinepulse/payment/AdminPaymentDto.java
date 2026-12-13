package com.cinepulse.payment;

import com.cinepulse.common.PaymentMode;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * DTO for read-only {@code GET /api/v1/admin/payments} ledger responses.
 */
public record AdminPaymentDto(
        long id,
        long bookingId,
        String bookingReference,
        long userId,
        String userName,
        String userEmail,
        BigDecimal amount,
        PaymentStatus paymentStatus,
        PaymentMethod paymentMethod,
        PaymentMode paymentMode,
        String providerCode,
        String transactionRef,
        Instant createdAt,
        Instant paidAt,
        String externalPaymentId,
        String utr,
        String settlementState
) {
    public AdminPaymentDto(
            long id,
            long bookingId,
            String bookingReference,
            long userId,
            String userName,
            String userEmail,
            BigDecimal amount,
            PaymentStatus paymentStatus,
            PaymentMethod paymentMethod,
            PaymentMode paymentMode,
            String providerCode,
            String transactionRef,
            Instant createdAt,
            Instant paidAt
    ) {
        this(
                id,
                bookingId,
                bookingReference,
                userId,
                userName,
                userEmail,
                amount,
                paymentStatus,
                paymentMethod,
                paymentMode,
                providerCode,
                transactionRef,
                createdAt,
                paidAt,
                null,
                null,
                null
        );
    }
}
