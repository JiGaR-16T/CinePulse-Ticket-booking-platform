package com.cinepulse.payment;

import com.cinepulse.common.PaymentMode;
import com.cinepulse.payment.PaymentDtos.SimulatedPaymentOutcome;

import java.math.BigDecimal;

/**
 * Payment settlement abstraction. CinePulse strictly supports {@link MockPaymentProvider}
 * ({@code PAYMENT_MODE=MOCK}, {@code MOCK_GATEWAY}) with zero real gateway integrations.
 */
public interface PaymentProvider {

    record PaymentSettlementResult(
            SimulatedPaymentOutcome outcome,
            PaymentMode paymentMode,
            PaymentProviderCode providerCode,
            String transactionRef
    ) {
    }

    PaymentSettlementResult settle(SimulatedPaymentOutcome simulatedOutcome, BigDecimal amount);
}
