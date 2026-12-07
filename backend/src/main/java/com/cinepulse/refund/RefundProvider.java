package com.cinepulse.refund;

import java.math.BigDecimal;

/**
 * Payment-gateway-agnostic refund execution port. CinePulse configures only {@link MockRefundProvider}.
 */
public interface RefundProvider {

    record RefundExecutionResult(
            RefundStatus status,
            String providerMessage
    ) {
    }

    RefundExecutionResult process(BigDecimal amount, String refundRef);
}
