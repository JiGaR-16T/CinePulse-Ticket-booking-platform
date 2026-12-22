package com.cinepulse.payment.stripe;

import java.util.Map;

/**
 * Gateway abstraction over the official {@code stripe-java} SDK so payment/webhook logic
 * can be unit-tested cleanly without network calls.
 */
public interface StripeGatewayClient {

    record CreateIntentCommand(
            long amountPaise,
            String currency,
            String idempotencyKey,
            String description,
            Map<String, String> metadata
    ) {
    }

    record StripeIntentSnapshot(
            String id,
            String clientSecret,
            String status,
            long amountPaise,
            String currency,
            String lastErrorMessage
    ) {
    }

    record StripeRefundSnapshot(
            String id,
            String status,
            long amountPaise,
            String currency,
            String failureReason
    ) {
    }

    record VerifiedWebhookEvent(
            String id,
            String type,
            String paymentIntentId
    ) {
    }

    StripeIntentSnapshot createPaymentIntent(CreateIntentCommand command);

    StripeIntentSnapshot retrievePaymentIntent(String paymentIntentId);

    void cancelPaymentIntentQuietly(String paymentIntentId);

    StripeRefundSnapshot createRefund(String paymentIntentId, long amountPaise, String idempotencyKey, String reason);

    VerifiedWebhookEvent verifyWebhookEvent(byte[] rawPayload, String signatureHeader);
}
