package com.cinepulse.payment.youpi;

import java.util.Map;

/**
 * Server-to-server HTTP client abstraction for YouPI PG V2 payment creation and verification.
 */
public interface YoupiGatewayClient {

    record YoupiOrderRequest(
            String orderId,
            String amount,
            String currency,
            String returnUrl,
            String idempotencyKey,
            Map<String, Object> metadata
    ) {
    }

    record YoupiOrderResponse(
            String paymentId,
            String orderId,
            String amount,
            long amountPaise,
            String currency,
            String status,
            String checkoutUrl
    ) {
    }

    record YoupiRemotePayment(
            String paymentId,
            String orderId,
            String amount,
            long amountPaise,
            String currency,
            String status,
            String settlementState,
            String method,
            String completedAt,
            String verificationTag
    ) {
    }

    YoupiOrderResponse createPayment(YoupiOrderRequest request);

    YoupiRemotePayment getPayment(String externalPaymentId);
}
