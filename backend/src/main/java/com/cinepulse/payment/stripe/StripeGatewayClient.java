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
            String paymentIntentId,
            String checkoutSessionId,
            String paymentStatus
    ) {
        public VerifiedWebhookEvent(String id, String type, String paymentIntentId) {
            this(id, type, paymentIntentId, null, null);
        }
    }

    record CreateCheckoutSessionCommand(
            long amountPaise,
            String currency,
            String productName,
            String productDescription,
            String customerEmail,
            String successUrl,
            String cancelUrl,
            String idempotencyKey,
            long expiresAtEpochSeconds,
            Map<String, String> metadata
    ) {
    }

    record StripeCheckoutSessionSnapshot(
            String id,
            String url,
            String status,
            String paymentStatus,
            String paymentIntentId,
            long amountTotalPaise,
            String currency,
            Map<String, String> metadata
    ) {
    }

    StripeIntentSnapshot createPaymentIntent(CreateIntentCommand command);

    StripeIntentSnapshot retrievePaymentIntent(String paymentIntentId);

    void cancelPaymentIntentQuietly(String paymentIntentId);

    StripeCheckoutSessionSnapshot createCheckoutSession(CreateCheckoutSessionCommand command);

    StripeCheckoutSessionSnapshot retrieveCheckoutSession(String sessionId);

    void expireCheckoutSessionQuietly(String sessionId);

    StripeRefundSnapshot createRefund(String paymentIntentId, long amountPaise, String idempotencyKey, String reason);

    VerifiedWebhookEvent verifyWebhookEvent(byte[] rawPayload, String signatureHeader);
}
