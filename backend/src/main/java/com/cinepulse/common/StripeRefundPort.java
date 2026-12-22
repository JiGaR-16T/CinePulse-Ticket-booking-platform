package com.cinepulse.common;

/**
 * Module-neutral port allowing {@code refund} to execute real Stripe refunds without introducing
 * a package cycle with {@code payment.stripe}.
 */
public interface StripeRefundPort {

    record StripeRefundResult(
            String id,
            String status,
            long amountPaise,
            String currency,
            String failureReason
    ) {
    }

    StripeRefundResult createStripeRefund(String paymentIntentId, long amountPaise, String idempotencyKey, String reason);
}
