package com.cinepulse.refund;

import com.cinepulse.common.PaymentMode;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Immutable DTOs for full simulated refund operations and administrative refund tracking.
 */
public final class RefundDtos {

    private RefundDtos() {
    }

    public record CancellationRefundResult(
            Long refundId,
            String refundRef,
            PaymentMode refundMode,
            String refundStatus,
            BigDecimal refundAmount
    ) {
    }

    public record AdminRefundDto(
            Long id,
            String refundRef,
            Long bookingId,
            String bookingReference,
            Long paymentId,
            String paymentTransactionRef,
            String customerEmail,
            PaymentMode refundMode,
            RefundStatus refundStatus,
            BigDecimal amount,
            String reason,
            Long initiatedByUserId,
            Instant createdAt,
            Instant completedAt
    ) {
    }
}
